package com.callpilot.phone.ai.policy

import android.content.Context
import android.content.SharedPreferences
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

private const val POLICY_PREFS_NAME = "callpilot_compiled_policy_store"
private const val KEY_STATE_JSON = "compiled_policy_state_json"
private const val MAX_RING_HISTORY_MS = 60L * 60_000L
private const val MAX_RING_ENTRIES_PER_NUMBER = 10
private const val OFFLINE_FALLBACK_POLICY_ID = "_offline_busy_fallback"
private const val OFFLINE_FALLBACK_PRIORITY = 50

/**
 * Persistent local store for CallPilot's user-defined Compiled Policy Engine.
 * Starts completely blank (`initialized = false`, zero hardcoded modes or groups) until
 * the user initializes CallPilot through an MCP chatbot (`initialize_callpilot`).
 */
object CallPolicyStore {
    private val _state = MutableStateFlow(CompiledPolicyState())
    val state: StateFlow<CompiledPolicyState> = _state.asStateFlow()

    private val ringHistoryLock = Any()
    private val recentRingsByDigits = mutableMapOf<String, MutableList<Long>>()

    @Volatile
    private var loaded = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(POLICY_PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context): CompiledPolicyState {
        if (loaded) return _state.value
        synchronized(this) {
            if (!loaded) {
                val raw = prefs(context).getString(KEY_STATE_JSON, null)
                val parsed = raw?.let {
                    runCatching { CompiledPolicyState.fromJson(JSONObject(it)) }.getOrNull()
                } ?: CompiledPolicyState()
                _state.value = parsed
                loaded = true
            }
        }
        return _state.value
    }

    private fun save(context: Context, updated: CompiledPolicyState): CompiledPolicyState {
        val stamped = updated.copy(updatedAtMs = System.currentTimeMillis())
        _state.value = stamped
        loaded = true
        prefs(context).edit().putString(KEY_STATE_JSON, stamped.toJson().toString()).apply()
        syncIdentityToLegacySettings(context, stamped.voiceIdentity)
        runCatching { CallPilotWidgetUpdater.refreshAll(context.applicationContext) }
        return stamped
    }

    private fun syncIdentityToLegacySettings(context: Context, id: VoiceIdentity) {
        runCatching {
            AiSettingsStore.updatePersona(
                context = context.applicationContext,
                assistantName = id.assistantName,
                ownerName = id.ownerName,
                voiceName = id.defaultVoice,
                customInstructions = id.baseStyleNotes,
            )
        }
    }

    fun initializeAtomic(
        context: Context,
        voiceIdentity: VoiceIdentity,
        groups: List<PolicyContactGroup>,
        policies: List<CallPolicy>,
        replaceExisting: Boolean = true,
    ): CompiledPolicyState {
        val current = ensureLoaded(context)
        val mergedGroups = if (replaceExisting) {
            groups
        } else {
            val map = current.groups.associateBy { it.id }.toMutableMap()
            groups.forEach { map[it.id] = it }
            map.values.toList()
        }
        val mergedPolicies = if (replaceExisting) {
            policies
        } else {
            val map = current.policies.associateBy { it.id }.toMutableMap()
            policies.forEach { map[it.id] = it }
            map.values.toList()
        }
        return save(
            context,
            current.copy(
                initialized = true,
                globalAiPaused = false,
                offlineBusyFallbackActive = false,
                voiceIdentity = voiceIdentity,
                groups = mergedGroups,
                policies = mergedPolicies,
            ),
        )
    }

    fun updateVoiceIdentity(context: Context, identity: VoiceIdentity): CompiledPolicyState {
        val current = ensureLoaded(context)
        return save(context, current.copy(voiceIdentity = identity))
    }

    fun updateOfflineVoice(
        context: Context,
        policyId: String?,
        offlineVoice: OfflineVoiceConfig,
    ): CompiledPolicyState {
        val current = ensureLoaded(context)
        return if (policyId.isNullOrBlank()) {
            save(
                context,
                current.copy(
                    voiceIdentity = current.voiceIdentity.copy(defaultOfflineVoice = offlineVoice),
                ),
            )
        } else {
            val now = System.currentTimeMillis()
            val nextPolicies = current.policies.map { p ->
                if (p.id == policyId) {
                    p.copy(offlineVoice = offlineVoice, updatedAtMs = now)
                } else {
                    p
                }
            }
            save(context, current.copy(policies = nextPolicies))
        }
    }

    fun upsertGroup(context: Context, group: PolicyContactGroup): CompiledPolicyState {
        val current = ensureLoaded(context)
        val next = current.groups.filterNot { it.id == group.id } + group
        return save(context, current.copy(groups = next))
    }

    fun deleteGroup(context: Context, groupId: String): CompiledPolicyState {
        val current = ensureLoaded(context)
        val next = current.groups.filterNot { it.id == groupId }
        return save(context, current.copy(groups = next))
    }

    fun upsertPolicy(context: Context, policy: CallPolicy): CompiledPolicyState {
        val current = ensureLoaded(context)
        val now = System.currentTimeMillis()
        val stamped = policy.copy(updatedAtMs = now)
        val base = current.policies.filterNot { it.id == policy.id }.map { existing ->
            if (policy.kind == PolicyKind.MODE && policy.active && existing.kind == PolicyKind.MODE && existing.active) {
                existing.copy(active = false, updatedAtMs = now)
            } else {
                existing
            }
        }
        val next = base + stamped
        return save(
            context,
            current.copy(
                initialized = true,
                globalAiPaused = if (policy.kind == PolicyKind.MODE && policy.active) false else current.globalAiPaused,
                offlineBusyFallbackActive = false,
                policies = next,
            ),
        )
    }

