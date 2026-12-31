package com.callpilot.phone.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CompiledPolicyState
import com.callpilot.phone.ai.policy.OfflineVoiceConfig
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.policy.VoiceIdentity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

data class ResolvedOfflineVoice(
    val policyId: String,
    val policyName: String,
    val enabled: Boolean,
    val voiceName: String,
    val hindiText: String,
    val englishText: String,
    val recordCallerMessage: Boolean,
    val maxMessageSec: Int,
) {
    fun transcriptDisplayText(): String = buildList {
        if (hindiText.isNotBlank()) add(hindiText)
        if (englishText.isNotBlank()) add(englishText)
    }.joinToString("\n")
}

data class OfflineGreetingAudio(
    val pcm24k: ByteArray,
    val resolved: ResolvedOfflineVoice,
    val sourceLabel: String,
)

data class OfflinePreRenderResult(
    val ok: Boolean,
    val cached: Boolean,
    val durationSec: Double,
    val sourceLabel: String,
    val error: String? = null,
)

/**
 * Manages natural bilingual (Hindi → English) offline caller-tune greetings & voicemail beeps:
 * 1. When MCP creates/updates a mode online, pre-renders the Hindi + English script using
 *    authentic Gemini neural voice (`GeminiTtsPreviewClient.synthesizeTo24kMonoPcm`) and caches
 *    the 24 kHz mono PCM on disk under `filesDir/offline_voice/`.
 * 2. When a call arrives while offline (or Gemini Live fails), loads the cached natural audio
 *    instantaneously with zero internet — or synthesizes completely offline on-device via
 *    Android `TextToSpeech.synthesizeToFile` (`hi-IN` + `en-IN`) if not cached yet.
 */
object OfflineVoiceManager {
    private const val TAG = "CallPilotOfflineVoice"
    private const val SAMPLE_RATE_24K = 24_000
    private const val BYTES_PER_SEC_24K = SAMPLE_RATE_24K * 2
    private const val DIR_NAME = "offline_voice"
    private const val GLOBAL_KEY = "_global_default"
    private const val CLOSING_HI = "धन्यवाद, आपका संदेश सहेज लिया गया है।"
    private const val CLOSING_EN = "Thank you, your message has been saved."
    private const val DEFAULT_LEAVE_MSG_HI = "कृपया बीप के बाद अपना संदेश छोड़ दें।"
    private const val DEFAULT_LEAVE_MSG_EN = "Please leave your message after the beep."

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _cacheRevision = MutableStateFlow(0L)
    val cacheRevision: StateFlow<Long> = _cacheRevision.asStateFlow()

    private val _isRendering = MutableStateFlow(false)
    val isRendering: StateFlow<Boolean> = _isRendering.asStateFlow()

    @Volatile
    private var previewJob: Job? = null

    @Volatile
    private var previewTrack: AudioTrack? = null

    @Volatile
    internal var geminiSynthesizerOverride: (suspend (apiKey: String, text: String, voiceName: String, lang: String) -> ByteArray?)? = null

