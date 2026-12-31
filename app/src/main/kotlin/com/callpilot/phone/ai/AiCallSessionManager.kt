package com.callpilot.phone.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.telecom.Call
import android.telecom.TelecomManager
import com.callpilot.phone.ai.audio.AiCallAudioClient
import com.callpilot.phone.ai.audio.LocalSpeakerTxPlayer
import com.callpilot.phone.ai.audio.MicTestAudioSource
import com.callpilot.phone.ai.audio.SelfCallAudioEngine
import com.callpilot.phone.ai.audio.WavFileReader
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.mcp.McpCloudClient
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyEvaluationResult
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.stt.EnergyVadSegmenter
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.Phase1SttEngine
import com.callpilot.phone.ai.stt.SpeechDsp
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.extensions.getStateCompat
import org.fossify.commons.extensions.baseConfig
import com.callpilot.phone.helpers.CallAudioLevelMonitor
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallNotificationManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.RingtoneVolumeHelper
import java.io.ByteArrayOutputStream
import com.callpilot.phone.recorder.ShizukuConnectionManager
import com.callpilot.phone.ui.main.AssistantMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class AiCallMode {
    IDLE,
    CAPTIONS_ONLY,
    AI_HANDLING,
    HANDED_BACK,
    TEST_BENCH,
}

enum class TranscriptSpeaker {
    CALLER,
    AI,
    WHISPER,
    SYSTEM,
}

