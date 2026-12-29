package com.callpilot.phone.ai.mcp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ui.components.RelayTab
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject

private const val TAG = "CallPilotMCP"
private const val AI_SYNC_CHANNEL_ID = "callpilot_ai_sync"
private const val AI_SYNC_NOTIF_ID = 8841
private const val MAX_LIVE_RPC_AGE_MS = 25_000L

/**
 * Zero-idle-battery Firebase Cloud Messaging receiver for CallPilot MCP Live RPC.
 * Posts 1 collapsible user-visible notification promptly per background wake so Android's
 * 7-day rolling FCM high-priority quota stays healthy and the user sees what their AI executed.
 * Source: https://firebase.google.com/docs/cloud-messaging/android/message-priority
 */
class CallPilotFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val appCtx = applicationContext
        Log.i(TAG, "onNewToken received len=${token.length}")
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
        Log.i(TAG, "onMessageReceived kind=$kind tool=${data["tool"]} priority=${message.priority}")

        when (kind) {
            "rpc" -> handleInlineRpc(appCtx, data)
            "rpc_fetch" -> handleFetchRpc(appCtx, data)
            "sync_pending" -> handleSyncPending(appCtx, data["summary"].orEmpty())
            else -> Log.w(TAG, "Ignoring unknown FCM kind=$kind")
        }
    }

    private fun isStaleLiveRpc(data: Map<String, String>, label: String): Boolean {
        val sentAtMs = data["sent_at_ms"]?.trim()?.toLongOrNull() ?: return false
        val ageMs = System.currentTimeMillis() - sentAtMs
        if (ageMs > MAX_LIVE_RPC_AGE_MS) {
            Log.w(TAG, "Skipping stale live RPC $label ageMs=$ageMs (> $MAX_LIVE_RPC_AGE_MS)")
            return true
        }
        return false
    }

    private fun handleInlineRpc(ctx: Context, data: Map<String, String>) {
        val reqId = data["req_id"].orEmpty().trim()
        val commandId = data["command_id"].orEmpty().trim()
        val tool = data["tool"].orEmpty().trim()
        if (reqId.isEmpty() || tool.isEmpty()) {
            Log.w(TAG, "handleInlineRpc missing req_id/tool")
            return
        }
        if (isStaleLiveRpc(data, "tool=$tool reqId=$reqId")) return

        val args = runCatching { JSONObject(data["args_json"].orEmpty().ifBlank { "{}" }) }
            .getOrDefault(JSONObject())
        val expiresAtMs = data["expires_at_ms"]?.trim()?.toLongOrNull()
        val summary = data["summary"].orEmpty().ifBlank { tool }

        // Post notification immediately on high-priority wake to preserve FCM delivery quota.
        postCollapsibleAiSyncNotification(ctx, "Syncing: $summary", ok = true)
        var finalOk = false
        try {
            val execRes = McpCommandExecutor.execute(
                context = ctx,
                tool = tool,
                args = args,
                commandId = commandId,
                expiresAtMs = expiresAtMs,
            )
            finalOk = execRes.ok
            val replied = McpCloudClient.postCommandReply(ctx, reqId, commandId, execRes)
            Log.i(TAG, "handleInlineRpc tool=$tool reqId=$reqId execOk=${execRes.ok} replied=$replied")
            McpCloudConfigStore.recordSyncActivity(
                ctx,
                summary = if (execRes.ok) summary else "$summary failed",
                error = execRes.error ?: if (!replied) "Failed sending reply to Cloudflare Worker" else null,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "handleInlineRpc crashed tool=$tool reqId=$reqId", t)
            McpCloudConfigStore.recordSyncActivity(ctx, "$summary failed", error = t.message)
        } finally {
            postCollapsibleAiSyncNotification(ctx, summary, finalOk)
        }
    }

    private fun handleFetchRpc(ctx: Context, data: Map<String, String>) {
        val reqId = data["req_id"].orEmpty().trim()
        val commandId = data["command_id"].orEmpty().trim()
        if (reqId.isEmpty()) {
            Log.w(TAG, "handleFetchRpc missing req_id")
            return
        }
        if (isStaleLiveRpc(data, "rpc_fetch reqId=$reqId")) return

        val hint = data["summary"].orEmpty().ifBlank { data["tool"].orEmpty().ifBlank { "AI command" } }
        postCollapsibleAiSyncNotification(ctx, "Syncing: $hint", ok = true)
        var finalOk = false
        var finalSummary = hint
        try {
            val envelope = McpCloudClient.fetchLargePayload(ctx, reqId)
            if (envelope == null) {
                Log.w(TAG, "handleFetchRpc payload missing reqId=$reqId")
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
            val expiresAtMs = if (envelope.isNull("expires_at_ms")) {
                null
            } else {
                envelope.optLong("expires_at_ms", 0L).takeIf { it > 0L }
            }
            finalSummary = envelope.optString("summary", tool).ifBlank { tool }

            val execRes = McpCommandExecutor.execute(
                context = ctx,
                tool = tool,
                args = args,
                commandId = commandId.ifEmpty { envelope.optString("command_id", "") },
                expiresAtMs = expiresAtMs,
            )
            finalOk = execRes.ok
            val replied = McpCloudClient.postCommandReply(ctx, reqId, commandId, execRes)
            Log.i(TAG, "handleFetchRpc tool=$tool reqId=$reqId execOk=${execRes.ok} replied=$replied")
            McpCloudConfigStore.recordSyncActivity(
                ctx,
                summary = finalSummary,
                error = execRes.error ?: if (!replied) "Failed sending reply to Cloudflare Worker" else null,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "handleFetchRpc crashed reqId=$reqId", t)
            McpCloudConfigStore.recordSyncActivity(ctx, "$finalSummary failed", error = t.message)
        } finally {
            postCollapsibleAiSyncNotification(ctx, finalSummary, finalOk)
        }
    }

    private fun handleSyncPending(ctx: Context, summaryHint: String) {
        postCollapsibleAiSyncNotification(
            ctx,
            summaryHint.ifBlank { "Syncing queued AI updates..." },
            ok = true,
        )
        val outcome = McpCloudClient.drainPendingQueue(ctx, timeoutMs = 8_000L)
        Log.i(
            TAG,
            "handleSyncPending ok=${outcome.ok} applied=${outcome.appliedCount} skipped=${outcome.skippedExpiredCount} err=${outcome.error}",
        )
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
                    } else {
                        Log.w(TAG, "Failed refreshing FCM token", task.exception)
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
