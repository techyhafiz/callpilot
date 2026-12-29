package com.callpilot.phone.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ai.ModeScheduleManager
import com.callpilot.phone.ai.mcp.McpSyncEvents
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyKind
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ui.components.RelayTab
import com.callpilot.phone.ui.main.AssistantMode
import org.fossify.commons.extensions.baseConfig

class JarvisControlWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val appCtx = context.applicationContext
        when (intent.action) {
            ACTION_TOGGLE_DISABLE -> {
                val cur = CallPolicyStore.ensureLoaded(appCtx)
                val nextDisabled = !cur.globalAiPaused
                CallPolicyStore.setGlobalAiPaused(appCtx, nextDisabled)
                if (nextDisabled) {
                    ModeScheduleManager.activateMode(appCtx, AssistantMode.OFF)
                }
                CallPilotWidgetUpdater.refreshAll(appCtx)
            }

            ACTION_SELECT_POLICY_MODE -> {
                val policyId = intent.getStringExtra(EXTRA_POLICY_ID).orEmpty().trim()
                val cur = CallPolicyStore.ensureLoaded(appCtx)
                if (policyId.isEmpty()) {
                    cur.policies
                        .filter { it.kind == PolicyKind.MODE && it.active }
                        .forEach { m ->
                            CallPolicyStore.activatePolicy(appCtx, m.id, active = false)
                        }
                    CallPolicyStore.setGlobalAiPaused(appCtx, false)
                    ModeScheduleManager.activateMode(appCtx, AssistantMode.OFF)
                } else {
                    val target = cur.policies.firstOrNull { it.id == policyId && it.kind == PolicyKind.MODE }
                    if (target != null) {
                        val nowMs = System.currentTimeMillis()
                        val alreadyActive = !cur.globalAiPaused && PolicyEvaluator.isPolicyActiveNow(target, nowMs)
                        CallPolicyStore.activatePolicy(
                            context = appCtx,
                            policyId = target.id,
                            active = !alreadyActive,
                            deactivateOtherModes = true,
                            globalAiPaused = false,
                        )
                    }
                }
                CallPilotWidgetUpdater.refreshAll(appCtx)
            }

            ACTION_TOGGLE_UNKNOWN -> {
                val next = !appCtx.config.jarvisAutoAnswerUnknownCalls
                appCtx.config.jarvisAutoAnswerUnknownCalls = next
                if (next && appCtx.baseConfig.blockUnknownNumbers) {
                    appCtx.baseConfig.blockUnknownNumbers = false
                }
                McpSyncEvents.notifyShieldsChanged(appCtx)
            }

            ACTION_TOGGLE_SILENT -> {
                appCtx.config.silentAiCallsByDefault = !appCtx.config.silentAiCallsByDefault
                McpSyncEvents.notifyShieldsChanged(appCtx)
            }

            // Backwards-compatible fallback for any cached pre-update PendingIntent.
            ACTION_SET_MODE -> {
                val modeName = intent.getStringExtra(EXTRA_MODE).orEmpty()
                val targetMode = runCatching { AssistantMode.valueOf(modeName) }.getOrNull() ?: return
                if (targetMode == AssistantMode.OFF) {
                    val cur = CallPolicyStore.ensureLoaded(appCtx)
                    cur.policies
                        .filter { it.kind == PolicyKind.MODE && it.active }
                        .forEach { m ->
                            CallPolicyStore.activatePolicy(appCtx, m.id, active = false)
                        }
                    CallPolicyStore.setGlobalAiPaused(appCtx, false)
                    ModeScheduleManager.activateMode(appCtx, AssistantMode.OFF)
                }
                CallPilotWidgetUpdater.refreshAll(appCtx)
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_DISABLE = "com.callpilot.phone.widget.ACTION_TOGGLE_DISABLE"
        const val ACTION_SELECT_POLICY_MODE = "com.callpilot.phone.widget.ACTION_SELECT_POLICY_MODE"
        const val ACTION_TOGGLE_UNKNOWN = "com.callpilot.phone.widget.ACTION_TOGGLE_UNKNOWN"
        const val ACTION_TOGGLE_SILENT = "com.callpilot.phone.widget.ACTION_TOGGLE_SILENT"
        const val ACTION_SET_MODE = "com.callpilot.phone.widget.ACTION_SET_MODE"
        const val EXTRA_POLICY_ID = "extra_policy_id"
        const val EXTRA_MODE = "extra_mode"

        private val SELECTED_TEXT_COLOR = Color.parseColor("#FFFFFF")
        private val UNSELECTED_TEXT_COLOR = Color.parseColor("#132629")
        private val DANGER_TEXT_COLOR = Color.parseColor("#93000A")
        private val SUCCESS_TEXT_COLOR = Color.parseColor("#14532D")
        private val ACTIVE_TOGGLE_TEXT_COLOR = Color.parseColor("#005B58")
        private val ERROR_SUBTITLE_COLOR = Color.parseColor("#BA1A1A")
        private val PRIMARY_SUBTITLE_COLOR = Color.parseColor("#00494C")
        private val MUTED_SUBTITLE_COLOR = Color.parseColor("#54696C")

        private val MODE_SLOT_IDS = listOf(
            R.id.widget_mode_slot_1,
            R.id.widget_mode_slot_2,
            R.id.widget_mode_slot_3,
            R.id.widget_mode_slot_4,
        )

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val policyState = CallPolicyStore.ensureLoaded(context)
            val nowMs = System.currentTimeMillis()
            val modePolicies = policyState.policies.filter { it.kind == PolicyKind.MODE }.take(MODE_SLOT_IDS.size)
            val activeModePolicy = policyState.policies.firstOrNull {
                it.kind == PolicyKind.MODE && PolicyEvaluator.isPolicyActiveNow(it, nowMs)
            }
            val assistantName = policyState.voiceIdentity.assistantName.ifBlank { "Jarvis" }
            val isDisabled = policyState.globalAiPaused
            val handleUnknown = context.config.jarvisAutoAnswerUnknownCalls
            val silentAi = context.config.silentAiCallsByDefault

            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(
                    context = context,
                    assistantName = assistantName,
                    isDisabled = isDisabled,
                    modePolicies = modePolicies,
                    activeModePolicy = activeModePolicy,
                    handleUnknownCalls = handleUnknown,
                    silentAiCalls = silentAi,
                    nowMs = nowMs,
                )
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            assistantName: String,
            isDisabled: Boolean,
            modePolicies: List<CallPolicy>,
            activeModePolicy: CallPolicy?,
            handleUnknownCalls: Boolean,
            silentAiCalls: Boolean,
            nowMs: Long = System.currentTimeMillis(),
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_jarvis_control)
            views.setTextViewText(R.id.widget_jarvis_title, assistantName)

            val expiresAtMs = activeModePolicy?.matcher?.expiresAtMs ?: 0L
            val subtitleText = when {
                isDisabled -> "CallPilot Disabled"
                activeModePolicy != null && expiresAtMs > nowMs ->
                    "Active: ${activeModePolicy.name} · ${ModeScheduleManager.formatRemainingShort(expiresAtMs, nowMs)}"
                activeModePolicy != null -> "Active: ${activeModePolicy.name}"
                else -> "Normal · No mode"
            }
            views.setTextViewText(R.id.widget_jarvis_status_subtitle, subtitleText)
            views.setTextColor(
                R.id.widget_jarvis_status_subtitle,
                when {
                    isDisabled -> ERROR_SUBTITLE_COLOR
                    activeModePolicy != null -> PRIMARY_SUBTITLE_COLOR
                    else -> MUTED_SUBTITLE_COLOR
                },
            )

            // Header Master Disable / Enable CallPilot button
            views.setTextViewText(
                R.id.widget_btn_toggle_disable,
                if (isDisabled) "Enable CallPilot" else "Disable CallPilot",
            )
            views.setInt(
                R.id.widget_btn_toggle_disable,
                "setBackgroundResource",
                if (isDisabled) R.drawable.bg_widget_pill_success else R.drawable.bg_widget_pill_danger,
            )
            views.setTextColor(
                R.id.widget_btn_toggle_disable,
                if (isDisabled) SUCCESS_TEXT_COLOR else DANGER_TEXT_COLOR,
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_toggle_disable,
                broadcastPendingIntent(
                    context = context,
                    requestCode = 2001,
                    action = ACTION_TOGGLE_DISABLE,
                ),
            )

            // Root tap opens Jarvis tab
            val rootIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, RelayTab.ASSISTANT.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_jarvis_root,
                PendingIntent.getActivity(
                    context,
                    1001,
                    rootIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )

            // Dynamic MCP-defined Modes Row
            if (modePolicies.isEmpty()) {
                views.setViewVisibility(R.id.widget_modes_empty_hint, View.VISIBLE)
                views.setViewVisibility(R.id.widget_mode_off, View.GONE)
                MODE_SLOT_IDS.forEach { views.setViewVisibility(it, View.GONE) }
            } else {
                views.setViewVisibility(R.id.widget_modes_empty_hint, View.GONE)
                views.setViewVisibility(R.id.widget_mode_off, View.VISIBLE)
                val offSelected = !isDisabled && activeModePolicy == null
                views.setInt(
                    R.id.widget_mode_off,
                    "setBackgroundResource",
                    if (offSelected) R.drawable.bg_widget_pill_selected else R.drawable.bg_widget_pill_unselected,
                )
                views.setTextColor(
                    R.id.widget_mode_off,
                    if (offSelected) SELECTED_TEXT_COLOR else UNSELECTED_TEXT_COLOR,
                )
                views.setOnClickPendingIntent(
                    R.id.widget_mode_off,
                    broadcastPendingIntent(
                        context = context,
                        requestCode = 2010,
                        action = ACTION_SELECT_POLICY_MODE,
                        policyId = "",
                    ),
                )

                MODE_SLOT_IDS.forEachIndexed { idx, slotId ->
                    val mode = modePolicies.getOrNull(idx)
                    if (mode == null) {
                        views.setViewVisibility(slotId, View.GONE)
                    } else {
                        val isSelected = !isDisabled && activeModePolicy?.id == mode.id
                        views.setViewVisibility(slotId, View.VISIBLE)
                        views.setTextViewText(slotId, mode.name)
                        views.setInt(
                            slotId,
                            "setBackgroundResource",
                            if (isSelected) R.drawable.bg_widget_pill_selected else R.drawable.bg_widget_pill_unselected,
                        )
                        views.setTextColor(
                            slotId,
                            if (isSelected) SELECTED_TEXT_COLOR else UNSELECTED_TEXT_COLOR,
                        )
                        views.setOnClickPendingIntent(
                            slotId,
                            broadcastPendingIntent(
                                context = context,
                                requestCode = 2011 + idx,
                                action = ACTION_SELECT_POLICY_MODE,
                                policyId = mode.id,
                            ),
                        )
                    }
                }
            }

            // Bottom quick toggles: Unknown calls & Silent AI calls
            views.setTextViewText(
                R.id.widget_btn_unknown,
                if (handleUnknownCalls) "Unknown: ON" else "Unknown: OFF",
            )
            views.setInt(
                R.id.widget_btn_unknown,
                "setBackgroundResource",
                if (handleUnknownCalls) R.drawable.bg_widget_action_pill else R.drawable.bg_widget_pill_unselected,
            )
            views.setTextColor(
                R.id.widget_btn_unknown,
                if (handleUnknownCalls) ACTIVE_TOGGLE_TEXT_COLOR else UNSELECTED_TEXT_COLOR,
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_unknown,
                broadcastPendingIntent(
                    context = context,
                    requestCode = 2020,
                    action = ACTION_TOGGLE_UNKNOWN,
                ),
            )

            views.setTextViewText(
                R.id.widget_btn_silent,
                if (silentAiCalls) "Silent: ON" else "Silent: OFF",
            )
            views.setInt(
                R.id.widget_btn_silent,
                "setBackgroundResource",
                if (silentAiCalls) R.drawable.bg_widget_action_pill else R.drawable.bg_widget_pill_unselected,
            )
            views.setTextColor(
                R.id.widget_btn_silent,
                if (silentAiCalls) ACTIVE_TOGGLE_TEXT_COLOR else UNSELECTED_TEXT_COLOR,
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_silent,
                broadcastPendingIntent(
                    context = context,
                    requestCode = 2021,
                    action = ACTION_TOGGLE_SILENT,
                ),
            )

            return views
        }

        private fun broadcastPendingIntent(
            context: Context,
            requestCode: Int,
            action: String,
            policyId: String? = null,
        ): PendingIntent {
            val intent = Intent(context, JarvisControlWidgetProvider::class.java).apply {
                this.action = action
                component = ComponentName(context, JarvisControlWidgetProvider::class.java)
                if (policyId != null) {
                    putExtra(EXTRA_POLICY_ID, policyId)
                }
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
