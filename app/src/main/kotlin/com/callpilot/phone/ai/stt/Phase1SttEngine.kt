package com.callpilot.phone.ai.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates the Phase 1 STT architecture (`ANDROID_AI_CALL_DOCS.md`):
 *  1. Primary Ear (`models/gemini-transcribe-live-1`, `SMART` mode, raw `16 kHz` PCM without DSP)
 *  2. Lazy On-Device DSP (`ultraDsp` + `restorePresence`) evaluated ONLY for optional fallback engines
 *  3. Optional IndicConformer-HI (`188 MB`, live toggleable ON/OFF)
 *  4. Rescue & Verification Ear (`Groq whisper-large-v3`, live toggleable ON/OFF)
 *  5. Sensitive Bank/OTP Slot Verification Guard (`slotFlags`)
 */
class Phase1SttEngine(
    private val geminiClient: GeminiTranscribeClient = GeminiTranscribeClient(),
    private val groqClient: GroqWhisperClient = GroqWhisperClient(),
) {
    private companion object {
        const val INDIC_PAD_PRE_BYTES = 4_800
        const val INDIC_PAD_POST_BYTES = 9_600
        const val NS_PER_MS = 1_000_000L
    }

    private data class IndicResultArgs(
        val indicClean: String,
        val liveClean: String,
        val enhanced: ByteArray,
        val groqApiKey: String,
        val useGroqRescue: Boolean,
        val durSec: Double,
        val contactNamesLower: Set<String>,
        val customVocabulary: List<String>,
        val snrDb: Double,
        val elapsedMs: Long,
    )

    data class SttTurnResult(
        val finalText: String,
        val primaryLiveText: String,
        val rescueText: String,
        val indicText: String,
        val routeLabel: String,
        val slotFlags: List<String>,
        val snrDb: Double,
        val totalMs: Long,
        val languageHint: String,
        val error: String? = null,
    )

    suspend fun transcribeTurn(
        context: Context,
        rawPcm16kMono: ByteArray,
        geminiApiKey: String,
        groqApiKey: String,
        useGroqRescue: Boolean,
        useIndicHindi: Boolean,
        customVocabulary: List<String> = emptyList(),
    ): SttTurnResult = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val contactNamesLower = customVocabulary
            .flatMap { it.lowercase().split(Regex("""\s+""")) }
            .filter { it.isNotBlank() }
            .toSet()

        var dspComputed = false
        val dsp by lazy {
            dspComputed = true
            SpeechDsp.ultraDsp(rawPcm16kMono, wienerFloor = 0.18, snrThresh = 11.5)
        }
        val enhanced by lazy { SpeechDsp.restorePresence(dsp.pcm) }
        fun resolveSnrDb(): Double = if (dspComputed) dsp.snrDb else SpeechDsp.estimateSnrDb(rawPcm16kMono)
        val durSec = rawPcm16kMono.size / (SpeechDsp.SAMPLE_RATE * 2.0)

        // 1. Primary Ear (Gemini Transcribe Live 1 SMART on raw 16 kHz PCM; zero pre-Gemini DSP)
        val liveRes = geminiClient.transcribe(
            pcm16kMono = rawPcm16kMono,
            apiKey = geminiApiKey,
            customVocabulary = customVocabulary,
            prewarmNext = true,
        )
        val liveClean = SttHeuristics.cleanHypV5(liveRes.text)

        // 2. Optional Hindi Boost (IndicConformer-HI) if enabled + installed + Hindi suspected
        var indicClean = ""
        if (useIndicHindi && IndicConformerManager.isInstalled(context) &&
            (SttHeuristics.isHindiSuspected(liveClean) || liveClean.isEmpty())
        ) {
            val padded = ByteArray(INDIC_PAD_PRE_BYTES + enhanced.size + INDIC_PAD_POST_BYTES)
            System.arraycopy(enhanced, 0, padded, INDIC_PAD_PRE_BYTES, enhanced.size)
            val (indicTxt, _) = IndicConformerManager.transcribe(context, padded)
            indicClean = SttHeuristics.cleanHypV5(indicTxt)
            val pureDevanagari = SttHeuristics.isPureDevanagariHindi(indicClean) ||
                (liveClean.isEmpty() && indicClean.isNotBlank())
            if (pureDevanagari) {
                return@withContext buildIndicResult(
                    IndicResultArgs(
                        indicClean = indicClean,
                        liveClean = liveClean,
                        enhanced = enhanced,
                        groqApiKey = groqApiKey,
                        useGroqRescue = useGroqRescue,
                        durSec = durSec,
                        contactNamesLower = contactNamesLower,
                        customVocabulary = customVocabulary,
                        snrDb = resolveSnrDb(),
                        elapsedMs = (System.nanoTime() - t0) / NS_PER_MS,
                    ),
                )
            }
        }

        val langHint = SttHeuristics.languageHint(liveClean, durSec, indicClean)

        // 3. Rescue & Verification Ear (Groq Whisper Large-v3) when toggled ON and triggered
        var groqClean = ""
        val needGroq = useGroqRescue &&
            groqApiKey.isNotBlank() &&
            SttHeuristics.shouldTriggerGroqRescue(liveClean, durSec, contactNamesLower)

        var chosen = liveClean
        var routeLabel = if (liveRes.ok) "Gemini Live" else "Offline/Error"

        if (needGroq) {
            val gRes = groqClient.transcribe(
                enhanced,
                groqApiKey,
                languageHint = langHint,
                customVocabulary = customVocabulary,
            )
            groqClean = SttHeuristics.cleanHypV5(gRes.text)
            if (groqClean.isNotBlank() && !SttHeuristics.isBadWhisperV5(groqClean)) {
                val goodPureHindiLive = SttHeuristics.isPureDevanagariHindi(liveClean, minRatio = 0.85) &&
                    !SttHeuristics.hasUrduOrArabic(liveClean)
                if (!goodPureHindiLive) {
                    chosen = groqClean
                    routeLabel = "Groq Rescue"
                }
            }
        }

        if (chosen.isEmpty() && indicClean.isNotBlank()) {
            chosen = indicClean
            routeLabel = "Indic-HI"
        }

        val slotFlags = SttHeuristics.computeSlotFlags(
            hypothesis = chosen,
            witnesses = listOfNotNull(
                liveClean.takeIf { it != chosen },
                groqClean.takeIf { it != chosen },
                indicClean.takeIf { it != chosen },
            ),
            contactNamesLower = contactNamesLower,
        )

        SttTurnResult(
            finalText = chosen,
            primaryLiveText = liveClean,
            rescueText = groqClean,
            indicText = indicClean,
            routeLabel = routeLabel,
            slotFlags = slotFlags,
            snrDb = resolveSnrDb(),
            totalMs = (System.nanoTime() - t0) / 1_000_000L,
            languageHint = langHint,
            error = if (chosen.isEmpty()) liveRes.error else null,
        )
    }

    fun shouldRunSecondReview(
        interimLiveText: String,
        durSec: Double,
        useGroqRescue: Boolean,
        hasGroqKey: Boolean,
        useIndicHindi: Boolean,
        indicInstalled: Boolean,
        customVocabulary: List<String> = emptyList(),
    ): Boolean {
        val contactNamesLower = customVocabulary
            .flatMap { it.lowercase().split(Regex("""\s+""")) }
            .filter { it.isNotBlank() }
            .toSet()
        val cleaned = SttHeuristics.cleanHypV5(interimLiveText)
        val needGroq = useGroqRescue && hasGroqKey &&
            SttHeuristics.shouldTriggerGroqRescue(cleaned, durSec, contactNamesLower)
        val needIndic = useIndicHindi && indicInstalled &&
            (SttHeuristics.isHindiSuspected(cleaned) || cleaned.isEmpty())
        return needGroq || needIndic
    }

    suspend fun runFastSecondReview(
        context: Context,
        rawPcm16kMono: ByteArray,
        interimLiveText: String,
        groqApiKey: String,
        useGroqRescue: Boolean,
        useIndicHindi: Boolean,
        customVocabulary: List<String> = emptyList(),
        preferTurbo: Boolean = true,
    ): SttTurnResult = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val contactNamesLower = customVocabulary
            .flatMap { it.lowercase().split(Regex("""\s+""")) }
            .filter { it.isNotBlank() }
            .toSet()

        val dsp = SpeechDsp.ultraDsp(rawPcm16kMono, wienerFloor = 0.18, snrThresh = 11.5)
        val enhanced by lazy { SpeechDsp.restorePresence(dsp.pcm) }
        val durSec = rawPcm16kMono.size / (SpeechDsp.SAMPLE_RATE * 2.0)
        val liveClean = SttHeuristics.cleanHypV5(interimLiveText)

        var indicClean = ""
        if (useIndicHindi && IndicConformerManager.isInstalled(context) &&
            (SttHeuristics.isHindiSuspected(liveClean) || liveClean.isEmpty())
        ) {
            val padded = ByteArray(4800 + enhanced.size + 9600)
            System.arraycopy(enhanced, 0, padded, 4800, enhanced.size)
            val (indicTxt, _) = IndicConformerManager.transcribe(context, padded)
            indicClean = SttHeuristics.cleanHypV5(indicTxt)
        }

        val langHint = if (liveClean.isBlank() && indicClean.isBlank()) {
            "" // Let Whisper auto-detect English/Hindi/Hinglish when no prior transcript exists
        } else {
            SttHeuristics.languageHint(liveClean, durSec, indicClean)
        }
        var groqClean = ""
        if (useGroqRescue && groqApiKey.isNotBlank() &&
            SttHeuristics.shouldTriggerGroqRescue(liveClean, durSec, contactNamesLower)
        ) {
            val gRes = groqClient.transcribe(
                enhanced,
                groqApiKey,
                languageHint = langHint,
                customVocabulary = customVocabulary,
                preferTurbo = preferTurbo,
            )
            val cleanedGroq = SttHeuristics.cleanHypV5(gRes.text)
            if (cleanedGroq.isNotBlank() && !SttHeuristics.isBadWhisperV5(cleanedGroq)) {
                groqClean = cleanedGroq
            }
        }

        var chosen = liveClean
        var routeLabel = "Gemini Live"

        if (SttHeuristics.isPureDevanagariHindi(indicClean) ||
            (liveClean.isEmpty() && groqClean.isEmpty() && indicClean.isNotBlank())
        ) {
            chosen = indicClean
            routeLabel = "Indic-HI"
        } else if (groqClean.isNotBlank()) {
            val goodPureHindiLive = SttHeuristics.isPureDevanagariHindi(liveClean, minRatio = 0.85) &&
                !SttHeuristics.hasUrduOrArabic(liveClean)
            if (!goodPureHindiLive) {
                chosen = groqClean
                routeLabel = "Groq Rescue"
            }
        }

        val slotFlags = SttHeuristics.computeSlotFlags(
            hypothesis = chosen,
            witnesses = listOfNotNull(
                liveClean.takeIf { it != chosen },
                groqClean.takeIf { it != chosen },
                indicClean.takeIf { it != chosen },
            ),
            contactNamesLower = contactNamesLower,
        )

        SttTurnResult(
            finalText = chosen,
            primaryLiveText = liveClean,
            rescueText = groqClean,
            indicText = indicClean,
            routeLabel = routeLabel,
            slotFlags = slotFlags,
            snrDb = dsp.snrDb,
            totalMs = (System.nanoTime() - t0) / 1_000_000L,
            languageHint = langHint,
        )
    }

    private suspend fun buildIndicResult(args: IndicResultArgs): SttTurnResult {
        var groqTxt = ""
        val runGroq = args.useGroqRescue &&
            args.groqApiKey.isNotBlank() &&
            SttHeuristics.shouldTriggerGroqRescue(args.indicClean, args.durSec, args.contactNamesLower)
        if (runGroq) {
            val gRes = groqClient.transcribe(
                args.enhanced,
                args.groqApiKey,
                languageHint = "hi",
                customVocabulary = args.customVocabulary,
            )
            groqTxt = gRes.text
        }
        val witnesses = listOfNotNull(args.liveClean, groqTxt.takeIf { it.isNotEmpty() })
        val slots = SttHeuristics.computeSlotFlags(args.indicClean, witnesses, args.contactNamesLower)
        return SttTurnResult(
            finalText = args.indicClean,
            primaryLiveText = args.liveClean,
            rescueText = groqTxt,
            indicText = args.indicClean,
            routeLabel = "Indic-HI",
            slotFlags = slots,
            snrDb = args.snrDb,
            totalMs = args.elapsedMs,
            languageHint = "hi",
        )
    }

    fun prewarm(geminiApiKey: String, customVocabulary: List<String> = emptyList()) {
        geminiClient.prewarm(geminiApiKey, customVocabulary)
    }

    fun close() {
        geminiClient.closePrewarmed()
    }
}
