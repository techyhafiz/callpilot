package com.callpilot.phone.ai.mcp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ui.components.RelayTab
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject

private const val AI_SYNC_CHANNEL_ID = "callpilot_ai_sync"
private const val AI_SYNC_NOTIF_ID = 8841

/**
 * Zero-idle-battery Firebase Cloud Messaging receiver for CallPilot MCP Live RPC.
 * Posts 1 collapsible user-visible notification per background wake so Android's 7-day rolling
 * FCM high-priority quota stays healthy and the user always sees what an external AI executed.
 * Source: https://firebase.google.com/docs/cloud-messaging/android/message-priority
 */
class CallPilotFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val appCtx = applicationContext
        McpCloudConfigStore.saveFcmToken(appCtx, token)
        if (McpCloudConfigStore.ensureLoaded(appCtx).isPaired) {
            McpCloudClient.registerDevice(appCtx, fcmTokenOverride = token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        if (data.isEmpty()) return
        val appCtx = applicationContext
        val kind = data["kind"].orEmpty()

        when (kind) {
            "rpc" -> handleInlineRpc(appCtx, data)
            "rpc_fetch" -> handleFetchRpc(appCtx, data)
            "sync_pending" -> handleSyncPending(appCtx, data["summary"].orEmpty())
        }
    }

    private fun handleInlineRpc(ctx: Context, data: Map<String, String>) {
        val reqId = data["req_id"].orEmpty().trim()
        val commandId = data["command_id"].orEmpty().trim()
        val tool = data["tool"].orEmpty().trim()
        if (reqId.isEmpty() || tool.isEmpty()) return

        val args = runCatching { JSONObject(data["args_json"].orEmpty().ifBlank { "{}" }) }
            .getOrDefault(JSONObject())
        val expiresAtMs = data["expires_at_ms"]?.trim()?.toLongOrNull()
        val summary = data["summary"].orEmpty().ifBlank { tool }

        val execRes = McpCommandExecutor.execute(
            context = ctx,
            tool = tool,
            args = args,
            commandId = commandId,
            expiresAtMs = expiresAtMs,
        )
        McpCloudClient.postCommandReply(ctx, reqId, commandId, execRes)
        McpCloudConfigStore.recordSyncActivity(
            ctx,
            summary = if (execRes.ok) summary else "$summary failed",
            error = execRes.error,
        )
        postCollapsibleAiSyncNotification(ctx, summary, execRes.ok)
    }

    private fun handleFetchRpc(ctx: Context, data: Map<String, String>) {
        val reqId = data["req_id"].orEmpty().trim()
        val commandId = data["command_id"].orEmpty().trim()
        if (reqId.isEmpty()) return

        val envelope = McpCloudClient.fetchLargePayload(ctx, reqId)
        if (envelope == null) {
            McpCloudClient.postCommandReply(
                ctx,
                reqId,
                commandId,
                McpExecutionResult(ok = false, error = "Could not fetch large command payload."),
            )
            return
        }
        val tool = envelope.optString("tool", "").trim()
        val args = envelope.optJSONObject("args") ?: JSONObject()
        val expiresAtMs = if (envelope.isNull("expires_at_ms")) null else envelope.optLong("expires_at_ms", 0L).takeIf { it > 0L }
        val summary = envelope.optString("summary", tool)

        val execRes = McpCommandExecutor.execute(
            context = ctx,
            tool = tool,
            args = args,
            commandId = commandId.ifEmpty { envelope.optString("command_id", "") },
            expiresAtMs = expiresAtMs,
        )
        McpCloudClient.postCommandReply(ctx, reqId, commandId, execRes)
        McpCloudConfigStore.recordSyncActivity(ctx, summary = summary, error = execRes.error)
        postCollapsibleAiSyncNotification(ctx, summary, execRes.ok)
    }

    private fun handleSyncPending(ctx: Context, summaryHint: String) {
        val outcome = McpCloudClient.drainPendingQueue(ctx, timeoutMs = 8_000L)
        val label = when {
            outcome.appliedCount > 0 && summaryHint.isNotBlank() -> summaryHint
            outcome.appliedCount > 0 -> "Applied ${outcome.appliedCount} queued AI update(s)"
            outcome.skippedExpiredCount > 0 -> "Skipped ${outcome.skippedExpiredCount} expired update(s)"
            else -> "Synced with MCP"
        }
        postCollapsibleAiSyncNotification(ctx, label, outcome.ok)
    }

    companion object {
        fun refreshAndRegisterTokenAsync(context: Context) {
            val appCtx = context.applicationContext ?: context
            runCatching {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        val token = task.result?.trim().orEmpty()
                        if (token.isNotEmpty()) {
                            McpCloudConfigStore.saveFcmToken(appCtx, token)
                            if (McpCloudConfigStore.ensureLoaded(appCtx).isPaired) {
                                Thread {
                                    McpCloudClient.registerDevice(appCtx, fcmTokenOverride = token)
                                }.start()
                            }
                        }
                    }
                }
            }
        }

        internal fun postCollapsibleAiSyncNotification(ctx: Context, summary: String, ok: Boolean) {
            runCatching {
                val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            AI_SYNC_CHANNEL_ID,
                            "AI MCP Sync",
                            NotificationManager.IMPORTANCE_DEFAULT,
                        ).apply {
                            description = "Shows when your connected AI assistant checks or updates CallPilot"
                        },
                    )
                }
                val openIntent = Intent(ctx, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_TAB, RelayTab.ASSISTANT.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pi = PendingIntent.getActivity(
                    ctx,
                    AI_SYNC_NOTIF_ID,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notif = NotificationCompat.Builder(ctx, AI_SYNC_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_phone_vector)
                    .setContentTitle(if (ok) "CallPilot · AI Synced" else "CallPilot · AI Action Failed")
                    .setContentText(summary.take(120))
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(pi)
                    .build()
                nm.notify(AI_SYNC_NOTIF_ID, notif)
            }
        }
    }
}
