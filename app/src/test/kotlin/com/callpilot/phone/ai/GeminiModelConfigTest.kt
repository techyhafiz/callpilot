package com.callpilot.phone.ai

import com.callpilot.phone.ai.stt.GeminiTranscribeClient
import com.callpilot.phone.ai.stt.SpeechDsp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiModelConfigTest {

    @Test
    fun restModelOrderUsesBenchmarkedFreeTierModelsWithoutDeprecatedFallbacks() {
        assertEquals(
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-4-hydrogen",
                "gemini-3.1-flash-lite",
            ),
            AiCommandAndSummaryClient.MODEL_ORDER,
        )
        assertFalse(AiCommandAndSummaryClient.MODEL_ORDER.contains("gemini-2.5-flash"))
        assertFalse(AiCommandAndSummaryClient.MODEL_ORDER.contains("gemini-3.6-flash"))
    }

    @Test
    fun extractCandidateTextSkipsThoughtPartsAndJoinsJsonPayload() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {"text": "internal reasoning", "thought": true},
                      {"text": "{\"reply\": \"Done, Sir.\"}"},
                      {"text": " ", "thought": false}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        assertEquals("""{"reply": "Done, Sir."}""", AiCommandAndSummaryClient.extractCandidateText(raw))

        val onlyThought = """
            {"candidates":[{"content":{"parts":[{"text":"thinking only","thought":true}]}}]}
        """.trimIndent()
        assertNull(AiCommandAndSummaryClient.extractCandidateText(onlyThought))
    }

    @Test
    fun liveVoiceConfigUsesLive1PrimaryWithGemini4FailoverAndCooldownLifecycle() {
        assertEquals(
            listOf("models/gemini-live-1", "models/gemini-4-live"),
            GeminiLiveVoiceClient.LIVE_MODEL_ORDER,
        )

        assertTrue(GeminiLiveVoiceClient.isQuotaOrUnavailableError(1011, "You exceeded your current quota"))
        assertTrue(GeminiLiveVoiceClient.isQuotaOrUnavailableError(1008, "policy"))
        assertTrue(GeminiLiveVoiceClient.isQuotaOrUnavailableError(429, "Rate limit exceeded"))
        assertTrue(GeminiLiveVoiceClient.isQuotaOrUnavailableError(null, "RESOURCE_EXHAUSTED"))
        assertTrue(GeminiLiveVoiceClient.isQuotaOrUnavailableError(null, "unsupported model"))
        assertFalse(GeminiLiveVoiceClient.isQuotaOrUnavailableError(1000, "session ended"))
        assertFalse(GeminiLiveVoiceClient.isQuotaOrUnavailableError(null, "EOF"))

        val client = GeminiLiveVoiceClient()
        assertEquals(GeminiLiveVoiceClient.PRIMARY_MODEL, client.resolveInitialModel("key-A", 1_000L))
        assertFalse(client.recordPrimaryFailureAndFallback(1000, "session ended", 1_000L))
        assertEquals(GeminiLiveVoiceClient.PRIMARY_MODEL, client.activeModel)

        assertTrue(client.recordPrimaryFailureAndFallback(1011, "quota exceeded", 1_000L))
        assertEquals(GeminiLiveVoiceClient.FALLBACK_MODEL, client.activeModel)
        assertEquals(
            GeminiLiveVoiceClient.FALLBACK_MODEL,
            client.buildSetupFrame(resumeHandle = null).getJSONObject("setup").getString("model"),
        )
        assertEquals(GeminiLiveVoiceClient.FALLBACK_MODEL, client.resolveInitialModel("key-A", 2_000L))
        assertEquals(
            GeminiLiveVoiceClient.PRIMARY_MODEL,
            client.resolveInitialModel("key-A", 1_000L + GeminiLiveVoiceClient.PRIMARY_QUOTA_COOLDOWN_MS),
        )

        // Switching to a different API key clears primary cooldown immediately.
        assertTrue(client.resolveInitialModel("key-B", 2_000L) == GeminiLiveVoiceClient.PRIMARY_MODEL)
    }

    @Test
    fun ttsPreviewConfigUsesGemini4LiveAndDropsShuttingDown25PreviewTts() {
        assertEquals("models/gemini-4-live", GeminiTtsPreviewClient.LIVE_WS_MODEL)
        assertEquals(
            listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
            GeminiTtsPreviewClient.INTERACTIONS_TTS_MODELS,
        )
        assertEquals(
            listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
            GeminiTtsPreviewClient.GENERATE_CONTENT_TTS_MODELS,
        )
        assertFalse(
            GeminiTtsPreviewClient.GENERATE_CONTENT_TTS_MODELS.contains("gemini-2.5-flash-preview-tts"),
        )
    }

    @Test
    fun ttsInteractionsRequestBodyUsesUserInputWrapperAndAudioL16() {
        val req = JSONObject(
            GeminiTtsPreviewClient.buildInteractionsRequestBody(
                model = "gemini-3.8-flash-lite-tts",
                text = "Namaste from CallPilot.",
                voiceName = "Charon",
            ),
        )
        assertEquals("gemini-3.8-flash-lite-tts", req.getString("model"))
        assertEquals("audio", req.getJSONObject("response_format").getString("type"))
        assertEquals("audio/l16", req.getJSONObject("response_format").getString("mime_type"))
        val input = req.getJSONArray("input")
        assertEquals(1, input.length())
        assertEquals("user_input", input.getJSONObject(0).getString("type"))
        val content = input.getJSONObject(0).getJSONArray("content")
        assertEquals("Namaste from CallPilot.", content.getJSONObject(0).getString("text"))
        assertEquals(
            "Charon",
            req.getJSONObject("generation_config").getJSONArray("speech_config").getJSONObject(0).getString("voice"),
        )
    }

    @Test
    fun transcribeLive1SetupUsesSmartModeAutoLangAndReplaceBufferSemantics() {
        assertEquals("models/gemini-transcribe-live-1", GeminiTranscribeClient.TRANSCRIBE_MODEL)
        assertEquals("SMART", GeminiTranscribeClient.TRANSCRIBE_MODE)

        val bigVocab = (1..1_050).map { "Term$it" }
        val setup = GeminiTranscribeClient.buildSetupFrame(bigVocab).getJSONObject("setup")
        assertEquals("models/gemini-transcribe-live-1", setup.getString("model"))
        val modal = setup.getJSONObject("generationConfig").getJSONArray("responseModalities")
        assertEquals("TEXT", modal.getString(0))

        val transCfg = setup.getJSONObject("inputAudioTranscription")
        assertEquals("SMART", transCfg.getString("mode"))
        assertEquals(0, transCfg.getJSONArray("languageCodes").length())
        assertEquals(1_000, transCfg.getJSONArray("customVocabulary").length())

        // SMART mode replaces cumulative buffer (uses last non-blank final) rather than concatenating.
        assertEquals(
            "Hello world from CallPilot.",
            GeminiTranscribeClient.resolveTranscript(
                finalParts = listOf("Hello", "Hello world", "Hello world from CallPilot."),
                lastInterim = "Hello world",
                mode = "SMART",
            ),
        )
        assertEquals(
            "Interim fallback",
            GeminiTranscribeClient.resolveTranscript(
                finalParts = emptyList(),
                lastInterim = "  Interim fallback  ",
                mode = "SMART",
            ),
        )
        assertEquals(
            "Part one Part two",
            GeminiTranscribeClient.resolveTranscript(
                finalParts = listOf("Part one", "Part two"),
                lastInterim = "",
                mode = "VERBATIM",
            ),
        )
    }

    @Test
    fun estimateSnrDbHandlesShortAndActivePcmWithoutDspOverhead() {
        assertEquals(20.0, SpeechDsp.estimateSnrDb(ByteArray(32)), 0.001)

        // Mix quiet floor frames and active speech frames so p85 >> p15.
        val quiet = ByteArray(16_000 * 2 / 4) // 250 ms near-zero floor
        val active = ByteArray(16_000 * 2) // 1 s high-energy wave
        for (i in 0 until active.size / 2) {
            val v: Short = if ((i / 16) % 2 == 0) 6000 else -6000
            active[i * 2] = (v.toInt() and 0xFF).toByte()
            active[i * 2 + 1] = ((v.toInt() shr 8) and 0xFF).toByte()
        }
        val combined = quiet + active
        val snr = SpeechDsp.estimateSnrDb(combined)
        assertTrue("Expected positive SNR for speech above silence, got $snr", snr > 20.0)
    }
}
