package com.callpilot.phone.ui.main

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.R
import com.callpilot.phone.activities.AiDictionaryActivity
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ai.mcp.McpCommandExecutor
import com.callpilot.phone.ai.mcp.McpSyncEvents
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyContactGroup
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyKind
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.policy.PolicyTargetScope
import com.callpilot.phone.ai.policy.VoiceIdentity
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.ui.ai.AiCallDetailSheetContent
import com.callpilot.phone.ui.ai.CallBridgeAndKeySheetContent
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
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import org.fossify.commons.extensions.baseConfig

/**
 * Clean, strictly light-theme Jarvis Status & Mode Control Dashboard:
 * 1) Top header with single "Disable CallPilot" / "Enable CallPilot" button
 * 2) Mode selector (for MCP-defined modes + Normal/Off)
 * 3) Basic call switches ("Let Jarvis handle unknown calls" & "Silent AI calls") — ONLY on this page
 * 4) Compact 3-icon status strip for one-time setup (MCP, Bridge, Key)
 * 5) Read-only policies, scheduled AI calls, and recent AI calls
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
    val policyState by CallPolicyStore.state.collectAsStateWithLifecycle()
    val mcpState by McpCloudConfigStore.state.collectAsStateWithLifecycle()
    val shieldsRev by McpSyncEvents.shieldsRevision.collectAsStateWithLifecycle()
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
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

    var handleUnknownCalls by remember { mutableStateOf(context.config.jarvisAutoAnswerUnknownCalls) }
    var silentAiCalls by remember { mutableStateOf(context.config.silentAiCallsByDefault) }
    LaunchedEffect(policyState.updatedAtMs, mcpState.lastSyncMs, shieldsRev) {
        handleUnknownCalls = context.config.jarvisAutoAnswerUnknownCalls
        silentAiCalls = context.config.silentAiCallsByDefault
    }
    var showMcpLinkSheet by remember { mutableStateOf(false) }
    var showBridgeKeySheet by remember { mutableStateOf(false) }
    var showSetupWizardSheet by remember { mutableStateOf(false) }
    var showVoiceIdentitySheet by remember { mutableStateOf(false) }
    var inspectingGroup by remember { mutableStateOf<PolicyContactGroup?>(null) }
    var inspectingPolicy by remember { mutableStateOf<CallPolicy?>(null) }
    var inspectingCallRecord by remember { mutableStateOf<AiCallRecord?>(null) }

    val wizardTrigger = showWizardTriggerFlow?.collectAsStateWithLifecycle()?.value ?: 0L
    var lastHandledWizard by remember { mutableLongStateOf(0L) }
    LaunchedEffect(wizardTrigger) {
        if (wizardTrigger > 0L && wizardTrigger != lastHandledWizard) {
            lastHandledWizard = wizardTrigger
            showSetupWizardSheet = true
            onConsumeWizardTrigger()
        }
    }

    val bridgeTrigger = openBridgeSetupTriggerFlow?.collectAsStateWithLifecycle()?.value ?: 0L
    var lastHandledBridge by remember { mutableLongStateOf(0L) }
    LaunchedEffect(bridgeTrigger) {
        if (bridgeTrigger > 0L && bridgeTrigger != lastHandledBridge) {
            lastHandledBridge = bridgeTrigger
            showBridgeKeySheet = true
            onConsumeBridgeSetupTrigger()
        }
    }

    var expiryTick by remember { mutableLongStateOf(0L) }
    val nowMs = remember(policyState.updatedAtMs, expiryTick) { System.currentTimeMillis() }
    LaunchedEffect(policyState.policies, expiryTick) {
        val currentNow = System.currentTimeMillis()
        val nextBoundaryMs = policyState.policies
            .filter { it.enabled && it.active }
            .flatMap { listOfNotNull(it.matcher.startsAtMs, it.matcher.expiresAtMs) }
            .filter { it > currentNow }
            .minOrNull()
        if (nextBoundaryMs != null) {
            delay((nextBoundaryMs - currentNow).coerceAtLeast(250L) + 250L)
            expiryTick++
        }
    }
    val modePolicies = policyState.policies.filter { it.kind == PolicyKind.MODE }
    val activeModePolicy = modePolicies.firstOrNull { PolicyEvaluator.isPolicyActiveNow(it, nowMs) }
    val otherPolicies = policyState.policies.filter { it.kind != PolicyKind.MODE }
    val pendingSchedules = scheduledCalls.filter { it.status == ScheduledCallStatus.PENDING }
    val recentAiCalls = callRecords.filter { it.direction != "self" }.take(8)
    val identity = policyState.voiceIdentity
    val isDisabled = policyState.globalAiPaused

    val mcpReady = mcpState.isReadyForPush
    val bridgeHealth = bridgeState.health
    val keyReady = aiSettings.geminiApiKey.isNotBlank()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .callPilotBackground()
            .relayTopBarInsets()
            .testTag("jarvis_list"),
        state = listState,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Top bar + Disable CallPilot button right at the top
        item("heading") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(painterResource(R.drawable.callpilot_logo), null, Modifier.size(32.dp))
                Text(
                    text = identity.assistantName.ifBlank { "Jarvis" },
                    modifier = Modifier.weight(1f),
                    style = RelayTextTokens.displayLgMobile,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FilledTonalButton(
                    onClick = {
                        val nextDisabled = !isDisabled
                        CallPolicyStore.setGlobalAiPaused(context, nextDisabled)
                        if (nextDisabled) onSelectMode(AssistantMode.OFF)
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = if (isDisabled) {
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
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isDisabled) "Enable CallPilot" else "Disable CallPilot",
                        style = RelayTextTokens.labelMd,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                RelaySettingsIconButton(onClick = onOpenSettings)
            }
        }

        // 2. Mode selector right below top header
        item("modes_selector") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Modes", style = RelayTextTokens.titleMd)
                        Text(
                            text = when {
                                isDisabled -> "CallPilot Disabled"
                                activeModePolicy != null -> "Active: ${activeModePolicy.name}"
                                else -> "Normal (No mode)"
                            },
                            style = RelayTextTokens.labelMd,
                            color = if (isDisabled) {
                                MaterialTheme.colorScheme.error
                            } else if (activeModePolicy != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    if (modePolicies.isEmpty()) {
                        Text(
                            text = "No modes configured yet. Connect ChatGPT or Meta Muse via MCP and ask it to set up your modes.",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = !isDisabled && activeModePolicy == null,
                                onClick = {
                                    modePolicies.filter { it.active }.forEach { m ->
                                        CallPolicyStore.activatePolicy(
                                            context = context,
                                            policyId = m.id,
                                            active = false,
                                        )
                                    }
                                    CallPolicyStore.setGlobalAiPaused(context, false)
                                    onSelectMode(AssistantMode.OFF)
                                },
                                label = { Text("Off") },
                            )
                            modePolicies.forEach { mode ->
                                val selected = !isDisabled && activeModePolicy?.id == mode.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        CallPolicyStore.activatePolicy(
                                            context = context,
                                            policyId = mode.id,
                                            active = !selected,
                                            deactivateOtherModes = true,
                                            globalAiPaused = false,
                                        )
                                    },
                                    label = { Text(mode.name) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Two basic Jarvis call switches — ONLY on this page
        item("jarvis_basic_switches") {
            PilotGroup {
                JarvisBasicSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Let Jarvis handle unknown calls",
                    subtitle = "Auto-answer unsaved numbers after 3s",
                    checked = handleUnknownCalls,
                    onCheckedChange = { enabled ->
                        handleUnknownCalls = enabled
                        context.config.jarvisAutoAnswerUnknownCalls = enabled
                        if (enabled && context.baseConfig.blockUnknownNumbers) {
                            context.baseConfig.blockUnknownNumbers = false
                        }
                        CallPilotWidgetUpdater.refreshAll(context)
                    },
                )
                HorizontalDivider(Modifier.padding(start = 52.dp))
                JarvisBasicSwitchRow(
                    icon = Icons.Outlined.MicOff,
                    title = "Silent AI calls",
                    subtitle = "Mute speaker while Jarvis handles calls",
                    checked = silentAiCalls,
                    onCheckedChange = { enabled ->
                        silentAiCalls = enabled
                        context.config.silentAiCallsByDefault = enabled
                        CallPilotWidgetUpdater.refreshAll(context)
                    },
                )
            }
        }

        // 4. Compact 3-icon one-time setup strip (MCP · Bridge · Key)
        item("setup_icon_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactSetupIconTile(
                    icon = if (mcpState.isPaired) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                    label = "MCP",
                    status = when {
                        mcpReady -> "Ready"
                        mcpState.isPaired -> "Paired"
                        else -> "Link"
                    },
                    isGood = mcpReady,
                    isError = false,
                    onClick = { showMcpLinkSheet = true },
                    modifier = Modifier.weight(1f),
                )
                CompactSetupIconTile(
                    icon = Icons.Outlined.Hearing,
                    label = "Bridge",
                    status = when (bridgeHealth) {
                        BridgeHealth.ON -> "ON"
                        BridgeHealth.BROKEN -> "Fix"
                        BridgeHealth.OFF -> "OFF"
                    },
                    isGood = bridgeHealth == BridgeHealth.ON,
                    isError = bridgeHealth == BridgeHealth.BROKEN,
                    onClick = { showBridgeKeySheet = true },
                    modifier = Modifier.weight(1f),
                )
                CompactSetupIconTile(
                    icon = Icons.Outlined.Key,
                    label = "Key",
                    status = if (keyReady) "Set" else "Add",
                    isGood = keyReady,
                    isError = false,
                    onClick = { showBridgeKeySheet = true },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 4B. Synced Profile & Dictionary (visible once initialized or dictionary populated)
        if (policyState.initialized || aiSettings.dictionaryEntries.isNotEmpty()) {
            item("synced_profile") {
                val langLabel = identity.defaultLanguage.lowercase().replaceFirstChar { it.uppercase() }
                val dictPreview = aiSettings.dictionaryEntries.take(4).joinToString(", ") { it.word }
                    .ifBlank { "Add names & terms via MCP or tap to view" }
                PilotHeading("Synced Profile")
                PilotGroup {
                    PilotRow(
                        title = "Voice & Identity",
                        icon = Icons.Outlined.GraphicEq,
                        value = "${identity.defaultVoice} · ${identity.defaultTone}",
                        detail = "For ${identity.ownerName} · $langLabel · ${identity.globalNeverShare.size} safety locks",
                        divider = true,
                    ) { showVoiceIdentitySheet = true }
                    PilotRow(
                        title = "AI Dictionary",
                        icon = Icons.Outlined.Translate,
                        value = "${aiSettings.dictionaryEntries.size} saved",
                        detail = dictPreview,
                        divider = false,
                    ) { context.startActivity(Intent(context, AiDictionaryActivity::class.java)) }
                }
            }
        }

        // 4C. Synced Contact Groups (from MCP Compiled Policy Engine)
        if (policyState.groups.isNotEmpty()) {
            item("synced_contact_groups") {
                PilotHeading("Contact Groups (${policyState.groups.size})", "Contacts") {
                    onOpenContactsTab()
                }
                PilotGroup {
                    policyState.groups.forEachIndexed { idx, group ->
                        val matchedCount = if (uiState.contacts.isNotEmpty()) {
                            uiState.contacts.count { c ->
                                val name = c.getNameToDisplay(context)
                                val digits = c.phoneNumbers.map { CallPolicyStore.normalizeLast10(it.value) }.filter { it.isNotEmpty() }
                                PolicyEvaluator.matchesGroup(group, "", name) ||
                                    digits.any { d -> PolicyEvaluator.matchesGroup(group, d, name) }
                            }
                        } else {
                            maxOf(group.memberNumbers.size, group.memberNames.size)
                        }
                        val patternParts = buildList {
                            if (group.namePrefixes.isNotEmpty()) add("starts with ${group.namePrefixes.joinToString(", ")}")
                            if (group.nameSuffixes.isNotEmpty()) add("ends with ${group.nameSuffixes.joinToString(", ")}")
                            if (group.nameContains.isNotEmpty()) add("contains ${group.nameContains.joinToString(", ")}")
                        }
                        val detailText = when {
                            patternParts.isNotEmpty() -> patternParts.joinToString(" · ")
                            group.memberNames.isNotEmpty() -> {
                                val head = group.memberNames.take(3).joinToString(", ")
                                val extra = group.memberNames.size - 3
                                if (extra > 0) "$head +$extra" else head
                            }
                            group.notes.isNotBlank() -> group.notes
                            else -> "Managed via MCP"
                        }
                        PilotRow(
                            title = group.name,
                            icon = Icons.Outlined.Group,
                            value = "$matchedCount contacts",
                            detail = detailText,
                            divider = idx < policyState.groups.lastIndex,
                        ) { inspectingGroup = group }
                    }
                }
            }
        }

        // 5. Read-only rules & policies (managed via MCP)
        if (otherPolicies.isNotEmpty() || modePolicies.isNotEmpty()) {
            item("compiled_policies") {
                val allPolicies = policyState.policies
                PilotHeading("Rules & Policies (${allPolicies.size})")
                PilotGroup {
                    allPolicies.forEachIndexed { idx, policy ->
                        val isActiveNow = !isDisabled && PolicyEvaluator.isPolicyActiveNow(policy, nowMs)
                        val actionLabel = when (policy.routing.action) {
                            PolicyRoutingAction.SCREEN_WITH_AI -> "AI Screen"
                            PolicyRoutingAction.RING_DIRECTLY -> "Ring"
                            PolicyRoutingAction.SILENCE_RING -> "Silence"
                            PolicyRoutingAction.REJECT_CALL -> "Reject"
                        }
                        PilotRow(
                            title = policy.name,
                            icon = Icons.Outlined.Shield,
                            value = if (isActiveNow) actionLabel else "Inactive",
                            detail = "${policy.matcher.target.name.lowercase().replace('_', ' ')} · handoff ${policy.handoff.mode.name.lowercase().replace('_', ' ')}",
                            selected = isActiveNow,
                            divider = idx < allPolicies.lastIndex,
                        ) { inspectingPolicy = policy }
                    }
                }
            }
        }

        // 6. Scheduled AI Calls (with Cancel)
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

        // 7. Recent AI Calls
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
            CallBridgeAndKeySheetContent(onDismiss = { showBridgeKeySheet = false })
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

    if (showVoiceIdentitySheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showVoiceIdentitySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ReadOnlyVoiceIdentitySheet(
                identity = identity,
                onDismiss = { showVoiceIdentitySheet = false },
            )
        }
    }

    inspectingGroup?.let { grp ->
        val matchedLabels = if (uiState.contacts.isNotEmpty()) {
            uiState.contacts.mapNotNull { c ->
                val name = c.getNameToDisplay(context)
                val phone = c.phoneNumbers.firstOrNull()?.value.orEmpty()
                val digits = c.phoneNumbers.map { CallPolicyStore.normalizeLast10(it.value) }.filter { it.isNotEmpty() }
                val hit = PolicyEvaluator.matchesGroup(grp, "", name) ||
                    digits.any { d -> PolicyEvaluator.matchesGroup(grp, d, name) }
                if (hit) (if (phone.isNotBlank()) "$name ($phone)" else name) else null
            }
        } else {
            grp.memberNames.ifEmpty { grp.memberNumbers }
        }
        val linkedPolicies = policyState.policies.filter {
            it.matcher.target == PolicyTargetScope.GROUP && it.matcher.groupId == grp.id
        }
        RelayModalBottomSheet(
            onDismissRequest = { inspectingGroup = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ReadOnlyGroupDetailSheet(
                group = grp,
                matchedLabels = matchedLabels,
                linkedPolicies = linkedPolicies,
                onOpenContactsTab = {
                    inspectingGroup = null
                    onOpenContactsTab()
                },
                onDismiss = { inspectingGroup = null },
            )
        }
    }

    inspectingPolicy?.let { pol ->
        val targetGroupName = pol.matcher.groupId?.let { gid ->
            policyState.groups.firstOrNull { it.id == gid }?.name
        }
        RelayModalBottomSheet(
            onDismissRequest = { inspectingPolicy = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ReadOnlyPolicyDetailSheet(
                policy = pol,
                globalNeverShare = identity.globalNeverShare,
                targetGroupName = targetGroupName,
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
private fun CompactSetupIconTile(
    icon: ImageVector,
    label: String,
    status: String,
    isGood: Boolean,
    isError: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        isGood -> RelayTheme.colors.successContainer.copy(alpha = 0.55f)
        else -> RelayTheme.colors.surfaceContainerLowest
    }
    val tint = when {
        isError -> MaterialTheme.colorScheme.error
        isGood -> RelayTheme.colors.onSuccessContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = bg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Text(label, style = RelayTextTokens.labelMd, maxLines = 1, softWrap = false)
            Text(
                text = status,
                style = RelayTextTokens.labelSm,
                color = tint,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun JarvisBasicSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = RelayTextTokens.titleMd)
            Text(
                text = subtitle,
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
        HorizontalDivider(Modifier.padding(start = 52.dp))
    }
}

@Composable
private fun ReadOnlyVoiceIdentitySheet(
    identity: VoiceIdentity,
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
        Text("Voice & Identity", style = RelayTextTokens.headlineMd)
        Text(
            text = "Managed via MCP · Applies to all AI-handled calls",
            style = RelayTextTokens.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Owner: ${identity.ownerName}", style = RelayTextTokens.bodyMd)
        Text("Assistant: ${identity.assistantName}", style = RelayTextTokens.bodyMd)
        Text("Voice: ${identity.defaultVoice} · Tone: ${identity.defaultTone}", style = RelayTextTokens.bodyMd)
        Text(
            text = "Language: ${identity.defaultLanguage} · Length: ${identity.replyLength} · Disclosure: ${identity.disclosureMode}",
            style = RelayTextTokens.bodyMd,
        )
        if (identity.baseStyleNotes.isNotBlank()) {
            Text("Base Style Notes", style = RelayTextTokens.titleMd)
            Text(identity.baseStyleNotes, style = RelayTextTokens.bodySm)
        }
        if (identity.globalNeverShare.isNotEmpty()) {
            Text("Global Safety Locks (Never Share)", style = RelayTextTokens.titleMd)
            Text(identity.globalNeverShare.joinToString(", "), style = RelayTextTokens.bodySm)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}

@Composable
private fun ReadOnlyGroupDetailSheet(
    group: PolicyContactGroup,
    matchedLabels: List<String>,
    linkedPolicies: List<CallPolicy>,
    onOpenContactsTab: () -> Unit,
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
        Text(group.name, style = RelayTextTokens.headlineMd)
        Text(
            text = "Synced via MCP · ${matchedLabels.size} matched contacts",
            style = RelayTextTokens.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (group.namePrefixes.isNotEmpty()) {
            Text("Starts with: ${group.namePrefixes.joinToString(", ")}", style = RelayTextTokens.bodySm)
        }
        if (group.nameSuffixes.isNotEmpty()) {
            Text("Ends with: ${group.nameSuffixes.joinToString(", ")}", style = RelayTextTokens.bodySm)
        }
        if (group.nameContains.isNotEmpty()) {
            Text("Contains: ${group.nameContains.joinToString(", ")}", style = RelayTextTokens.bodySm)
        }
        if (group.notes.isNotBlank()) {
            Text("Notes: ${group.notes}", style = RelayTextTokens.bodySm)
        }
        if (linkedPolicies.isNotEmpty()) {
            Text("Linked Policies", style = RelayTextTokens.titleMd)
            linkedPolicies.forEach { p ->
                Text("• ${p.name} (${p.routing.action.name})", style = RelayTextTokens.bodySm)
            }
        }
        if (matchedLabels.isNotEmpty()) {
            Text("Members (${matchedLabels.size})", style = RelayTextTokens.titleMd)
            matchedLabels.take(25).forEach { label ->
                Text("• $label", style = RelayTextTokens.bodySm)
            }
            if (matchedLabels.size > 25) {
                Text("…and ${matchedLabels.size - 25} more", style = RelayTextTokens.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpenContactsTab) { Text("View in Contacts") }
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}

@Composable
private fun ReadOnlyPolicyDetailSheet(
    policy: CallPolicy,
    globalNeverShare: List<String>,
    targetGroupName: String? = null,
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
        if (policy.matcher.target == PolicyTargetScope.GROUP && !targetGroupName.isNullOrBlank()) {
            Text("Target Group: $targetGroupName", style = RelayTextTokens.bodyMd)
        }
        policy.matcher.expiresAtMs?.let { exp ->
            Text("Expires: ${McpCommandExecutor.formatIsoIst(exp)}", style = RelayTextTokens.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
