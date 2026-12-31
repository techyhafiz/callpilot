package com.callpilot.phone.services

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.OfflineVoiceManager
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyEvaluationResult
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.isEmergencyPhoneNumber
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread

class SimpleCallScreeningService : CallScreeningService() {

    companion object {
        fun is140TelemarketerNumber(rawNumber: String?): Boolean {
            if (rawNumber.isNullOrBlank()) return false
            val decoded = android.net.Uri.decode(rawNumber).removePrefix("tel:").trim()
            val cleaned = decoded.filter { it.isDigit() || it == '+' }
            if (cleaned.startsWith("+") && !cleaned.startsWith("+91")) return false
            val digitsOnly = cleaned.filter { it.isDigit() }
            if (digitsOnly.length < 7) return false
            if (!cleaned.startsWith("+") && digitsOnly.startsWith("00") && !digitsOnly.startsWith("0091")) {
                return false
            }
            val national = when {
                cleaned.startsWith("+91") -> digitsOnly.substring(2)
                digitsOnly.startsWith("0091") && digitsOnly.length >= 11 -> digitsOnly.substring(4)
                digitsOnly.startsWith("91") && digitsOnly.length >= 12 -> digitsOnly.substring(2)
                digitsOnly.startsWith("0") && digitsOnly.length >= 8 -> digitsOnly.substring(1)
                else -> digitsOnly
            }
            return national.startsWith("140") && national.length in 7..11
        }
    }

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        // Never screen emergency callbacks or emergency numbers
        if (callDetails.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE)) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        val number = callDetails.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }
        if (number != null && isEmergencyPhoneNumber(this, number)) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        val isRestrictedOrHidden = number == null ||
            callDetails.handlePresentation != TelecomManager.PRESENTATION_ALLOWED

        if (number != null &&
            !isRestrictedOrHidden &&
            config.block140Telemarketers &&
            is140TelemarketerNumber(number)
        ) {
            respondToCall(callDetails, isBlocked = true)
            return
        }

        when {
            number != null && !isRestrictedOrHidden && baseConfig.blockUnknownNumbers -> {
                ensureBackgroundThread {
                    val isBlocked = try {
                        if (isNumberBlocked(number)) {
                            true
                        } else {
                            val privateCursor = try {
                                getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
                            } catch (_: Exception) {
                                null
                            }
                            val result = privateCursor?.use { cursor ->
                                SimpleContactsHelper(this).existsSync(number, cursor)
                            } ?: SimpleContactsHelper(this).existsSync(number, null)
                            result == ContactLookupResult.NotFound
                        }
                    } catch (_: Exception) {
                        false
                    }
                    respondToCall(callDetails, isBlocked = isBlocked)
                }
            }

            number != null && !isRestrictedOrHidden -> {
                ensureBackgroundThread {
                    val blocked = try {
                        isNumberBlocked(number)
                    } catch (_: Exception) {
                        false
                    }
                    if (blocked) {
                        respondToCall(callDetails, isBlocked = true)
                    } else {
                        respondWithCompiledPolicyOrAllow(callDetails, number)
                    }
                }
            }

            isRestrictedOrHidden && baseConfig.blockHiddenNumbers -> {
                respondToCall(callDetails, isBlocked = true)
            }

            else -> {
                respondWithCompiledPolicyOrAllow(callDetails, number = null)
            }
        }
    }

    internal enum class ScreeningDecision {
        ALLOW,
        SILENCE,
        REJECT,
    }

    internal fun decideScreeningOutcome(
        eval: PolicyEvaluationResult,
        bridgeReady: Boolean,
        canHandleOnlineOrOffline: Boolean,
        silentAiCallsByDefault: Boolean,
    ): ScreeningDecision = when (eval.action) {
        PolicyRoutingAction.REJECT_CALL -> ScreeningDecision.REJECT
        PolicyRoutingAction.SILENCE_RING -> ScreeningDecision.SILENCE
        PolicyRoutingAction.SCREEN_WITH_AI -> {
            // Silence the ringer BEFORE the phone rings when AI will auto-answer silently —
            // ONLY if Call Bridge is live and an online or offline voice path can actually handle it.
            // If Call Bridge is OFF/BROKEN, never silence so the user hears the phone ring normally.
            if (bridgeReady && canHandleOnlineOrOffline && (eval.silentSpeaker || silentAiCallsByDefault)) {
                ScreeningDecision.SILENCE
            } else {
                ScreeningDecision.ALLOW
            }
        }
        PolicyRoutingAction.RING_DIRECTLY -> ScreeningDecision.ALLOW
    }

    private fun respondWithCompiledPolicyOrAllow(callDetails: Call.Details, number: String?) {
        val state = CallPolicyStore.ensureLoaded(this)
        val autoUnknown = config.jarvisAutoAnswerUnknownCalls
        if (!state.initialized && !state.offlineBusyFallbackActive && !autoUnknown) {
            respondToCall(callDetails, isBlocked = false)
            return
        }
        val resolvedName = if (number != null) lookupDisplayNamePreRing(number) else null
        val isSaved = if (resolvedName != null) {
            true
        } else if (number != null) {
            runCatching {
                SimpleContactsHelper(this).existsSync(number, null) != ContactLookupResult.NotFound
            }.getOrDefault(false)
        } else {
            false
        }
        val nowMs = System.currentTimeMillis()
        val recentRings = CallPolicyStore.getRecentRingsForNumber(number, nowMs) + nowMs
        val eval = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = number,
            callerName = resolvedName,
            isSavedContact = isSaved,
            nowMs = nowMs,
            recentRingTimestampsMs = recentRings,
            autoAnswerUnknownToggle = autoUnknown,
        )
        val bridgeReady = if (eval.action == PolicyRoutingAction.SCREEN_WITH_AI) {
            PhonexaAdbBridgeManager.isBridgeReadyFast(this)
        } else {
            false
        }
        val canHandle = if (eval.action == PolicyRoutingAction.SCREEN_WITH_AI && bridgeReady) {
            val onlineReady = AiCallSessionManager.isNetworkOnline(this) &&
                AiSettingsStore.ensureLoaded(this).geminiApiKey.isNotBlank()
            val offlineReady = OfflineVoiceManager.resolveEffectiveConfig(
                eval.winningPolicy,
                state.voiceIdentity,
            ).enabled
            onlineReady || offlineReady
        } else {
            false
        }
        when (decideScreeningOutcome(eval, bridgeReady, canHandle, config.silentAiCallsByDefault)) {
            ScreeningDecision.REJECT -> respondToCall(callDetails, isBlocked = true)
            ScreeningDecision.SILENCE -> respondSilenceOnly(callDetails)
            ScreeningDecision.ALLOW -> respondToCall(callDetails, isBlocked = false)
        }
    }

    private fun lookupDisplayNamePreRing(number: String): String? {
        val uri = android.net.Uri.withAppendedPath(
            android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            android.net.Uri.encode(number),
        )
        return runCatching {
            contentResolver.query(
                uri,
                arrayOf(android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun respondSilenceOnly(callDetails: Call.Details) {
        val builder = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setSilenceCall(true)
        }
        runCatching { respondToCall(callDetails, builder.build()) }
    }

    internal fun buildCallResponse(isBlocked: Boolean): CallResponse {
        val builder = CallResponse.Builder()
            .setDisallowCall(isBlocked)
            .setRejectCall(isBlocked)
            .setSkipCallLog(false)
            .setSkipNotification(isBlocked)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isBlocked) {
            builder.setSilenceCall(true)
        }
        return builder.build()
    }

    private fun respondToCall(callDetails: Call.Details, isBlocked: Boolean) {
        val response = buildCallResponse(isBlocked)

        try {
            respondToCall(callDetails, response)
        } catch (_: Exception) {
        }
    }
}
