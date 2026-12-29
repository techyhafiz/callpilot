package com.callpilot.phone.ui.main

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.mcp.McpCloudClient
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ai.mcp.McpCommandExecutor
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ui.ai.AiCallDetailSheetContent
import com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent
import com.callpilot.phone.ui.ai.McpCloudLinkSheetContent
import com.callpilot.phone.ui.ai.PhonexaSetupWizardSheetContent
import com.callpilot.phone.ui.components.PilotGroup
import com.callpilot.phone.ui.components.PilotHeading
import com.callpilot.phone.ui.components.PilotRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelaySettingsIconButton
import com.callpilot.phone.ui.components.callPilotBackground
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Clean, strictly light-theme Jarvis Status Dashboard.
 * All Jarvis modes, contact groups, voice/tone/persona, caller rules, and training are configured
 * via external MCP chatbots (ChatGPT, Meta Muse, Gemini). This screen displays live read-only
 * status, MCP/Call Bridge health, emergency Pause All AI + offline Busy fallback, and call summaries.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    uiState: DialerMainUiState,
    onOpenSettings: () -> Unit,
    onSelectMode: (AssistantMode) -> Unit,
    modifier: Modifier = Modifier,
    showBottomHeroDock: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    onOpenKeypad: () -> Unit = {},
    onToggleBlockUnknown: (Boolean) -> Unit = {},
    onToggleBlockHidden: (Boolean) -> Unit = {},
    voiceCommandTriggerFlow: StateFlow<Long>? = null,
    onRequestMicPermissionForCommand: () -> Unit = {},
    onTriggerScheduledCallNow: (Long) -> Unit = {},
    onRequestDefaultDialer: () -> Unit = {},
    onRequestPermissions: () -> Unit = {},
    showWizardTriggerFlow: StateFlow<Long>? = null,
    openFullChatTriggerFlow: StateFlow<Long>? = null,
    openBridgeSetupTriggerFlow: StateFlow<Long>? = null,
    onConsumeVoiceCommandTrigger: () -> Unit = {},
    onConsumeWizardTrigger: () -> Unit = {},
    onConsumeFullChatTrigger: () -> Unit = {},
    onConsumeBridgeSetupTrigger: () -> Unit = {},
    onOpenContactsTab: () -> Unit = {},
    onPlaceAiCall: (number: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    onPlaceDirectCall: (number: String, name: String) -> Unit = { _, _ -> },
    onBlockPhoneNumber: (number: String) -> Unit = {},
    onUnblockPhoneNumber: (number: String) -> Unit = {},
    onStartSelfCall: () -> Unit = {},
    onStartMicTest: (withVoiceReply: Boolean) -> Unit = {},
    onPickWavForTest: (withVoiceReply: Boolean) -> Unit = {},
    onSelectModeWithTimer: ((mode: AssistantMode, durationMinutes: Int?, revertTo: AssistantMode) -> Unit)? = null,
    onClearModeTimer: (() -> Unit)? = null,
    onScheduleFutureMode: ((mode: AssistantMode, startsAtMs: Long, durationMinutes: Int?, revertTo: AssistantMode) -> Unit)? = null,
    onCancelScheduledMode: ((Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val policyState by CallPolicyStore.state.collectAsStateWithLifecycle()
    val mcpState by McpCloudConfigStore.state.collectAsStateWithLifecycle()
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
    val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
    val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val scheduledCalls by AiVaultStore.scheduledCalls.collectAsStateWithLifecycle()
    val callRecords by AiVaultStore.callRecords.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        CallPolicyStore.ensureLoaded(context)
        McpCloudConfigStore.ensureLoaded(context)
        AiSettingsStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
        PhonexaAdbBridgeManager.refreshStatus(context)
    }

    var showMcpLinkSheet by remember { mutableStateOf(false) }
    var showBridgeKeySheet by remember { mutableStateOf(false) }
    var showSetupWizardSheet by remember { mutableStateOf(false) }
    var inspectingPolicy by remember { mutableStateOf<CallPolicy?>(null) }
    var inspectingCallRecord by remember { mutableStateOf<AiCallRecord?>(null) }
    var syncingNow by remember { mutableStateOf(false) }

    val wizardTriggerTick by (showWizardTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(wizardTriggerTick) {
        if (wizardTriggerTick > 0L) {
            showSetupWizardSheet = true
            onConsumeWizardTrigger()
        }
    }

    val bridgeSetupTriggerTick by (openBridgeSetupTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(bridgeSetupTriggerTick) {
        if (bridgeSetupTriggerTick > 0L) {
            showBridgeKeySheet = true
            onConsumeBridgeSetupTrigger()
        }
    }

    val nowMs = System.currentTimeMillis()
    val activePolicies = policyState.policies.filter { PolicyEvaluator.isPolicyActiveNow(it, nowMs) }
    val pendingSchedules = scheduledCalls.filter {
        it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED
    }
    val recentAiCalls = callRecords.filter { it.direction != "self" }.take(8)
    val identity = policyState.voiceIdentity

    val statusHeadline = when {
        policyState.globalAiPaused -> "All AI Paused"
        policyState.offlineBusyFallbackActive -> "Busy (Offline Fallback)"
        !policyState.initialized -> "Not Initialized Yet"
        activePolicies.isNotEmpty() -> activePolicies.first().name
        else -> "Normal Dialer (Standby)"
    }
    val statusSubtext = when {
        policyState.globalAiPaused ->
            "Calls ring normally on your phone until you resume."
        policyState.offlineBusyFallbackActive ->
            "Local fallback active while offline. Repeat callers ring through."
        !policyState.initialized ->
            "Link CallPilot in ChatGPT or Meta Muse and ask it to initialize CallPilot."
        activePolicies.isNotEmpty() -> {
            val firstExp = activePolicies.first().matcher.expiresAtMs
            val expText = firstExp?.let { "Until ${McpCommandExecutor.formatIsoIst(it).substring(11, 16)} IST · " }.orEmpty()
            "$expText${activePolicies.size} active policy(s) · ${identity.globalNeverShare.size} safety locks"
        }
        else ->
            "${identity.assistantName} · ${identity.defaultVoice} · ${identity.defaultTone} · ${identity.defaultLanguage}"
    }

    val bridgeBadge = when (bridgeState.health) {
        BridgeHealth.ON -> "ON"
        BridgeHealth.BROKEN -> "Broken"
        BridgeHealth.OFF -> "OFF"
    }
    val mcpBadge = when {
        mcpState.isReadyForPush -> "Ready"
        mcpState.isPaired -> "Paired"
        else -> "Not linked"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .callPilotBackground()
            .relayTopBarInsets()
            .testTag("jarvis_list"),
        state = listState,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("heading") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.callpilot_logo), null, Modifier.size(34.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = identity.assistantName.ifBlank { "Jarvis" },
                    modifier = Modifier.weight(1f),
                    style = RelayTextTokens.displayLgMobile,
                )
                RelaySettingsIconButton(onClick = onOpenSettings)
            }
        }

        item("status_hero") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(statusHeadline, style = RelayTextTokens.headlineMd)
                            Text(
                                text = statusSubtext,
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!policyState.initialized && !mcpState.isPaired) {
                            Button(
                                onClick = { showMcpLinkSheet = true },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Text("Link MCP Worker")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    val nextPaused = !policyState.globalAiPaused
                                    CallPolicyStore.setGlobalAiPaused(context, nextPaused)
                                    if (nextPaused) onSelectMode(AssistantMode.OFF)
                                },
                                shape = CircleShape,
                                colors = if (policyState.globalAiPaused) {
                                    ButtonDefaults.filledTonalButtonColors(
                                        containerColor = RelayTheme.colors.successContainer,
                                        contentColor = RelayTheme.colors.onSuccessContainer,
                                    )
                                } else {
                                    ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(
                                    imageVector = if (policyState.globalAiPaused) {
                                        Icons.Outlined.PlayCircleOutline
                                    } else {
                                        Icons.Outlined.PauseCircleOutline
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (policyState.globalAiPaused) "Resume AI" else "Turn Off AI")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val nextBusy = !policyState.offlineBusyFallbackActive
                                CallPolicyStore.setOfflineBusyFallback(context, nextBusy)
                                onSelectMode(if (nextBusy) AssistantMode.BUSY else AssistantMode.OFF)
                            },
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (policyState.offlineBusyFallbackActive) "Busy: ON" else "Offline Busy")
                        }
                    }
                }
            }
        }

        item("connection_health") {
            PilotHeading("Connections", if (syncingNow) "Syncing..." else "Sync") {
                if (!syncingNow && mcpState.isPaired) {
                    syncingNow = true
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            McpCloudClient.drainPendingQueue(context, timeoutMs = 8_000L)
                        }
                        syncingNow = false
                        val msg = if (res.ok) "Synced (${res.appliedCount} applied)" else (res.error ?: "Sync failed")
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } else if (!mcpState.isPaired) {
                    showMcpLinkSheet = true
                }
            }
            PilotGroup {
                PilotRow(
                    title = "MCP Cloud Link",
                    icon = if (mcpState.isPaired) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                    value = mcpBadge,
                    detail = mcpState.lastActionSummary.ifBlank {
                        if (mcpState.isPaired) "${mcpState.workerUrl}/mcp" else "Tap to pair Cloudflare Worker"
                    },
                    divider = true,
                ) { showMcpLinkSheet = true }

                PilotRow(
                    title = "Call Audio Bridge",
                    icon = Icons.Outlined.Hearing,
                    value = bridgeBadge,
                    detail = if (bridgeState.health == BridgeHealth.BROKEN) {
                        bridgeState.errorMessage ?: "Bridge needs attention — tap to fix"
                    } else {
                        null
                    },
                    divider = aiSettings.geminiApiKey.isBlank(),
                ) { showBridgeKeySheet = true }

                if (aiSettings.geminiApiKey.isBlank()) {
                    PilotRow(
                        title = "Gemini API Key",
                        icon = Icons.Outlined.Key,
                        value = "Missing",
                        detail = "Required on-device for live call voice",
                        divider = false,
                    ) { showBridgeKeySheet = true }
                }
            }
        }

        item("compiled_policies") {
            PilotHeading("Policies (via MCP · ${policyState.policies.size})")
            PilotGroup {
                if (policyState.policies.isEmpty()) {
                    Text(
                        text = "No policies yet. Ask ChatGPT or Meta Muse to initialize CallPilot and define your modes, groups, and caller rules.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    policyState.policies.forEachIndexed { idx, policy ->
                        val isActiveNow = PolicyEvaluator.isPolicyActiveNow(policy, nowMs)
                        val actionLabel = when (policy.routing.action) {
                            PolicyRoutingAction.SCREEN_WITH_AI -> "AI Screen"
                            PolicyRoutingAction.RING_DIRECTLY -> "Ring"
                            PolicyRoutingAction.SILENCE_RING -> "Silence"
                            PolicyRoutingAction.REJECT_CALL -> "Reject"
                        }
                        val statusTag = if (isActiveNow) actionLabel else "Inactive"
                        val detailBits = buildList {
                            add(policy.matcher.target.name.lowercase().replace('_', ' '))
                            add("handoff: ${policy.handoff.mode.name.lowercase().replace('_', ' ')}")
                            if (policy.routing.repeatCallerBypass.enabled) {
                                add("${policy.routing.repeatCallerBypass.minCalls}x/${policy.routing.repeatCallerBypass.windowMinutes}m rings")
                            }
                        }.joinToString(" · ")
                        PilotRow(
                            title = policy.name,
                            icon = Icons.Outlined.Shield,
                            value = statusTag,
                            detail = detailBits,
                            selected = isActiveNow,
                            divider = idx < policyState.policies.lastIndex,
                        ) { inspectingPolicy = policy }
                    }
                }
            }
        }

        if (pendingSchedules.isNotEmpty()) {
            item("scheduled_calls") {
                PilotHeading("Scheduled AI Calls (${pendingSchedules.size})")
                PilotGroup {
                    pendingSchedules.forEachIndexed { idx, call ->
                        ScheduledCallStatusRow(
                            call = call,
                            showDivider = idx < pendingSchedules.lastIndex,
                            onCancel = {
                                ScheduledAiCallScheduler.cancel(context, call.id)
                                AiVaultStore.deleteScheduledCall(context, call.id)
                            },
                        )
                    }
                }
            }
        }

        item("recent_ai_calls") {
            PilotHeading("Recent AI Calls (${recentAiCalls.size})")
            PilotGroup {
                if (recentAiCalls.isEmpty()) {
                    Text(
                        text = "AI-handled call summaries and transcripts will appear here.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    recentAiCalls.forEachIndexed { idx, rec ->
                        val flag = when {
                            rec.needsAttention && !rec.attentionDismissed -> "Attention"
                            rec.callbackRequested -> "Callback"
                            else -> "${rec.durationSec}s"
                        }
                        PilotRow(
                            title = rec.callerName.ifBlank { rec.phoneNumber },
                            icon = Icons.Outlined.PhoneInTalk,
                            value = flag,
                            detail = rec.shortSummary.ifBlank { rec.modeLabel },
                            divider = idx < recentAiCalls.lastIndex,
                        ) { inspectingCallRecord = rec }
                    }
                }
            }
        }
    }

    if (showMcpLinkSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showMcpLinkSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            McpCloudLinkSheetContent(onDismiss = { showMcpLinkSheet = false })
        }
    }

    if (showBridgeKeySheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showBridgeKeySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiSetupAndPersonaSheetContent(
                settings = aiSettings,
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = { AiCallSessionManager.setGroqRescueEnabled(context, it) },
                onToggleIndicHindi = { AiCallSessionManager.setIndicHindiEnabled(context, it) },
                onDownloadIndic = { IndicConformerManager.startDownload(context) },
                onCancelIndicDownload = { IndicConformerManager.cancelDownload(context) },
                onDeleteIndic = { IndicConformerManager.deleteModel(context) },
                onSaveKeys = { gemini, groq -> AiSettingsStore.updateApiKeys(context, gemini, groq) },
                onSavePersona = { a, o, v, i -> AiSettingsStore.updatePersona(context, a, o, v, i) },
                onDismiss = { showBridgeKeySheet = false },
                initialFocusPersona = false,
            )
        }
    }

    if (showSetupWizardSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showSetupWizardSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PhonexaSetupWizardSheetContent(
                settings = aiSettings,
                bridgeState = bridgeState,
                contacts = uiState.contacts,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestPermissions = onRequestPermissions,
                onOpenExactAlarmSettings = { ScheduledAiCallScheduler.openExactAlarmSettings(context) },
                onOpenAdbSetup = {
                    showSetupWizardSheet = false
                    showBridgeKeySheet = true
                },
                onFinishAndOpenChat = { showSetupWizardSheet = false },
                onSkip = { showSetupWizardSheet = false },
            )
        }
    }

    inspectingPolicy?.let { pol ->
        RelayModalBottomSheet(
            onDismissRequest = { inspectingPolicy = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ReadOnlyPolicyDetailSheet(
                policy = pol,
                globalNeverShare = identity.globalNeverShare,
                onDismiss = { inspectingPolicy = null },
            )
        }
    }

    inspectingCallRecord?.let { rec ->
        RelayModalBottomSheet(
            onDismissRequest = { inspectingCallRecord = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiCallDetailSheetContent(
                record = rec,
                onCallBack = { onPlaceDirectCall(rec.phoneNumber, rec.callerName) },
                onAskAiCall = {
                    inspectingCallRecord = null
                    onPlaceAiCall(rec.phoneNumber, rec.callerName, "Follow up on previous call")
                },
                onDismissAttention = {
                    AiVaultStore.dismissCallAttention(context, rec.id)
                    inspectingCallRecord = null
                },
                onDelete = {
                    AiVaultStore.deleteCallRecord(context, rec.id)
                    inspectingCallRecord = null
                },
                onDismiss = { inspectingCallRecord = null },
            )
        }
    }
}

@Composable
private fun ScheduledCallStatusRow(
    call: ScheduledAiCall,
    showDivider: Boolean,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Event, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = call.recipientName.ifBlank { call.phoneNumber },
                style = RelayTextTokens.titleMd,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${ScheduledAiCallScheduler.formatScheduleTimeIst(call.scheduledAtMs)} · ${call.objective}",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onCancel) {
            Text("Cancel", color = MaterialTheme.colorScheme.error)
        }
    }
    if (showDivider) {
        androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 52.dp))
    }
}