    fun cacheDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }

    fun resolveEffectiveConfig(
        policy: CallPolicy?,
        identity: VoiceIdentity,
    ): ResolvedOfflineVoice {
        val rawCfg: OfflineVoiceConfig? = policy?.offlineVoice ?: identity.defaultOfflineVoice
        val enabled = rawCfg?.enabled ?: true
        val voice = rawCfg?.voiceOverride?.takeIf { it.isNotBlank() }
            ?: policy?.dialogue?.voiceOverride?.takeIf { it.isNotBlank() }
            ?: identity.defaultVoice.ifBlank { "Charon" }
        val owner = identity.ownerName.ifBlank { "Owner" }
        val modeName = policy?.name?.ifBlank { "Busy" } ?: "Busy"
        val statusFact = policy?.dialogue?.approvedFacts?.get("status")?.takeIf { it.isNotBlank() }
        val promptLeave = rawCfg?.promptLeaveMessage ?: true
        val recordMsg = rawCfg?.recordCallerMessage ?: true
        val maxSec = (rawCfg?.maxMessageSec ?: 30).coerceIn(10, 90)

        var hi = rawCfg?.hindiText?.trim().orEmpty()
        var en = rawCfg?.englishText?.trim().orEmpty()

        if (hi.isEmpty() && en.isEmpty()) {
            hi = "नमस्ते, $owner अभी $modeName में व्यस्त हैं और थोड़ी देर में कॉल वापस करेंगे।"
            en = if (statusFact != null) {
                "Hello, $owner is currently $statusFact and will get back to you shortly."
            } else {
                "Hello, $owner is currently busy in $modeName mode and will call you back shortly."
            }
        }

        if (promptLeave && recordMsg) {
            if (hi.isNotEmpty() && !containsLeaveMessageCueHindi(hi)) {
                hi = "${ensureSentenceEnd(hi, '।')} $DEFAULT_LEAVE_MSG_HI"
            }
            if (en.isNotEmpty() && !containsLeaveMessageCueEnglish(en)) {
                en = "${ensureSentenceEnd(en, '.')} $DEFAULT_LEAVE_MSG_EN"
            }
        }

        return ResolvedOfflineVoice(
            policyId = policy?.id?.takeIf { it.isNotBlank() } ?: GLOBAL_KEY,
            policyName = modeName,
            enabled = enabled,
            voiceName = voice,
            hindiText = hi,
            englishText = en,
            recordCallerMessage = recordMsg,
            maxMessageSec = maxSec,
        )
    }

    private fun containsLeaveMessageCueHindi(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("संदेश") || lower.contains("मैसेज") || lower.contains("बीप") || lower.contains("message")
    }

    private fun containsLeaveMessageCueEnglish(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("message") || lower.contains("beep") || lower.contains("voicemail")
    }

    private fun ensureSentenceEnd(text: String, endChar: Char): String {
        val t = text.trim()
        if (t.isEmpty()) return t
        val last = t.last()
        return if (last == '.' || last == '!' || last == '?' || last == '।') t else "$t$endChar"
    }

    internal fun computeContentHash(resolved: ResolvedOfflineVoice): String {
        val payload = "${resolved.voiceName}|${resolved.hindiText}|${resolved.englishText}|${resolved.recordCallerMessage}"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun safeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40).ifEmpty { GLOBAL_KEY }

    fun cacheFileFor(context: Context, resolved: ResolvedOfflineVoice): File {
        val prefix = safeId(resolved.policyId)
        val hash = computeContentHash(resolved)
        return File(cacheDir(context), "${prefix}_${hash}.pcm")
    }

    fun isCached(context: Context, policy: CallPolicy?, identity: VoiceIdentity): Boolean {
        val resolved = resolveEffectiveConfig(policy, identity)
        val f = cacheFileFor(context, resolved)
        return f.isFile && f.length() >= 4800L
    }

    fun cachedDurationSec(context: Context, policy: CallPolicy?, identity: VoiceIdentity): Double? {
        val resolved = resolveEffectiveConfig(policy, identity)
        val f = cacheFileFor(context, resolved)
        if (!f.isFile || f.length() < 4800L) return null
        return (f.length().toDouble() / BYTES_PER_SEC_24K)
    }

    private fun cleanupOldHashesForPolicy(context: Context, policyId: String, keepName: String) {
        val prefix = "${safeId(policyId)}_"
        runCatching {
            cacheDir(context).listFiles()?.forEach { f ->
                if (f.name.startsWith(prefix) && f.name != keepName) {
                    f.delete()
                }
            }
        }
    }

    /**
     * Pre-renders the bilingual (Hindi → English + voicemail beep) greeting into local 24 kHz PCM
     * cache using authentic Gemini natural voice (falls back to on-device Android TTS if Gemini
     * key is missing or unreachable).
     */
    suspend fun preRenderPolicy(
        context: Context,
        policy: CallPolicy?,
        identity: VoiceIdentity,
        forceRegenerate: Boolean = false,
    ): OfflinePreRenderResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val resolved = resolveEffectiveConfig(policy, identity)
        if (!resolved.enabled) {
            return@withContext OfflinePreRenderResult(
                ok = true,
                cached = false,
                durationSec = 0.0,
                sourceLabel = "disabled",
            )
        }
        val targetFile = cacheFileFor(appCtx, resolved)
        if (!forceRegenerate && targetFile.isFile && targetFile.length() >= 4800L) {
            return@withContext OfflinePreRenderResult(
                ok = true,
                cached = true,
                durationSec = targetFile.length().toDouble() / BYTES_PER_SEC_24K,
                sourceLabel = "cached",
            )
        }

        _isRendering.value = true
        try {
            val apiKey = AiSettingsStore.ensureLoaded(appCtx).geminiApiKey.trim()
            val synthFn = geminiSynthesizerOverride ?: { key, txt, voice, lang ->
                GeminiTtsPreviewClient.synthesizeTo24kMonoPcm(key, txt, voice, lang)
            }

            var sourceLabel = "Gemini ${resolved.voiceName}"
            val out = ByteArrayOutputStream()
            out.write(silence24k(250))

            var gotAnySpeech = false
            if (resolved.hindiText.isNotBlank()) {
                val hiPcm = if (apiKey.isNotBlank() || geminiSynthesizerOverride != null) {
                    runCatching { synthFn(apiKey, resolved.hindiText, resolved.voiceName, "Hindi (Devanagari)") }.getOrNull()
                } else {
                    null
                } ?: run {
                    sourceLabel = "Device Offline TTS"
                    synthesizeWithAndroidTts24k(appCtx, resolved.hindiText, Locale("hi", "IN"))
                }
                if (hiPcm != null && hiPcm.isNotEmpty()) {
                    out.write(hiPcm)
                    gotAnySpeech = true
                }
            }

            if (resolved.englishText.isNotBlank()) {
                if (gotAnySpeech) out.write(silence24k(600))
                val enPcm = if (apiKey.isNotBlank() || geminiSynthesizerOverride != null) {
                    runCatching { synthFn(apiKey, resolved.englishText, resolved.voiceName, "Indian English") }.getOrNull()
                } else {
                    null
                } ?: run {
                    if (sourceLabel.startsWith("Gemini")) sourceLabel = "Hybrid TTS"
                    synthesizeWithAndroidTts24k(appCtx, resolved.englishText, Locale("en", "IN"))
                }
                if (enPcm != null && enPcm.isNotEmpty()) {
                    out.write(enPcm)
                    gotAnySpeech = true
                }
            }

            if (!gotAnySpeech) {
                return@withContext OfflinePreRenderResult(
                    ok = false,
                    cached = false,
                    durationSec = 0.0,
                    sourceLabel = "none",
                    error = "Could not synthesize offline greeting (check Gemini API key or Android TTS).",
                )
            }

            if (resolved.recordCallerMessage) {
                out.write(silence24k(350))
                out.write(generateVoicemailBeep24k(freqHz = 880.0, durationMs = 280))
                out.write(silence24k(150))
            }

            val pcm = out.toByteArray()
            val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
            tmp.writeBytes(pcm)
            if (targetFile.exists()) targetFile.delete()
            tmp.renameTo(targetFile)
            cleanupOldHashesForPolicy(appCtx, resolved.policyId, targetFile.name)

            // Also warm shared bilingual closing clip if Gemini key is available and not yet cached
            if (apiKey.isNotBlank() || geminiSynthesizerOverride != null) {
                preRenderClosingIfMissing(appCtx, apiKey, resolved.voiceName, synthFn)
            }

            _cacheRevision.update { it + 1L }
            OfflinePreRenderResult(
                ok = true,
                cached = true,
                durationSec = pcm.size.toDouble() / BYTES_PER_SEC_24K,
                sourceLabel = sourceLabel,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "preRenderPolicy failed: ${t.message}", t)
            OfflinePreRenderResult(
                ok = false,
                cached = false,
                durationSec = 0.0,
                sourceLabel = "error",
                error = t.message ?: "Synthesis failed",
            )
        } finally {
            _isRendering.value = false
        }
    }

    fun preRenderAllPoliciesAsync(context: Context, state: CompiledPolicyState) {
        val appCtx = context.applicationContext
        scope.launch {
            if (state.voiceIdentity.defaultOfflineVoice != null) {
                runCatching { preRenderPolicy(appCtx, null, state.voiceIdentity) }
            }
            state.policies
                .filter { it.enabled && it.routing.action == PolicyRoutingAction.SCREEN_WITH_AI }
                .forEach { policy ->
                    runCatching { preRenderPolicy(appCtx, policy, state.voiceIdentity) }
                }
        }
    }

    fun preRenderPolicyAsync(context: Context, policy: CallPolicy?, identity: VoiceIdentity) {
        val appCtx = context.applicationContext
        scope.launch {
            runCatching { preRenderPolicy(appCtx, policy, identity) }
        }
    }

    /**
     * Loads the cached natural bilingual audio immediately during an offline call (<5 ms, zero network).
     * Falls back to on-device Android TTS (`hi-IN` + `en-IN`) + voicemail beep if not cached yet.
     */
    suspend fun loadOrSynthesizeGreetingPcm24k(
        context: Context,
        policy: CallPolicy?,
        identity: VoiceIdentity,
    ): OfflineGreetingAudio = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val resolved = resolveEffectiveConfig(policy, identity)
        val cachedFile = cacheFileFor(appCtx, resolved)
        if (cachedFile.isFile && cachedFile.length() >= 4800L) {
            val bytes = runCatching { cachedFile.readBytes() }.getOrNull()
            if (bytes != null && bytes.size >= 4800) {
                return@withContext OfflineGreetingAudio(
                    pcm24k = bytes,
                    resolved = resolved,
                    sourceLabel = "Cached Gemini ${resolved.voiceName}",
                )
            }
        }

        val out = ByteArrayOutputStream()
        out.write(silence24k(250))
        var spoke = false
        if (resolved.hindiText.isNotBlank()) {
            synthesizeWithAndroidTts24k(appCtx, resolved.hindiText, Locale("hi", "IN"))?.let {
                out.write(it)
                spoke = true
            }
        }
        if (resolved.englishText.isNotBlank()) {
            if (spoke) out.write(silence24k(600))
            synthesizeWithAndroidTts24k(appCtx, resolved.englishText, Locale("en", "IN"))?.let {
                out.write(it)
                spoke = true
            }
        }
        if (!spoke) {
            out.write(generateVoicemailBeep24k(freqHz = 660.0, durationMs = 200))
            out.write(silence24k(150))
        }
        if (resolved.recordCallerMessage) {
            out.write(silence24k(350))
            out.write(generateVoicemailBeep24k(freqHz = 880.0, durationMs = 280))
            out.write(silence24k(150))
        }
        OfflineGreetingAudio(
            pcm24k = out.toByteArray(),
            resolved = resolved,
            sourceLabel = if (spoke) "On-device Offline TTS" else "Offline Voicemail Tone",
        )
    }

    suspend fun loadOrSynthesizeClosingPcm24k(
        context: Context,
        voiceName: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val file = closingCacheFile(appCtx, voiceName)
        if (file.isFile && file.length() >= 4800L) {
            runCatching { file.readBytes() }.getOrNull()?.let { return@withContext it }
        }
        val out = ByteArrayOutputStream()
        val hi = synthesizeWithAndroidTts24k(appCtx, CLOSING_HI, Locale("hi", "IN"))
        val en = synthesizeWithAndroidTts24k(appCtx, CLOSING_EN, Locale("en", "IN"))
        if (hi != null) out.write(hi)
        if (hi != null && en != null) out.write(silence24k(350))
        if (en != null) out.write(en)
        if (out.size() > 0) {
            out.write(silence24k(200))
            out.toByteArray()
        } else {
            val chime = ByteArrayOutputStream()
            chime.write(generateVoicemailBeep24k(freqHz = 660.0, durationMs = 140))
            chime.write(silence24k(80))
            chime.write(generateVoicemailBeep24k(freqHz = 880.0, durationMs = 180))
            chime.toByteArray()
        }
    }

    private fun closingCacheFile(context: Context, voiceName: String): File =
        File(cacheDir(context), "_closing_${safeId(voiceName)}.pcm")

    private suspend fun preRenderClosingIfMissing(
        context: Context,
        apiKey: String,
        voiceName: String,
        synthFn: suspend (String, String, String, String) -> ByteArray?,
    ) {
        val target = closingCacheFile(context, voiceName)
        if (target.isFile && target.length() >= 4800L) return
        val hi = runCatching { synthFn(apiKey, CLOSING_HI, voiceName, "Hindi (Devanagari)") }.getOrNull()
        val en = runCatching { synthFn(apiKey, CLOSING_EN, voiceName, "Indian English") }.getOrNull()
        if (hi == null && en == null) return
        val out = ByteArrayOutputStream()
        if (hi != null) out.write(hi)
        if (hi != null && en != null) out.write(silence24k(350))
        if (en != null) out.write(en)
        out.write(silence24k(200))
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(out.toByteArray())
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        runCatching {
            previewTrack?.pause()
            previewTrack?.flush()
            previewTrack?.stop()
            previewTrack?.release()
        }
        previewTrack = null
    }

    fun previewGreeting(
        context: Context,
        policy: CallPolicy?,
        identity: VoiceIdentity,
        onStatus: (String) -> Unit = {},
    ) {
        val appCtx = context.applicationContext
        stopPreview()
        previewJob = scope.launch {
            onStatus("Loading offline greeting...")
            val audio = loadOrSynthesizeGreetingPcm24k(appCtx, policy, identity)
            if (audio.pcm24k.isEmpty()) {
                onStatus("No offline audio available")
                return@launch
            }
            onStatus("Playing (${audio.sourceLabel})...")
            play24kPcmLocally(audio.pcm24k)
            onStatus("")
        }
    }

    private fun play24kPcmLocally(pcm24k: ByteArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_24K,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE_24K)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        previewTrack = track
        try {
            track.play()
            var offset = 0
            while (offset < pcm24k.size && previewTrack === track) {
                val n = minOf(4096, pcm24k.size - offset)
                val written = track.write(pcm24k, offset, n, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            Thread.sleep(220L)
        } catch (_: Throwable) {
        } finally {
            runCatching { track.stop(); track.release() }
            if (previewTrack === track) previewTrack = null
        }
    }

    /**
     * Synthesizes speech completely offline on-device using Android TextToSpeech.synthesizeToFile
     * into a temporary WAV file, then decodes & resamples to 24 kHz mono PCM-16.
     */
    private suspend fun synthesizeWithAndroidTts24k(
        context: Context,
        text: String,
        locale: Locale,
    ): ByteArray? {
        if (text.isBlank()) return null
        val initDeferred = CompletableDeferred<Boolean>()
        var ttsRef: TextToSpeech? = null
        val tts = try {
            TextToSpeech(context) { status ->
                if (!initDeferred.isCompleted) initDeferred.complete(status == TextToSpeech.SUCCESS)
            }.also { ttsRef = it }
        } catch (_: Throwable) {
            return null
        }

        val tmpWav = File(context.cacheDir, "callpilot_tts_${System.nanoTime()}.wav")
        return try {
            val ready = withTimeoutOrNull(4_000L) { initDeferred.await() } == true
            if (!ready) return null
            val langRes = tts.setLanguage(locale)
            if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US)
            }
            tts.setSpeechRate(0.94f)
            val done = CompletableDeferred<Boolean>()
            val uttId = "cp_offline_${System.nanoTime()}"
            tts.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == uttId && !done.isCompleted) done.complete(true)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == uttId && !done.isCompleted) done.complete(false)
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == uttId && !done.isCompleted) done.complete(false)
                    }
                },
            )
            val params = Bundle()
            val queued = tts.synthesizeToFile(text.take(400), params, tmpWav, uttId)
            if (queued != TextToSpeech.SUCCESS) return null
            val ok = withTimeoutOrNull(12_000L) { done.await() } == true
            if (!ok || !tmpWav.isFile || tmpWav.length() < 44) return null
            val decoded = GeminiTtsPreviewClient.decodeWavOrRawPcmDetailed(tmpWav.readBytes())
            GeminiTtsPreviewClient.normalizeTo24kMonoPcm(decoded)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { ttsRef?.stop(); ttsRef?.shutdown() }
            runCatching { tmpWav.delete() }
        }
    }

    internal fun silence24k(durationMs: Int): ByteArray {
        val samples = ((SAMPLE_RATE_24K.toLong() * durationMs.coerceAtLeast(0)) / 1000L).toInt()
        return ByteArray(samples * 2)
    }

    internal fun generateVoicemailBeep24k(
        freqHz: Double = 880.0,
        durationMs: Int = 280,
        amplitude: Double = 10_500.0,
    ): ByteArray {
        val totalSamples = ((SAMPLE_RATE_24K.toLong() * durationMs.coerceAtLeast(20)) / 1000L).toInt()
        val fadeSamples = minOf(totalSamples / 6, (SAMPLE_RATE_24K * 15) / 1000)
        val out = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples.coerceAtLeast(1)
                i >= totalSamples - fadeSamples -> (totalSamples - 1 - i).toDouble() / fadeSamples.coerceAtLeast(1)
                else -> 1.0
            }
            val sample = (amplitude * env * sin(2.0 * PI * freqHz * i / SAMPLE_RATE_24K))
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
                .toInt()
            out[i * 2] = (sample and 0xFF).toByte()
            out[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return out
    }
}