    fun activatePolicy(
        context: Context,
        policyId: String?,
        active: Boolean,
        expiresAtMs: Long? = null,
        deactivateOtherModes: Boolean = true,
        globalAiPaused: Boolean? = null,
    ): CompiledPolicyState {
        val current = ensureLoaded(context)
        var nextPolicies = current.policies
        if (!policyId.isNullOrBlank()) {
            val target = nextPolicies.firstOrNull { it.id == policyId }
            nextPolicies = nextPolicies.map { p ->
                when {
                    p.id == policyId -> p.copy(
                        enabled = if (active) true else p.enabled,
                        active = active,
                        matcher = if (active && expiresAtMs != null) {
                            p.matcher.copy(expiresAtMs = expiresAtMs)
                        } else if (!active) {
                            p.matcher.copy(expiresAtMs = null)
                        } else {
                            p.matcher
                        },
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    active && deactivateOtherModes && target?.kind == PolicyKind.MODE && p.kind == PolicyKind.MODE ->
                        p.copy(active = false, updatedAtMs = System.currentTimeMillis())
                    else -> p
                }
            }
        }
        val nextPaused = globalAiPaused ?: if (active && !policyId.isNullOrBlank()) false else current.globalAiPaused
        return save(
            context,
            current.copy(
                globalAiPaused = nextPaused,
                offlineBusyFallbackActive = if (nextPaused || (active && !policyId.isNullOrBlank())) {
                    false
                } else {
                    current.offlineBusyFallbackActive
                },
                policies = nextPolicies,
            ),
        )
    }

    fun deletePolicy(context: Context, policyId: String): CompiledPolicyState {
        val current = ensureLoaded(context)
        val next = current.policies.filterNot { it.id == policyId }
        return save(context, current.copy(policies = next))
    }

    fun setGlobalAiPaused(context: Context, paused: Boolean): CompiledPolicyState {
        val current = ensureLoaded(context)
        return save(
            context,
            current.copy(
                globalAiPaused = paused,
                offlineBusyFallbackActive = if (paused) false else current.offlineBusyFallbackActive,
            ),
        )
    }

    /**
     * Offline emergency fallback toggle kept on the Status tab in case the phone has no internet.
     */
    fun setOfflineBusyFallback(context: Context, enabled: Boolean): CompiledPolicyState {
        val current = ensureLoaded(context)
        return save(
            context,
            current.copy(
                globalAiPaused = !enabled && current.globalAiPaused,
                offlineBusyFallbackActive = enabled,
            ),
        )
    }

    fun buildOfflineBusyFallbackPolicy(identity: VoiceIdentity): CallPolicy = CallPolicy(
        id = OFFLINE_FALLBACK_POLICY_ID,
        name = "Busy (Offline Fallback)",
        kind = PolicyKind.MODE,
        priority = OFFLINE_FALLBACK_PRIORITY,
        enabled = true,
        active = true,
        matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
        routing = PolicyRoutingConfig(
            action = PolicyRoutingAction.SCREEN_WITH_AI,
            answerDelaySec = 3,
            silentSpeaker = true,
            maxCallDurationSec = 300,
            repeatCallerBypass = RepeatCallerBypass(enabled = true, minCalls = 2, windowMinutes = 5),
        ),
        handoff = PolicyHandoffConfig(mode = PolicyHandoffMode.EMERGENCY_ONLY),
        dialogue = DialoguePlan(
            approvedFacts = mapOf(
                "status" to "${identity.ownerName} is busy right now and will call back soon.",
            ),
            requiredSlots = listOf("caller_name", "reason"),
            onUnknownQuestion = PolicyUnknownQuestionAction.TAKE_MESSAGE_AND_FLAG,
        ),
    )

    fun recordIncomingRing(phoneNumber: String?, nowMs: Long = System.currentTimeMillis()): List<Long> {
        val key = normalizeLast10(phoneNumber)
        if (key.isEmpty()) return emptyList()
        synchronized(ringHistoryLock) {
            val list = recentRingsByDigits.getOrPut(key) { mutableListOf() }
            list.removeAll { nowMs - it > MAX_RING_HISTORY_MS }
            list.add(nowMs)
            while (list.size > MAX_RING_ENTRIES_PER_NUMBER) {
                list.removeAt(0)
            }
            return list.toList()
        }
    }

    fun getRecentRingsForNumber(phoneNumber: String?, nowMs: Long = System.currentTimeMillis()): List<Long> {
        val key = normalizeLast10(phoneNumber)
        if (key.isEmpty()) return emptyList()
        synchronized(ringHistoryLock) {
            val list = recentRingsByDigits[key] ?: return emptyList()
            list.removeAll { nowMs - it > MAX_RING_HISTORY_MS }
            return list.toList()
        }
    }

    fun resetForTests(context: Context) {
        synchronized(ringHistoryLock) { recentRingsByDigits.clear() }
        prefs(context).edit().clear().apply()
        _state.value = CompiledPolicyState()
        loaded = false
    }

    internal fun normalizeLast10(raw: String?): String {
        val d = raw?.filter { it.isDigit() }.orEmpty()
        return if (d.length > 10) d.takeLast(10) else d
    }
}