@Composable
private fun ReadOnlyPolicyDetailSheet(
    policy: CallPolicy,
    globalNeverShare: List<String>,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(policy.name, style = RelayTextTokens.headlineMd)
        Text(
            text = "Managed via MCP · ${policy.kind.name} · Priority ${policy.priority}",
            style = RelayTextTokens.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Routing: ${policy.routing.action.name} · Delay ${policy.routing.answerDelaySec}s · Max ${policy.routing.maxCallDurationSec}s · Handoff ${policy.handoff.mode.name}",
            style = RelayTextTokens.bodyMd,
        )
        if (policy.dialogue.openingLine.isNotBlank()) {
            Text("Opening: \"${policy.dialogue.openingLine}\"", style = RelayTextTokens.bodyMd)
        }
        if (policy.dialogue.approvedFacts.isNotEmpty()) {
            Text("Approved Facts", style = RelayTextTokens.titleMd)
            policy.dialogue.approvedFacts.forEach { (k, v) ->
                Text("• $k: $v", style = RelayTextTokens.bodySm)
            }
        }
        val allForbidden = (globalNeverShare + policy.dialogue.forbiddenTopics).distinct()
        if (allForbidden.isNotEmpty()) {
            Text("Hard Never Share", style = RelayTextTokens.titleMd)
            Text(allForbidden.joinToString(", "), style = RelayTextTokens.bodySm)
        }
        if (policy.dialogue.branches.isNotEmpty()) {
            Text("Branches (${policy.dialogue.branches.size})", style = RelayTextTokens.titleMd)
            policy.dialogue.branches.forEach { b ->
                Text("• [${b.ifTopics.joinToString("/")}] → ${b.sayDirective}", style = RelayTextTokens.bodySm)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}
