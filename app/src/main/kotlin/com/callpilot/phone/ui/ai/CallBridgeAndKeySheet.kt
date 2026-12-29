package com.callpilot.phone.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.bridge.AutoSetupPhase
import com.callpilot.phone.ai.bridge.BridgeAutoSetupController
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeStatus
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.launch

/**
 * Minimal, strictly Light-Theme sheet for the ONLY two on-device call-audio essentials:
 * 1) Call Audio Bridge (guided auto-setup)
 * 2) Gemini API Key (used on-device for live call voice)
 *
 * All persona, voice, tone, groups, modes, and rules live in MCP — zero legacy clutter here.
 */
@Composable
fun CallBridgeAndKeySheetContent(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val autoSetupState by BridgeAutoSetupController.state.collectAsStateWithLifecycle()

    var geminiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var keySaved by remember { mutableStateOf(false) }
    var showManualPairing by remember { mutableStateOf(false) }
    var manualPort by remember { mutableStateOf("") }
    var userEditedPort by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    var manualBusy by remember { mutableStateOf(false) }

    LaunchedEffect(bridgeState.pairingPort, userEditedPort) {
        val discovered = bridgeState.pairingPort
        if (!userEditedPort && discovered != null && discovered > 0) {
            manualPort = discovered.toString()
        }
    }

    LaunchedEffect(Unit) {
        AiSettingsStore.ensureLoaded(context)
        PhonexaAdbBridgeManager.refreshStatus(context)
        BridgeAutoSetupController.refreshPermissions(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                BridgeAutoSetupController.resumeAfterPermissionReturn(context)
                scope.launch { PhonexaAdbBridgeManager.refreshStatus(context) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val bridgeHealth = bridgeState.health

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Call Audio & Key", style = RelayTextTokens.headlineMd)

        // Card 1: Call Audio Bridge (Guided Auto-Setup ONLY)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(
                1.dp,
                when (bridgeHealth) {
                    BridgeHealth.ON -> RelayTheme.colors.success.copy(alpha = 0.45f)
                    BridgeHealth.BROKEN -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    BridgeHealth.OFF -> MaterialTheme.colorScheme.outlineVariant
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (bridgeHealth == BridgeHealth.ON) {
                                Icons.Outlined.CheckCircle
                            } else {
                                Icons.Outlined.Security
                            },
                            contentDescription = null,
                            tint = when (bridgeHealth) {
                                BridgeHealth.ON -> RelayTheme.colors.success
                                BridgeHealth.BROKEN -> MaterialTheme.colorScheme.error
                                BridgeHealth.OFF -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Text("CallPilot Call Bridge", style = RelayTextTokens.titleMd)
                    }
                    Surface(
                        shape = CircleShape,
                        color = when (bridgeHealth) {
                            BridgeHealth.ON -> RelayTheme.colors.successContainer
                            BridgeHealth.BROKEN -> MaterialTheme.colorScheme.errorContainer
                            BridgeHealth.OFF -> MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Text(
                            text = when (bridgeHealth) {
                                BridgeHealth.ON -> "ON"
                                BridgeHealth.BROKEN -> "Broken"
                                BridgeHealth.OFF -> "OFF"
                            },
                            style = RelayTextTokens.labelSm,
                            color = when (bridgeHealth) {
                                BridgeHealth.ON -> RelayTheme.colors.onSuccessContainer
                                BridgeHealth.BROKEN -> MaterialTheme.colorScheme.onErrorContainer
                                BridgeHealth.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }

                Text(
                    text = bridgeState.statusDetail,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                bridgeState.errorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                val autoBusy = BridgeAutoSetupController.isSessionActive ||
                    autoSetupState.phase == AutoSetupPhase.NEEDS_OVERLAY ||
                    autoSetupState.phase == AutoSetupPhase.NEEDS_ACCESSIBILITY

                if (autoSetupState.statusText.isNotBlank()) {
                    Text(
                        text = autoSetupState.statusText,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                autoSetupState.errorText?.let { autoErr ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = autoErr,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (bridgeHealth != BridgeHealth.ON) {
                    if (autoBusy) {
                        OutlinedButton(
                            onClick = { BridgeAutoSetupController.cancelAutoSetup(context) },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        ) { Text("Cancel Auto-Setup") }
                    } else {
                        Button(
                            onClick = { BridgeAutoSetupController.startAutoSetup(context) },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        ) {
                            Text(
                                if (bridgeHealth == BridgeHealth.BROKEN) {
                                    "Fix & Auto-Setup Call Bridge"
                                } else {
                                    "Auto-Setup Call Bridge (Guided)"
                                },
                            )
                        }
                    }

                    RelayAdaptiveButtonRow(horizontalSpacing = 8.dp, verticalSpacing = 8.dp) {
                        StatusPermPill(
                            label = if (autoSetupState.hasOverlay) "Overlay: On" else "Overlay: Grant",
                            granted = autoSetupState.hasOverlay,
                            onClick = { BridgeAutoSetupController.openOverlayPermissionSettings(context) },
                        )
                        StatusPermPill(
                            label = if (autoSetupState.hasAccessibility) "Accessibility: On" else "Accessibility: Grant",
                            granted = autoSetupState.hasAccessibility,
                            onClick = { BridgeAutoSetupController.openAccessibilitySettings(context) },
                        )
                    }

                    TextButton(
                        onClick = {
                            val next = !showManualPairing
                            showManualPairing = next
                            if (next &&
                                bridgeState.status != BridgeStatus.SEARCHING_PAIRING &&
                                bridgeState.status != BridgeStatus.PAIRING_PORT_FOUND
                            ) {
                                PhonexaAdbBridgeManager.startPairingWatcher(context)
                            }
                        },
                        modifier = Modifier.align(Alignment.Start),
                    ) {
                        Text(
                            if (showManualPairing) "Hide manual pairing code" else "Manual pairing code (fallback)",
                            style = RelayTextTokens.labelSm,
                        )
                    }

                    if (showManualPairing) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = manualPort,
                                        onValueChange = {
                                            manualPort = it.filter { ch -> ch.isDigit() }.take(5)
                                            userEditedPort = true
                                        },
                                        label = { Text("Port") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(0.9f),
                                    )
                                    OutlinedTextField(
                                        value = manualCode,
                                        onValueChange = {
                                            manualCode = it.filter { ch -> ch.isDigit() }.take(6)
                                        },
                                        label = { Text("6-digit Code") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1.1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            PhonexaAdbBridgeManager.startPairingWatcher(context)
                                            PhonexaAdbBridgeManager.openWirelessDebuggingSettings(context)
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                    ) { Text("Open Settings", maxLines = 1) }
                                    Button(
                                        enabled = !manualBusy && manualCode.length == 6,
                                        onClick = {
                                            manualBusy = true
                                            val parsedPort = manualPort.toIntOrNull()
                                            scope.launch {
                                                PhonexaAdbBridgeManager.pairAndStartBridge(
                                                    context = context,
                                                    pairingCode = manualCode,
                                                    explicitPort = parsedPort,
                                                )
                                                manualBusy = false
                                            }
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1.2f).heightIn(min = 42.dp),
                                    ) { Text(if (manualBusy) "Pairing..." else "Pair & Start", maxLines = 1) }
                                }
                                Text(
                                    text = "Tip: keep the pairing code popup open and reply from the notification shade (switching apps closes Android's pairing port).",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { scope.launch { PhonexaAdbBridgeManager.refreshStatus(context) } },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Re-check Bridge Status") }
            }
        }

        // Card 2: Gemini API Key (only on-device key needed for live voice)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Outlined.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                    Text("Gemini API Key", style = RelayTextTokens.titleMd)
                }
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = {
                        geminiKey = it
                        keySaved = false
                    },
                    label = { Text("Live call voice key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showKey) "Hide key" else "Show key",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        AiSettingsStore.updateApiKeys(context, geminiKey.trim(), settings.groqApiKey)
                        keySaved = true
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text(if (keySaved) "Key Saved" else "Save Key")
                }
            }
        }

        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
            Text("Done")
        }
    }
}

@Composable
private fun StatusPermPill(
    label: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (granted) RelayTheme.colors.successContainer else RelayTheme.colors.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = RelayTextTokens.labelSm,
                color = if (granted) {
                    RelayTheme.colors.onSuccessContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
