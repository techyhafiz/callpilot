package com.callpilot.phone.ai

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
}
