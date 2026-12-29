package com.callpilot.phone.ai.mcp

import android.content.Context
import android.os.Build
import android.util.Log
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.google.firebase.messaging.FirebaseMessaging
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "CallPilotMCP"
private const val DEFAULT_TIMEOUT_MS = 8_000L
private const val PRE_ANSWER_TIMEOUT_MS = 800L
private const val FCM_TOKEN_WAIT_SEC = 5L

data class McpSyncOutcome(
    val ok: Boolean,
    val appliedCount: Int = 0,
    val skippedExpiredCount: Int = 0,
    val error: String? = null,
)

/**
 * Event-driven HTTPS client between CallPilot and the user's Cloudflare MCP Worker.
 * Used ONLY on real events (FCM wake, incoming call pre-answer queue check, device pairing,
 * or manual "Sync now") — zero periodic background polling.
 */
object McpCloudClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun buildClient(timeoutMs: Long): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .build()

    fun normalizeWorkerOrigin(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme
            .trimEnd('/')
            .removeSuffix("/mcp")
            .removeSuffix("/pair")
            .trimEnd('/')
    }

    /**
     * Authenticates against POST <workerUrl>/api/pair/auto with the owner's Admin Passphrase,
     * fetches a rotated Device Pairing Token automatically, persists it, acquires the Firebase
     * FCM token, and registers the device for push — zero manual token copy-pasting.
     */
    fun autoPairWithPassphrase(
        context: Context,
        workerUrl: String,
        passphrase: String,
        client: OkHttpClient = buildClient(DEFAULT_TIMEOUT_MS),
    ): McpSyncOutcome {
        val appCtx = context.applicationContext ?: context
        val cleanUrl = normalizeWorkerOrigin(workerUrl)
        val cleanPass = passphrase.trim()
        if (!cleanUrl.startsWith("http")) {
            return McpSyncOutcome(ok = false, error = "Enter a valid Cloudflare Worker URL.")
        }
        if (cleanPass.isEmpty()) {
            return McpSyncOutcome(ok = false, error = "Enter your Admin Passphrase.")
        }

        val pairBody = JSONObject().put("passphrase", cleanPass).toString()
        val req = Request.Builder()
            .url("$cleanUrl/api/pair/auto")
            .post(pairBody.toRequestBody(jsonMedia))
            .build()

        val deviceToken = runCatching {
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!res.isSuccessful) {
                    val err = json?.optString("error", "").orEmpty().ifBlank {
                        if (res.code == 401) "Invalid admin passphrase." else "Pair failed (HTTP ${res.code})"
                    }
                    McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
                    return McpSyncOutcome(ok = false, error = err)
                }
                json?.optString("device_token", "").orEmpty().trim()
            }
        }.getOrElse { e ->
            val err = e.message ?: "Network error contacting Worker"
            McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
            return McpSyncOutcome(ok = false, error = err)
        }

        if (deviceToken.isEmpty()) {
            return McpSyncOutcome(ok = false, error = "Worker returned an empty device token.")
        }

        McpCloudConfigStore.savePairing(appCtx, cleanUrl, deviceToken)
        val fcmToken = fetchFcmTokenBlocking(appCtx)
        if (!fcmToken.isNullOrBlank()) {
            McpCloudConfigStore.saveFcmToken(appCtx, fcmToken)
            return registerDevice(appCtx, fcmTokenOverride = fcmToken, client = client)
        }
        CallPilotFirebaseMessagingService.refreshAndRegisterTokenAsync(appCtx)
        McpCloudConfigStore.recordSyncActivity(appCtx, "Paired (waiting for FCM token)", error = null)
        return McpSyncOutcome(ok = true)
    }

    private fun fetchFcmTokenBlocking(appCtx: Context): String? {
        val existing = McpCloudConfigStore.ensureLoaded(appCtx).fcmToken
        var fetched: String? = null
        val latch = CountDownLatch(1)
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    fetched = task.result?.trim()?.takeIf { it.isNotEmpty() }
                }
                latch.countDown()
            }
            latch.await(FCM_TOKEN_WAIT_SEC, TimeUnit.SECONDS)
        }
        return fetched ?: existing.takeIf { it.isNotBlank() }
    }

    fun registerDevice(
        context: Context,
        fcmTokenOverride: String? = null,
        client: OkHttpClient = buildClient(DEFAULT_TIMEOUT_MS),
    ): McpSyncOutcome {
        val appCtx = context.applicationContext ?: context
        val cfg = McpCloudConfigStore.ensureLoaded(appCtx)
        if (!cfg.isPaired) {
            return McpSyncOutcome(ok = false, error = "MCP Worker not paired yet.")
        }
        val token = fcmTokenOverride?.trim()?.takeIf { it.isNotEmpty() } ?: cfg.fcmToken
        if (token.isBlank()) {
            return McpSyncOutcome(ok = false, error = "Waiting for Firebase FCM token (add app/google-services.json).")
        }
        val policyState = CallPolicyStore.ensureLoaded(appCtx)
        val payload = JSONObject()
            .put("fcm_token", token)
            .put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("initialized", policyState.initialized)

        val req = Request.Builder()
            .url("${cfg.workerUrl}/api/device/register")
            .header("Authorization", "Bearer ${cfg.deviceToken}")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val err = "Register failed (HTTP ${res.code})"
                    Log.w(TAG, "registerDevice failed: $err")
                    McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
                    McpSyncOutcome(ok = false, error = err)
                } else {
                    Log.i(TAG, "registerDevice HTTP ${res.code}")
                    McpCloudConfigStore.recordSyncActivity(appCtx, "Linked to Cloudflare MCP", error = null)
                    McpSyncOutcome(ok = true)
                }
            }
        }.getOrElse { e ->
            val err = e.message ?: "Network error"
            Log.e(TAG, "registerDevice exception: $err", e)
            McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
            McpSyncOutcome(ok = false, error = err)
        }
    }

    fun fetchLargePayload(
        context: Context,
        reqId: String,
        client: OkHttpClient = buildClient(DEFAULT_TIMEOUT_MS),
    ): JSONObject? {
        val appCtx = context.applicationContext ?: context
        val cfg = McpCloudConfigStore.ensureLoaded(appCtx)
        if (!cfg.isPaired) return null
        val req = Request.Builder()
            .url("${cfg.workerUrl}/api/device/payload/$reqId")
            .header("Authorization", "Bearer ${cfg.deviceToken}")
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    Log.w(TAG, "fetchLargePayload failed reqId=$reqId HTTP ${res.code}")
                    null
                } else {
                    res.body?.string()?.let { JSONObject(it) }
                }
            }
        }.onFailure { e ->
            Log.e(TAG, "fetchLargePayload exception reqId=$reqId", e)
        }.getOrNull()
    }

    fun postCommandReply(
        context: Context,
        reqId: String,
        commandId: String,
        result: McpExecutionResult,
        client: OkHttpClient = buildClient(DEFAULT_TIMEOUT_MS),
    ): Boolean {
        val appCtx = context.applicationContext ?: context
        val cfg = McpCloudConfigStore.ensureLoaded(appCtx)
        if (!cfg.isPaired) return false
        val body = JSONObject()
            .put("req_id", reqId)
            .put("command_id", commandId)
            .put("ok", result.ok)
            .put("data", result.data)
            .put("skipped_expired", result.skippedExpired)
            .put("phone_now_ms", System.currentTimeMillis())
        if (!result.error.isNullOrBlank()) {
            body.put("error", result.error)
        }
        val req = Request.Builder()
            .url("${cfg.workerUrl}/api/device/reply")
            .header("Authorization", "Bearer ${cfg.deviceToken}")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val err = "Reply failed (HTTP ${res.code})"
                    Log.w(TAG, "postCommandReply reqId=$reqId HTTP ${res.code}")
                    McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
                    false
                } else {
                    Log.i(TAG, "postCommandReply reqId=$reqId HTTP ${res.code}")
                    true
                }
            }
        }.getOrElse { e ->
            val err = "Reply error: ${e.javaClass.simpleName}: ${e.message ?: "network error"}"
            Log.e(TAG, "postCommandReply exception reqId=$reqId", e)
            McpCloudConfigStore.recordSyncActivity(appCtx, "", error = err)
            false
        }
    }

    /**
     * Pulls and executes any queued offline writes from the Worker, then immediately acknowledges
     * them so the Worker deletes them from its ephemeral SQLite queue.
     * Used with `timeoutMs = 800L` on incoming call ring so Jarvis never misses an offline rule.
     */
    fun drainPendingQueue(
        context: Context,
        timeoutMs: Long = PRE_ANSWER_TIMEOUT_MS,
        client: OkHttpClient = buildClient(timeoutMs),
    ): McpSyncOutcome {
        val appCtx = context.applicationContext ?: context
        val cfg = McpCloudConfigStore.ensureLoaded(appCtx)
        if (!cfg.isPaired) return McpSyncOutcome(ok = false, error = "Not paired")

        val req = Request.Builder()
            .url("${cfg.workerUrl}/api/device/pending")
            .header("Authorization", "Bearer ${cfg.deviceToken}")
            .get()
            .build()

        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val err = "Pending fetch HTTP ${res.code}"
                    Log.w(TAG, "drainPendingQueue failed: $err")
                    return McpSyncOutcome(ok = false, error = err)
                }
                val body = res.body?.string().orEmpty()
                val items = JSONObject(body).optJSONArray("items") ?: JSONArray()
                if (items.length() == 0) {
                    McpCloudConfigStore.recordSyncActivity(appCtx, "Synced (no pending items)", error = null)
                    return McpSyncOutcome(ok = true, appliedCount = 0)
                }
                val ackIds = mutableListOf<String>()
                var applied = 0
                var skipped = 0
                var lastSummary = ""
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val qid = item.optString("queue_id", "").trim()
                    val cmdId = item.optString("command_id", "").trim()
                    val tool = item.optString("tool", "").trim()
                    val args = item.optJSONObject("args") ?: JSONObject()
                    val expMs = if (item.isNull("expires_at_ms")) null else item.optLong("expires_at_ms", 0L).takeIf { it > 0L }
                    val execRes = McpCommandExecutor.execute(
                        context = appCtx,
                        tool = tool,
                        args = args,
                        commandId = cmdId,
                        expiresAtMs = expMs,
                    )
                    if (execRes.skippedExpired) {
                        skipped++
                    } else if (execRes.ok) {
                        applied++
                        lastSummary = item.optString("summary", tool)
                    }
                    if (qid.isNotEmpty()) ackIds.add(qid)
                }
                if (ackIds.isNotEmpty()) {
                    ackPendingQueue(cfg, ackIds, client)
                }
                val msg = when {
                    applied > 0 && lastSummary.isNotBlank() -> lastSummary
                    applied > 0 -> "Applied $applied queued command(s)"
                    skipped > 0 -> "Skipped $skipped expired queued command(s)"
                    else -> "Synced"
                }
                McpCloudConfigStore.recordSyncActivity(appCtx, msg, error = null)
                McpSyncOutcome(ok = true, appliedCount = applied, skippedExpiredCount = skipped)
            }
        }.getOrElse { e ->
            Log.e(TAG, "drainPendingQueue exception", e)
            McpSyncOutcome(ok = false, error = e.message ?: "Sync network error")
        }
    }

    private fun ackPendingQueue(
        cfg: McpCloudConfigState,
        queueIds: List<String>,
        client: OkHttpClient,
    ) {
        val body = JSONObject().put("queue_ids", JSONArray(queueIds))
        val req = Request.Builder()
            .url("${cfg.workerUrl}/api/device/ack")
            .header("Authorization", "Bearer ${cfg.deviceToken}")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }
}
