package com.callpilot.phone.ai.stt

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streaming WebSocket client for `models/gemini-transcribe-live-1` (`mode="SMART"`, raw `16 kHz`
 * mono PCM-16 with `languageCodes=[]` auto-detect, `100 ms` / `3200 B` paced chunks, `200 ms / 300 ms`
 * silence padding, up to `1,000` `customVocabulary` terms, `SMART` replace-buffer semantics, socket
 * prewarming, transient retry backoff, and `audioStreamEnd: true`).
 */
class GeminiTranscribeClient(
    private val httpClient: OkHttpClient = com.callpilot.phone.ai.AiHttpClients.liveWebSocketClient,
) {
    data class LiveTranscriptionResult(
        val text: String,
        val languageCode: String,
        val elapsedMs: Double,
        val ok: Boolean,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var prewarmedSocket: PrewarmedSocket? = null

    companion object {
        const val TRANSCRIBE_MODEL = "models/gemini-transcribe-live-1"
        const val TRANSCRIBE_MODE = "SMART"
        private const val SOCKET_CLOSED_SENTINEL = "\u0000__WS_CLOSED__"
        private const val MAX_CUSTOM_VOCAB_TERMS = 1_000
        private const val LEAD_SILENCE_BYTES = 6_400 // 200 ms @ 16 kHz
        private const val TRAIL_SILENCE_BYTES = 9_600 // 300 ms @ 16 kHz
        private const val CHUNK_SIZE_BYTES = 3_200 // 100 ms @ 16 kHz
        private const val CHUNK_PACING_MS = 20L
        private const val MIN_AUDIO_BYTES = 640
        private const val RETRY_MIN_DUR_SEC = 0.35
        private const val MAX_RETRY_ATTEMPT = 2
        private const val RETRY_BACKOFF_SHORT_MS = 350L
        private const val RETRY_BACKOFF_DEMAND_MS = 1_200L
        private const val SETUP_TIMEOUT_MS = 5_000L
        private const val LONG_CLAUSE_SEC = 5.5
        private const val LONG_DEADLINE_MIN_MS = 7_500L
        private const val SHORT_DEADLINE_MS = 6_000L
        private const val DEADLINE_DUR_SCALE = 1.15
        private const val DEADLINE_EXTRA_SEC = 3.5
        private const val POLL_WAIT_ANY_MS = 350L
        private const val POLL_WAIT_INIT_MS = 3_000L
        private const val MIN_POLL_WAIT_MS = 50L
        private const val MS_PER_SEC = 1_000.0
        private const val NS_TO_MS = 1_000_000.0
        private const val WS_NORMAL_CLOSE = 1000

        internal fun buildSetupFrame(
            customVocabulary: List<String>,
            mode: String = TRANSCRIBE_MODE,
        ): JSONObject {
            val vocabArr = JSONArray()
            customVocabulary.take(MAX_CUSTOM_VOCAB_TERMS).forEach { vocabArr.put(it) }
            return JSONObject().put(
                "setup",
                JSONObject()
                    .put("model", TRANSCRIBE_MODEL)
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
                    .put(
                        "inputAudioTranscription",
                        JSONObject()
                            .put("mode", mode)
                            .put("languageCodes", JSONArray())
                            .put("customVocabulary", vocabArr),
                    ),
            )
        }

        internal fun resolveTranscript(
            finalParts: List<String>,
            lastInterim: String,
            mode: String = TRANSCRIBE_MODE,
        ): String {
            if (mode.equals("SMART", ignoreCase = true)) {
                return finalParts.lastOrNull { it.isNotBlank() }?.trim() ?: lastInterim.trim()
            }
            return finalParts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").trim()
                .ifEmpty { lastInterim.trim() }
        }
    }

    private data class PrewarmedSocket(
        val ws: WebSocket,
        val queue: LinkedBlockingQueue<String>,
        val setupReady: CompletableDeferred<Boolean>,
        val failed: CompletableDeferred<String>,
        val closed: CompletableDeferred<Boolean>,
        val cacheSignature: String,
        @Volatile var failureReason: String? = null,
    )

    internal fun buildSignature(apiKey: String, customVocabulary: List<String>): String =
        "$apiKey|${customVocabulary.joinToString("\u0001")}"

    suspend fun transcribe(
        pcm16kMono: ByteArray,
        apiKey: String,
        customVocabulary: List<String> = emptyList(),
        prewarmNext: Boolean = true,
    ): LiveTranscriptionResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return LiveTranscriptionResult("", "", 0.0, false, "Missing Gemini API key")
        }
        if (pcm16kMono.size < MIN_AUDIO_BYTES) {
            return LiveTranscriptionResult("", "", 0.0, true, null)
        }

        val durSec = pcm16kMono.size / (SpeechDsp.SAMPLE_RATE * 2.0)
        val padded = ByteArray(LEAD_SILENCE_BYTES + pcm16kMono.size + TRAIL_SILENCE_BYTES)
        System.arraycopy(pcm16kMono, 0, padded, LEAD_SILENCE_BYTES, pcm16kMono.size)

        var lastError: String? = null
        var result: LiveTranscriptionResult? = null
        for (attempt in 0..MAX_RETRY_ATTEMPT) {
            val attemptOutcome = runCatching {
                executeTranscribeAttempt(
                    padded = padded,
                    durSec = durSec,
                    cleanKey = cleanKey,
                    customVocabulary = customVocabulary,
                    prewarmNext = prewarmNext,
                    attempt = attempt,
                )
            }
            val candidate = attemptOutcome.getOrNull()
            if (candidate != null) {
                result = candidate
                break
            }
            val err = attemptOutcome.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = err?.let { it.message ?: it.javaClass.simpleName }
            when (attempt) {
                0 -> delay(RETRY_BACKOFF_SHORT_MS)
                1 -> delay(RETRY_BACKOFF_DEMAND_MS)
            }
        }
        return result ?: LiveTranscriptionResult("", "", 0.0, false, lastError)
    }

    private suspend fun executeTranscribeAttempt(
        padded: ByteArray,
        durSec: Double,
        cleanKey: String,
        customVocabulary: List<String>,
        prewarmNext: Boolean,
        attempt: Int,
    ): LiveTranscriptionResult? {
        val t0 = System.nanoTime()
        var sock: PrewarmedSocket? = null
        try {
            sock = takeOrConnect(cleanKey, customVocabulary)
            val ready = withTimeoutOrNull(SETUP_TIMEOUT_MS) { sock.setupReady.await() } ?: false
            if (!ready || sock.failed.isCompleted) {
                error(sock.failureReason ?: "Gemini setup timed out")
            }
            if (prewarmNext && attempt == 0) {
                prewarm(cleanKey, customVocabulary)
            }

            streamPcmChunks(sock.ws, padded)
            val (txt, lang) = collectTranscript(sock, durSec)
            runCatching { sock.ws.close(WS_NORMAL_CLOSE, "done") }
            if (txt.isEmpty() && attempt == 0 && durSec >= RETRY_MIN_DUR_SEC) {
                return null
            }
            val ms = (System.nanoTime() - t0) / NS_TO_MS
            runCatching { Log.i("PhonexaLatency", "transcribe_ms=${ms.toLong()} len=${txt.length}") }
            return LiveTranscriptionResult(text = txt, languageCode = lang, elapsedMs = ms, ok = true)
        } catch (t: Throwable) {
            runCatching { sock?.ws?.cancel() }
            throw t
        }
    }

    private suspend fun streamPcmChunks(ws: WebSocket, padded: ByteArray) {
        var off = 0
        while (off < padded.size) {
            val len = minOf(CHUNK_SIZE_BYTES, padded.size - off)
            val chunkB64 = Base64.encodeToString(padded, off, len, Base64.NO_WRAP)
            ws.send("""{"realtimeInput":{"audio":{"data":"$chunkB64","mimeType":"audio/pcm;rate=16000"}}}""")
            off += len
            if (off < padded.size) {
                delay(CHUNK_PACING_MS)
            }
        }
        ws.send("""{"realtimeInput":{"audioStreamEnd":true}}""")
    }

    private suspend fun collectTranscript(
        sock: PrewarmedSocket,
        durSec: Double,
    ): Pair<String, String> {
        val parts = mutableListOf<String>()
        var lastInterim = ""
        val langs = mutableListOf<String>()
        var gotAny = false
        val totalDeadlineMs = if (durSec >= LONG_CLAUSE_SEC) {
            maxOf(LONG_DEADLINE_MIN_MS, ((durSec * DEADLINE_DUR_SCALE + DEADLINE_EXTRA_SEC) * MS_PER_SEC).toLong())
        } else {
            SHORT_DEADLINE_MS
        }
        val deadline = System.currentTimeMillis() + totalDeadlineMs

        while (System.currentTimeMillis() < deadline &&
            !sock.failed.isCompleted &&
            (!sock.closed.isCompleted || sock.queue.isNotEmpty())
        ) {
            val waitMs = minOf(
                if (gotAny || lastInterim.isNotBlank()) POLL_WAIT_ANY_MS else POLL_WAIT_INIT_MS,
                maxOf(MIN_POLL_WAIT_MS, deadline - System.currentTimeMillis()),
            )
            val raw = kotlinx.coroutines.withContext(Dispatchers.IO) {
                sock.queue.poll(waitMs, TimeUnit.MILLISECONDS)
            } ?: break
            if (raw == SOCKET_CLOSED_SENTINEL) {
                if (sock.queue.isEmpty()) break else continue
            }

            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val sc = obj.optJSONObject("serverContent") ?: continue
            sc.optJSONObject("interimInputTranscription")
                ?.optString("text", "")
                ?.takeIf { it.isNotBlank() }
                ?.let { lastInterim = it }
            val it = sc.optJSONObject("inputTranscription")
            if (it != null) {
                val lc = it.optString("languageCode", "")
                if (lc.isNotBlank()) langs.add(lc)
                val t = it.optString("text", "")
                if (t.isNotBlank()) {
                    parts.add(t)
                    gotAny = true
                }
            }
            val turnComplete = sc.optBoolean("turnComplete", false) ||
                sc.optBoolean("generationComplete", false)
            if (turnComplete && (gotAny || lastInterim.isNotBlank())) {
                break
            }
        }
        return resolveTranscript(parts, lastInterim, TRANSCRIBE_MODE) to langs.lastOrNull().orEmpty()
    }

    fun closePrewarmed() {
        val p = prewarmedSocket
        prewarmedSocket = null
        runCatching { p?.ws?.cancel() }
    }

    fun prewarm(apiKey: String, customVocabulary: List<String> = emptyList()) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        val sig = buildSignature(clean, customVocabulary)
        val existing = prewarmedSocket
        if (existing != null &&
            !existing.failed.isCompleted &&
            !existing.closed.isCompleted &&
            existing.cacheSignature == sig
        ) {
            return
        }
        prewarmedSocket = null
        runCatching { existing?.ws?.cancel() }
        prewarmedSocket = connectNew(clean, customVocabulary)
    }

    private fun takeOrConnect(apiKey: String, customVocabulary: List<String>): PrewarmedSocket {
        val sig = buildSignature(apiKey, customVocabulary)
        val existing = prewarmedSocket
        prewarmedSocket = null
        return if (existing != null &&
            !existing.failed.isCompleted &&
            !existing.closed.isCompleted &&
            existing.cacheSignature == sig
        ) {
            existing
        } else {
            runCatching { existing?.ws?.cancel() }
            connectNew(apiKey, customVocabulary)
        }
    }

    private fun connectNew(apiKey: String, customVocabulary: List<String>): PrewarmedSocket {
        val queue = LinkedBlockingQueue<String>()
        val setupReady = CompletableDeferred<Boolean>()
        val failed = CompletableDeferred<String>()
        val closed = CompletableDeferred<Boolean>()
        val signature = buildSignature(apiKey, customVocabulary)
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage." +
            "v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val req = Request.Builder().url(url).build()

        lateinit var sockRef: PrewarmedSocket
        val ws = httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildSetupFrame(customVocabulary).toString())
                }

                private fun handleRawMessage(raw: String) {
                    if (!setupReady.isCompleted) {
                        val hasComplete = runCatching { JSONObject(raw).has("setupComplete") }.getOrDefault(false)
                        if (hasComplete) {
                            setupReady.complete(true)
                            return
                        }
                    }
                    queue.offer(raw)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleRawMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleRawMessage(bytes.utf8())
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val msg = t.message ?: "WS failure"
                    sockRef.failureReason = msg
                    failed.complete(msg)
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }
            },
        )
        sockRef = PrewarmedSocket(ws, queue, setupReady, failed, closed, signature)
        return sockRef
    }
}
