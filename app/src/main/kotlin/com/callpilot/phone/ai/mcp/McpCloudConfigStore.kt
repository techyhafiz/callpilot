package com.callpilot.phone.ai.mcp

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

private const val MCP_PREFS_NAME = "callpilot_mcp_cloud_prefs"
private const val KEY_WORKER_URL = "worker_url"
private const val KEY_DEVICE_TOKEN = "device_token"
private const val KEY_FCM_TOKEN = "fcm_token"
private const val KEY_LAST_SYNC_MS = "last_sync_ms"
private const val KEY_LAST_ACTION_SUMMARY = "last_action_summary"
private const val KEY_LAST_ERROR = "last_error"
private const val KEY_EXECUTED_CMD_IDS = "executed_command_ids"
private const val MAX_EXECUTED_CMD_IDS = 64

data class McpCloudConfigState(
    val workerUrl: String = "",
    val deviceToken: String = "",
    val fcmToken: String = "",
    val lastSyncMs: Long = 0L,
    val lastActionSummary: String = "",
    val lastError: String? = null,
) {
    val isPaired: Boolean
        get() = workerUrl.isNotBlank() && deviceToken.isNotBlank()

    val isReadyForPush: Boolean
        get() = isPaired && fcmToken.isNotBlank()
}

data class ParsedPairingUri(
    val workerUrl: String,
    val deviceToken: String,
)

/**
 * Local persistence for CallPilot's Cloudflare MCP Worker pairing, FCM registration token,
 * status diagnostics, and an idempotency ring buffer of recently executed MCP command IDs.
 */
object McpCloudConfigStore {
    private val _state = MutableStateFlow(McpCloudConfigState())
    val state: StateFlow<McpCloudConfigState> = _state.asStateFlow()

    private val lock = Any()

    @Volatile
    private var loaded = false

    private val recentCommandIds = ArrayDeque<String>()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(MCP_PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context): McpCloudConfigState {
        if (loaded) return _state.value
        synchronized(lock) {
            if (!loaded) {
                val p = prefs(context)
                _state.value = McpCloudConfigState(
                    workerUrl = p.getString(KEY_WORKER_URL, "").orEmpty().trim().trimEnd('/'),
                    deviceToken = p.getString(KEY_DEVICE_TOKEN, "").orEmpty().trim(),
                    fcmToken = p.getString(KEY_FCM_TOKEN, "").orEmpty().trim(),
                    lastSyncMs = p.getLong(KEY_LAST_SYNC_MS, 0L),
                    lastActionSummary = p.getString(KEY_LAST_ACTION_SUMMARY, "").orEmpty(),
                    lastError = p.getString(KEY_LAST_ERROR, null),
                )
                recentCommandIds.clear()
                val rawIds = p.getString(KEY_EXECUTED_CMD_IDS, null)
                if (!rawIds.isNullOrBlank()) {
                    runCatching {
                        val arr = JSONArray(rawIds)
                        for (i in 0 until arr.length()) {
                            val id = arr.optString(i, "").trim()
                            if (id.isNotEmpty()) recentCommandIds.addLast(id)
                        }
                    }
                }
                loaded = true
            }
        }
        return _state.value
    }

    fun savePairing(context: Context, workerUrl: String, deviceToken: String): McpCloudConfigState {
        val cleanUrl = normalizeWorkerUrl(workerUrl)
        val cleanToken = deviceToken.trim()
        synchronized(lock) {
            val cur = ensureLoaded(context)
            val next = cur.copy(
                workerUrl = cleanUrl,
                deviceToken = cleanToken,
                lastError = null,
            )
            _state.value = next
            prefs(context).edit()
                .putString(KEY_WORKER_URL, cleanUrl)
                .putString(KEY_DEVICE_TOKEN, cleanToken)
                .remove(KEY_LAST_ERROR)
                .apply()
            return next
        }
    }

    fun clearPairing(context: Context): McpCloudConfigState {
        synchronized(lock) {
            val cur = ensureLoaded(context)
            val next = cur.copy(workerUrl = "", deviceToken = "", lastError = null)
            _state.value = next
            prefs(context).edit()
                .remove(KEY_WORKER_URL)
                .remove(KEY_DEVICE_TOKEN)
                .remove(KEY_LAST_ERROR)
                .apply()
            return next
        }
    }

    fun saveFcmToken(context: Context, fcmToken: String): McpCloudConfigState {
        val clean = fcmToken.trim()
        synchronized(lock) {
            val cur = ensureLoaded(context)
            val next = cur.copy(fcmToken = clean)
            _state.value = next
            prefs(context).edit().putString(KEY_FCM_TOKEN, clean).apply()
            return next
        }
    }

    fun recordSyncActivity(
        context: Context,
        summary: String,
        error: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            val cur = ensureLoaded(context)
            val next = cur.copy(
                lastSyncMs = if (error == null) nowMs else cur.lastSyncMs,
                lastActionSummary = if (summary.isNotBlank()) summary else cur.lastActionSummary,
                lastError = error,
            )
            _state.value = next
            prefs(context).edit()
                .putLong(KEY_LAST_SYNC_MS, next.lastSyncMs)
                .putString(KEY_LAST_ACTION_SUMMARY, next.lastActionSummary)
                .apply {
                    if (error == null) remove(KEY_LAST_ERROR) else putString(KEY_LAST_ERROR, error)
                }
                .apply()
        }
    }

    fun hasExecutedCommand(context: Context, commandId: String?): Boolean {
        val clean = commandId?.trim().orEmpty()
        if (clean.isEmpty()) return false
        ensureLoaded(context)
        synchronized(lock) {
            return recentCommandIds.contains(clean)
        }
    }

    fun markCommandExecuted(context: Context, commandId: String?) {
        val clean = commandId?.trim().orEmpty()
        if (clean.isEmpty()) return
        ensureLoaded(context)
        synchronized(lock) {
            if (!recentCommandIds.contains(clean)) {
                recentCommandIds.addLast(clean)
                while (recentCommandIds.size > MAX_EXECUTED_CMD_IDS) {
                    recentCommandIds.removeFirst()
                }
                val arr = JSONArray()
                recentCommandIds.forEach { arr.put(it) }
                prefs(context).edit().putString(KEY_EXECUTED_CMD_IDS, arr.toString()).apply()
            }
        }
    }

    fun parsePairingUri(rawUri: String?): ParsedPairingUri? {
        val clean = rawUri?.trim().orEmpty()
        if (!clean.startsWith("callpilot-mcp://pair", ignoreCase = true)) return null
        val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return null
        val url = uri.getQueryParameter("url")?.trim().orEmpty()
        val token = uri.getQueryParameter("token")?.trim().orEmpty()
        if (url.isEmpty() || token.isEmpty()) return null
        return ParsedPairingUri(normalizeWorkerUrl(url), token)
    }

    fun normalizeWorkerUrl(raw: String): String {
        var clean = raw.trim().trimEnd('/')
        if (clean.endsWith("/mcp", ignoreCase = true)) {
            clean = clean.dropLast(4).trimEnd('/')
        }
        return clean
    }

    fun resetForTests(context: Context) {
        synchronized(lock) {
            recentCommandIds.clear()
            prefs(context).edit().clear().apply()
            _state.value = McpCloudConfigState()
            loaded = false
        }
    }
}
