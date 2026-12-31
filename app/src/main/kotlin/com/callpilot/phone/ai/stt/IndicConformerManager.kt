package com.callpilot.phone.ai.stt

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class IndicModelState {
    data object NotInstalled : IndicModelState()
    data class Downloading(
        val fileLabel: String,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : IndicModelState()
    data class Ready(val sizeMb: Int) : IndicModelState()
    data class Error(val message: String) : IndicModelState()
}

data class BilingualOfflineTranscript(
    val text: String,
    val hindiText: String,
    val englishText: String,
    val routeLabel: String,
    val totalMs: Long,
)

/**
 * On-device offline ASR manager powered by `sherpa-onnx` v2.0.3 (`OfflineNemoEncDecCtcModelConfig`):
 * - Hindi: AI4Bharat IndicConformer-HI (`hi/model.int8.onnx` ~188 MB + `tokens.txt`)
 * - English: NeMo FastConformer-EN (`en/model.int8.onnx` ~166 MB + `en/tokens.txt`)
 * Source: https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx
 */
object IndicConformerManager {
    private const val HI_MODEL_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/hi/model.int8.onnx"
    private const val HI_TOKENS_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/tokens.txt"
    private const val EN_MODEL_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/en/model.int8.onnx"
    private const val EN_TOKENS_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/en/tokens.txt"
    private const val MODEL_FILENAME = "model.int8.onnx"
    private const val TOKENS_FILENAME = "tokens.txt"
    private const val MIN_MODEL_BYTES = 50L * 1024 * 1024 // Sanity threshold (>50 MB)
    private const val PAD_PRE_BYTES = 4_800 // 150 ms @ 16 kHz mono PCM-16
    private const val PAD_POST_BYTES = 9_600 // 300 ms @ 16 kHz mono PCM-16

    private val COMMON_HINDI_WORDS = setOf(
        "नमस्ते", "हेलो", "मैं", "मेरा", "मेरी", "कॉल", "फोन", "बात", "वापस",
        "बोल", "रहा", "रही", "हूँ", "हूं", "है", "हैं", "था", "थी", "कृपया",
        "जरूरी", "ज़रूरी", "संदेश", "मैसेज", "बता", "देना", "करना", "कर",
        "को", "का", "की", "के", "से", "में", "पर", "बाद", "अभी", "जल्दी",
    )

    private val COMMON_ENGLISH_WORDS = setOf(
        "hello", "hi", "hey", "this", "is", "calling", "call", "back", "please",
        "message", "urgent", "important", "about", "for", "me", "my", "name",
        "when", "free", "later", "thanks", "thank", "you", "tell", "him", "her",
        "need", "want", "speak", "talk", "today", "tomorrow", "meeting", "work",
    )

    private val _state = MutableStateFlow<IndicModelState>(IndicModelState.NotInstalled)
    val state: StateFlow<IndicModelState> = _state.asStateFlow()

    private val _englishState = MutableStateFlow<IndicModelState>(IndicModelState.NotInstalled)
    val englishState: StateFlow<IndicModelState> = _englishState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val onnxLock = Any()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var englishDownloadJob: Job? = null

    @Volatile
    private var combinedDownloadJob: Job? = null

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var englishRecognizer: OfflineRecognizer? = null

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun modelDir(context: Context): File = File(context.applicationContext.filesDir, "models/indicconformer-hi")

    fun englishModelDir(context: Context): File = File(context.applicationContext.filesDir, "models/indicconformer-en")

    fun isInstalled(context: Context): Boolean = isDirModelReady(modelDir(context))

    fun isEnglishInstalled(context: Context): Boolean = isDirModelReady(englishModelDir(context))

    fun isBothInstalled(context: Context): Boolean = isInstalled(context) && isEnglishInstalled(context)

    fun isAnyInstalled(context: Context): Boolean = isInstalled(context) || isEnglishInstalled(context)

    private fun isDirModelReady(dir: File): Boolean {
        val model = File(dir, MODEL_FILENAME)
        val tokens = File(dir, TOKENS_FILENAME)
        return model.isFile && model.length() >= MIN_MODEL_BYTES && tokens.isFile && tokens.length() > 0
    }

    fun refreshState(context: Context) {
        if (downloadJob?.isActive != true && combinedDownloadJob?.isActive != true) {
            _state.value = if (isInstalled(context)) {
                val mb = (File(modelDir(context), MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                IndicModelState.Ready(mb)
            } else {
                IndicModelState.NotInstalled
            }
        }
        if (englishDownloadJob?.isActive != true && combinedDownloadJob?.isActive != true) {
            _englishState.value = if (isEnglishInstalled(context)) {
                val mb = (File(englishModelDir(context), MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                IndicModelState.Ready(mb)
            } else {
                IndicModelState.NotInstalled
            }
        }
    }

    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        if (downloadJob?.isActive == true || combinedDownloadJob?.isActive == true) return
        downloadJob = scope.launch {
            downloadLanguageModel(
                dir = modelDir(appContext),
                tokensUrl = HI_TOKENS_URL,
                modelUrl = HI_MODEL_URL,
                label = "IndicConformer-HI (188 MB)",
                targetState = _state,
            )
        }
    }

    fun startDownloadEnglish(context: Context) {
        val appContext = context.applicationContext
        if (englishDownloadJob?.isActive == true || combinedDownloadJob?.isActive == true) return
        englishDownloadJob = scope.launch {
            downloadLanguageModel(
                dir = englishModelDir(appContext),
                tokensUrl = EN_TOKENS_URL,
                modelUrl = EN_MODEL_URL,
                label = "IndicConformer-EN (166 MB)",
                targetState = _englishState,
            )
        }
    }

    fun startDownloadBoth(context: Context) {
        val appContext = context.applicationContext
        if (combinedDownloadJob?.isActive == true) return
        downloadJob?.cancel()
        englishDownloadJob?.cancel()
        combinedDownloadJob = scope.launch {
            if (!isInstalled(appContext)) {
                downloadLanguageModel(
                    dir = modelDir(appContext),
                    tokensUrl = HI_TOKENS_URL,
                    modelUrl = HI_MODEL_URL,
                    label = "Hindi STT (188 MB)",
                    targetState = _state,
                )
            } else {
                val mb = (File(modelDir(appContext), MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                _state.value = IndicModelState.Ready(mb)
            }
            if (!isEnglishInstalled(appContext)) {
                downloadLanguageModel(
                    dir = englishModelDir(appContext),
                    tokensUrl = EN_TOKENS_URL,
                    modelUrl = EN_MODEL_URL,
                    label = "English STT (166 MB)",
                    targetState = _englishState,
                )
            } else {
                val mb = (File(englishModelDir(appContext), MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                _englishState.value = IndicModelState.Ready(mb)
            }
        }
    }

    private fun downloadLanguageModel(
        dir: File,
        tokensUrl: String,
        modelUrl: String,
        label: String,
        targetState: MutableStateFlow<IndicModelState>,
    ) {
        dir.mkdirs()
        targetState.value = IndicModelState.Downloading("Starting...", 0L, -1L)
        try {
            downloadFile(tokensUrl, File(dir, TOKENS_FILENAME), "tokens.txt", targetState)
            downloadFile(modelUrl, File(dir, MODEL_FILENAME), label, targetState)
            if (isDirModelReady(dir)) {
                val mb = (File(dir, MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                targetState.value = IndicModelState.Ready(mb)
            } else {
                targetState.value = IndicModelState.Error("Downloaded model file was incomplete")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            targetState.value = IndicModelState.Error(t.message ?: "Download failed")
        }
    }

    fun cancelDownload(context: Context) {
        combinedDownloadJob?.cancel()
        combinedDownloadJob = null
        downloadJob?.cancel()
        downloadJob = null
        cleanupPartFiles(modelDir(context))
        refreshState(context)
    }

    fun cancelDownloadEnglish(context: Context) {
        combinedDownloadJob?.cancel()
        combinedDownloadJob = null
        englishDownloadJob?.cancel()
        englishDownloadJob = null
        cleanupPartFiles(englishModelDir(context))
        refreshState(context)
    }

    fun cancelAllDownloads(context: Context) {
        combinedDownloadJob?.cancel()
        combinedDownloadJob = null
        downloadJob?.cancel()
        downloadJob = null
        englishDownloadJob?.cancel()
        englishDownloadJob = null
        cleanupPartFiles(modelDir(context))
        cleanupPartFiles(englishModelDir(context))
        refreshState(context)
    }

    private fun cleanupPartFiles(dir: File) {
        runCatching { File(dir, "$MODEL_FILENAME.part").delete() }
        runCatching { File(dir, "$TOKENS_FILENAME.part").delete() }
    }

    fun deleteModel(context: Context) {
        cancelDownload(context)
        synchronized(onnxLock) {
            runCatching { recognizer?.release() }
            recognizer = null
        }
        runCatching { modelDir(context).deleteRecursively() }
        _state.value = IndicModelState.NotInstalled
    }

    fun deleteEnglishModel(context: Context) {
        cancelDownloadEnglish(context)
        synchronized(onnxLock) {
            runCatching { englishRecognizer?.release() }
            englishRecognizer = null
        }
        runCatching { englishModelDir(context).deleteRecursively() }
        _englishState.value = IndicModelState.NotInstalled
    }

    fun transcribe(context: Context, pcm16kMono: ByteArray): Pair<String, Long> =
        transcribeInternal(
            pcm16kMono = pcm16kMono,
            isReady = { isInstalled(context) },
            provider = { ensureRecognizer(context) },
        )

    fun transcribeEnglish(context: Context, pcm16kMono: ByteArray): Pair<String, Long> =
        transcribeInternal(
            pcm16kMono = pcm16kMono,
            isReady = { isEnglishInstalled(context) },
            provider = { ensureEnglishRecognizer(context) },
        )

    /**
     * Runs both installed offline IndicConformer models (Hindi + English) on a recorded caller
     * message with SpeechDsp enhancement and selects the cleanest bilingual transcript.
     */
    fun transcribeBilingualOffline(
        context: Context,
        rawPcm16kMono: ByteArray,
    ): BilingualOfflineTranscript {
        val t0 = System.nanoTime()
        if (rawPcm16kMono.size < 4000 || !isAnyInstalled(context)) {
            return BilingualOfflineTranscript(
                text = "",
                hindiText = "",
                englishText = "",
                routeLabel = "Offline STT unavailable",
                totalMs = 0L,
            )
        }
        val dsp = SpeechDsp.ultraDsp(rawPcm16kMono, wienerFloor = 0.18, snrThresh = 11.5)
        val enhanced = SpeechDsp.restorePresence(dsp.pcm)
        val padded = ByteArray(PAD_PRE_BYTES + enhanced.size + PAD_POST_BYTES)
        System.arraycopy(enhanced, 0, padded, PAD_PRE_BYTES, enhanced.size)

        val hiRaw = if (isInstalled(context)) transcribe(context, padded).first else ""
        val enRaw = if (isEnglishInstalled(context)) transcribeEnglish(context, padded).first else ""
        val (chosen, route) = chooseBilingualTranscript(hiRaw, enRaw)
        val totalMs = (System.nanoTime() - t0) / 1_000_000L
        return BilingualOfflineTranscript(
            text = chosen,
            hindiText = hiRaw,
            englishText = enRaw,
            routeLabel = route,
            totalMs = totalMs,
        )
    }

    internal fun chooseBilingualTranscript(
        hindiRaw: String,
        englishRaw: String,
    ): Pair<String, String> {
        val hi = SttHeuristics.cleanHypV5(hindiRaw).trim()
        val en = SttHeuristics.cleanHypV5(englishRaw).trim()
        if (hi.isEmpty() && en.isEmpty()) return "" to "Offline STT"
        if (hi.isEmpty()) return en to "Offline Indic-EN"
        if (en.isEmpty()) return hi to "Offline Indic-HI"

        val hiScore = scoreHindiTranscript(hi)
        val enScore = scoreEnglishTranscript(en)
        return when {
            enScore >= hiScore * 1.45 && enScore >= 2.0 -> en to "Offline Indic-EN"
            hiScore >= enScore * 1.45 && hiScore >= 2.0 -> hi to "Offline Indic-HI"
            enScore >= hiScore -> "$en\n(HI: $hi)" to "Offline Indic HI+EN"
            else -> "$hi\n(EN: $en)" to "Offline Indic HI+EN"
        }
    }

    private fun scoreHindiTranscript(text: String): Double {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return 0.0
        var score = 0.0
        for (w in words) {
            val clean = w.trim('.', ',', '?', '!', '।')
            val devCount = clean.count { it in '\u0900'..'\u097F' }
            if (devCount >= 2) {
                score += 1.0
                if (clean in COMMON_HINDI_WORDS) score += 1.5
            } else if (devCount == 1) {
                score += 0.25
            }
        }
        return score
    }

    private fun scoreEnglishTranscript(text: String): Double {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return 0.0
        var score = 0.0
        for (w in words) {
            val clean = w.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
            if (clean.length >= 2) {
                val hasVowelOrDigit = clean.any { it in "aeiouy0123456789" }
                if (hasVowelOrDigit) {
                    score += 1.0
                    if (clean in COMMON_ENGLISH_WORDS) score += 1.5
                } else {
                    score -= 0.3
                }
            }
        }
        return score.coerceAtLeast(0.0)
    }

    private fun transcribeInternal(
        pcm16kMono: ByteArray,
        isReady: () -> Boolean,
        provider: () -> OfflineRecognizer?,
    ): Pair<String, Long> {
        if (pcm16kMono.size < 4000 || !isReady()) return "" to 0L
        val t0 = System.nanoTime()
        return try {
            synchronized(onnxLock) {
                val rec = provider() ?: return "" to 0L
                val floats = SpeechDsp.pcmToNormalizedFloats(pcm16kMono)
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(floats, SpeechDsp.SAMPLE_RATE)
                    rec.decode(stream)
                    val raw = rec.getResult(stream).text
                    val cleaned = SttHeuristics.cleanHypV5(raw)
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    cleaned to ms
                } finally {
                    stream.release()
                }
            }
        } catch (_: Throwable) {
            "" to ((System.nanoTime() - t0) / 1_000_000L)
        }
    }

    fun release() {
        synchronized(onnxLock) {
            runCatching { recognizer?.release() }
            runCatching { englishRecognizer?.release() }
            recognizer = null
            englishRecognizer = null
        }
    }

    private fun ensureRecognizer(context: Context): OfflineRecognizer? {
        recognizer?.let { return it }
        if (!isInstalled(context)) return null
        return buildNemoCtcRecognizer(modelDir(context)).also { recognizer = it }
    }

    private fun ensureEnglishRecognizer(context: Context): OfflineRecognizer? {
        englishRecognizer?.let { return it }
        if (!isEnglishInstalled(context)) return null
        return buildNemoCtcRecognizer(englishModelDir(context)).also { englishRecognizer = it }
    }

    private fun buildNemoCtcRecognizer(dir: File): OfflineRecognizer {
        val modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(
                model = File(dir, MODEL_FILENAME).absolutePath,
            ),
            tokens = File(dir, TOKENS_FILENAME).absolutePath,
            numThreads = 4,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineRecognizerConfig(
            modelConfig = modelConfig,
            decodingMethod = "greedy_search",
        )
        return OfflineRecognizer(null, config)
    }

    private fun downloadFile(
        url: String,
        target: File,
        label: String,
        targetState: MutableStateFlow<IndicModelState>,
    ) {
        val partFile = File(target.parentFile, "${target.name}.part")
        val request = Request.Builder().url(url).build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} downloading $label")
            }
            val body = resp.body ?: throw IllegalStateException("Empty response for $label")
            val total = body.contentLength()
            targetState.value = IndicModelState.Downloading(label, 0L, total)
            var downloaded = 0L
            var lastEmit = 0L
            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120) {
                            targetState.value = IndicModelState.Downloading(label, downloaded, total)
                            lastEmit = now
                        }
                    }
                    output.fd.sync()
                }
            }
            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                throw IllegalStateException("Failed saving $label")
            }
        }
    }
}
