package com.callpilot.phone.ai.mcp

import android.app.Application
import android.provider.CallLog.Calls
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiTranscriptEntry
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.TranscriptSpeaker
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.extensions.config
import com.callpilot.phone.models.RecentCall
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.fossify.commons.extensions.baseConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local loopback Android Phone Server running REAL CallPilot Kotlin code (`McpCommandExecutor`,
 * `CallPolicyStore`, `PolicyEvaluator`, `McpCloudClient`, `AiVaultStore`, `AiSettingsStore`)
 * for the 50-scenario end-to-end MCP stress test.
 *
 * Skips instantaneously during normal unit test runs unless `-Dcallpilot.mcp.harness.port=<port>` is set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalMcpPhoneHarnessTest {

    @Test
    fun runLocalMcpPhoneHarnessIfRequested() {
        val port = (System.getProperty("callpilot.mcp.harness.port")
            ?: System.getenv("CALLPILOT_MCP_HARNESS_PORT"))?.toIntOrNull() ?: return
        val workerUrl = System.getProperty("callpilot.mcp.worker.url")
            ?: System.getenv("CALLPILOT_MCP_WORKER_URL")
            ?: "http://127.0.0.1:8788"
        val deviceToken = System.getProperty("callpilot.mcp.device.token")
            ?: System.getenv("CALLPILOT_MCP_DEVICE_TOKEN")
            ?: "cpdev_local_harness_token"
        val app = ApplicationProvider.getApplicationContext<Application>()

        val contacts = CopyOnWriteArrayList<DeviceContactEntry>()
        val blockedNumbers = mutableSetOf<String>()
        val placedCalls = CopyOnWriteArrayList<JSONObject>()
        val callLogs = CopyOnWriteArrayList<RecentCall>()
        val fcmReceivedCount = AtomicInteger(0)
        val shutdownLatch = CountDownLatch(1)

        fun seedColdPhoneState(customNowMs: Long = System.currentTimeMillis()) {
            CallPolicyStore.resetForTests(app)
            McpCloudConfigStore.resetForTests(app)
            app.getSharedPreferences("phonexa_ai_vault", Application.MODE_PRIVATE).edit().clear().commit()
            app.getSharedPreferences("phonexa_ai_prefs", Application.MODE_PRIVATE).edit().clear().commit()
            app.config.jarvisAutoAnswerUnknownCalls = false
            app.config.silentAiCallsByDefault = false
            app.config.block140Telemarketers = false
            app.baseConfig.blockUnknownNumbers = false
            app.baseConfig.blockHiddenNumbers = false
            for (slot in 2..9) {
                com.callpilot.phone.ai.JarvisAgentTools.setSpeedDialSlot(app, slot, "", "")
            }

            // Force reload cleared stores
            AiVaultStore.ensureLoaded(app)
            AiVaultStore.scheduledCalls.value.forEach { AiVaultStore.deleteScheduledCall(app, it.id) }
            AiVaultStore.contactAliases.value.forEach { AiVaultStore.deleteContactAlias(app, it.id) }
            AiVaultStore.callRecords.value.forEach { AiVaultStore.deleteCallRecord(app, it.id) }
            AiSettingsStore.ensureLoaded(app)
            AiSettingsStore.updateApiKeys(app, "local-harness-key", "")
            AiSettingsStore.settings.value.dictionaryEntries.forEach {
                AiSettingsStore.removeDictionaryWord(app, it.word)
            }

            McpCloudConfigStore.savePairing(app, workerUrl, deviceToken)
            McpCloudConfigStore.saveFcmToken(app, "fcm_local_harness_token")

            blockedNumbers.clear()
            placedCalls.clear()
            fcmReceivedCount.set(0)

            contacts.clear()
            contacts.addAll(
                listOf(
                    DeviceContactEntry(1L, "Mom", "+919811100001", starred = true),
                    DeviceContactEntry(2L, "Papa", "+919811100002", starred = true),
                    DeviceContactEntry(3L, "Sharma Sir", "+919822200001", starred = false),
                    DeviceContactEntry(4L, "Kulkarni Mam", "+919822200002", starred = false),
                    DeviceContactEntry(5L, "Deshmukh Sir", "+919822200003", starred = false),
                    DeviceContactEntry(6L, "Patil Ma'am", "+919822200004", starred = false),
                    DeviceContactEntry(7L, "Prof. Joshi", "+919822200005", starred = false),
                    DeviceContactEntry(8L, "Dr. Mehta", "+919833300001", starred = false),
                    DeviceContactEntry(9L, "Nasir", "+919844400001", starred = false),
                    DeviceContactEntry(10L, "Imam", "+919844400002", starred = false),
                    DeviceContactEntry(11L, "Drew", "+919844400003", starred = false),
                    DeviceContactEntry(12L, "Rahul Sharma", "+919855500001", starred = false),
                    DeviceContactEntry(13L, "Rahul Verma", "+919855500002", starred = false),
                    DeviceContactEntry(14L, "Priya College", "+919855500003", starred = false),
                    DeviceContactEntry(15L, "Priya Office", "+919855500004", starred = false),
                    DeviceContactEntry(16L, "Amit Boss", "+919866600001", starred = true),
                    DeviceContactEntry(17L, "Swiggy Delivery", "+919877700001", starred = false),
                    DeviceContactEntry(18L, "Amazon Courier", "+919877700002", starred = false),
                    DeviceContactEntry(19L, "Swiggy Support", "+918067466777", starred = false),
                    DeviceContactEntry(20L, "Spam Loan Agent", "+919000011111", starred = false),
                    DeviceContactEntry(21L, "Annoying Cousin Vicky", "+919888800001", starred = false),
                    DeviceContactEntry(22L, "Rohit", "+919899900001", starred = false),
                    DeviceContactEntry(23L, "Vikram", "+919899900002", starred = false),
                ),
            )

            // Seed one realistic AI-handled urgent call record for transcript & attention scenarios
            AiVaultStore.addCallRecord(
                context = app,
                record = AiCallRecord(
                    id = 0L,
                    callerName = "Amit Boss",
                    phoneNumber = "+919866600001",
                    direction = "incoming",
                    startedAtMs = customNowMs - 3_600_000L,
                    durationSec = 48,
                    modeLabel = "Busy",
                    shortSummary = "Amit Boss asked for the Q4 client deck before 6 PM and requested an urgent callback.",
                    needsAttention = true,
                    callbackRequested = true,
                    attentionReason = "Urgent deadline before 6 PM",
                    transcript = listOf(
                        AiTranscriptEntry(1L, TranscriptSpeaker.AI, "Hi Amit, Jarvis here. Hafiz is occupied right now."),
                        AiTranscriptEntry(2L, TranscriptSpeaker.CALLER, "Tell Hafiz to send the Q4 client deck before 6 PM and call me back urgently."),
                        AiTranscriptEntry(3L, TranscriptSpeaker.AI, "Got it Amit, I've marked it urgent for Hafiz."),
                    ),
                    savedNotesSummary = listOf("Send Q4 client deck before 6 PM", "Urgent callback requested"),
                ),
            )

            callLogs.clear()
            callLogs.addAll(
                listOf(
                    RecentCall(
                        id = 101,
                        phoneNumber = "+919811100001",
                        name = "Mom",
                        photoUri = "",
                        startTS = customNowMs - 1_800_000L,
                        duration = 0,
                        type = Calls.MISSED_TYPE,
                        simID = 1,
                        simColor = 0,
                        specificNumber = "",
                        specificType = "",
                        isUnknownNumber = false,
                    ),
                    RecentCall(
                        id = 102,
                        phoneNumber = "+919822200001",
                        name = "Sharma Sir",
                        photoUri = "",
                        startTS = customNowMs - 7_200_000L,
                        duration = 95,
                        type = Calls.INCOMING_TYPE,
                        simID = 1,
                        simColor = 0,
                        specificNumber = "",
                        specificType = "",
                        isUnknownNumber = false,
                    ),
                    RecentCall(
                        id = 103,
                        phoneNumber = "+919855500001",
                        name = "Rahul Sharma",
                        photoUri = "",
                        startTS = customNowMs - 10_800_000L,
                        duration = 140,
                        type = Calls.OUTGOING_TYPE,
                        simID = 1,
                        simColor = 0,
                        specificNumber = "",
                        specificType = "",
                        isUnknownNumber = false,
                    ),
                ),
            )

            McpCommandExecutor.contactsOverrideProvider = { contacts.toList() }
            McpCommandExecutor.deviceCallLogOverrideProvider = { callLogs.toList() }
            McpCommandExecutor.blockedNumbersOverride = blockedNumbers
            McpCommandExecutor.contactMutationOverride = { action, args ->
                when (action) {
                    "create_or_update" -> {
                        val name = args.optString("name", "").trim()
                        val phone = args.optString("phone_number", "").trim()
                        val norm = CallPolicyStore.normalizeLast10(phone)
                        val existing = contacts.firstOrNull {
                            it.name.equals(name, ignoreCase = true) || CallPolicyStore.normalizeLast10(it.phoneNumber) == norm
                        }
                        if (existing != null) {
                            contacts.remove(existing)
                            contacts.add(existing.copy(name = name, phoneNumber = phone))
                        } else {
                            val nextId = (contacts.maxOfOrNull { it.contactId } ?: 100L) + 1L
                            contacts.add(DeviceContactEntry(nextId, name, phone, starred = false))
                        }
                        McpExecutionResult(ok = true, data = JSONObject().put("name", name).put("phone_number", phone))
                    }
                    "set_starred" -> {
                        val phone = args.optString("phone_number", "").trim()
                        val starred = args.optBoolean("starred", true)
                        val norm = CallPolicyStore.normalizeLast10(phone)
                        val existing = contacts.firstOrNull { CallPolicyStore.normalizeLast10(it.phoneNumber) == norm }
                        if (existing == null) {
                            McpExecutionResult(ok = false, error = "Contact not found for $phone")
                        } else {
                            contacts.remove(existing)
                            contacts.add(existing.copy(starred = starred))
                            McpExecutionResult(ok = true, data = JSONObject().put("name", existing.name).put("starred", starred))
                        }
                    }
                    else -> null
                }
            }
            McpCommandExecutor.placeCallOverride = { mode, recipient, number, objective ->
                val rec = JSONObject()
                    .put("mode", mode)
                    .put("recipient_name", recipient)
                    .put("phone_number", number)
                    .put("objective", objective)
                    .put("placed_at_ms", System.currentTimeMillis())
                placedCalls.add(rec)
                McpExecutionResult(
                    ok = true,
                    data = JSONObject()
                        .put("dialing", true)
                        .put("mode", mode)
                        .put("recipient_name", recipient)
                        .put("phone_number", number)
                        .put("objective", objective),
                )
            }
        }

        seedColdPhoneState()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
        server.executor = Executors.newFixedThreadPool(4)

        server.createContext("/health") { ex ->
            writeJson(ex, 200, JSONObject().put("ok", true).put("role", "android-robolectric-harness"))
        }

        server.createContext("/sim/reset") { ex ->
            val body = readJson(ex)
            seedColdPhoneState(body.optLong("now_ms", System.currentTimeMillis()))
            writeJson(ex, 200, JSONObject().put("reset", true).put("contacts_count", contacts.size))
        }

        server.createContext("/sim/add-contact") { ex ->
            val body = readJson(ex)
            val name = body.optString("name", "").trim()
            val phone = body.optString("phone_number", "").trim()
            val starred = body.optBoolean("starred", false)
            val nextId = (contacts.maxOfOrNull { it.contactId } ?: 100L) + 1L
            contacts.add(DeviceContactEntry(nextId, name, phone, starred))
            writeJson(ex, 200, JSONObject().put("added", true).put("name", name).put("phone_number", phone))
        }

        server.createContext("/sim/exec") { ex ->
            val body = readJson(ex)
            val tool = body.optString("tool", "")
            val args = body.optJSONObject("args") ?: JSONObject()
            val commandId = body.optString("command_id", "").ifEmpty { null }
            val expiresAtMs = if (body.isNull("expires_at_ms") || !body.has("expires_at_ms")) {
                null
            } else {
                body.optLong("expires_at_ms", 0L).takeIf { it > 0L }
            }
            val nowMs = body.optLong("now_ms", System.currentTimeMillis())
            val res = McpCommandExecutor.execute(app, tool, args, commandId, expiresAtMs, nowMs)
            writeJson(
                ex,
                200,
                JSONObject()
                    .put("ok", res.ok)
                    .put("skipped_expired", res.skippedExpired)
                    .put("error", res.error ?: JSONObject.NULL)
                    .put("data", res.data),
            )
        }

        server.createContext("/fcm") { ex ->
            val body = readJson(ex)
            val dataObj = body.optJSONObject("data") ?: JSONObject()
            fcmReceivedCount.incrementAndGet()
            val kind = dataObj.optString("kind", "")

            when (kind) {
                "rpc" -> {
                    val reqId = dataObj.optString("req_id", "")
                    val commandId = dataObj.optString("command_id", "")
                    val tool = dataObj.optString("tool", "")
                    val args = runCatching { JSONObject(dataObj.optString("args_json", "{}")) }.getOrDefault(JSONObject())
                    val expMs = dataObj.optString("expires_at_ms", "").trim().toLongOrNull()
                    val execRes = McpCommandExecutor.execute(app, tool, args, commandId, expMs)
                    val posted = McpCloudClient.postCommandReply(app, reqId, commandId, execRes)
                    writeJson(ex, 200, JSONObject().put("handled", true).put("replied", posted).put("ok", execRes.ok))
                }
                "rpc_fetch" -> {
                    val reqId = dataObj.optString("req_id", "")
                    val commandId = dataObj.optString("command_id", "")
                    val envelope = McpCloudClient.fetchLargePayload(app, reqId)
                    val execRes = if (envelope == null) {
                        McpExecutionResult(ok = false, error = "Failed to fetch large payload")
                    } else {
                        val tool = envelope.optString("tool", "")
                        val args = envelope.optJSONObject("args") ?: JSONObject()
                        val expMs = if (envelope.isNull("expires_at_ms")) null else envelope.optLong("expires_at_ms", 0L).takeIf { it > 0L }
                        McpCommandExecutor.execute(app, tool, args, commandId.ifEmpty { envelope.optString("command_id", "") }, expMs)
                    }
                    val posted = McpCloudClient.postCommandReply(app, reqId, commandId, execRes)
                    writeJson(ex, 200, JSONObject().put("handled", true).put("fetched", envelope != null).put("replied", posted))
                }
                "sync_pending" -> {
                    val syncRes = McpCloudClient.drainPendingQueue(app, timeoutMs = 5_000L)
                    writeJson(ex, 200, JSONObject().put("synced", syncRes.ok).put("applied", syncRes.appliedCount).put("skipped", syncRes.skippedExpiredCount))
                }
                else -> writeJson(ex, 200, JSONObject().put("ignored", true))
            }
        }

        server.createContext("/sim/drain-pending") { ex ->
            val syncRes = McpCloudClient.drainPendingQueue(app, timeoutMs = 5_000L)
            writeJson(
                ex,
                200,
                JSONObject()
                    .put("ok", syncRes.ok)
                    .put("applied", syncRes.appliedCount)
                    .put("skipped_expired", syncRes.skippedExpiredCount)
                    .put("error", syncRes.error ?: JSONObject.NULL),
            )
        }

        server.createContext("/sim/evaluate-call") { ex ->
            val body = readJson(ex)
            val callerNumber = body.optString("caller_number", "").trim().ifEmpty { null }
            val callerNameInput = body.optString("caller_name", "").trim().ifEmpty { null }
            val matchedContact = callerNumber?.let { num ->
                val norm = CallPolicyStore.normalizeLast10(num)
                contacts.firstOrNull { CallPolicyStore.normalizeLast10(it.phoneNumber) == norm }
            }
            val resolvedName = callerNameInput ?: matchedContact?.name
            val isSaved = if (body.has("is_saved_contact")) {
                body.optBoolean("is_saved_contact")
            } else {
                matchedContact != null
            }
            val nowMs = body.optLong("now_ms", System.currentTimeMillis())
            val ringsArr = body.optJSONArray("recent_ring_timestamps_ms")
            val rings = buildList {
                if (ringsArr != null) {
                    for (i in 0 until ringsArr.length()) add(ringsArr.optLong(i))
                }
            }
            val policyState = CallPolicyStore.ensureLoaded(app)
            val eval = PolicyEvaluator.evaluate(
                state = policyState,
                callerNumber = callerNumber,
                callerName = resolvedName,
                isSavedContact = isSaved,
                nowMs = nowMs,
                recentRingTimestampsMs = rings,
                autoAnswerUnknownToggle = app.config.jarvisAutoAnswerUnknownCalls,
            )
            val prompt = if (eval.action == com.callpilot.phone.ai.policy.PolicyRoutingAction.SCREEN_WITH_AI) {
                PolicyEvaluator.buildCompiledVoicePrompt(policyState.voiceIdentity, eval, resolvedName, callerNumber)
            } else {
                ""
            }
            val resp = JSONObject()
                .put("action", eval.action.name)
                .put("winning_policy_id", eval.winningPolicy?.id ?: JSONObject.NULL)
                .put("winning_policy_name", eval.winningPolicy?.name ?: JSONObject.NULL)
                .put("matched_group_id", eval.matchedGroup?.id ?: JSONObject.NULL)
                .put("repeat_bypass_triggered", eval.repeatBypassTriggered)
                .put("reason", eval.reason)
                .put("allow_handoff_tool", eval.allowHandoffTool)
                .put("effective_forbidden_topics", JSONArray(eval.effectiveForbiddenTopics))
                .put("effective_voice", eval.effectiveVoice)
                .put("effective_tone", eval.effectiveTone)
                .put("effective_language", eval.effectiveLanguage)
                .put("answer_delay_sec", eval.answerDelaySec)
                .put("silent_speaker", eval.silentSpeaker)
                .put("max_call_duration_sec", eval.maxCallDurationSec)
                .put("polite_wrap_up_at_sec", eval.politeWrapUpAtSec)
                .put("compiled_prompt", prompt)
            writeJson(ex, 200, resp)
        }

        server.createContext("/sim/state") { ex ->
            val policyState = CallPolicyStore.ensureLoaded(app)
            val settings = AiSettingsStore.ensureLoaded(app)
            AiVaultStore.ensureLoaded(app)
            val schedArr = JSONArray()
            AiVaultStore.scheduledCalls.value.forEach { s ->
                schedArr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("recipient_name", s.recipientName)
                        .put("phone_number", s.phoneNumber)
                        .put("objective", s.objective)
                        .put("status", s.status.name)
                        .put("scheduled_at_ms", s.scheduledAtMs),
                )
            }
            val aliasArr = JSONArray()
            AiVaultStore.contactAliases.value.forEach { a ->
                aliasArr.put(JSONObject().put("alias", a.alias).put("contact_name", a.contactName).put("phone_number", a.phoneNumber))
            }
            val recordsArr = JSONArray()
            AiVaultStore.callRecords.value.forEach { r ->
                recordsArr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("caller_name", r.callerName)
                        .put("needs_attention", r.needsAttention)
                        .put("attention_dismissed", r.attentionDismissed),
                )
            }
            val speedArr = JSONArray()
            app.config.getSpeedDialValues().filter { it.id in 2..9 && it.number.isNotBlank() }.forEach { sd ->
                speedArr.put(JSONObject().put("slot", sd.id).put("name", sd.displayName).put("phone_number", sd.number))
            }
            val contactsArr = JSONArray()
            contacts.forEach { c ->
                contactsArr.put(JSONObject().put("name", c.name).put("phone_number", c.phoneNumber).put("starred", c.starred))
            }
            val placedArr = JSONArray()
            placedCalls.forEach { placedArr.put(it) }
            val dictArr = JSONArray()
            settings.dictionaryEntries.forEach { dictArr.put(it.word) }

            val stateJson = JSONObject()
                .put("policy_state", policyState.toJson())
                .put("scheduled_calls", schedArr)
                .put("aliases", aliasArr)
                .put("call_records", recordsArr)
                .put("dictionary_words", dictArr)
                .put("speed_dial", speedArr)
                .put("contacts", contactsArr)
                .put("blocked_numbers", JSONArray(blockedNumbers.toList()))
                .put("placed_calls", placedArr)
                .put("fcm_received_count", fcmReceivedCount.get())
                .put(
                    "shields",
                    JSONObject()
                        .put("silent_ai_calls", app.config.silentAiCallsByDefault)
                        .put("auto_answer_unknown_calls", app.config.jarvisAutoAnswerUnknownCalls)
                        .put("block_140_telemarketers", app.config.block140Telemarketers)
                        .put("block_unknown_numbers", app.baseConfig.blockUnknownNumbers)
                        .put("block_hidden_numbers", app.baseConfig.blockHiddenNumbers),
                )
            writeJson(ex, 200, stateJson)
        }

        server.createContext("/sim/shutdown") { ex ->
            writeJson(ex, 200, JSONObject().put("shutting_down", true))
            shutdownLatch.countDown()
        }

        server.start()
        println("CALLPILOT_HARNESS_READY port=$port")
        System.out.flush()
        try {
            shutdownLatch.await(30, TimeUnit.MINUTES)
        } finally {
            server.stop(0)
            McpCommandExecutor.contactsOverrideProvider = null
            McpCommandExecutor.contactMutationOverride = null
            McpCommandExecutor.deviceCallLogOverrideProvider = null
            McpCommandExecutor.placeCallOverride = null
            McpCommandExecutor.blockedNumbersOverride = null
        }
    }

    private fun readJson(ex: HttpExchange): JSONObject {
        val raw = ex.requestBody.bufferedReader(StandardCharsets.UTF_8).readText().trim()
        return if (raw.isEmpty()) JSONObject() else runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    private fun writeJson(ex: HttpExchange, status: Int, json: JSONObject) {
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