data class AiTranscriptEntry(
    val id: Long,
    val speaker: TranscriptSpeaker,
    val text: String,
    val routeBadge: String? = null,
    val slotFlags: List<String> = emptyList(),
    val snrDb: Double? = null,
    val latencyMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

sealed class SelfCallExternalAction {
    data class DialDirect(val recipientName: String, val phoneNumber: String) : SelfCallExternalAction()
    data class StartAiCall(val recipientName: String, val phoneNumber: String, val objective: String) : SelfCallExternalAction()
}

data class AiCallSessionState(
    val mode: AiCallMode = AiCallMode.IDLE,
    val statusText: String = "Standby",
    val activePreset: AssistantMode = AssistantMode.OFF,
    val useGroqRescue: Boolean = true,
    val useIndicHindi: Boolean = false,
    val isShizukuReady: Boolean = false,
    val isBridgeConnected: Boolean = false,
    val isCallAudioActive: Boolean = false,
    val isMicMutedByAi: Boolean = false,
    val isCallAudioMutedByUser: Boolean = false,
    val isCallerSpeaking: Boolean = false,
    val testBenchVoiceReply: Boolean = true,
    val testBenchMicRunning: Boolean = false,
    val isSelfCall: Boolean = false,
    val selfCallSpeakerOn: Boolean = true,
    val selfCallMicMuted: Boolean = false,
    val selfCallStartedAtMs: Long = 0L,
    val selfCallMessages: List<JarvisChatMessage> = emptyList(),
    val selfCallChatBusy: Boolean = false,
    val pendingSelfCallAction: SelfCallExternalAction? = null,
    val autoAnswerSecondsRemaining: Int? = null,
    val handoffPending: Boolean = false,
    val handoffReason: String? = null,
    val handoffCallerLabel: String? = null,
    val transcript: List<AiTranscriptEntry> = emptyList(),
    val errorBanner: String? = null,
    val pendingOutboundObjective: String? = null,
    val isOutboundDialing: Boolean = false,
)

/**
 * Single orchestrator linking Phonexa's Telecom calls, Shizuku full-duplex SIM audio bridge,
 * Phase 1 STT (`gemini-3.5-transcribe-live` + toggleable Groq/Indic-HI + Slot Guard),
 * Gemini Live Voice Agent (`models/gemini-live-1` primary, `models/gemini-4-live` auto-failover), human handback ("Take Over Call"),
 * whisper coaching, local Self Call (AI), and the in-app Mic/WAV Test Bench.
 */
object AiCallSessionManager {
    internal enum class TurnPhase {
        LISTENING,
        HUMAN_SPEAKING,
        FINALIZING_TURN,
        AI_THINKING,
        AI_SPEAKING,
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(AiCallSessionState())
    val state: StateFlow<AiCallSessionState> = _state.asStateFlow()

    private val _liveAudioLevel = MutableStateFlow(0f)
    val liveAudioLevel: StateFlow<Float> = _liveAudioLevel.asStateFlow()

    @Volatile
    private var lastAudioLevelEmitMs = 0L

    private val sttEngine = Phase1SttEngine()
    private val voiceClient = GeminiLiveVoiceClient()

    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile
    private var audioClient: AiCallAudioClient? = null

    @Volatile
    private var vadSegmenter: EnergyVadSegmenter? = null

    @Volatile
    private var micTestSource: MicTestAudioSource? = null

    @Volatile
    private var localSpeakerPlayer: LocalSpeakerTxPlayer? = null

    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile
    private var selfCallAudioEngine: SelfCallAudioEngine? = null

    private var selfCallStartJob: Job? = null
    private var bridgeStartJob: Job? = null
    private var autoAnswerJob: Job? = null
    private var secondReviewJob: Job? = null
    private var aiUnlockJob: Job? = null
    private var aiThinkingWatchdogJob: Job? = null
    private var aiSpeakingWatchdogJob: Job? = null
    private var maxDurationWatchdogJob: Job? = null

    @Volatile
    private var activeCompiledPolicyEval: PolicyEvaluationResult? = null
    private var outboundHelloTimeoutJob: Job? = null

    private val currentTurnLiveBuffer = StringBuilder()
    private val activityLock = Any()

    @Volatile
    private var turnActivityOpen = false

    @Volatile
    internal var serverTelephonyVadActive: Boolean = false
        private set

    @Volatile
    private var callAudioReadyDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingGreetingCue: String? = null

    @Volatile
    private var lastCallerTurnText: String = ""

    @Volatile
    private var silentTurnRetryCount: Int = 0

    @Volatile
    internal var turnPhase: TurnPhase = TurnPhase.LISTENING
        private set

    @Volatile
    private var aiPlaybackEndMs = 0L

    @Volatile
    private var outboundWaitingForAnswer = false

    @Volatile
    private var outboundVoiceReadyDeferred: Deferred<Boolean>? = null

    @Volatile
    private var outboundGreetingCue: String? = null

    private val turnGeneration = AtomicLong(0L)

    @Volatile
    private var activeCallCallerLabel: String = "Caller"

    @Volatile
    private var activeCallNumber: String = ""

    @Volatile
    private var activeCallDirection: String = "incoming"

    @Volatile
    private var activeCallStartedAtMs: Long = 0L

    @Volatile
    private var activeScheduledCallId: Long? = null

    private val activeCallNotesSaved = mutableListOf<String>()

    @Volatile
    private var activeCallCallbackRequested = false

    @Volatile
    private var activeCallNeedsAttention = false

    @Volatile
    private var pendingAcceptForAi: PendingAcceptConfig? = null

    @Volatile
    private var pendingOutbound: PendingOutboundConfig? = null

    @Volatile
    private var activeVocabNames: List<String> = emptyList()

    @Volatile
    private var nextEntryId = 1L

    @Volatile
    private var currentAiTurnOpen = false

    @Volatile
    private var currentCallerLiveOpen = false

    @Volatile
    private var pendingAiTtfaMs: Long? = null

    private val sttRunning = AtomicBoolean(false)
    private var sttJob: Job? = null
    private var wavJob: Job? = null

    private data class PendingAcceptConfig(
        val callerName: String?,
        val callerNumber: String?,
        val preset: AssistantMode,
        val useOfflineVoicemail: Boolean = false,
        val compiledEval: PolicyEvaluationResult? = null,
    )

    @Volatile
    internal var networkOnlineOverrideForTest: ((Context) -> Boolean)? = null

    @Volatile
    private var activeAutoAnswerSilentCallKey: String? = null

    @Volatile
    private var offlineVoicemailJob: Job? = null

    @Volatile
    private var offlineRecordingActive = false

    @Volatile
    private var offlineCallerSpoke = false

    @Volatile
    private var offlineLastSpeechElapsedMs = 0L

    private val offlineRecordLock = Any()
    private var offlineRecordStream: ByteArrayOutputStream? = null
    private var offlineRecordMaxBytes = 30 * 32_000
    private var offlineActivePolicyName = ""

    fun isNetworkOnline(context: Context): Boolean {
        val appCtx = context.applicationContext ?: context
        networkOnlineOverrideForTest?.let { return it(appCtx) }
        return runCatching {
            val cm = appCtx.getSystemService(ConnectivityManager::class.java) ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun silenceRingerSafe(context: Context) {
        runCatching { context.getSystemService(TelecomManager::class.java)?.silenceRinger() }
    }

    fun isCallSilencedForAutoAnswer(call: Call): Boolean {
        val key = activeAutoAnswerSilentCallKey ?: return false
        return key == CallNotificationManager.getCallKey(call)
    }

    private data class PendingOutboundConfig(
        val number: String,
        val recipientName: String?,
        val objective: String,
        val preset: AssistantMode,
        val scheduledCallId: Long? = null,
        val armedAtMs: Long = System.nanoTime() / 1_000_000L,
    )

    fun initialize(context: Context) {
        val appCtx = context.applicationContext
        val snap = AiSettingsStore.ensureLoaded(appCtx)
        AiVaultStore.ensureLoaded(appCtx)
        IndicConformerManager.refreshState(appCtx)
        activeVocabNames = buildVocabularyForSession(snap)
        val savedMode = ModeScheduleManager.resolveAndSyncCurrentMode(appCtx)
        val daemonAlive = com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.state.value.daemonRunning
        val shizukuReady = daemonAlive || (ShizukuConnectionManager.isAvailable() && ShizukuConnectionManager.hasPermission())
        _state.update {
            it.copy(
                activePreset = if (it.mode == AiCallMode.IDLE && !hasPendingAiCall()) savedMode else it.activePreset,
                useGroqRescue = snap.useGroqRescue,
                useIndicHindi = snap.useIndicHindi && IndicConformerManager.isInstalled(appCtx),
                isShizukuReady = shizukuReady,
            )
        }
        scope.launch {
            ScheduledAiCallScheduler.rescheduleAllPending(appCtx)
            val st = com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.refreshStatus(appCtx)
            _state.update {
                it.copy(
                    isShizukuReady = st.daemonRunning || (ShizukuConnectionManager.isAvailable() && ShizukuConnectionManager.hasPermission()),
                )
            }
        }
        preloadContactsVocab(appCtx)
    }

    fun refreshVocabularyFromSettings(context: Context) {
        val appCtx = context.applicationContext
        val snap = AiSettingsStore.ensureLoaded(appCtx)
        activeVocabNames = buildVocabularyForSession(snap)
        if (_state.value.mode == AiCallMode.IDLE) {
            sttEngine.close()
        }
    }

    fun setActivePreset(preset: AssistantMode) {
        _state.update { it.copy(activePreset = preset) }
        if (preset == AssistantMode.OFF) {
            cancelAutoAnswer()
        }
    }

    internal data class AutoAnswerDecision(
        val shouldAutoAnswer: Boolean,
        val isUnknownOnlyTrigger: Boolean = false,
        val bypassReason: String? = null,
    )

    internal fun evaluateAutoAnswerDecision(
        activeMode: AssistantMode,
        autoAnswerUnknownEnabled: Boolean,
        isSavedContact: Boolean,
        resolvedProfile: ResolvedCallProfile,
        displayName: String?,
    ): AutoAnswerDecision {
        val policy = AiSettingsStore.policyForMode(activeMode)
        if (!policy.autoAnswerAfter3s) {
            return if (autoAnswerUnknownEnabled && !isSavedContact) {
                AutoAnswerDecision(shouldAutoAnswer = true, isUnknownOnlyTrigger = true)
            } else {
                AutoAnswerDecision(shouldAutoAnswer = false)
            }
        }
        val contactPolicy = resolvedProfile.contactOverride?.modePolicies?.get(activeMode)
        val contactBypass = contactPolicy == GroupCallAction.RING_DIRECTLY
        val groupBypass = (contactPolicy == null || contactPolicy == GroupCallAction.MODE_DEFAULT) &&
            AiVaultStore.shouldBypassAutoAnswerForGroup(resolvedProfile.callerGroup, activeMode)
        val bypassReason = when {
            contactBypass -> {
                val label = resolvedProfile.contactOverride.contactName.ifBlank { displayName.orEmpty() }
                "Contact rule ($label)"
            }
            groupBypass -> "Group rule (${resolvedProfile.callerGroup?.name})"
            else -> null
        }
        return if (bypassReason != null) {
            AutoAnswerDecision(shouldAutoAnswer = false, bypassReason = bypassReason)
        } else {
            AutoAnswerDecision(shouldAutoAnswer = true, isUnknownOnlyTrigger = false)
        }
    }

    private fun lookupSavedContactName(context: Context, callerNumber: String?): String? {
        val num = callerNumber?.trim().orEmpty()
        if (num.isEmpty()) return null
        val cachedName = runCatching {
            ContactsCache.getContactByNumber(num)?.getNameToDisplay(context)
        }.getOrNull()
        if (!AiSettingsStore.isLikelyPhoneOrUnknown(cachedName)) {
            return cachedName!!.trim()
        }
        val directName = runCatching {
            com.callpilot.phone.helpers.lookupContactByNumber(context, num)?.name
        }.getOrNull()
        if (!AiSettingsStore.isLikelyPhoneOrUnknown(directName)) {
            return directName!!.trim()
        }
        return null
    }

    fun scheduleAutoAnswerIfModeActive(context: Context, call: Call) {
        val appCtx = context.applicationContext
        cancelAutoAnswer()
        initialize(appCtx)
        AiVaultStore.ensureLoaded(appCtx)
        val initialPolicyState = CallPolicyStore.ensureLoaded(appCtx)
        val settings = AiSettingsStore.ensureLoaded(appCtx)

        val rawNumberPre = runCatching { call.details?.handle?.schemeSpecificPart }.getOrNull()
        val cnapNamePre = runCatching { call.details?.callerDisplayName?.trim() }.getOrNull()
        val ringHistory = CallPolicyStore.recordIncomingRing(rawNumberPre)

        val pairedForPreAnswerSync = McpCloudConfigStore.ensureLoaded(appCtx).isPaired
        val hasAnyActivePath = pairedForPreAnswerSync ||
            initialPolicyState.initialized ||
            initialPolicyState.offlineBusyFallbackActive ||
            appCtx.config.jarvisAutoAnswerUnknownCalls ||
            _state.value.activePreset != AssistantMode.OFF
        if (!hasAnyActivePath) return

        val callKey = CallNotificationManager.getCallKey(call)

        autoAnswerJob = scope.launch {
            var resolvedNamePre: String? = null
            var isSavedPre = false
            var compiledEval: PolicyEvaluationResult? = null
            var bridgeReadyPre = false
            var onlineReady = false
            var offlineAllowed = false
            withContext(Dispatchers.IO) {
                // Fast 800 ms pre-answer check so any offline queued MCP command applies before Jarvis speaks
                if (pairedForPreAnswerSync && isNetworkOnline(appCtx)) {
                    runCatching { McpCloudClient.drainPendingQueue(appCtx, timeoutMs = 800L) }
                }
                val hasContactsPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                    appCtx,
                    android.Manifest.permission.READ_CONTACTS,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val savedContactName = lookupSavedContactName(appCtx, rawNumberPre)
                isSavedPre = if (hasContactsPerm) {
                    savedContactName != null
                } else {
                    !AiSettingsStore.isLikelyPhoneOrUnknown(savedContactName ?: cnapNamePre)
                }
                resolvedNamePre = if (isSavedPre) savedContactName ?: cnapNamePre else null
                val latestPolicyState = CallPolicyStore.ensureLoaded(appCtx)
                compiledEval = PolicyEvaluator.evaluate(
                    state = latestPolicyState,
                    callerNumber = rawNumberPre,
                    callerName = resolvedNamePre ?: cnapNamePre,
                    isSavedContact = isSavedPre,
                    recentRingTimestampsMs = ringHistory,
                    autoAnswerUnknownToggle = appCtx.config.jarvisAutoAnswerUnknownCalls,
                )
                if (compiledEval?.action == PolicyRoutingAction.SCREEN_WITH_AI) {
                    bridgeReadyPre = PhonexaAdbBridgeManager.isBridgeReadyFast(appCtx)
                    onlineReady = isNetworkOnline(appCtx) && settings.geminiApiKey.isNotBlank()
                    offlineAllowed = OfflineVoiceManager.resolveEffectiveConfig(
                        compiledEval?.winningPolicy,
                        latestPolicyState.voiceIdentity,
                    ).enabled
                }
            }
            val eval = compiledEval ?: return@launch
            if (eval.action != PolicyRoutingAction.SCREEN_WITH_AI) {
                if (eval.repeatBypassTriggered || eval.winningPolicy != null) {
                    appendEntry(TranscriptSpeaker.SYSTEM, eval.reason)
                }
                return@launch
            }

            // Hard safety gate: NEVER auto-answer if ADB Call Bridge is OFF or broken!
            if (!bridgeReadyPre) {
                scope.launch { runCatching { PhonexaAdbBridgeManager.refreshStatus(appCtx) } }
                appendEntry(TranscriptSpeaker.SYSTEM, "Auto-answer skipped: Call Bridge is OFF — ringing normally.")
                _state.update { it.copy(autoAnswerSecondsRemaining = null, isShizukuReady = false) }
                return@launch
            }
            if (!onlineReady && !offlineAllowed) {
                appendEntry(TranscriptSpeaker.SYSTEM, "Auto-answer skipped: Phone is offline and offline voice is disabled.")
                return@launch
            }

            // Silence ringer immediately when AI will answer silently (belt-and-suspenders alongside CallScreeningService)
            if (eval.silentSpeaker || appCtx.config.silentAiCallsByDefault) {
                activeAutoAnswerSilentCallKey = callKey
                RingtoneVolumeHelper.restoreVolume(appCtx)
                silenceRingerSafe(appCtx)
            }

            val delaySec = eval.answerDelaySec.coerceIn(0, 25)
            for (sec in delaySec downTo 1) {
                val stillRinging = call.getStateCompat() == Call.STATE_RINGING &&
                    CallManager.getRingingCall() == call &&
                    !CallPolicyStore.state.value.globalAiPaused
                if (!stillRinging) {
                    _state.update { it.copy(autoAnswerSecondsRemaining = null) }
                    return@launch
                }
                _state.update { it.copy(autoAnswerSecondsRemaining = sec) }
                delay(1000L)
            }
            val bridgeStillReady = withContext(Dispatchers.IO) {
                PhonexaAdbBridgeManager.isBridgeReadyFast(appCtx)
            }
            val readyToPick = bridgeStillReady &&
                call.getStateCompat() == Call.STATE_RINGING &&
                CallManager.getRingingCall() == call &&
                !CallPolicyStore.state.value.globalAiPaused
            _state.update { it.copy(autoAnswerSecondsRemaining = null) }
            if (!readyToPick) {
                if (!bridgeStillReady) {
                    appendEntry(TranscriptSpeaker.SYSTEM, "Auto-answer aborted: Call Bridge disconnected.")
                }
                return@launch
            }

            val useOffline = withContext(Dispatchers.IO) {
                !(isNetworkOnline(appCtx) && settings.geminiApiKey.isNotBlank())
            }
            activeCompiledPolicyEval = eval
            val rawNumber = runCatching { call.details?.handle?.schemeSpecificPart }.getOrNull()
            val cnapName = runCatching { call.details?.callerDisplayName?.trim() }.getOrNull()
            val finalCallerName = if (isSavedPre) {
                resolvedNamePre ?: withContext(Dispatchers.IO) {
                    resolveCallerNameFromContacts(appCtx, cnapName, rawNumber)
                } ?: cnapName
            } else {
                null
            }
            acceptIncomingCallForAi(
                context = appCtx,
                callerName = finalCallerName,
                callerNumber = rawNumber,
                preset = _state.value.activePreset,
                useOfflineVoicemail = useOffline,
                compiledEval = eval,
            )
        }
    }

    fun cancelAutoAnswer() {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        activeAutoAnswerSilentCallKey = null
        if (_state.value.autoAnswerSecondsRemaining != null) {
            _state.update { it.copy(autoAnswerSecondsRemaining = null) }
        }
    }

    fun setGroqRescueEnabled(context: Context, enabled: Boolean) {
        AiSettingsStore.setUseGroqRescue(context, enabled)
        _state.update { it.copy(useGroqRescue = enabled) }
    }

    fun setIndicHindiEnabled(context: Context, enabled: Boolean) {
        if (enabled && !IndicConformerManager.isInstalled(context)) {
            _state.update { it.copy(errorBanner = "Download IndicConformer-HI (188 MB) first to enable Hindi Boost.") }
            return
        }
        AiSettingsStore.setUseIndicHindi(context, enabled)
        _state.update { it.copy(useIndicHindi = enabled, errorBanner = null) }
    }

    fun clearErrorBanner() {
        _state.update { it.copy(errorBanner = null) }
    }

    fun acceptIncomingCallForAi(
        context: Context,
        callerName: String?,
        callerNumber: String?,
        preset: AssistantMode? = null,
        useOfflineVoicemail: Boolean = false,
        compiledEval: PolicyEvaluationResult? = null,
    ) {
        val appCtx = context.applicationContext
        cancelAutoAnswer()
        initialize(appCtx)
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        val effectiveOffline = useOfflineVoicemail || !isNetworkOnline(appCtx) || settings.geminiApiKey.isBlank()
        if (!effectiveOffline && settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Gemini API key missing — add it in Settings → AI Engines.") }
            return
        }
        stopSelfCall(appCtx)
        outboundWaitingForAnswer = false
        pendingOutbound = null
        activeScheduledCallId = null
        val effectivePreset = preset ?: _state.value.activePreset
        pendingAcceptForAi = PendingAcceptConfig(
            callerName = callerName,
            callerNumber = callerNumber,
            preset = effectivePreset,
            useOfflineVoicemail = effectiveOffline,
            compiledEval = compiledEval ?: activeCompiledPolicyEval,
        )
        _state.update {
            it.copy(
                mode = AiCallMode.AI_HANDLING,
                isOutboundDialing = false,
                pendingOutboundObjective = null,
                isCallAudioMutedByUser = false,
                statusText = if (effectiveOffline) "Answering call (Offline Voice)..." else "Answering call for AI...",
                activePreset = effectivePreset,
                autoAnswerSecondsRemaining = null,
                transcript = emptyList(),
                errorBanner = null,
            )
        }
        CallManager.accept()
    }

    fun armOutboundAiCall(
        context: Context,
        phoneNumber: String,
        recipientName: String?,
        objective: String,
        preset: AssistantMode = _state.value.activePreset,
        scheduledCallId: Long? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        initialize(appCtx)
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        if (settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Gemini API key missing — add it in Settings → AI Engines.") }
            return false
        }
        stopSelfCall(appCtx)
        stopTestBench(appCtx)
        val resolvedName = resolveCallerNameFromContacts(appCtx, recipientName, phoneNumber)
            ?: recipientName?.takeIf { !AiSettingsStore.isLikelyPhoneOrUnknown(it) }
        pendingAcceptForAi = null
        activeScheduledCallId = scheduledCallId
        pendingOutbound = PendingOutboundConfig(phoneNumber, resolvedName, objective, preset, scheduledCallId)
        outboundWaitingForAnswer = true
        outboundGreetingCue = null
        outboundVoiceReadyDeferred = null
        val initialEntry = AiTranscriptEntry(
            id = nextEntryId++,
            speaker = TranscriptSpeaker.SYSTEM,
            text = "AI armed for outbound call: $objective",
        )
        _state.update {
            it.copy(
                mode = AiCallMode.AI_HANDLING,
                isOutboundDialing = true,
                pendingOutboundObjective = objective,
                isCallAudioMutedByUser = false,
                activePreset = preset,
                statusText = "Dialing — AI will speak when answered",
                transcript = listOf(initialEntry),
                errorBanner = null,
            )
        }
        return true
    }

    fun hasPendingAiCall(): Boolean =
        pendingAcceptForAi != null || pendingOutbound != null || outboundWaitingForAnswer

    fun onCallStateChanged(context: Context, call: Call, newState: Int) {
        val appCtx = context.applicationContext
        if (newState != Call.STATE_RINGING) {
            cancelAutoAnswer()
        }
        if (_state.value.isSelfCall && (newState == Call.STATE_RINGING || newState == Call.STATE_DIALING || newState == Call.STATE_ACTIVE)) {
            stopSelfCall(appCtx)
        }
        if (newState == Call.STATE_DIALING || newState == Call.STATE_CONNECTING) {
            val outCfg = pendingOutbound
            if (outCfg != null && bridgeStartJob?.isActive != true && !_state.value.isBridgeConnected) {
                startBridgeSession(
                    context = appCtx,
                    targetMode = AiCallMode.AI_HANDLING,
                    callerName = outCfg.recipientName,
                    callerNumber = outCfg.number,
                    outboundObjective = outCfg.objective,
                    preset = outCfg.preset,
                    isOutboundPrewarm = true,
                )
            }
        } else if (newState == Call.STATE_ACTIVE) {
            val acceptCfg = pendingAcceptForAi
            if (acceptCfg != null) {
                pendingAcceptForAi = null
                if (acceptCfg.useOfflineVoicemail) {
                    startOfflineVoicemailSession(
                        context = appCtx,
                        callerName = acceptCfg.callerName,
                        callerNumber = acceptCfg.callerNumber,
                        preset = acceptCfg.preset,
                        compiledEval = acceptCfg.compiledEval,
                    )
                } else {
                    startFullAiCallInternal(
                        context = appCtx,
                        callerName = acceptCfg.callerName,
                        callerNumber = acceptCfg.callerNumber,
                        preset = acceptCfg.preset,
                        outboundObjective = null,
                    )
                }
                return
            }
            val outCfg = pendingOutbound
            val waiting = outboundWaitingForAnswer
            if (outCfg != null || waiting) {
                val nowMs = System.nanoTime() / 1_000_000L
                val isStale = outCfg != null && (nowMs - outCfg.armedAtMs > 60_000L) && _state.value.mode == AiCallMode.IDLE
                pendingOutbound = null
                outboundWaitingForAnswer = false
                if (isStale) {
                    activeScheduledCallId = null
                    _state.update { it.copy(isOutboundDialing = false, pendingOutboundObjective = null) }
                    return
                }
                _state.update { it.copy(isOutboundDialing = false, pendingOutboundObjective = null) }
                if (bridgeStartJob?.isActive == true || _state.value.isBridgeConnected || outboundVoiceReadyDeferred != null) {
                    deliverOutboundGreetingWhenReady(appCtx, outCfg)
                } else if (outCfg != null) {
                    startFullAiCallInternal(
                        context = appCtx,
                        callerName = outCfg.recipientName,
                        callerNumber = outCfg.number,
                        preset = outCfg.preset,
                        outboundObjective = outCfg.objective,
                    )
                }
            }
        }
    }

    fun onCallRemoved(context: Context) {
        cancelAutoAnswer()
        pendingAcceptForAi = null
        val droppedScheduledId = activeScheduledCallId
        pendingOutbound = null
        outboundWaitingForAnswer = false
        outboundVoiceReadyDeferred = null
        outboundGreetingCue = null
        if (_state.value.mode != AiCallMode.TEST_BENCH && !_state.value.isSelfCall) {
            stopCallSession(context)
        } else if (droppedScheduledId != null) {
            AiVaultStore.updateScheduledCallStatus(
                context.applicationContext,
                droppedScheduledId,
                ScheduledCallStatus.COMPLETED,
            )
            activeScheduledCallId = null
        }
    }

    fun startLiveCaptions(context: Context, callerName: String?, callerNumber: String?) {
        val appCtx = context.applicationContext
        initialize(appCtx)
        stopSelfCall(appCtx)
        stopTestBench(appCtx)
        startBridgeSession(
            context = appCtx,
            targetMode = AiCallMode.CAPTIONS_ONLY,
            callerName = callerName,
            callerNumber = callerNumber,
            outboundObjective = null,
        )
    }

    fun stopLiveCaptions(context: Context) {
        stopCallSession(context)
    }

    fun escalateRegularCallToAi(
        context: Context,
        callerName: String?,
        callerNumber: String?,
        preset: AssistantMode? = null,
    ) {
        val appCtx = context.applicationContext
        initialize(appCtx)
        stopSelfCall(appCtx)
        val effectivePreset = preset ?: _state.value.activePreset
        startFullAiCallInternal(
            context = appCtx,
            callerName = callerName,
            callerNumber = callerNumber,
            preset = effectivePreset,
            outboundObjective = null,
        )
    }

    /**
     * Seamless Human Handback ("Take Over Call"):
     * Immediately stops AI voice injection, releases Telephony TX AudioTrack off-main-thread,
     * unmutes the physical handset microphone across Shell + AudioManager + Telecom,
     * and hands the conversation back to the user.
     */
    fun takeOverCall(context: Context) {
        val appCtx = context.applicationContext
        AiHandoffAlertManager.stopAlert(appCtx)
        cancelAutoAnswer()
        offlineVoicemailJob?.cancel()
        offlineVoicemailJob = null
        offlineRecordingActive = false
        synchronized(offlineRecordLock) { offlineRecordStream = null }
        bridgeStartJob?.cancel()
        bridgeStartJob = null
        secondReviewJob?.cancel()
        secondReviewJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        turnGeneration.incrementAndGet()
        turnActivityOpen = false
        serverTelephonyVadActive = false
        turnPhase = TurnPhase.LISTENING
        aiPlaybackEndMs = 0L
        callAudioReadyDeferred = null
        pendingGreetingCue = null
        lastCallerTurnText = ""
        silentTurnRetryCount = 0
        pendingAcceptForAi = null
        pendingOutbound = null
        outboundWaitingForAnswer = false
        outboundVoiceReadyDeferred = null
        outboundGreetingCue = null
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        currentAiTurnOpen = false
        currentCallerLiveOpen = false
        pendingAiTtfaMs = null

        if (_state.value.isSelfCall) {
            stopSelfCall(appCtx)
            return
        }

        voiceClient.stopSession()
        vadSegmenter?.resetState()
        vadSegmenter = null
        val clientToStop = audioClient
        audioClient = null
        _liveAudioLevel.value = 0f

        appendEntry(
            TranscriptSpeaker.SYSTEM,
            "You took over the call — microphone unmuted and AI voice paused.",
        )
        _state.update {
            it.copy(
                mode = AiCallMode.HANDED_BACK,
                isBridgeConnected = false,
                isCallAudioActive = false,
                isMicMutedByAi = false,
                isCallAudioMutedByUser = false,
                isCallerSpeaking = false,
                isOutboundDialing = false,
                pendingOutboundObjective = null,
                handoffPending = false,
                handoffReason = null,
                handoffCallerLabel = null,
                statusText = "Call handed back to you",
            )
        }
        runCatching { CallManager.setMuted(false) }
        runCatching {
            (appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMicrophoneMute = false
        }
        AiCallForegroundService.stop(appCtx)

        scope.launch {
            if (clientToStop != null) {
                clientToStop.stopAndUnmute()
            } else {
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "SET_MIC_MUTE 0")
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "SET_CALL_AUDIO_MUTE 0")
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "STOP_AUDIO")
            }
            delay(180L)
            if (_state.value.mode != AiCallMode.AI_HANDLING) {
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "SET_MIC_MUTE 0")
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "SET_CALL_AUDIO_MUTE 0")
                runCatching {
                    (appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMicrophoneMute = false
                }
                runCatching { CallManager.setMuted(false) }
            }
        }
    }

    fun setCallAudioMuted(context: Context, muted: Boolean) {
        val st = _state.value
        if (st.isSelfCall || st.mode != AiCallMode.AI_HANDLING) return
        val appCtx = context.applicationContext
        _state.update { it.copy(isCallAudioMutedByUser = muted) }
        val client = audioClient
        if (client != null) {
            client.setCallAudioMuted(muted)
        } else {
            scope.launch {
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(
                    appCtx,
                    "SET_CALL_AUDIO_MUTE ${if (muted) 1 else 0}",
                )
            }
        }
    }

    fun toggleCallAudioMuted(context: Context) {
        setCallAudioMuted(context, !_state.value.isCallAudioMutedByUser)
    }

    fun syncCallAudioMuteFromSystem(systemMuted: Boolean) {
        val st = _state.value
        if (st.mode == AiCallMode.AI_HANDLING && !st.isSelfCall && st.isCallAudioMutedByUser != systemMuted) {
            _state.update { it.copy(isCallAudioMutedByUser = systemMuted) }
            if (!systemMuted) {
                audioClient?.setCallAudioMuted(false)
            }
        }
    }

    fun acceptHandoffTakeover(context: Context) {
        val appCtx = context.applicationContext
        AiHandoffAlertManager.stopAlert(appCtx)
        if (_state.value.isSelfCall) {
            voiceClient.stopSession()
            selfCallAudioEngine?.flushTx()
            appendEntry(
                TranscriptSpeaker.SYSTEM,
                "You accepted handoff takeover (Self Call).",
            )
            _state.update {
                it.copy(
                    handoffPending = false,
                    handoffReason = null,
                    handoffCallerLabel = null,
                    statusText = "Handed over to you",
                )
            }
        } else {
            takeOverCall(appCtx)
        }
    }

    fun declineHandoffKeepAi(context: Context) {
        val appCtx = context.applicationContext
        AiHandoffAlertManager.stopAlert(appCtx)
        val assistantName = AiSettingsStore.ensureLoaded(appCtx).assistantName
        _state.update {
            it.copy(
                handoffPending = false,
                handoffReason = null,
                handoffCallerLabel = null,
                statusText = "$assistantName is on the call",
            )
        }
        appendEntry(TranscriptSpeaker.SYSTEM, "Kept AI handling call.")
        voiceClient.sendWhisperHint(
            "I cannot come to the phone right now. Politely apologize, tell the caller I am still unavailable, take a detailed urgent message, and promise I will call back as soon as possible.",
        )
    }

    fun sendWhisperToAi(hint: String) {
        if (_state.value.isSelfCall) return
        val clean = hint.trim()
        if (clean.isEmpty()) return
        appendEntry(TranscriptSpeaker.WHISPER, clean, routeBadge = "Whisper")
        voiceClient.sendWhisperHint(clean)
    }

    fun startSelfCall(
        context: Context,
        preset: AssistantMode = _state.value.activePreset,
        startOnSpeaker: Boolean = true,
    ): Boolean {
        val appCtx = context.applicationContext
        initialize(appCtx)
        stopTestBench(appCtx)
        stopSelfCall(appCtx)

        val settings = AiSettingsStore.ensureLoaded(appCtx)
        if (settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Enter GEMINI_API_KEY in Settings → AI Engines first.") }
            return false
        }

        currentAiTurnOpen = false
        currentCallerLiveOpen = false
        pendingAiTtfaMs = null
        turnActivityOpen = false
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        activeCallCallerLabel = "Self Call (${preset.label})"
        activeCallNumber = ""
        activeCallDirection = "self"
        activeCallStartedAtMs = System.currentTimeMillis()
        activeScheduledCallId = null
        synchronized(activeCallNotesSaved) { activeCallNotesSaved.clear() }
        activeCallCallbackRequested = false
        activeCallNeedsAttention = false

        _state.update {
            it.copy(
                mode = AiCallMode.AI_HANDLING,
                activePreset = preset,
                isSelfCall = true,
                isCallAudioActive = false,
                isMicMutedByAi = false,
                isCallerSpeaking = false,
                selfCallSpeakerOn = startOnSpeaker,
                selfCallMicMuted = false,
                selfCallStartedAtMs = activeCallStartedAtMs,
                handoffPending = false,
                handoffReason = null,
                handoffCallerLabel = null,
                statusText = "Connecting ${settings.assistantName}...",
                transcript = emptyList(),
                errorBanner = null,
            )
        }
        AiCallForegroundService.startForSelfCall(
            appCtx,
            "${settings.assistantName} Self Call",
            "${preset.label} preset",
        )
        activeVocabNames = buildVocabularyForSession(settings)
        sttEngine.prewarm(settings.geminiApiKey, activeVocabNames)

        selfCallStartJob = scope.launch {
            val engine = SelfCallAudioEngine(appCtx).also { selfCallAudioEngine = it }
            val voiceReadyDeferred = async {
                startVoiceSessionAndAwait(
                    context = appCtx,
                    settings = settings,
                    callerName = null,
                    callerNumber = null,
                    outboundObjective = null,
                    isTestBench = false,
                    isSelfCall = true,
                    initialTriggerText = null,
                    onAudio24k = { outPcm -> engine.enqueueTx24k(outPcm) },
                    onBargeIn = { engine.flushTx() },
                )
            }

            val vad = buildVadForSession(appCtx, feedVoiceClient = true).also { vadSegmenter = it }
            val audioOk = engine.start(
                startOnSpeaker = startOnSpeaker,
                onMicPcm16k = { pcm16k ->
                    val st = _state.value
                    if (st.mode == AiCallMode.AI_HANDLING && st.isSelfCall) {
                        routeIncomingCallerPcm(pcm16k, vad, feedVoiceClient = true)
                    } else {
                        reportLivePcmLevel(pcm16k)
                    }
                },
                onError = { msg ->
                    _state.update { it.copy(errorBanner = msg) }
                },
            )
            if (!audioOk) {
                stopSelfCall(appCtx, preserveError = true)
                return@launch
            }
            _state.update { it.copy(isCallAudioActive = true) }

            val voiceOk = voiceReadyDeferred.await()
            if (!voiceOk || !_state.value.isSelfCall) {
                if (_state.value.isSelfCall) {
                    stopSelfCall(appCtx, preserveError = true)
                }
                return@launch
            }

            AiVaultStore.ensureLoaded(appCtx)
            val activePersona = AiVaultStore.getActivePersona(appCtx)
            val ownerFirst = AiSettingsStore.extractFirstName(settings.ownerName)
                ?: settings.ownerName.ifBlank { "there" }
            val honorific = activePersona.addressOwnerAs.replace("{owner}", ownerFirst).ifBlank { "Sir" }
            _state.update {
                it.copy(
                    statusText = "${settings.assistantName} is on Self Call",
                    selfCallMessages = AiVaultStore.chatMessages.value.takeLast(30),
                    selfCallChatBusy = false,
                    pendingSelfCallAction = null,
                )
            }
            val greetingCue =
                "Your private live Self Call with the owner ($ownerFirst — address them as $honorific) is connected. " +
                    "Greet them concisely in 1 warm, crisp sentence as ${activePersona.name} (${settings.assistantName}) and mention you are ready to talk, check calls, manage rules, message contacts, or place calls."
            enterAiThinkingAndGateVad()
            voiceClient.sendClientTurnText(greetingCue, turnComplete = true)
        }
        return true
    }

    fun consumePendingSelfCallAction() {
        _state.update { it.copy(pendingSelfCallAction = null) }
    }

    fun refreshSelfCallMessages(context: Context) {
        AiVaultStore.ensureLoaded(context.applicationContext)
        _state.update { it.copy(selfCallMessages = AiVaultStore.chatMessages.value.takeLast(40)) }
    }

    suspend fun sendSelfCallChatMessage(
        context: Context,
        userInput: String,
        contacts: List<org.fossify.commons.models.contacts.Contact> = emptyList(),
        recentCalls: List<com.callpilot.phone.models.RecentCall> = emptyList(),
        onModeChange: ((AssistantMode) -> Unit)? = null,
    ): AiCommandAndSummaryClient.CommandExecutionResult {
        val clean = userInput.trim()
        if (clean.isEmpty()) {
            return AiCommandAndSummaryClient.CommandExecutionResult(
                ok = false,
                reply = "Type or speak a command first, Sir.",
            )
        }
        val appCtx = context.applicationContext
        AiVaultStore.ensureLoaded(appCtx)
        val userMsg = AiVaultStore.appendChatMessage(
            context = appCtx,
            isUser = true,
            text = clean,
        )
        _state.update { st ->
            st.copy(
                selfCallMessages = (st.selfCallMessages + userMsg).takeLast(40),
                selfCallChatBusy = true,
            )
        }
        val result = try {
            AiCommandAndSummaryClient.executeNaturalLanguageCommand(
                context = appCtx,
                userInput = clean,
                contacts = contacts,
                chatHistory = AiVaultStore.chatMessages.value.dropLast(1),
                recentCalls = recentCalls,
                onModeChange = { nextMode ->
                    setActivePreset(nextMode)
                    appCtx.config.assistantModeName = nextMode.name
                    com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(appCtx)
                    onModeChange?.invoke(nextMode)
                },
            )
        } finally {
            _state.update { it.copy(selfCallChatBusy = false) }
        }
        val replyMsg = AiVaultStore.appendChatMessage(
            context = appCtx,
            isUser = false,
            text = result.reply,
            actionBadges = result.actionBadges,
            isError = !result.ok,
            listedContacts = result.listedContacts,
            quickActions = result.quickActions,
            richCards = result.richCards,
            toolTrace = result.toolTrace,
            replyToPrompt = result.replyToPrompt ?: clean,
        )
        _state.update { st ->
            st.copy(
                selfCallMessages = (st.selfCallMessages + replyMsg).takeLast(40),
                selfCallChatBusy = false,
            )
        }
        if (_state.value.isSelfCall && _state.value.isBridgeConnected) {
            voiceClient.sendClientTurnText(
                "[OWNER TYPED IN SELF CALL CHAT]: \"$clean\"\n[JARVIS CARD/TEXT REPLY]: \"${result.reply}\"",
                turnComplete = false,
            )
        }
        return result
    }

    internal fun handleSelfCallOwnerToolCall(
        context: Context,
        toolName: String,
        args: JSONObject,
        isSelfCallSession: Boolean,
        contactsOverride: List<org.fossify.commons.models.contacts.Contact>? = null,
        recentCallsOverride: List<com.callpilot.phone.models.RecentCall>? = null,
    ): JSONObject {
        if (!isSelfCallSession) {
            return JSONObject().put("status", "denied").put("reason", "Owner tools are only enabled in Self Call.")
        }
        val appCtx = context.applicationContext
        AiVaultStore.ensureLoaded(appCtx)
        val contacts = contactsOverride ?: ContactsCache.getCachedContacts()
        var uiSummaryText = ""
        var uiOutput: JarvisAgentTools.ToolRunOutput? = null
        var pendingExternal: SelfCallExternalAction? = null

        val result = when (toolName) {
            "get_daily_briefing" -> {
                val out = JarvisAgentTools.buildBriefingTool(appCtx, contacts, recentCallsOverride, _state.value.activePreset)
                uiOutput = out
                uiSummaryText = "Compiled your daily CallPilot briefing, Sir."
                JSONObject().put("status", "ok").put("briefing", out.observationText)
            }
            "query_call_logs" -> {
                val filter = args.optString("filter", "all")
                val query = args.optString("query", "").takeIf { it.isNotBlank() }
                val limit = args.optInt("limit", 8)
                val out = JarvisAgentTools.queryCallLogsTool(appCtx, contacts, recentCallsOverride, filter, query, limit)
                uiOutput = out
                uiSummaryText = out.traceLabel
                JSONObject().put("status", "ok").put("call_logs", out.observationText)
            }
            "read_call_transcript" -> {
                val query = args.optString("query", "").takeIf { it.isNotBlank() }
                val recId = if (args.has("record_id") && !args.isNull("record_id")) args.optLong("record_id") else null
                val out = JarvisAgentTools.readCallTranscriptTool(query, recId)
                uiOutput = out
                uiSummaryText = out.traceLabel
                JSONObject().put("status", "ok").put("transcript", out.observationText)
            }
            "query_contacts" -> {
                val q = args.optString("query", "").trim()
                val resolved = JarvisAgentTools.resolveRecipient(q, contacts)
                val matches = buildList {
                    if (resolved != null) add(resolved)
                    contacts.filter {
                        q.isBlank() || it.name.contains(q, ignoreCase = true)
                    }.take(8).forEach { c ->
                        val phone = c.phoneNumbers.firstOrNull()?.value.orEmpty()
                        if (phone.isNotBlank() && none { it.phoneNumber == phone }) {
                            add(
                                JarvisAgentTools.ResolvedRecipient(
                                    name = c.name.ifBlank { phone },
                                    phoneNumber = phone,
                                    contactId = c.contactId.toLong(),
                                    rawId = c.id.toLong(),
                                ),
                            )
                        }
                    }
                }
                val candidates = matches.mapIndexed { idx, m ->
                    ListedContactCandidate(
                        index = idx + 1,
                        contactId = m.contactId,
                        rawId = m.rawId,
                        name = m.name,
                        phoneNumber = m.phoneNumber,
                    )
                }
                if (candidates.isNotEmpty()) {
                    uiSummaryText = "Found ${candidates.size} contact${if (candidates.size == 1) "" else "s"} for '$q'."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Searched contacts for $q",
                        listedContacts = candidates,
                        actionBadges = listOf("Contacts (${candidates.size})"),
                    )
                }
                val arr = JSONArray()
                candidates.forEach { c ->
                    arr.put(JSONObject().put("name", c.name).put("phone", c.phoneNumber))
                }
                JSONObject().put("status", "ok").put("count", candidates.size).put("contacts", arr)
            }
            "switch_mode" -> {
                val requested = args.optString("mode", "").trim().uppercase()
                val durationMinutes = args.optInt("duration_minutes", 0)
                val startIso = args.optString("start_iso_ist", "").trim()
                val revertStr = args.optString("revert_to_mode", "OFF").trim().uppercase()
                val revertTo = AssistantMode.entries.firstOrNull {
                    it.name.equals(revertStr, ignoreCase = true) || it.label.equals(revertStr, ignoreCase = true)
                } ?: AssistantMode.OFF
                val target = AssistantMode.entries.firstOrNull {
                    it.name.equals(requested, ignoreCase = true) || it.label.equals(requested, ignoreCase = true)
                }
                if (target == null) {
                    JSONObject().put("status", "error").put("reason", "Unknown mode '$requested'")
                } else {
                    val nowMs = System.currentTimeMillis()
                    val parsedStart = startIso.takeIf { it.isNotEmpty() }
                        ?.let { AiCommandAndSummaryClient.parseIsoIstToEpochMs(it) }
                    if (parsedStart != null && parsedStart > nowMs + 30_000L) {
                        val sched = ModeScheduleManager.scheduleFutureMode(
                            context = appCtx,
                            mode = target,
                            startsAtMs = parsedStart,
                            durationMinutes = durationMinutes.takeIf { it > 0 },
                            revertTo = revertTo,
                            nowMs = nowMs,
                        )
                        val startStr = ModeScheduleManager.formatClockIst(sched.startsAtMs, nowMs)
                        val durNote = if (durationMinutes > 0) " for ${JarvisAgentTools.formatDurationMinutesShort(durationMinutes)}" else ""
                        uiSummaryText = "Scheduled ${target.label} mode starting at $startStr$durNote."
                        uiOutput = JarvisAgentTools.ToolRunOutput(
                            observationText = uiSummaryText,
                            traceLabel = uiSummaryText,
                            actionBadges = listOf("Scheduled • ${target.label} ($startStr)"),
                        )
                        JSONObject().put("status", "scheduled").put("mode", target.label).put("starts_at", startStr)
                    } else if (durationMinutes > 0 && target != AssistantMode.OFF) {
                        val st = ModeScheduleManager.activateMode(
                            context = appCtx,
                            mode = target,
                            durationMinutes = durationMinutes,
                            revertTo = revertTo,
                            nowMs = nowMs,
                        )
                        val durLabel = JarvisAgentTools.formatDurationMinutesShort(durationMinutes)
                        val endStr = ModeScheduleManager.formatClockIst(st.activeExpiresAtMs, nowMs)
                        uiSummaryText = "Switched to ${target.label} mode for $durLabel (auto-${revertTo.label.lowercase()} at $endStr)."
                        uiOutput = JarvisAgentTools.ToolRunOutput(
                            observationText = uiSummaryText,
                            traceLabel = "Timed ${target.label} mode ($durLabel)",
                            actionBadges = listOf("Mode • ${target.label} ($durLabel)"),
                        )
                        JSONObject().put("status", "switched").put("mode", target.label).put("until_ist", endStr)
                    } else {
                        ModeScheduleManager.activateMode(appCtx, target, nowMs = nowMs)
                        uiSummaryText = if (target == AssistantMode.OFF) {
                            "Turned CallPilot AI mode Off."
                        } else {
                            "Switched CallPilot mode to ${target.label} until you turn it off."
                        }
                        uiOutput = JarvisAgentTools.ToolRunOutput(
                            observationText = uiSummaryText,
                            traceLabel = "Switched mode to ${target.label}",
                            actionBadges = listOf("Mode • ${target.label}"),
                        )
                        JSONObject().put("status", "switched").put("mode", target.label)
                    }
                }
            }
            "toggle_call_shield" -> {
                val shield = args.optString("shield", "").trim().lowercase()
                val enabled = args.optBoolean("enabled", true)
                val label = when (shield) {
                    "block_unknown", "unknown" -> {
                        appCtx.baseConfig.blockUnknownNumbers = enabled
                        if (enabled) appCtx.config.jarvisAutoAnswerUnknownCalls = false
                        "Unknown callers shield"
                    }
                    "block_hidden", "hidden" -> {
                        appCtx.baseConfig.blockHiddenNumbers = enabled
                        "Hidden numbers shield"
                    }
                    "block_140_spam", "block_140", "140" -> {
                        appCtx.config.block140Telemarketers = enabled
                        "140 telemarketer shield"
                    }
                    else -> null
                }
                if (label == null) {
                    JSONObject().put("status", "error").put("reason", "Unknown shield '$shield'")
                } else {
                    uiSummaryText = "${if (enabled) "Enabled" else "Disabled"} $label."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = uiSummaryText,
                        actionBadges = listOf("$label: ${if (enabled) "ON" else "OFF"}"),
                    )
                    JSONObject().put("status", "ok").put("shield", shield).put("enabled", enabled)
                }
            }
            "prepare_phone_call" -> {
                val rq = args.optString("recipient_query", "").trim()
                val explicitNum = args.optString("phone_number", "").trim()
                val callNow = args.optBoolean("place_call_now", false)
                val resolved = JarvisAgentTools.resolveRecipient(explicitNum.ifBlank { rq }, contacts)
                    ?: JarvisAgentTools.resolveRecipient(rq, contacts)
                val num = resolved?.phoneNumber ?: explicitNum
                val displayName = resolved?.name ?: rq.ifBlank { num }
                if (num.isBlank()) {
                    JSONObject().put("status", "not_found").put("reason", "Could not find a phone number for '$rq'.")
                } else {
                    if (callNow) {
                        pendingExternal = SelfCallExternalAction.DialDirect(displayName, num)
                    }
                    uiSummaryText = if (callNow) {
                        "Placing call to $displayName ($num), Sir."
                    } else {
                        "Ready to call $displayName ($num)."
                    }
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Prepared call to $displayName",
                        quickActions = listOf(
                            JarvisQuickAction(
                                label = "Call $displayName",
                                actionType = "DIAL_DIRECT",
                                payload = num,
                                extra = displayName,
                                style = "primary",
                            ),
                        ),
                        actionBadges = listOf("Call • $displayName"),
                    )
                    JSONObject()
                        .put("status", if (callNow) "dialing_now" else "ready")
                        .put("name", displayName)
                        .put("phone_number", num)
                }
            }
            "launch_outbound_ai_call" -> {
                val rq = args.optString("recipient_query", "").trim()
                val explicitNum = args.optString("phone_number", "").trim()
                val obj = args.optString("objective", "Assist politely").trim()
                val startNow = args.optBoolean("start_now", false)
                val resolved = JarvisAgentTools.resolveRecipient(explicitNum.ifBlank { rq }, contacts)
                    ?: JarvisAgentTools.resolveRecipient(rq, contacts)
                val num = resolved?.phoneNumber ?: explicitNum
                val displayName = resolved?.name ?: rq.ifBlank { num }
                if (num.isBlank()) {
                    JSONObject().put("status", "not_found").put("reason", "Could not find a phone number for '$rq'.")
                } else {
                    if (startNow) {
                        pendingExternal = SelfCallExternalAction.StartAiCall(displayName, num, obj)
                    }
                    uiSummaryText = if (startNow) {
                        "Launching AI call to $displayName ($num): $obj"
                    } else {
                        "Prepared AI call to $displayName ($num): $obj"
                    }
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Prepared AI call to $displayName",
                        quickActions = listOf(
                            JarvisQuickAction(
                                label = "Start AI Call to $displayName",
                                actionType = "START_AI_CALL",
                                payload = num,
                                extra = "$displayName::$obj",
                                style = "primary",
                            ),
                        ),
                        actionBadges = listOf("AI Call • $displayName"),
                    )
                    JSONObject()
                        .put("status", if (startNow) "starting_ai_call" else "prepared")
                        .put("name", displayName)
                        .put("phone_number", num)
                }
            }
            "draft_message" -> {
                val channel = args.optString("channel", "SMS")
                val rq = args.optString("recipient_query", "").trim()
                val explicitNum = args.optString("phone_number", "").trim()
                val body = args.optString("body", "").trim()
                val resolved = JarvisAgentTools.resolveRecipient(explicitNum.ifBlank { rq }, contacts)
                    ?: JarvisAgentTools.resolveRecipient(rq, contacts)
                val num = resolved?.phoneNumber ?: explicitNum
                val displayName = resolved?.name ?: rq.ifBlank { num }
                if (num.isBlank()) {
                    JSONObject().put("status", "not_found").put("reason", "No number found for '$rq'.")
                } else {
                    val card = JarvisAgentTools.buildDraftMessageCard(channel, displayName, num, body)
                    uiSummaryText = "Prepared ${card.badge} draft for $displayName."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = uiSummaryText,
                        richCards = listOf(card),
                        actionBadges = listOf("${card.badge} Draft"),
                    )
                    JSONObject().put("status", "draft_ready").put("channel", card.badge).put("name", displayName).put("phone_number", num)
                }
            }
            "block_or_unblock_number" -> {
                val act = args.optString("action", "BLOCK").trim().uppercase()
                val target = args.optString("target", "").trim()
                val explicitNum = args.optString("phone_number", "").trim()
                val resolved = JarvisAgentTools.resolveRecipient(explicitNum.ifBlank { target }, contacts)
                    ?: JarvisAgentTools.resolveRecipient(target, contacts)
                val num = resolved?.phoneNumber ?: explicitNum.ifBlank { target.filter { it.isDigit() || it == '+' } }
                val label = resolved?.name ?: num
                if (num.length < 4) {
                    JSONObject().put("status", "not_found").put("reason", "Could not resolve a valid phone number from '$target'.")
                } else if (act == "UNBLOCK") {
                    val ok = JarvisAgentTools.unblockNumberNow(appCtx, num)
                    uiSummaryText = if (ok) "Unblocked $label ($num)." else "CallPilot needs default dialer role to unblock $num."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = uiSummaryText,
                        actionBadges = if (ok) listOf("Unblocked • $label") else emptyList(),
                    )
                    JSONObject().put("status", if (ok) "unblocked" else "failed").put("phone_number", num)
                } else {
                    val gate = JarvisAgentTools.buildConfirmationCard(
                        cardId = "confirm_block_${System.currentTimeMillis()}",
                        title = "Block Number?",
                        subtitle = "$label ($num) will be blocked from ringing.",
                        actionKey = "BLOCK_NUMBER",
                        payload = num,
                        extra = label,
                        badge = "Block Gate",
                    )
                    uiSummaryText = "Confirmation card ready to block $label ($num)."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Queued block confirmation for $label",
                        richCards = listOf(gate),
                        actionBadges = listOf("Confirm Block"),
                    )
                    JSONObject().put("status", "confirmation_required").put("phone_number", num).put("name", label)
                }
            }
            "teach_training_rule" -> {
                val instr = args.optString("instruction", "").trim()
                val catStr = args.optString("category", "STYLE").uppercase()
                val live = args.optBoolean("applies_to_live_calls", true)
                val cat = when {
                    catStr.contains("CALLER") || catStr.contains("FAQ") -> TrainingCategory.CALLER_FAQ
                    catStr.contains("CORR") -> TrainingCategory.CHAT_CORRECTION
                    catStr.contains("DO") || catStr.contains("BEHAV") -> TrainingCategory.BEHAVIOR_RULE
                    else -> TrainingCategory.STYLE_PREFERENCE
                }
                if (instr.isEmpty()) {
                    JSONObject().put("status", "error").put("reason", "Empty rule instruction.")
                } else {
                    val saved = AiVaultStore.addTrainingRule(appCtx, cat, instr, appliesToLiveCalls = live)
                    uiSummaryText = "Saved training rule: \"${saved.instruction}\""
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Saved training rule",
                        actionBadges = listOf("Trained • ${saved.category.label}"),
                    )
                    JSONObject().put("status", "saved").put("instruction", saved.instruction)
                }
            }
            "save_contact_alias" -> {
                val alias = args.optString("alias", "").trim()
                val rq = args.optString("recipient_query", "").trim()
                val resolved = JarvisAgentTools.resolveRecipient(rq, contacts)
                if (alias.isEmpty() || resolved == null) {
                    JSONObject().put("status", "not_found").put("reason", "Could not resolve '$rq' to save alias '$alias'.")
                } else {
                    AiVaultStore.upsertContactAlias(appCtx, alias, resolved.name, resolved.phoneNumber)
                    uiSummaryText = "Saved alias '$alias' -> ${resolved.name} (${resolved.phoneNumber})."
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = "Saved nickname $alias",
                        actionBadges = listOf("Alias • $alias -> ${resolved.name}"),
                    )
                    JSONObject().put("status", "saved").put("alias", alias).put("contact", resolved.name).put("phone_number", resolved.phoneNumber)
                }
            }
            "manage_speed_dial_or_star" -> {
                val op = args.optString("operation", "").trim().uppercase()
                val rq = args.optString("recipient_query", "").trim()
                val slot = args.optInt("slot", 0)
                val resolved = JarvisAgentTools.resolveRecipient(rq, contacts)
                if (resolved == null) {
                    JSONObject().put("status", "not_found").put("reason", "Could not find contact '$rq'.")
                } else {
                    val ok = when (op) {
                        "SET_SPEED_DIAL" -> JarvisAgentTools.setSpeedDialSlot(appCtx, slot, resolved.name, resolved.phoneNumber)
                        "STAR_CONTACT" -> JarvisAgentTools.setContactStarredNow(appCtx, resolved.contactId, true)
                        "UNSTAR_CONTACT" -> JarvisAgentTools.setContactStarredNow(appCtx, resolved.contactId, false)
                        else -> false
                    }
                    uiSummaryText = if (ok) {
                        when (op) {
                            "SET_SPEED_DIAL" -> "Assigned speed dial $slot to ${resolved.name}."
                            "STAR_CONTACT" -> "Added ${resolved.name} to favorites."
                            else -> "Removed ${resolved.name} from favorites."
                        }
                    } else {
                        "Could not complete $op for ${resolved.name}."
                    }
                    uiOutput = JarvisAgentTools.ToolRunOutput(
                        observationText = uiSummaryText,
                        traceLabel = uiSummaryText,
                        actionBadges = if (ok) listOf("Updated • ${resolved.name}") else emptyList(),
                    )
                    JSONObject().put("status", if (ok) "ok" else "failed").put("name", resolved.name)
                }
            }
            else -> JSONObject().put("error", "Unknown owner tool: $toolName")
        }

        if (uiOutput != null && (uiOutput.richCards.isNotEmpty() || uiOutput.listedContacts.isNotEmpty() || uiOutput.quickActions.isNotEmpty() || uiOutput.actionBadges.isNotEmpty())) {
            val cardMsg = AiVaultStore.appendChatMessage(
                context = appCtx,
                isUser = false,
                text = uiSummaryText.ifBlank { uiOutput.traceLabel },
                actionBadges = uiOutput.actionBadges,
                listedContacts = uiOutput.listedContacts,
                quickActions = uiOutput.quickActions,
                richCards = uiOutput.richCards,
                toolTrace = listOf(uiOutput.traceLabel),
            )
            _state.update { st ->
                st.copy(
                    selfCallMessages = (st.selfCallMessages + cardMsg).takeLast(40),
                    pendingSelfCallAction = pendingExternal ?: st.pendingSelfCallAction,
                )
            }
        } else if (pendingExternal != null) {
            _state.update { it.copy(pendingSelfCallAction = pendingExternal) }
        }

        return result
    }

    fun toggleSelfCallSpeaker(context: Context) {
        if (!_state.value.isSelfCall) return
        val next = !_state.value.selfCallSpeakerOn
        selfCallAudioEngine?.setSpeakerphone(next)
        _state.update { it.copy(selfCallSpeakerOn = next) }
    }

    fun toggleSelfCallMicMute() {
        if (!_state.value.isSelfCall) return
        val next = !_state.value.selfCallMicMuted
        selfCallAudioEngine?.setMicMuted(next)
        _state.update { it.copy(selfCallMicMuted = next) }
    }

    fun stopSelfCall(context: Context, preserveError: Boolean = false) {
        val appCtx = context.applicationContext
        if (_state.value.isSelfCall) {
            persistCompletedCallRecordIfNeeded(appCtx, isSelfCallRecord = true)
        }
        AiHandoffAlertManager.stopAlert(appCtx)
        selfCallStartJob?.cancel()
        selfCallStartJob = null
        secondReviewJob?.cancel()
        secondReviewJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        turnGeneration.incrementAndGet()
        turnActivityOpen = false
        serverTelephonyVadActive = false
        turnPhase = TurnPhase.LISTENING
        aiPlaybackEndMs = 0L
        pendingGreetingCue = null
        lastCallerTurnText = ""
        silentTurnRetryCount = 0
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        sttJob?.cancel()
        sttJob = null
        sttRunning.set(false)
        vadSegmenter?.resetState()
        vadSegmenter = null
        voiceClient.stopSession()
        selfCallAudioEngine?.stop()
        selfCallAudioEngine = null
        currentAiTurnOpen = false
        currentCallerLiveOpen = false
        pendingAiTtfaMs = null
        _liveAudioLevel.value = 0f
        if (_state.value.isSelfCall) {
            AiCallForegroundService.stop(appCtx)
            _state.update {
                it.copy(
                    mode = AiCallMode.IDLE,
                    isSelfCall = false,
                    isCallAudioActive = false,
                    isMicMutedByAi = false,
                    isCallAudioMutedByUser = false,
                    isCallerSpeaking = false,
                    selfCallMicMuted = false,
                    selfCallStartedAtMs = 0L,
                    selfCallChatBusy = false,
                    pendingSelfCallAction = null,
                    handoffPending = false,
                    handoffReason = null,
                    handoffCallerLabel = null,
                    statusText = "Standby",
                    errorBanner = if (preserveError) it.errorBanner else null,
                )
            }
        }
    }

    fun startMicTestBench(context: Context, withVoiceReply: Boolean) {
        val appCtx = context.applicationContext
        initialize(appCtx)
        stopSelfCall(appCtx)
        stopTestBench(appCtx)

        val settings = AiSettingsStore.ensureLoaded(appCtx)
        if (settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Enter GEMINI_API_KEY in Settings → AI Engines first.") }
            return
        }

        turnActivityOpen = false
        turnPhase = TurnPhase.LISTENING
        aiPlaybackEndMs = 0L
        _state.update {
            it.copy(
                mode = AiCallMode.TEST_BENCH,
                testBenchVoiceReply = withVoiceReply,
                testBenchMicRunning = true,
                statusText = "Mic Test active — speak in English or Hindi",
                errorBanner = null,
            )
        }
        AiCallForegroundService.startForMicTest(appCtx, "CallPilot Mic Test", "Testing Phase 1 STT & AI Voice")
        activeVocabNames = buildVocabularyForSession(settings)
        sttEngine.prewarm(settings.geminiApiKey, activeVocabNames)

        if (withVoiceReply) {
            val player = LocalSpeakerTxPlayer().also { it.start() }
            localSpeakerPlayer = player
            scope.launch {
                startVoiceSessionAndAwait(
                    context = appCtx,
                    settings = settings,
                    callerName = settings.ownerName,
                    callerNumber = null,
                    outboundObjective = null,
                    isTestBench = true,
                    isSelfCall = false,
                    onAudio24k = { pcm -> player.enqueue(pcm) },
                    onBargeIn = { player.flush() },
                )
            }
        }

        val vad = buildVadForSession(appCtx, feedVoiceClient = withVoiceReply)
        vadSegmenter = vad

        val mic = MicTestAudioSource()
        micTestSource = mic
        val started = mic.start(
            onPcmChunk = { pcm ->
                routeIncomingCallerPcm(pcm, vad, feedVoiceClient = withVoiceReply)
            },
            onError = { err ->
                _state.update { it.copy(errorBanner = err, testBenchMicRunning = false) }
            },
        )
        if (!started) {
            stopTestBench(appCtx)
        }
    }

    fun runWavTestBench(context: Context, uri: Uri, withVoiceReply: Boolean) {
        val appCtx = context.applicationContext
        initialize(appCtx)
        stopSelfCall(appCtx)
        stopTestBench(appCtx)

        val settings = AiSettingsStore.ensureLoaded(appCtx)
        if (settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Enter GEMINI_API_KEY in Settings → AI Engines first.") }
            return
        }

        wavJob = scope.launch {
            _state.update {
                it.copy(
                    mode = AiCallMode.TEST_BENCH,
                    testBenchVoiceReply = withVoiceReply,
                    testBenchMicRunning = false,
                    statusText = "Decoding WAV file...",
                    errorBanner = null,
                )
            }
            val pcm = try {
                WavFileReader.readAs16kMonoPcm(appCtx, uri)
            } catch (t: Throwable) {
                _state.update { it.copy(mode = AiCallMode.IDLE, statusText = "Standby", errorBanner = t.message) }
                return@launch
            }

            val voiceConnectDeferred = if (withVoiceReply) {
                val player = LocalSpeakerTxPlayer().also { it.start() }
                localSpeakerPlayer = player
                async {
                    startVoiceSessionAndAwait(
                        context = appCtx,
                        settings = settings,
                        callerName = settings.ownerName,
                        callerNumber = null,
                        outboundObjective = null,
                        isTestBench = true,
                        isSelfCall = false,
                        onAudio24k = { outPcm -> player.enqueue(outPcm) },
                        onBargeIn = { player.flush() },
                    )
                }
            } else {
                null
            }

            appendEntry(TranscriptSpeaker.SYSTEM, "Running WAV turn (${pcm.size / 32000.0}s @ 16 kHz)...")
            _state.update { it.copy(statusText = "Transcribing WAV through Phase 1 STT...") }
            activeVocabNames = buildVocabularyForSession(settings)
            val result = runSttTurn(appCtx, pcm)
            if (result.finalText.isNotBlank()) {
                appendEntry(
                    speaker = TranscriptSpeaker.CALLER,
                    text = result.finalText,
                    routeBadge = result.routeLabel,
                    slotFlags = result.slotFlags,
                    snrDb = result.snrDb,
                    latencyMs = result.totalMs,
                )
                if (voiceConnectDeferred != null) {
                    val voiceOk = voiceConnectDeferred.await()
                    if (voiceOk) {
                        voiceClient.sendVerifiedCallerContext(
                            verifiedText = result.finalText,
                            slotFlags = result.slotFlags,
                            triggerResponse = true,
                        )
                    }
                }
            } else {
                appendEntry(
                    TranscriptSpeaker.SYSTEM,
                    result.error ?: "No speech detected in WAV.",
                )
            }
            _state.update { it.copy(statusText = "WAV check finished (${result.totalMs} ms)") }
        }
    }

    fun stopTestBench(context: Context) {
        AiHandoffAlertManager.stopAlert(context.applicationContext)
        wavJob?.cancel()
        wavJob = null
        secondReviewJob?.cancel()
        secondReviewJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        turnGeneration.incrementAndGet()
        turnActivityOpen = false
        serverTelephonyVadActive = false
        turnPhase = TurnPhase.LISTENING
        aiPlaybackEndMs = 0L
        pendingGreetingCue = null
        lastCallerTurnText = ""
        silentTurnRetryCount = 0
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        micTestSource?.stop()
        micTestSource = null
        vadSegmenter?.resetState()
        vadSegmenter = null
        voiceClient.stopSession()
        localSpeakerPlayer?.stop()
        localSpeakerPlayer = null
        currentAiTurnOpen = false
        currentCallerLiveOpen = false
        pendingAiTtfaMs = null
        _liveAudioLevel.value = 0f
        if (_state.value.mode == AiCallMode.TEST_BENCH) {
            AiCallForegroundService.stop(context.applicationContext)
            _state.update {
                it.copy(
                    mode = AiCallMode.IDLE,
                    testBenchMicRunning = false,
                    isCallerSpeaking = false,
                    handoffPending = false,
                    handoffReason = null,
                    handoffCallerLabel = null,
                    statusText = "Standby",
                )
            }
        }
    }

    fun stopCallSession(context: Context) {
        val appCtx = context.applicationContext
        val capturedOfflinePcm = finalizeOfflineRecordingBufferIfAny()
        val offlineCallerSnapshot = activeCallCallerLabel
        val offlineNumberSnapshot = activeCallNumber
        val offlineModeSnapshot = offlineActivePolicyName
        val offlineStartedSnapshot = activeCallStartedAtMs
        val offlineTranscriptSnapshot = _state.value.transcript
        offlineVoicemailJob?.cancel()
        offlineVoicemailJob = null
        offlineActivePolicyName = ""
        val curMode = _state.value.mode
        if (capturedOfflinePcm != null) {
            // Caller hung up while leaving an offline voicemail — transcribe with Hindi+English IndicConformer & persist!
            transcribeAndPersistOfflineVoicemailAsync(
                appCtx = appCtx,
                pcm16k = capturedOfflinePcm,
                callerLabel = offlineCallerSnapshot,
                phoneNumber = offlineNumberSnapshot,
                modeName = offlineModeSnapshot,
                startedMs = offlineStartedSnapshot,
                priorTranscript = offlineTranscriptSnapshot,
            )
        } else if (curMode == AiCallMode.AI_HANDLING || curMode == AiCallMode.HANDED_BACK) {
            persistCompletedCallRecordIfNeeded(appCtx, isSelfCallRecord = false)
        }
        val finishedScheduledId = activeScheduledCallId
        if (finishedScheduledId != null) {
            activeScheduledCallId = null
            AiVaultStore.updateScheduledCallStatus(appCtx, finishedScheduledId, ScheduledCallStatus.COMPLETED)
        }
        AiHandoffAlertManager.stopAlert(appCtx)
        bridgeStartJob?.cancel()
        bridgeStartJob = null
        sttJob?.cancel()
        sttJob = null
        secondReviewJob?.cancel()
        secondReviewJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        turnGeneration.incrementAndGet()
        turnActivityOpen = false
        serverTelephonyVadActive = false
        turnPhase = TurnPhase.LISTENING
        aiPlaybackEndMs = 0L
        callAudioReadyDeferred = null
        pendingGreetingCue = null
        lastCallerTurnText = ""
        silentTurnRetryCount = 0
        pendingAcceptForAi = null
        pendingOutbound = null
        outboundWaitingForAnswer = false
        outboundVoiceReadyDeferred = null
        outboundGreetingCue = null
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        sttRunning.set(false)
        vadSegmenter?.resetState()
        vadSegmenter = null
        voiceClient.stopSession()
        val wasCallAudioMuted = _state.value.isCallAudioMutedByUser
        val clientToStop = audioClient
        audioClient = null
        scope.launch {
            if (clientToStop != null) {
                clientToStop.stopAndUnmute()
            } else if (wasCallAudioMuted) {
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appCtx, "SET_CALL_AUDIO_MUTE 0")
            }
        }
        currentAiTurnOpen = false
        currentCallerLiveOpen = false
        pendingAiTtfaMs = null
        _liveAudioLevel.value = 0f
        AiCallForegroundService.stop(appCtx)
        _state.update {
            it.copy(
                mode = AiCallMode.IDLE,
                statusText = "Standby",
                isBridgeConnected = false,
                isCallAudioActive = false,
                isMicMutedByAi = false,
                isCallAudioMutedByUser = false,
                isCallerSpeaking = false,
                isOutboundDialing = false,
                pendingOutboundObjective = null,
                handoffPending = false,
                handoffReason = null,
                handoffCallerLabel = null,
            )
        }
    }

    private fun startFullAiCallInternal(
        context: Context,
        callerName: String?,
        callerNumber: String?,
        preset: AssistantMode,
        outboundObjective: String?,
    ) {
        stopTestBench(context)
        startBridgeSession(
            context = context,
            targetMode = AiCallMode.AI_HANDLING,
            callerName = callerName,
            callerNumber = callerNumber,
            outboundObjective = outboundObjective,
            preset = preset,
            isOutboundPrewarm = false,
        )
    }

    private fun startBridgeSession(
        context: Context,
        targetMode: AiCallMode,
        callerName: String?,
        callerNumber: String?,
        outboundObjective: String?,
        preset: AssistantMode = _state.value.activePreset,
        isOutboundPrewarm: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        stopSelfCall(appCtx)
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        val isTwoWay = targetMode == AiCallMode.AI_HANDLING
        if (isTwoWay && outboundObjective.isNullOrBlank() && (!isNetworkOnline(appCtx) || settings.geminiApiKey.isBlank())) {
            startOfflineVoicemailSession(
                context = appCtx,
                callerName = callerName,
                callerNumber = callerNumber,
                preset = preset,
                compiledEval = activeCompiledPolicyEval,
            )
            return
        }
        if (settings.geminiApiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Gemini API key missing — add it in Settings → AI Engines.") }
            return
        }

        val startMutedOnPhone = isTwoWay && appCtx.config.silentAiCallsByDefault
        val compiledEvalSnapshot = activeCompiledPolicyEval
        bridgeStartJob?.cancel()
        activeCallNumber = callerNumber.orEmpty()
        activeCallDirection = if (!outboundObjective.isNullOrBlank()) "outgoing" else "incoming"
        activeCallStartedAtMs = System.currentTimeMillis()
        synchronized(activeCallNotesSaved) { activeCallNotesSaved.clear() }
        activeCallCallbackRequested = false
        activeCallNeedsAttention = false
        _state.update {
            it.copy(
                mode = targetMode,
                activePreset = preset,
                isOutboundDialing = isOutboundPrewarm,
                isCallAudioMutedByUser = startMutedOnPhone,
                statusText = when {
                    isOutboundPrewarm -> "Dialing — preparing AI connection..."
                    isTwoWay -> "Connecting Call Bridge + Gemini Live..."
                    else -> "Starting Live Captions..."
                },
                errorBanner = null,
            )
        }
        AiCallForegroundService.startForCall(
            appCtx,
            if (isTwoWay) "${settings.assistantName} Handling Call" else "CallPilot Live Captions",
            callerName?.takeIf { !AiSettingsStore.isLikelyPhoneOrUnknown(it) } ?: callerNumber.orEmpty(),
        )

        bridgeStartJob = scope.launch {
            val resolvedCallerName = resolveCallerNameFromContacts(appCtx, callerName, callerNumber)
            activeCallCallerLabel = resolvedCallerName
                ?: callerName?.takeIf { !AiSettingsStore.isLikelyPhoneOrUnknown(it) }
                ?: callerNumber?.takeIf { it.isNotBlank() }
                ?: "Caller"
            activeVocabNames = buildVocabularyForSession(settings, activeCallerName = resolvedCallerName)
            sttEngine.prewarm(settings.geminiApiKey, activeVocabNames)

            AiCallForegroundService.startForCall(
                appCtx,
                if (isTwoWay) "${settings.assistantName} Handling Call" else "CallPilot Live Captions",
                resolvedCallerName ?: callerNumber.orEmpty(),
            )

            val client = audioClient ?: AiCallAudioClient(appCtx).also { audioClient = it }
            val policy = AiSettingsStore.policyForMode(preset, settings.ownerName)
            val callerFirstName = AiSettingsStore.extractFirstName(resolvedCallerName)
            val greetingCue = if (!outboundObjective.isNullOrBlank()) {
                val targetLabel = callerFirstName?.let { " to $it (address them by first name '$it' only)" }.orEmpty()
                "The outbound call$targetLabel is now connected. Greet concisely as ${settings.assistantName} and carry out your objective: $outboundObjective"
            } else if (!callerFirstName.isNullOrBlank()) {
                "The incoming call from $callerFirstName is now connected. Address them by their first name ($callerFirstName) only, introduce yourself concisely as ${settings.assistantName}. ${policy.greetingHint}"
            } else {
                "The incoming call is now connected. Introduce yourself concisely as ${settings.assistantName}. ${policy.greetingHint}"
            }

            val voiceReadyDeferred = if (isTwoWay) {
                async {
                    startVoiceSessionAndAwait(
                        context = appCtx,
                        settings = settings,
                        callerName = resolvedCallerName,
                        callerNumber = callerNumber,
                        outboundObjective = outboundObjective,
                        isTestBench = false,
                        isSelfCall = false,
                        initialTriggerText = null,
                        onAudio24k = { outPcm -> client.sendTxPcm(outPcm) },
                        onBargeIn = { client.flushBargeIn() },
                    )
                }
            } else {
                null
            }
            if (isOutboundPrewarm) {
                outboundGreetingCue = greetingCue
                outboundVoiceReadyDeferred = voiceReadyDeferred
            }

            val vad = buildVadForSession(appCtx, feedVoiceClient = isTwoWay)
            vadSegmenter = vad

            val audioReadyLatch = CompletableDeferred<Boolean>().also { callAudioReadyDeferred = it }
            if (_state.value.isCallAudioActive) {
                audioReadyLatch.complete(true)
            }

            val bridgeOk = if (_state.value.isBridgeConnected) {
                if (_state.value.isCallAudioActive) audioReadyLatch.complete(true)
                true
            } else {
                client.start(
                    onRxPcm = { pcm16k ->
                        routeIncomingCallerPcm(pcm16k, vad, feedVoiceClient = isTwoWay)
                    },
                    onCallAudioActive = { active ->
                        if (active) {
                            audioReadyLatch.complete(true)
                            callAudioReadyDeferred?.complete(true)
                        }
                        _state.update {
                            it.copy(
                                isCallAudioActive = active,
                                statusText = when {
                                    it.isOutboundDialing -> "Dialing — AI will speak when answered"
                                    active && it.mode == AiCallMode.AI_HANDLING ->
                                        "${settings.assistantName} is speaking on call"
                                    active && it.mode == AiCallMode.CAPTIONS_ONLY ->
                                        "Live Captions active"
                                    else -> "Waiting for active call audio..."
                                },
                            )
                        }
                        if (active && _state.value.mode == AiCallMode.AI_HANDLING && !outboundWaitingForAnswer) {
                            client.setPhysicalMicMuted(true)
                            _state.update { it.copy(isMicMutedByAi = true) }
                            if (_state.value.isCallAudioMutedByUser) {
                                client.setCallAudioMuted(true)
                            }
                        }
                    },
                    onError = { msg ->
                        _state.update { it.copy(errorBanner = msg) }
                    },
                )
            }

            if (_state.value.mode != targetMode) {
                voiceClient.stopSession()
                client.stopAndUnmute()
                return@launch
            }

            _state.update { it.copy(isBridgeConnected = bridgeOk, isShizukuReady = bridgeOk) }
            if (!bridgeOk) {
                stopCallSession(appCtx)
                return@launch
            }

            if (isTwoWay) {
                if (isOutboundPrewarm && outboundWaitingForAnswer) {
                    _state.update { st ->
                        if (st.isOutboundDialing) st.copy(statusText = "Dialing — AI ready for answer") else st
                    }
                    return@launch
                }
                val voiceOk = voiceReadyDeferred?.await() ?: false
                if (!voiceOk || _state.value.mode != AiCallMode.AI_HANDLING) {
                    if (!voiceOk && _state.value.mode == AiCallMode.AI_HANDLING && outboundObjective.isNullOrBlank()) {
                        appendEntry(TranscriptSpeaker.SYSTEM, "Live AI unreachable — switching to offline bilingual voice.")
                        startOfflineVoicemailSession(
                            context = appCtx,
                            callerName = resolvedCallerName ?: callerName,
                            callerNumber = callerNumber,
                            preset = preset,
                            compiledEval = compiledEvalSnapshot,
                            existingClient = client,
                        )
                    }
                    return@launch
                }
                if (!_state.value.isCallAudioActive) {
                    _state.update { it.copy(statusText = "Waiting for call audio uplink...") }
                    withTimeoutOrNull(4_500L) { audioReadyLatch.await() }
                    if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
                }
                delay(180L)
                if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
                client.setPhysicalMicMuted(true)
                if (_state.value.isCallAudioMutedByUser) {
                    client.setCallAudioMuted(true)
                }
                if (!outboundObjective.isNullOrBlank()) {
                    beginOutboundTurnTakingOrFallback(settings, greetingCue)
                } else {
                    _state.update {
                        it.copy(
                            isMicMutedByAi = true,
                            isOutboundDialing = false,
                            statusText = "${settings.assistantName} is on the call",
                        )
                    }
                    pendingGreetingCue = greetingCue
                    silentTurnRetryCount = 0
                    enterAiThinkingAndGateVad()
                    voiceClient.sendClientTurnText(greetingCue, turnComplete = true)
                }
            } else {
                appendEntry(TranscriptSpeaker.SYSTEM, "Live Captions listening (Phase 1 STT).")
            }
        }
    }

    private fun finalizeOfflineRecordingBufferIfAny(): ByteArray? {
        if (!offlineRecordingActive) return null
        offlineRecordingActive = false
        val raw = synchronized(offlineRecordLock) {
            val bytes = offlineRecordStream?.toByteArray()
            offlineRecordStream = null
            bytes
        }
        return if (raw != null && raw.size >= 6_400 && offlineCallerSpoke) raw else null
    }

    private fun startOfflineVoicemailSession(
        context: Context,
        callerName: String?,
        callerNumber: String?,
        preset: AssistantMode,
        compiledEval: PolicyEvaluationResult?,
        existingClient: AiCallAudioClient? = null,
    ) {
        val appCtx = context.applicationContext
        stopSelfCall(appCtx)
        offlineVoicemailJob?.cancel()
        offlineRecordingActive = false
        offlineCallerSpoke = false
        offlineLastSpeechElapsedMs = 0L
        synchronized(offlineRecordLock) { offlineRecordStream = null }

        val policyState = CallPolicyStore.ensureLoaded(appCtx)
        val isSavedContact = !AiSettingsStore.isLikelyPhoneOrUnknown(callerName)
        val eval = compiledEval ?: PolicyEvaluator.evaluate(
            state = policyState,
            callerNumber = callerNumber,
            callerName = callerName,
            isSavedContact = isSavedContact,
            autoAnswerUnknownToggle = appCtx.config.jarvisAutoAnswerUnknownCalls,
        )
        val resolvedOffline = OfflineVoiceManager.resolveEffectiveConfig(
            policy = eval.winningPolicy,
            identity = policyState.voiceIdentity,
        )
        val startMutedOnPhone = appCtx.config.silentAiCallsByDefault || eval.silentSpeaker

        activeCallNumber = callerNumber.orEmpty()
        activeCallDirection = "incoming"
        activeCallStartedAtMs = System.currentTimeMillis()
        offlineActivePolicyName = resolvedOffline.policyName
        synchronized(activeCallNotesSaved) { activeCallNotesSaved.clear() }
        activeCallCallbackRequested = false
        activeCallNeedsAttention = false

        _state.update {
            it.copy(
                mode = AiCallMode.AI_HANDLING,
                activePreset = preset,
                isOutboundDialing = false,
                isCallAudioMutedByUser = startMutedOnPhone,
                statusText = "Offline voice · ${resolvedOffline.policyName}",
                errorBanner = null,
            )
        }
        AiCallForegroundService.startForCall(
            appCtx,
            "CallPilot Offline Voice (${resolvedOffline.policyName})",
            callerName?.takeIf { !AiSettingsStore.isLikelyPhoneOrUnknown(it) } ?: callerNumber.orEmpty(),
        )

        offlineVoicemailJob = scope.launch {
            val resolvedCallerName = resolveCallerNameFromContacts(appCtx, callerName, callerNumber)
            activeCallCallerLabel = resolvedCallerName
                ?: callerName?.takeIf { !AiSettingsStore.isLikelyPhoneOrUnknown(it) }
                ?: callerNumber?.takeIf { it.isNotBlank() }
                ?: "Caller"

            val client = existingClient ?: audioClient ?: AiCallAudioClient(appCtx).also { audioClient = it }
            val audioReadyLatch = CompletableDeferred<Boolean>().also { callAudioReadyDeferred = it }
            if (_state.value.isCallAudioActive) {
                audioReadyLatch.complete(true)
            }

            val bridgeOk = if (existingClient != null && _state.value.isBridgeConnected) {
                true
            } else {
                client.start(
                    onRxPcm = { pcm16k ->
                        reportLivePcmLevel(pcm16k)
                        handleOfflineVoicemailRxPcm(pcm16k)
                    },
                    onCallAudioActive = { active ->
                        if (active) {
                            audioReadyLatch.complete(true)
                            callAudioReadyDeferred?.complete(true)
                        }
                        _state.update { it.copy(isCallAudioActive = active) }
                        if (active && _state.value.mode == AiCallMode.AI_HANDLING) {
                            client.setPhysicalMicMuted(true)
                            _state.update { it.copy(isMicMutedByAi = true) }
                            if (_state.value.isCallAudioMutedByUser) {
                                client.setCallAudioMuted(true)
                            }
                        }
                    },
                    onError = { msg -> _state.update { it.copy(errorBanner = msg) } },
                )
            }

            _state.update { it.copy(isBridgeConnected = bridgeOk, isShizukuReady = bridgeOk) }
            if (!bridgeOk || _state.value.mode != AiCallMode.AI_HANDLING) {
                stopCallSession(appCtx)
                return@launch
            }

            if (!_state.value.isCallAudioActive) {
                _state.update { it.copy(statusText = "Waiting for call audio uplink...") }
                withTimeoutOrNull(4_500L) { audioReadyLatch.await() }
                if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
            }
            delay(200L)
            if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
            client.setPhysicalMicMuted(true)
            if (_state.value.isCallAudioMutedByUser) {
                client.setCallAudioMuted(true)
            }

            // Phase 1: Play natural bilingual Hindi + English caller-tune announcement + voicemail beep
            _state.update {
                it.copy(
                    isMicMutedByAi = true,
                    statusText = "Playing offline greeting (Hindi & English)...",
                )
            }
            val greeting = OfflineVoiceManager.loadOrSynthesizeGreetingPcm24k(
                context = appCtx,
                policy = eval.winningPolicy,
                identity = policyState.voiceIdentity,
            )
            appendEntry(TranscriptSpeaker.SYSTEM, "Offline Voice (${greeting.sourceLabel})")
            val displayText = greeting.resolved.transcriptDisplayText()
            if (displayText.isNotBlank()) {
                appendEntry(TranscriptSpeaker.AI, displayText, routeBadge = "Offline HI+EN")
            }

            val playedOk = streamPcm24kPaced(client, greeting.pcm24k)
            if (!playedOk || _state.value.mode != AiCallMode.AI_HANDLING) return@launch

            // Phase 2: Record caller's offline message & transcribe with Hindi + English IndicConformer
            if (greeting.resolved.recordCallerMessage) {
                val maxSec = greeting.resolved.maxMessageSec.coerceIn(10, 90)
                offlineRecordMaxBytes = maxSec * 32_000
                offlineCallerSpoke = false
                offlineLastSpeechElapsedMs = 0L
                synchronized(offlineRecordLock) {
                    offlineRecordStream = ByteArrayOutputStream(minOf(offlineRecordMaxBytes, 256 * 1024))
                }
                offlineRecordingActive = true
                _state.update { it.copy(statusText = "Recording caller's offline message...") }

                val recordStartMs = System.nanoTime() / 1_000_000L
                val maxDurationMs = maxSec * 1_000L
                while (_state.value.mode == AiCallMode.AI_HANDLING && offlineRecordingActive) {
                    delay(200L)
                    val nowMs = System.nanoTime() / 1_000_000L
                    val elapsed = nowMs - recordStartMs
                    val bytesLen = synchronized(offlineRecordLock) { offlineRecordStream?.size() ?: 0 }
                    if (elapsed >= maxDurationMs || bytesLen >= offlineRecordMaxBytes) break
                    if (!offlineCallerSpoke && elapsed >= 8_500L) break
                    if (offlineCallerSpoke && offlineLastSpeechElapsedMs > 0L && (nowMs - offlineLastSpeechElapsedMs) >= 3_500L) {
                        break
                    }
                }

                val captured = finalizeOfflineRecordingBufferIfAny()
                if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch

                if (captured != null) {
                    _state.update { it.copy(statusText = "Transcribing offline message (HI + EN)...") }
                    val sttRes = withContext(Dispatchers.IO) {
                        IndicConformerManager.transcribeBilingualOffline(appCtx, captured)
                    }
                    recordOfflineVoicemailTranscript(appCtx, sttRes, captured.size)
                    // Phase 3: Play brief bilingual thank-you closing before hangup
                    val closingPcm = OfflineVoiceManager.loadOrSynthesizeClosingPcm24k(appCtx, greeting.resolved.voiceName)
                    if (_state.value.mode == AiCallMode.AI_HANDLING && closingPcm.isNotEmpty()) {
                        _state.update { it.copy(statusText = "Saving message & ending call...") }
                        streamPcm24kPaced(client, closingPcm)
                    }
                } else {
                    appendEntry(TranscriptSpeaker.SYSTEM, "No voice message left after the beep.")
                }
            }

            if (_state.value.mode == AiCallMode.AI_HANDLING) {
                delay(350L)
                CallManager.endPrimaryCall()
                stopCallSession(appCtx)
            }
        }
    }

    private fun handleOfflineVoicemailRxPcm(pcm16k: ByteArray) {
        if (!offlineRecordingActive || pcm16k.isEmpty()) return
        val level = CallAudioLevelMonitor.computeNormalizedPcm16Rms(pcm16k)
        if (level >= 0.08f) {
            offlineCallerSpoke = true
            offlineLastSpeechElapsedMs = System.nanoTime() / 1_000_000L
            if (!_state.value.isCallerSpeaking) {
                _state.update { it.copy(isCallerSpeaking = true) }
            }
        } else if (_state.value.isCallerSpeaking &&
            offlineLastSpeechElapsedMs > 0L &&
            (System.nanoTime() / 1_000_000L - offlineLastSpeechElapsedMs) > 700L
        ) {
            _state.update { it.copy(isCallerSpeaking = false) }
        }
        synchronized(offlineRecordLock) {
            val stream = offlineRecordStream ?: return
            if (stream.size() < offlineRecordMaxBytes) {
                val allowed = minOf(pcm16k.size, offlineRecordMaxBytes - stream.size())
                if (allowed > 0) stream.write(pcm16k, 0, allowed)
            }
        }
    }

    private suspend fun streamPcm24kPaced(
        client: AiCallAudioClient,
        pcm24k: ByteArray,
    ): Boolean {
        if (pcm24k.isEmpty()) return true
        val chunkBytes = 1920 // 40 ms @ 24 kHz mono PCM-16
        var offset = 0
        val startNs = System.nanoTime()
        var frameIdx = 0L
        while (offset < pcm24k.size && _state.value.mode == AiCallMode.AI_HANDLING) {
            val len = minOf(chunkBytes, pcm24k.size - offset)
            val alignedLen = len and 1.inv()
            if (alignedLen > 0) {
                client.sendTxPcm(pcm24k.copyOfRange(offset, offset + alignedLen))
            }
            offset += len
            frameIdx++
            val targetNs = startNs + frameIdx * 40_000_000L
            val sleepMs = (targetNs - System.nanoTime()) / 1_000_000L
            if (sleepMs > 0L) delay(sleepMs)
        }
        if (_state.value.mode == AiCallMode.AI_HANDLING) {
            delay(280L)
            return true
        }
        return false
    }

    private fun recordOfflineVoicemailTranscript(
        appCtx: Context,
        sttRes: com.callpilot.phone.ai.stt.BilingualOfflineTranscript,
        capturedBytes: Int,
    ) {
        val durSec = (capturedBytes / 32_000.0).coerceAtLeast(0.5)
        if (sttRes.text.isNotBlank()) {
            appendEntry(
                speaker = TranscriptSpeaker.CALLER,
                text = sttRes.text,
                routeBadge = sttRes.routeLabel,
                latencyMs = sttRes.totalMs,
            )
            val saved = AiSettingsStore.addNote(
                appCtx,
                kind = "message",
                title = activeCallCallerLabel,
                detail = sttRes.text,
                urgency = "normal",
                callbackRequested = true,
                callerNumber = activeCallNumber,
            )
            synchronized(activeCallNotesSaved) {
                activeCallNotesSaved.add("${saved.title}: ${saved.detail}")
            }
            activeCallNeedsAttention = true
            activeCallCallbackRequested = true
        } else {
            val hint = if (IndicConformerManager.isAnyInstalled(appCtx)) {
                "Caller left a ${"%.1f".format(durSec)}s offline voice clip (speech too faint to transcribe)."
            } else {
                "Caller left a ${"%.1f".format(durSec)}s offline voice clip. Download Hindi + English Offline STT in CallPilot to transcribe offline."
            }
            appendEntry(TranscriptSpeaker.SYSTEM, hint)
            AiSettingsStore.addNote(
                appCtx,
                kind = "message",
                title = activeCallCallerLabel,
                detail = hint,
                urgency = "normal",
                callbackRequested = true,
                callerNumber = activeCallNumber,
            )
            synchronized(activeCallNotesSaved) {
                activeCallNotesSaved.add("$activeCallCallerLabel: $hint")
            }
            activeCallNeedsAttention = true
            activeCallCallbackRequested = true
        }
    }

    private fun transcribeAndPersistOfflineVoicemailAsync(
        appCtx: Context,
        pcm16k: ByteArray,
        callerLabel: String,
        phoneNumber: String,
        modeName: String,
        startedMs: Long,
        priorTranscript: List<AiTranscriptEntry>,
    ) {
        scope.launch(Dispatchers.IO) {
            val sttRes = IndicConformerManager.transcribeBilingualOffline(appCtx, pcm16k)
            val durSec = (pcm16k.size / 32_000.0).coerceAtLeast(0.5)
            val messageText = sttRes.text.ifBlank {
                if (IndicConformerManager.isAnyInstalled(appCtx)) {
                    "Caller left a ${"%.1f".format(durSec)}s offline voice clip."
                } else {
                    "Caller left a ${"%.1f".format(durSec)}s offline voice clip (download Hindi + English Offline STT to transcribe)."
                }
            }
            val finalTranscript = priorTranscript + AiTranscriptEntry(
                id = nextEntryId++,
                speaker = if (sttRes.text.isNotBlank()) TranscriptSpeaker.CALLER else TranscriptSpeaker.SYSTEM,
                text = messageText,
                routeBadge = if (sttRes.text.isNotBlank()) sttRes.routeLabel else null,
                latencyMs = sttRes.totalMs.takeIf { it > 0L },
            )
            AiSettingsStore.addNote(
                appCtx,
                kind = "message",
                title = callerLabel.ifBlank { phoneNumber.ifBlank { "Caller" } },
                detail = messageText,
                urgency = "normal",
                callbackRequested = true,
                callerNumber = phoneNumber,
            )
            val totalDurationSec = maxOf(1, ((System.currentTimeMillis() - startedMs) / 1000L).toInt())
            AiVaultStore.addCallRecord(
                appCtx,
                AiCallRecord(
                    id = 0L,
                    callerName = callerLabel.ifBlank { phoneNumber.ifBlank { "Caller" } },
                    phoneNumber = phoneNumber,
                    direction = "incoming",
                    startedAtMs = startedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    durationSec = totalDurationSec,
                    modeLabel = "${modeName.ifBlank { "Busy" }} (Offline)",
                    shortSummary = messageText.take(180),
                    needsAttention = true,
                    callbackRequested = true,
                    attentionReason = "Offline voicemail message",
                    attentionDismissed = false,
                    transcript = finalTranscript,
                    savedNotesSummary = listOf("${callerLabel.ifBlank { "Caller" }}: $messageText"),
                ),
            )
            runCatching { com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(appCtx) }
        }
    }

    private fun deliverOutboundGreetingWhenReady(context: Context, outCfg: PendingOutboundConfig?) {
        val appCtx = context.applicationContext
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        scope.launch {
            audioClient?.setPhysicalMicMuted(true)
            _state.update { it.copy(isMicMutedByAi = true, statusText = "Connecting ${settings.assistantName}...") }
            val existingJob = bridgeStartJob
            if (existingJob?.isActive == true) {
                withTimeoutOrNull(12_000L) { existingJob.join() }
            }
            if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch

            val voiceOk = outboundVoiceReadyDeferred?.await() ?: (_state.value.isBridgeConnected)
            if (!voiceOk || _state.value.mode != AiCallMode.AI_HANDLING) {
                if (outCfg != null && !_state.value.isBridgeConnected) {
                    startFullAiCallInternal(
                        context = appCtx,
                        callerName = outCfg.recipientName,
                        callerNumber = outCfg.number,
                        preset = outCfg.preset,
                        outboundObjective = outCfg.objective,
                    )
                }
                return@launch
            }

            if (!_state.value.isCallAudioActive) {
                _state.update { it.copy(statusText = "Waiting for call audio uplink...") }
                withTimeoutOrNull(4_500L) { callAudioReadyDeferred?.await() }
                if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
            }
            delay(180L)
            if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch

            audioClient?.setPhysicalMicMuted(true)
            val cue = outboundGreetingCue ?: run {
                val first = AiSettingsStore.extractFirstName(outCfg?.recipientName)
                val targetLabel = first?.let { " to $it (address them by first name '$it' only)" }.orEmpty()
                val obj = outCfg?.objective ?: "Assist politely"
                "The outbound call$targetLabel is now connected. Greet concisely as ${settings.assistantName} and carry out your objective: $obj"
            }
            outboundGreetingCue = null
            outboundVoiceReadyDeferred = null
            beginOutboundTurnTakingOrFallback(settings, cue)
        }
    }

    private fun beginOutboundTurnTakingOrFallback(
        settings: AiSettingsSnapshot,
        greetingCue: String,
    ) {
        // Outbound turn-taking split: listen briefly so the remote recipient can say "Hello?"
        // naturally first, instead of the AI talking over their answer greeting.
        outboundHelloTimeoutJob?.cancel()
        aiPlaybackEndMs = 0L
        pendingGreetingCue = null
        silentTurnRetryCount = 0
        turnPhase = TurnPhase.LISTENING
        vadSegmenter?.setGated(false)
        _state.update {
            it.copy(
                isMicMutedByAi = true,
                isOutboundDialing = false,
                statusText = "${settings.assistantName} is on the call — waiting for greeting...",
            )
        }
        val gen = turnGeneration.get()
        outboundHelloTimeoutJob = scope.launch {
            delay(2_200L)
            val bufferedEmpty = synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.isEmpty() }
            if (turnGeneration.get() == gen &&
                turnPhase == TurnPhase.LISTENING &&
                bufferedEmpty &&
                _state.value.mode == AiCallMode.AI_HANDLING
            ) {
                pendingGreetingCue = greetingCue
                silentTurnRetryCount = 0
                _state.update { it.copy(statusText = "${settings.assistantName} is speaking on call") }
                enterAiThinkingAndGateVad()
                voiceClient.sendClientTurnText(greetingCue, turnComplete = true)
            }
        }
    }

    private suspend fun startVoiceSessionAndAwait(
        context: Context,
        settings: AiSettingsSnapshot,
        callerName: String?,
        callerNumber: String?,
        outboundObjective: String?,
        isTestBench: Boolean,
        isSelfCall: Boolean = false,
        initialTriggerText: String? = null,
        onAudio24k: (ByteArray) -> Unit,
        onBargeIn: () -> Unit,
    ): Boolean {
        val appCtx = context.applicationContext
        AiVaultStore.ensureLoaded(appCtx)
        val policy = AiSettingsStore.policyForMode(_state.value.activePreset, settings.ownerName)
        val isSavedContact = !AiSettingsStore.isLikelyPhoneOrUnknown(callerName)
        val activeMemories = AiVaultStore.filterMemoriesForCall(
            memories = AiVaultStore.memories.value,
            verifiedCallerName = callerName,
            verifiedCallerNumber = callerNumber,
            isSavedContact = isSavedContact,
            isSelfCall = isSelfCall,
        )
        val androidGroups = if (!isSelfCall && !isTestBench) {
            callerNumber?.takeIf { it.isNotBlank() }?.let {
                com.callpilot.phone.helpers.ContactCategoryHelper.queryGroupTitlesForPhoneNumber(appCtx, it)
            }.orEmpty()
        } else {
            emptyList()
        }
        val resolvedProfile = if (isSelfCall || isTestBench) {
            val globalPersona = AiVaultStore.getActivePersona(appCtx)
            ResolvedCallProfile(
                persona = globalPersona,
                sourceLabel = "Active: ${globalPersona.name}",
                effectiveTonePreset = AiVaultStore.effectiveTonePreset(appCtx, globalPersona),
                effectiveVoiceName = AiVaultStore.effectiveVoiceName(appCtx, globalPersona),
            )
        } else {
            AiVaultStore.resolveEffectiveCallProfile(
                context = appCtx,
                callerName = callerName,
                callerNumber = callerNumber,
                isSavedContact = isSavedContact,
                androidGroupTitles = androidGroups,
            )
        }
        val activePersona = resolvedProfile.persona
        val policyState = CallPolicyStore.ensureLoaded(appCtx)
        val compiledEval = if (!isSelfCall && !isTestBench && outboundObjective.isNullOrBlank()) {
            activeCompiledPolicyEval ?: PolicyEvaluator.evaluate(
                state = policyState,
                callerNumber = callerNumber,
                callerName = callerName,
                isSavedContact = isSavedContact,
                autoAnswerUnknownToggle = appCtx.config.jarvisAutoAnswerUnknownCalls,
            ).takeIf { it.winningPolicy != null }
        } else {
            null
        }
        val activeCustomMode = if (!isSelfCall && !isTestBench) {
            AiVaultStore.getActiveCustomMode(appCtx)
        } else {
            null
        }
        val effectiveAllowHandoff = when {
            isSelfCall -> false
            compiledEval != null -> compiledEval.allowHandoffTool
            else -> activeCustomMode?.allowHandoff ?: policy.allowHandoff
        }
        val prompt = if (compiledEval != null) {
            PolicyEvaluator.buildCompiledVoicePrompt(
                identity = policyState.voiceIdentity,
                eval = compiledEval,
                callerName = callerName,
                callerNumber = callerNumber,
            )
        } else {
            AiSettingsStore.buildSystemPrompt(
                snapshot = settings,
                modePreset = _state.value.activePreset,
                callerName = callerName,
                callerNumber = callerNumber,
                outboundObjective = outboundObjective,
                isTestBench = isTestBench,
                activeMemories = activeMemories,
                isSelfCall = isSelfCall,
                activePersona = activePersona,
                callerGroup = resolvedProfile.callerGroup,
                contactOverride = resolvedProfile.contactOverride,
                inferredRegisterHint = resolvedProfile.inferredRegisterHint,
                priorSummaries = resolvedProfile.priorSummaries,
                trainingRules = AiVaultStore.activeTrainingRulesForLiveCalls(appCtx),
                activeCustomMode = activeCustomMode,
            )
        }
        val resolvedVoiceName = compiledEval?.effectiveVoice
            ?: AiVaultStore.effectiveVoiceName(
                context = appCtx,
                persona = activePersona,
                callerGroup = resolvedProfile.callerGroup,
                contactOverride = resolvedProfile.contactOverride,
            )
        if (!isSelfCall && !isTestBench) {
            val maxSec = compiledEval?.maxCallDurationSec ?: 300
            val wrapUpSec = compiledEval?.politeWrapUpAtSec ?: 285
            startMaxCallDurationWatchdog(maxSec, wrapUpSec)
        }
        val useServerTelephonyVad = !isSelfCall && !isTestBench
        serverTelephonyVadActive = useServerTelephonyVad
        return voiceClient.startSession(
            apiKey = settings.geminiApiKey,
            systemPrompt = prompt,
            voiceName = resolvedVoiceName,
            customVocabulary = activeVocabNames,
            initialTriggerText = initialTriggerText,
            allowHandoff = effectiveAllowHandoff,
            manualTurnControl = !useServerTelephonyVad,
            allowOwnerAdminTools = isSelfCall && !isTestBench,
            useTelephony8k = useServerTelephonyVad,
            contextRecapProvider = { buildRecentTranscriptRecap() },
            callbacks = object : GeminiLiveVoiceClient.Callbacks {
                override fun onConnected() {
                    currentAiTurnOpen = false
                    pendingAiTtfaMs = null
                    synchronized(activityLock) { turnActivityOpen = false }
                    val nowMs = System.nanoTime() / 1_000_000L
                    when (turnPhase) {
                        TurnPhase.AI_SPEAKING -> {
                            val remaining = (aiPlaybackEndMs - nowMs).coerceIn(0L, 4_500L)
                            unlockListeningAfterPlayback(remaining + 220L)
                        }
                        TurnPhase.AI_THINKING -> {
                            val pendingCue = pendingGreetingCue
                            if (pendingCue != null) {
                                pendingGreetingCue = null
                                voiceClient.sendClientTurnText(pendingCue, turnComplete = true)
                            }
                        }
                        else -> {
                            aiPlaybackEndMs = 0L
                            turnPhase = TurnPhase.LISTENING
                            vadSegmenter?.setGated(false)
                        }
                    }
                    appendEntry(TranscriptSpeaker.SYSTEM, "${settings.assistantName} connected on call.")
                }

                override fun onAudioOut24k(pcm24k: ByteArray) {
                    onAiAudioChunkPlayed(pcm24k)
                    onAudio24k(pcm24k)
                }

                override fun onFirstAudioChunk(ttfaMs: Long) {
                    attachLatestAiLatency(ttfaMs)
                }

                override fun onTurnComplete(receivedAudio: Boolean) {
                    onAiTurnDone(receivedAudio)
                }

                override fun onInputTranscript(text: String) {
                    val clean = text.trim()
                    if (clean.isNotEmpty()) {
                        val combined = synchronized(currentTurnLiveBuffer) {
                            if (currentTurnLiveBuffer.isNotEmpty()) currentTurnLiveBuffer.append(' ')
                            currentTurnLiveBuffer.append(clean)
                            currentTurnLiveBuffer.toString().trim()
                        }
                        if (serverTelephonyVadActive) {
                            lastCallerTurnText = combined
                            if (turnPhase != TurnPhase.AI_SPEAKING) {
                                _state.update { it.copy(isCallerSpeaking = true) }
                            }
                        }
                    }
                    appendOrMergeLiveCallerEntry(text)
                }

                override fun onOutputTranscript(text: String) {
                    appendOrMergeAiEntry(text)
                }

                override fun onBargeInInterrupted() {
                    onAiInterrupted()
                    onBargeIn()
                }

                override fun onSaveCallerMessage(
                    callerName: String,
                    summary: String,
                    urgency: String,
                    callbackRequested: Boolean,
                ) {
                    val saved = AiSettingsStore.addNote(
                        appCtx,
                        kind = "message",
                        title = callerName,
                        detail = summary,
                        urgency = urgency,
                        callbackRequested = callbackRequested,
                        callerNumber = activeCallNumber,
                    )
                    synchronized(activeCallNotesSaved) {
                        activeCallNotesSaved.add("${saved.title}: ${saved.detail}")
                    }
                    if (callbackRequested) activeCallCallbackRequested = true
                    if (callbackRequested || urgency.equals("high", ignoreCase = true)) {
                        activeCallNeedsAttention = true
                    }
                    appendEntry(
                        TranscriptSpeaker.SYSTEM,
                        "Saved message from ${saved.title}: ${saved.detail}",
                    )
                }

                override fun onCreateReminder(title: String, whenText: String) {
                    AiSettingsStore.addNote(
                        appCtx,
                        kind = "reminder",
                        title = title,
                        detail = whenText,
                        callerNumber = activeCallNumber,
                    )
                    synchronized(activeCallNotesSaved) {
                        activeCallNotesSaved.add("Reminder: $title ($whenText)")
                    }
                    activeCallNeedsAttention = true
                    appendEntry(TranscriptSpeaker.SYSTEM, "Reminder saved: $title ($whenText)")
                }

                override fun onSaveMemoryRule(
                    instruction: String,
                    scope: String,
                    targetContactName: String?,
                    timeWindow: String,
                    expiresToday: Boolean,
                    durationMinutes: Int,
                ) {
                    if (!isSelfCall) return
                    val cleanInstr = instruction.trim()
                    if (cleanInstr.isEmpty()) return
                    val memScope = runCatching { MemoryScope.valueOf(scope.uppercase()) }
                        .getOrDefault(if (!targetContactName.isNullOrBlank()) MemoryScope.CONTACT_SPECIFIC else MemoryScope.GENERAL_CALLERS)
                    val win = runCatching { MemoryTimeWindow.valueOf(timeWindow.uppercase()) }
                        .getOrDefault(MemoryTimeWindow.ANYTIME)
                    val matchedContact = targetContactName?.takeIf { it.isNotBlank() }?.let { findContactInCache(appCtx, it) }
                    val nowMs = System.currentTimeMillis()
                    val expiresAt = when {
                        durationMinutes > 0 -> nowMs + durationMinutes * 60_000L
                        expiresToday -> {
                            java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
                                timeInMillis = nowMs
                                set(java.util.Calendar.HOUR_OF_DAY, 23)
                                set(java.util.Calendar.MINUTE, 59)
                                set(java.util.Calendar.SECOND, 59)
                            }.timeInMillis
                        }
                        else -> null
                    }
                    val savedRule = AiVaultStore.addMemory(
                        context = appCtx,
                        instruction = cleanInstr,
                        scope = memScope,
                        targetContactName = matchedContact?.first ?: targetContactName,
                        targetPhoneNumber = matchedContact?.second,
                        timeWindow = win,
                        expiresAtMs = expiresAt,
                    )
                    val targetTag = savedRule.targetContactName ?: savedRule.scope.label
                    val expiryNote = when {
                        durationMinutes > 0 -> " • ${JarvisAgentTools.formatDurationMinutesShort(durationMinutes)} (Until ${ModeScheduleManager.formatClockIst(expiresAt!!, nowMs)})"
                        expiresToday -> " • Today only"
                        else -> ""
                    }
                    appendEntry(
                        TranscriptSpeaker.SYSTEM,
                        "Memory saved ($targetTag$expiryNote): ${savedRule.instruction}",
                    )
                    val badgeMsg = AiVaultStore.appendChatMessage(
                        context = appCtx,
                        isUser = false,
                        text = "Saved caller rule for $targetTag$expiryNote: \"${savedRule.instruction}\"",
                        actionBadges = listOf("Saved rule • $targetTag$expiryNote"),
                        quickActions = listOf(JarvisQuickAction("Undo", "UNDO_MEMORY", targetId = savedRule.id)),
                    )
                    _state.update { st ->
                        st.copy(selfCallMessages = (st.selfCallMessages + badgeMsg).takeLast(40))
                    }
                }

                override fun onScheduleAiCall(
                    recipientName: String,
                    phoneNumber: String?,
                    objective: String,
                    scheduledIsoIst: String?,
                    delayMinutes: Int,
                ) {
                    if (!isSelfCall) return
                    val matchedContact = findContactInCache(appCtx, recipientName)
                    val finalNumber = phoneNumber?.trim()?.takeIf { it.count { ch -> ch.isDigit() } >= 3 }
                        ?: matchedContact?.second
                        ?: ""
                    if (finalNumber.count { it.isDigit() } < 3) {
                        appendEntry(
                            TranscriptSpeaker.SYSTEM,
                            "Could not schedule call to $recipientName — no saved phone number found.",
                        )
                        return
                    }
                    val nowMs = System.currentTimeMillis()
                    val isoMs = scheduledIsoIst?.let { AiCommandAndSummaryClient.parseIsoIstToEpochMs(it) }
                    val triggerMs = when {
                        isoMs != null && isoMs > nowMs - 60_000L -> maxOf(nowMs + 5_000L, isoMs)
                        delayMinutes > 0 -> nowMs + delayMinutes * 60_000L
                        else -> nowMs + 15 * 60_000L
                    }
                    val sched = AiVaultStore.addScheduledCall(
                        context = appCtx,
                        recipientName = matchedContact?.first ?: recipientName,
                        phoneNumber = finalNumber,
                        objective = objective,
                        scheduledAtMs = triggerMs,
                        preset = _state.value.activePreset.let { if (it == AssistantMode.OFF) AssistantMode.BUSY else it },
                    )
                    ScheduledAiCallScheduler.schedule(appCtx, sched)
                    appendEntry(
                        TranscriptSpeaker.SYSTEM,
                        "Scheduled AI call to ${sched.recipientName} at ${ScheduledAiCallScheduler.formatScheduleTimeIst(sched.scheduledAtMs)}.",
                    )
                }

                override fun onRequestHandoffToUser(reason: String) {
                    if (!policy.allowHandoff) {
                        appendEntry(
                            TranscriptSpeaker.SYSTEM,
                            "Handoff blocked (${_state.value.activePreset.label} mode): $reason",
                        )
                        return
                    }
                    val callerLabel = activeCallCallerLabel
                    appendEntry(TranscriptSpeaker.SYSTEM, "Paging you to take over call: $reason")
                    _state.update {
                        it.copy(
                            handoffPending = true,
                            handoffReason = reason,
                            handoffCallerLabel = callerLabel,
                            statusText = "Ringing you to take over...",
                        )
                    }
                    AiHandoffAlertManager.startAlert(
                        context = appCtx,
                        callerDisplay = callerLabel,
                        reason = reason,
                        isSelfCall = _state.value.isSelfCall,
                    )
                }

                override fun onRequestEndCall(reason: String) {
                    appendEntry(TranscriptSpeaker.SYSTEM, "AI ended call: $reason")
                    scope.launch {
                        delay(450L)
                        val nowMs = System.nanoTime() / 1_000_000L
                        val remainingMs = (aiPlaybackEndMs - nowMs).coerceIn(450L, 4_200L)
                        delay(remainingMs + 350L)
                        if (_state.value.isSelfCall) {
                            stopSelfCall(appCtx)
                        } else {
                            CallManager.endPrimaryCall()
                            stopCallSession(appCtx)
                        }
                    }
                }

                override fun onOwnerAgentToolCall(toolName: String, args: JSONObject): JSONObject =
                    handleSelfCallOwnerToolCall(appCtx, toolName, args, isSelfCall)

                override fun onError(message: String) {
                    _state.update { it.copy(errorBanner = message) }
                }
            },
        )
    }

    private fun findContactInCache(context: Context, query: String): Pair<String, String>? {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return null
        val contacts = ContactsCache.getCachedContacts()
        val match = contacts.firstOrNull { c ->
            c.name.trim().lowercase() == clean
        } ?: contacts.firstOrNull { c ->
            c.name.trim().lowercase().contains(clean) ||
                AiSettingsStore.extractFirstName(c.name)?.equals(clean, ignoreCase = true) == true
        }
        val num = match?.phoneNumbers?.firstOrNull()?.normalizedNumber
            ?: match?.phoneNumbers?.firstOrNull()?.value
        if (match != null && !num.isNullOrBlank()) {
            return match.name.ifBlank { num } to num
        }
        val direct = runCatching { com.callpilot.phone.helpers.lookupContactByNumber(context, query) }.getOrNull()
        val directNum = direct?.number?.trim()
        if (direct != null && !directNum.isNullOrBlank()) {
            return direct.name.ifBlank { directNum } to directNum
        }
        return null
    }

    private fun persistCompletedCallRecordIfNeeded(context: Context, isSelfCallRecord: Boolean) {
        val appCtx = context.applicationContext
        val transcriptSnapshot = _state.value.transcript
        val spokenExists = transcriptSnapshot.any {
            it.speaker == TranscriptSpeaker.CALLER || it.speaker == TranscriptSpeaker.AI
        }
        if (!spokenExists && transcriptSnapshot.isEmpty()) return

        val callerLabel = activeCallCallerLabel.ifBlank { if (isSelfCallRecord) "Self Call" else "Caller" }
        val phoneNum = activeCallNumber
        val direction = if (isSelfCallRecord) "self" else activeCallDirection
        val startedMs = activeCallStartedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val durationSec = maxOf(0, ((System.currentTimeMillis() - startedMs) / 1000L).toInt())
        val notesSnapshot = synchronized(activeCallNotesSaved) { activeCallNotesSaved.toList() }
        val fallback = AiCommandAndSummaryClient.buildFallbackSummary(
            callerName = callerLabel,
            direction = direction,
            transcript = transcriptSnapshot,
            savedNotes = notesSnapshot,
        )
        val record = AiCallRecord(
            id = 0L,
            callerName = callerLabel,
            phoneNumber = phoneNum,
            direction = direction,
            startedAtMs = startedMs,
            durationSec = durationSec,
            modeLabel = _state.value.activePreset.label,
            shortSummary = fallback.shortSummary,
            needsAttention = activeCallNeedsAttention || fallback.needsAttention,
            callbackRequested = activeCallCallbackRequested || fallback.callbackRequested,
            attentionReason = fallback.attentionReason,
            attentionDismissed = false,
            transcript = transcriptSnapshot,
            savedNotesSummary = notesSnapshot,
        )
        val savedRecord = AiVaultStore.addCallRecord(appCtx, record)
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        if (settings.geminiApiKey.isNotBlank() && spokenExists) {
            scope.launch {
                val aiSummary = AiCommandAndSummaryClient.generateCallSummary(
                    apiKey = settings.geminiApiKey,
                    callerName = callerLabel,
                    direction = direction,
                    transcript = transcriptSnapshot,
                    savedNotes = notesSnapshot,
                )
                AiVaultStore.updateCallRecordSummary(
                    context = appCtx,
                    id = savedRecord.id,
                    shortSummary = aiSummary.shortSummary,
                    needsAttention = savedRecord.needsAttention || aiSummary.needsAttention,
                    callbackRequested = savedRecord.callbackRequested || aiSummary.callbackRequested,
                    attentionReason = aiSummary.attentionReason ?: savedRecord.attentionReason,
                )
            }
        }
    }

    private fun openTurnActivityIfClosed(preSpeechPcm: ByteArray) {
        synchronized(activityLock) {
            if (!turnActivityOpen) {
                turnActivityOpen = true
                voiceClient.sendActivityStart()
                if (preSpeechPcm.isNotEmpty()) {
                    voiceClient.sendCallerPcm16k(preSpeechPcm)
                }
            }
        }
    }

    private fun enterAiThinkingAndGateVad() {
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiPlaybackEndMs = 0L
        turnPhase = TurnPhase.AI_THINKING
        vadSegmenter?.setGated(true)
        startAiThinkingWatchdog()
    }

    private fun closeTurnActivityAndThink() {
        synchronized(activityLock) {
            enterAiThinkingAndGateVad()
            if (turnActivityOpen) {
                turnActivityOpen = false
                voiceClient.sendActivityEnd()
            }
        }
    }

    private fun startMaxCallDurationWatchdog(maxDurationSec: Int, politeWrapUpAtSec: Int) {
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = scope.launch {
            val wrapMs = politeWrapUpAtSec.coerceAtLeast(10) * 1000L
            delay(wrapMs)
            if (_state.value.mode != AiCallMode.AI_HANDLING) return@launch
            voiceClient.sendWhisperHint(
                "Maximum call duration is almost reached. Politely say goodbye in one short sentence and end the call now.",
            )
            appendEntry(TranscriptSpeaker.SYSTEM, "Wrapping up call politely before ${maxDurationSec}s limit.")
            val remainMs = (maxDurationSec - politeWrapUpAtSec).coerceAtLeast(5) * 1000L
            delay(remainMs)
            if (_state.value.mode == AiCallMode.AI_HANDLING) {
                appendEntry(TranscriptSpeaker.SYSTEM, "Ended AI call cleanly at ${maxDurationSec}s limit.")
                CallManager.reject()
            }
        }
    }

    private fun startAiThinkingWatchdog() {
        aiThinkingWatchdogJob?.cancel()
        val gen = turnGeneration.get()
        aiThinkingWatchdogJob = scope.launch {
            delay(4_500L)
            if (turnGeneration.get() == gen &&
                (turnPhase == TurnPhase.FINALIZING_TURN || turnPhase == TurnPhase.AI_THINKING)
            ) {
                if (_state.value.mode == AiCallMode.AI_HANDLING && silentTurnRetryCount < 1) {
                    if (!voiceClient.isConnected()) {
                        voiceClient.forceReconnect()
                    }
                    triggerSilentTurnRecovery()
                } else {
                    turnPhase = TurnPhase.LISTENING
                    vadSegmenter?.setGated(false)
                }
            }
        }
    }

    private fun triggerSilentTurnRecovery() {
        silentTurnRetryCount++
        val cue = pendingGreetingCue
        val recoveryText = when {
            !cue.isNullOrBlank() -> cue
            lastCallerTurnText.isNotBlank() ->
                "[CALLER SPOKE ON PHONE — respond aloud now concisely]: \"$lastCallerTurnText\""
            else ->
                "[CALLER SPOKE ON THE PHONE LINE — respond briefly and politely aloud right now.]"
        }
        enterAiThinkingAndGateVad()
        voiceClient.sendClientTurnText(recoveryText, turnComplete = true)
    }

    private fun buildRecentTranscriptRecap(): String {
        val entries = _state.value.transcript
            .filter { it.speaker == TranscriptSpeaker.CALLER || it.speaker == TranscriptSpeaker.AI }
            .takeLast(6)
        if (entries.isEmpty()) return ""
        return entries.joinToString("\n") { e ->
            val who = if (e.speaker == TranscriptSpeaker.CALLER) "Caller" else "You"
            "$who: ${e.text}"
        }
    }

    internal fun onAiAudioChunkPlayed(pcm24k: ByteArray) {
        pendingGreetingCue = null
        silentTurnRetryCount = 0
        currentCallerLiveOpen = false
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        if (_state.value.isCallerSpeaking) {
            _state.update { it.copy(isCallerSpeaking = false) }
        }
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        turnPhase = TurnPhase.AI_SPEAKING
        vadSegmenter?.setGated(true)
        val chunkMs = (pcm24k.size / 48L).coerceAtLeast(1L)
        val nowMs = System.nanoTime() / 1_000_000L
        aiPlaybackEndMs = maxOf(aiPlaybackEndMs, nowMs) + chunkMs
        val gen = turnGeneration.get()
        val watchdogDelayMs = (aiPlaybackEndMs - nowMs).coerceIn(0L, 6_000L) + 2_200L
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = scope.launch {
            delay(watchdogDelayMs)
            if (turnGeneration.get() == gen && turnPhase == TurnPhase.AI_SPEAKING) {
                aiPlaybackEndMs = 0L
                turnPhase = TurnPhase.LISTENING
                vadSegmenter?.setGated(false)
            }
        }
    }

    internal fun onAiTurnDone(receivedAudio: Boolean = true) {
        currentAiTurnOpen = false
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        val hasCueOrCallerSpeech = !pendingGreetingCue.isNullOrBlank() ||
            synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.isNotBlank() }
        val canRetrySilent = !receivedAudio &&
            _state.value.mode == AiCallMode.AI_HANDLING &&
            silentTurnRetryCount < 1
        val allowRetryInMode = !serverTelephonyVadActive || hasCueOrCallerSpeech
        if (canRetrySilent && allowRetryInMode) {
            triggerSilentTurnRecovery()
            return
        }
        silentTurnRetryCount = 0
        pendingGreetingCue = null
        currentCallerLiveOpen = false
        synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
        val nowMs = System.nanoTime() / 1_000_000L
        val remainingMs = if (receivedAudio) (aiPlaybackEndMs - nowMs).coerceIn(0L, 4_500L) + 220L else 120L
        unlockListeningAfterPlayback(remainingMs)
    }

    private fun onAiInterrupted() {
        currentAiTurnOpen = false
        pendingAiTtfaMs = null
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        aiPlaybackEndMs = 0L
        turnPhase = TurnPhase.LISTENING
        vadSegmenter?.setGated(false)
    }

    private fun unlockListeningAfterPlayback(delayMs: Long) {
        aiUnlockJob?.cancel()
        aiUnlockJob = scope.launch {
            delay(delayMs)
            if (turnPhase == TurnPhase.AI_SPEAKING || turnPhase == TurnPhase.AI_THINKING) {
                aiPlaybackEndMs = 0L
                turnPhase = TurnPhase.LISTENING
                vadSegmenter?.setGated(false)
            }
        }
    }

    internal fun routeIncomingCallerPcm(
        pcm16k: ByteArray,
        vad: EnergyVadSegmenter,
        feedVoiceClient: Boolean,
    ) {
        reportLivePcmLevel(pcm16k)
        if (offlineRecordingActive) {
            handleOfflineVoicemailRxPcm(pcm16k)
            return
        }
        if (outboundWaitingForAnswer) return
        if (!feedVoiceClient) {
            vad.feedPcm(pcm16k)
            return
        }
        if (serverTelephonyVadActive) {
            // Isolated SIM bridge has no speaker echo; stream continuous 8 kHz for Server VAD + barge-in.
            voiceClient.sendCallerPcm16kAs8k(pcm16k)
            return
        }
        if (turnPhase != TurnPhase.LISTENING && turnPhase != TurnPhase.HUMAN_SPEAKING) {
            return
        }
        vad.feedPcm(pcm16k)
        if (turnPhase == TurnPhase.HUMAN_SPEAKING && turnActivityOpen) {
            voiceClient.sendCallerPcm16k(pcm16k)
        }
    }

    internal fun setTurnStateForTest(
        mode: AiCallMode,
        vad: EnergyVadSegmenter? = null,
        serverTelephonyVad: Boolean = false,
    ) {
        vadSegmenter = vad
        serverTelephonyVadActive = serverTelephonyVad
        aiThinkingWatchdogJob?.cancel()
        aiThinkingWatchdogJob = null
        aiSpeakingWatchdogJob?.cancel()
        aiSpeakingWatchdogJob = null
        maxDurationWatchdogJob?.cancel()
        maxDurationWatchdogJob = null
        activeCompiledPolicyEval = null
        outboundHelloTimeoutJob?.cancel()
        outboundHelloTimeoutJob = null
        aiUnlockJob?.cancel()
        aiUnlockJob = null
        turnPhase = TurnPhase.LISTENING
        turnActivityOpen = false
        outboundWaitingForAnswer = false
        aiPlaybackEndMs = 0L
        silentTurnRetryCount = 0
        pendingGreetingCue = null
        lastCallerTurnText = ""
        _state.update { it.copy(mode = mode, isSelfCall = false, isCallAudioMutedByUser = false) }
    }

    internal fun buildVadForSession(context: Context, feedVoiceClient: Boolean): EnergyVadSegmenter {
        return EnergyVadSegmenter(
            onSpeechStart = Unit@{
                if (feedVoiceClient && turnPhase != TurnPhase.LISTENING) return@Unit
                outboundHelloTimeoutJob?.cancel()
                outboundHelloTimeoutJob = null
                turnGeneration.incrementAndGet()
                turnPhase = TurnPhase.HUMAN_SPEAKING
                synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.setLength(0) }
                currentCallerLiveOpen = false
                _state.update { it.copy(isCallerSpeaking = true) }
            },
            onSpeechStartPcm = Unit@{ prePcm ->
                if (!feedVoiceClient) return@Unit
                if (turnPhase != TurnPhase.HUMAN_SPEAKING) return@Unit
                val curMode = _state.value.mode
                if (curMode == AiCallMode.AI_HANDLING || curMode == AiCallMode.TEST_BENCH) {
                    openTurnActivityIfClosed(prePcm)
                }
            },
            onTurnComplete = { pcm, durSec ->
                _state.update { it.copy(isCallerSpeaking = false) }
                if (!feedVoiceClient) {
                    voiceClient.markUserSpeechEnded()
                    scope.launch {
                        val result = runSttTurn(context, pcm)
                        if (result.finalText.isNotBlank()) {
                            upgradeOrAppendCallerEntry(
                                text = result.finalText,
                                routeBadge = result.routeLabel,
                                slotFlags = result.slotFlags,
                                snrDb = result.snrDb,
                                latencyMs = result.totalMs,
                            )
                        } else {
                            currentCallerLiveOpen = false
                        }
                    }
                    return@EnergyVadSegmenter
                }

                // Immediately commit caller turn so Gemini responds with zero STT blocking delay.
                val interim = synchronized(currentTurnLiveBuffer) { currentTurnLiveBuffer.toString().trim() }
                if (interim.isNotBlank()) {
                    lastCallerTurnText = interim
                }
                silentTurnRetryCount = 0
                currentCallerLiveOpen = false
                closeTurnActivityAndThink()

                val gen = turnGeneration.get()
                val snap = AiSettingsStore.ensureLoaded(context)
                val cur = _state.value
                val shouldQuickVerify = durSec >= 0.45 && (
                    (cur.useGroqRescue && snap.groqApiKey.isNotBlank()) ||
                        (cur.useIndicHindi && IndicConformerManager.isInstalled(context))
                    )

                secondReviewJob?.cancel()
                if (shouldQuickVerify) {
                    secondReviewJob = scope.launch {
                        val reviewed = withTimeoutOrNull(950L) {
                            sttEngine.runFastSecondReview(
                                context = context,
                                rawPcm16kMono = pcm,
                                interimLiveText = interim,
                                groqApiKey = snap.groqApiKey,
                                useGroqRescue = cur.useGroqRescue,
                                useIndicHindi = cur.useIndicHindi,
                                customVocabulary = activeVocabNames,
                                preferTurbo = true,
                            )
                        } ?: return@launch
                        if (turnGeneration.get() != gen) return@launch
                        if (reviewed.finalText.isNotBlank()) {
                            lastCallerTurnText = reviewed.finalText
                            upgradeOrAppendCallerEntry(
                                text = reviewed.finalText,
                                routeBadge = reviewed.routeLabel,
                                slotFlags = reviewed.slotFlags,
                                snrDb = reviewed.snrDb,
                                latencyMs = reviewed.totalMs,
                            )
                            if (reviewed.slotFlags.isNotEmpty() &&
                                (cur.mode == AiCallMode.AI_HANDLING || cur.mode == AiCallMode.TEST_BENCH)
                            ) {
                                voiceClient.sendVerifiedCallerContext(
                                    verifiedText = reviewed.finalText,
                                    slotFlags = reviewed.slotFlags,
                                    triggerResponse = false,
                                )
                            }
                        }
                    }
                }
            },
        )
    }

    private suspend fun runSttTurn(context: Context, pcm16k: ByteArray): Phase1SttEngine.SttTurnResult {
        val snap = AiSettingsStore.ensureLoaded(context)
        val cur = _state.value
        return sttEngine.transcribeTurn(
            context = context,
            rawPcm16kMono = pcm16k,
            geminiApiKey = snap.geminiApiKey,
            groqApiKey = snap.groqApiKey,
            useGroqRescue = cur.useGroqRescue,
            useIndicHindi = cur.useIndicHindi,
            customVocabulary = activeVocabNames,
        )
    }

    private fun appendEntry(
        speaker: TranscriptSpeaker,
        text: String,
        routeBadge: String? = null,
        slotFlags: List<String> = emptyList(),
        snrDb: Double? = null,
        latencyMs: Long? = null,
    ) {
        val entry = AiTranscriptEntry(
            id = nextEntryId++,
            speaker = speaker,
            text = text.trim(),
            routeBadge = routeBadge,
            slotFlags = slotFlags,
            snrDb = snrDb,
            latencyMs = latencyMs,
        )
        _state.update { st ->
            st.copy(transcript = (st.transcript + entry).takeLast(120))
        }
    }

    private fun appendOrMergeLiveCallerEntry(chunk: String) {
        val clean = chunk.trim()
        if (clean.isEmpty()) return
        _state.update { st ->
            val list = st.transcript.toMutableList()
            val last = list.lastOrNull()
            if (currentCallerLiveOpen && last != null && last.speaker == TranscriptSpeaker.CALLER && last.routeBadge == "Live (Interim)") {
                list[list.lastIndex] = last.copy(text = (last.text + " " + clean).trim())
            } else {
                currentCallerLiveOpen = true
                list.add(
                    AiTranscriptEntry(
                        id = nextEntryId++,
                        speaker = TranscriptSpeaker.CALLER,
                        text = clean,
                        routeBadge = "Live (Interim)",
                    )
                )
            }
            st.copy(transcript = list.takeLast(120))
        }
    }

    private fun upgradeOrAppendCallerEntry(
        text: String,
        routeBadge: String,
        slotFlags: List<String>,
        snrDb: Double,
        latencyMs: Long,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            currentCallerLiveOpen = false
            return
        }
        _state.update { st ->
            val list = st.transcript.toMutableList()
            val idx = list.indexOfLast { it.speaker == TranscriptSpeaker.CALLER && it.routeBadge == "Live (Interim)" }
            if (idx >= 0) {
                list[idx] = list[idx].copy(
                    text = clean,
                    routeBadge = routeBadge,
                    slotFlags = slotFlags,
                    snrDb = snrDb,
                    latencyMs = latencyMs,
                )
            } else {
                list.add(
                    AiTranscriptEntry(
                        id = nextEntryId++,
                        speaker = TranscriptSpeaker.CALLER,
                        text = clean,
                        routeBadge = routeBadge,
                        slotFlags = slotFlags,
                        snrDb = snrDb,
                        latencyMs = latencyMs,
                    )
                )
            }
            st.copy(transcript = list.takeLast(120))
        }
        currentCallerLiveOpen = false
    }

    private fun attachLatestAiLatency(ttfaMs: Long) {
        _state.update { st ->
            val list = st.transcript.toMutableList()
            val lastIdx = list.lastIndex
            if (currentAiTurnOpen && lastIdx >= 0 && list[lastIdx].speaker == TranscriptSpeaker.AI) {
                list[lastIdx] = list[lastIdx].copy(latencyMs = ttfaMs)
                pendingAiTtfaMs = null
                st.copy(transcript = list)
            } else {
                pendingAiTtfaMs = ttfaMs
                st
            }
        }
    }

    private fun appendOrMergeAiEntry(chunk: String) {
        val clean = chunk.trim()
        if (clean.isEmpty()) return
        _state.update { st ->
            val list = st.transcript.toMutableList()
            val last = list.lastOrNull()
            if (currentAiTurnOpen && last != null && last.speaker == TranscriptSpeaker.AI) {
                list[list.lastIndex] = last.copy(text = (last.text + " " + clean).trim())
            } else {
                currentAiTurnOpen = true
                val latency = pendingAiTtfaMs
                pendingAiTtfaMs = null
                list.add(
                    AiTranscriptEntry(
                        id = nextEntryId++,
                        speaker = TranscriptSpeaker.AI,
                        text = clean,
                        routeBadge = "Gemini 3.8 Live",
                        latencyMs = latency,
                    )
                )
            }
            st.copy(transcript = list.takeLast(120))
        }
    }

    private fun resolveCallerNameFromContacts(
        context: Context,
        callerName: String?,
        callerNumber: String?,
    ): String? {
        if (!AiSettingsStore.isLikelyPhoneOrUnknown(callerName)) {
            return callerName!!.trim()
        }
        val num = callerNumber?.trim().orEmpty()
        if (num.isEmpty()) return null
        val cachedName = runCatching {
            ContactsCache.getContactByNumber(num)?.getNameToDisplay(context)
        }.getOrNull()
        if (!AiSettingsStore.isLikelyPhoneOrUnknown(cachedName)) {
            return cachedName!!.trim()
        }
        val directName = runCatching {
            com.callpilot.phone.helpers.lookupContactByNumber(context, num)?.name
        }.getOrNull()
        if (!AiSettingsStore.isLikelyPhoneOrUnknown(directName)) {
            return directName!!.trim()
        }
        return null
    }

    private fun reportLivePcmLevel(pcm16Le: ByteArray) {
        val now = System.currentTimeMillis()
        if (now - lastAudioLevelEmitMs < 50L) return
        lastAudioLevelEmitMs = now
        _liveAudioLevel.value = CallAudioLevelMonitor.computeNormalizedPcm16Rms(pcm16Le)
    }

    private fun buildVocabularyForSession(
        settings: AiSettingsSnapshot,
        activeCallerName: String? = null,
    ): List<String> = AiSettingsStore.mergeEffectiveVocabulary(
        dictionaryWords = settings.dictionaryEntries.map { it.word },
        activeCallerName = activeCallerName,
        ownerName = settings.ownerName,
        assistantName = settings.assistantName,
    )

    private fun preloadContactsVocab(context: Context) {
        ensureBackgroundThread {
            ContactsCache.getContacts(context) { _ ->
                // Warm ContactsCache for instant Caller-ID resolution; keep STT vocabulary focused
                // on the user's curated Dictionary + active caller name.
            }
        }
    }
}
