package com.callpilot.phone.widgets

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyKind
import com.callpilot.phone.ai.policy.PolicyMatcher
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.policy.PolicyRoutingConfig
import com.callpilot.phone.ai.policy.PolicyTargetScope
import com.callpilot.phone.ai.policy.VoiceIdentity
import com.callpilot.phone.extensions.config
import org.fossify.commons.extensions.baseConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallPilotWidgetsTest {

    @Test
    fun jarvisWidgetTogglesDisableMcpModesUnknownAndSilentAndBuildsRemoteViews() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        CallPolicyStore.resetForTests(app)
        val origUnknown = app.config.jarvisAutoAnswerUnknownCalls
        val origSilent = app.config.silentAiCallsByDefault
        val origBlockUnknown = app.baseConfig.blockUnknownNumbers

        val examPolicy = CallPolicy(
            id = "mode_exam",
            name = "Exam",
            kind = PolicyKind.MODE,
            active = false,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )
        val busyPolicy = CallPolicy(
            id = "mode_busy",
            name = "Busy",
            kind = PolicyKind.MODE,
            active = false,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )

        try {
            // Empty modes view builds cleanly.
            val emptyViews = JarvisControlWidgetProvider.buildRemoteViews(
                context = app,
                assistantName = "Jarvis",
                isDisabled = false,
                modePolicies = emptyList(),
                activeModePolicy = null,
                handleUnknownCalls = false,
                silentAiCalls = false,
            )
            assertEquals(app.packageName, emptyViews.`package`)

            CallPolicyStore.initializeAtomic(
                context = app,
                voiceIdentity = VoiceIdentity(assistantName = "Jarvis", ownerName = "Hafiz"),
                groups = emptyList(),
                policies = listOf(examPolicy, busyPolicy),
            )

            val provider = JarvisControlWidgetProvider()

            // Master Disable / Enable CallPilot toggle.
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_DISABLE))
            assertTrue(CallPolicyStore.state.value.globalAiPaused)
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_DISABLE))
            assertFalse(CallPolicyStore.state.value.globalAiPaused)

            // Select MCP-defined modes (never activates removed Offline Busy fallback).
            provider.onReceive(
                app,
                Intent(JarvisControlWidgetProvider.ACTION_SELECT_POLICY_MODE).apply {
                    putExtra(JarvisControlWidgetProvider.EXTRA_POLICY_ID, "mode_exam")
                },
            )
            assertTrue(CallPolicyStore.state.value.policies.first { it.id == "mode_exam" }.active)
            assertFalse(CallPolicyStore.state.value.policies.first { it.id == "mode_busy" }.active)
            assertFalse(CallPolicyStore.state.value.offlineBusyFallbackActive)

            provider.onReceive(
                app,
                Intent(JarvisControlWidgetProvider.ACTION_SELECT_POLICY_MODE).apply {
                    putExtra(JarvisControlWidgetProvider.EXTRA_POLICY_ID, "mode_busy")
                },
            )
            assertFalse(CallPolicyStore.state.value.policies.first { it.id == "mode_exam" }.active)
            assertTrue(CallPolicyStore.state.value.policies.first { it.id == "mode_busy" }.active)

            // Select "Off" clears active modes without pausing CallPilot globally.
            provider.onReceive(
                app,
                Intent(JarvisControlWidgetProvider.ACTION_SELECT_POLICY_MODE).apply {
                    putExtra(JarvisControlWidgetProvider.EXTRA_POLICY_ID, "")
                },
            )
            assertTrue(CallPolicyStore.state.value.policies.none { it.active })
            assertFalse(CallPolicyStore.state.value.globalAiPaused)

            // Unknown calls toggle clears blockUnknownNumbers when turned ON.
            app.config.jarvisAutoAnswerUnknownCalls = false
            app.baseConfig.blockUnknownNumbers = true
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_UNKNOWN))
            assertTrue(app.config.jarvisAutoAnswerUnknownCalls)
            assertFalse(app.baseConfig.blockUnknownNumbers)
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_UNKNOWN))
            assertFalse(app.config.jarvisAutoAnswerUnknownCalls)

            // Silent AI calls toggle.
            app.config.silentAiCallsByDefault = false
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_SILENT))
            assertTrue(app.config.silentAiCallsByDefault)
            provider.onReceive(app, Intent(JarvisControlWidgetProvider.ACTION_TOGGLE_SILENT))
            assertFalse(app.config.silentAiCallsByDefault)

            val populatedViews = JarvisControlWidgetProvider.buildRemoteViews(
                context = app,
                assistantName = "Jarvis",
                isDisabled = false,
                modePolicies = listOf(examPolicy, busyPolicy),
                activeModePolicy = examPolicy.copy(active = true),
                handleUnknownCalls = true,
                silentAiCalls = true,
            )
            assertEquals(app.packageName, populatedViews.`package`)
        } finally {
            app.config.jarvisAutoAnswerUnknownCalls = origUnknown
            app.config.silentAiCallsByDefault = origSilent
            app.baseConfig.blockUnknownNumbers = origBlockUnknown
            CallPolicyStore.resetForTests(app)
        }
    }

    @Test
    fun actionInboxWidgetReflectsScheduledCallsHighNotesAndEmptyState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.scheduledCalls.value.toList().forEach { AiVaultStore.deleteScheduledCall(app, it.id) }
        AiVaultStore.callRecords.value.toList().forEach { AiVaultStore.deleteCallRecord(app, it.id) }
        AiSettingsStore.clearNotes(app)

        assertTrue(ActionInboxWidgetProvider.buildInboxLines(app).isEmpty())

        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Check dinner plans",
            scheduledAtMs = System.currentTimeMillis() + 600_000L,
        )
        val note = AiSettingsStore.addNote(
            context = app,
            kind = "message",
            title = "Ayush",
            detail = "Call back urgently",
            urgency = "high",
            callbackRequested = true,
        )
        try {
            val lines = ActionInboxWidgetProvider.buildInboxLines(app)
            assertEquals(2, lines.size)
            assertTrue(lines[0].title.contains("Mom"))
            assertTrue(lines[1].title.contains("Ayush"))

            val views = ActionInboxWidgetProvider.buildRemoteViews(app, lines)
            assertEquals(app.packageName, views.`package`)
        } finally {
            AiVaultStore.deleteScheduledCall(app, sched.id)
            AiSettingsStore.deleteNote(app, note.id)
        }
    }
}
