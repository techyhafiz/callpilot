package com.callpilot.phone.ui.ai

import android.Manifest
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiSettingsSnapshot
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.mcp.McpCloudClient
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ui.components.PilotGroup
import com.callpilot.phone.ui.components.PilotRow
import com.callpilot.phone.ui.components.callPilotBackground
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayTextTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.models.contacts.Contact

/**
 * Slim 3-step basic onboarding: Phone Permissions -> Call Bridge & Gemini Key -> MCP Cloud Link.
 * All Jarvis modes, contact groups, voice/tone, and rules are configured via external MCP chatbots.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhonexaSetupWizardSheetContent(
    settings: AiSettingsSnapshot,
    bridgeState: BridgeUiState,
    contacts: List<Contact>,
    onRequestDefaultDialer: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenAdbSetup: () -> Unit,
    onFinishAndOpenChat: () -> Unit,
    onSkip: () -> Unit,
    fullScreen: Boolean = false,
    isDefaultDialerOverride: Boolean? = null,
    hasCorePermissionsOverride: Boolean? = null,
    hasCallScreeningRole: Boolean = false,
    onRequestCallScreeningRole: () -> Unit = {},
    onFinish: () -> Unit = onFinishAndOpenChat,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mcpState by McpCloudConfigStore.state.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var geminiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var workerUrl by remember(mcpState.workerUrl) { mutableStateOf(mcpState.workerUrl) }
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var pairingBusy by remember { mutableStateOf(false) }
    var pairingStatus by remember { mutableStateOf<String?>(null) }

    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick += 1
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isDefaultDialer = isDefaultDialerOverride ?: remember(resumeTick) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName
            }
        }.getOrDefault(false)
    }
    val hasCorePermissions = hasCorePermissionsOverride ?: remember(resumeTick) {
        listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.RECORD_AUDIO,
        ).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }
    val effectiveScreeningRole = hasCallScreeningRole || remember(resumeTick, isDefaultDialer) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
            } else {
                isDefaultDialer
            }
        }.getOrDefault(false)
    }
    val exactAlarmsAllowed = remember(resumeTick) {
        ScheduledAiCallScheduler.canScheduleExactAlarms(context)
    }

    BackHandler(enabled = step > 0) { step -= 1 }

    Column(
        modifier = (if (fullScreen) Modifier.fillMaxSize().callPilotBackground().relayTopBarInsets() else Modifier.fillMaxWidth())
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(painterResource(R.drawable.callpilot_logo), null, Modifier.size(30.dp))
                Text("CallPilot Setup (${step + 1}/3)", style = RelayTextTokens.titleLg)
            }
            TextButton(
                onClick = {
                    AiVaultStore.markSetupWizardCompleted(context, true)
                    onSkip()
                },
            ) { Text("Skip") }
        }

        when (step) {
            0 -> {
                Text("Basic Phone Access", style = RelayTextTokens.headlineMd)
                Text(
                    text = "Grant core dialer permissions so CallPilot can place, screen, and answer calls.",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PilotGroup {
                    PilotRow(
                        title = "Default Phone App",
                        icon = Icons.Outlined.PhoneAndroid,
                        value = if (isDefaultDialer) "Ready" else "Set",
                        selected = isDefaultDialer,
                        divider = true,
                        action = onRequestDefaultDialer,
                    )
                    PilotRow(
                        title = "Calls, Contacts & Mic",
                        icon = Icons.Outlined.Security,
                        value = if (hasCorePermissions) "Granted" else "Allow",
                        selected = hasCorePermissions,
                        divider = true,
                        action = onRequestPermissions,
                    )
                    PilotRow(
                        title = "Caller ID & Screening",
                        icon = Icons.Outlined.Shield,
                        value = if (effectiveScreeningRole) "Ready" else "Enable",
                        selected = effectiveScreeningRole,
                        divider = true,
                        action = onRequestCallScreeningRole,
                    )
                    PilotRow(
                        title = "Exact Alarms (Scheduled Calls)",
                        icon = Icons.Outlined.NotificationsActive,
                        value = if (exactAlarmsAllowed) "Allowed" else "Allow",
                        selected = exactAlarmsAllowed,
                        divider = false,
                        action = onOpenExactAlarmSettings,
                    )
                }
            }

            1 -> {
                Text("Live Call Audio & Voice Key", style = RelayTextTokens.headlineMd)
                Text(
                    text = "Live on-call speech uses Gemini directly on your phone and requires the Call Audio Bridge.",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = { geminiKey = it },
                    label = { Text("Gemini API Key (for live call voice)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                PilotGroup {
                    PilotRow(
                        title = "Call Audio Bridge",
                        icon = Icons.Outlined.Hearing,
                        value = when (bridgeState.health) {
                            BridgeHealth.ON -> "ON"
                            BridgeHealth.BROKEN -> "Broken"
                            BridgeHealth.OFF -> "OFF"
                        },
                        detail = "Required for injecting AI voice into cellular calls",
                        divider = false,
                        action = {
                            if (geminiKey.trim() != settings.geminiApiKey) {
                                AiSettingsStore.updateApiKeys(context, geminiKey.trim(), settings.groqApiKey)
                            }
                            onOpenAdbSetup()
                        },
                    )
                }
            }

            else -> {
                Text("Connect Your AI via MCP", style = RelayTextTokens.headlineMd)
                Text(
                    text = "Enter your Cloudflare Worker URL and Admin Passphrase — CallPilot pairs itself automatically. Then tell ChatGPT or Meta Muse to initialize CallPilot and define your modes, groups, and caller rules.",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = workerUrl,
                    onValueChange = { workerUrl = it },
                    label = { Text("Cloudflare Worker URL (optional now)") },
                    placeholder = { Text("https://callpilot-mcp.your-subdomain.workers.dev") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Admin Passphrase") },
                    placeholder = { Text("Enter your private passphrase") },
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!pairingStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = pairingStatus.orEmpty(),
                            style = RelayTextTokens.bodySm,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                OutlinedButton(
                    enabled = !pairingBusy && workerUrl.trim().isNotEmpty() && passphrase.trim().isNotEmpty(),
                    onClick = {
                        pairingBusy = true
                        pairingStatus = null
                        val urlInput = workerUrl
                        val passInput = passphrase
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                McpCloudClient.autoPairWithPassphrase(context, urlInput, passInput)
                            }
                            if (res.ok) {
                                passphrase = ""
                                pairingStatus = "Auto-paired & registered with Cloudflare MCP."
                            } else {
                                pairingStatus = res.error ?: "Auto-pairing failed."
                            }
                            pairingBusy = false
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                ) {
                    if (pairingBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (mcpState.isPaired) "Re-Pair Automatically" else "Connect & Auto-Pair")
                    }
                }
                if (mcpState.isPaired) {
                    PilotGroup {
                        PilotRow(
                            title = "Linked Worker",
                            icon = Icons.Outlined.CloudDone,
                            value = if (mcpState.isReadyForPush) "Push Ready" else "Paired",
                            detail = "${mcpState.workerUrl}/mcp",
                            divider = false,
                        ) {}
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (step > 0) {
                OutlinedButton(
                    enabled = !pairingBusy,
                    onClick = { step -= 1 },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Back") }
            }
            Button(
                enabled = !pairingBusy,
                onClick = {
                    if (step == 1 && geminiKey.trim() != settings.geminiApiKey) {
                        AiSettingsStore.updateApiKeys(context, geminiKey.trim(), settings.groqApiKey)
                    }
                    if (step < 2) {
                        step += 1
                    } else if (!mcpState.isPaired && workerUrl.trim().isNotEmpty() && passphrase.trim().isNotEmpty()) {
                        pairingBusy = true
                        pairingStatus = null
                        val urlInput = workerUrl
                        val passInput = passphrase
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                McpCloudClient.autoPairWithPassphrase(context, urlInput, passInput)
                            }
                            pairingBusy = false
                            if (res.ok) {
                                passphrase = ""
                                AiVaultStore.markSetupWizardCompleted(context, true)
                                onFinish()
                            } else {
                                pairingStatus = res.error ?: "Auto-pairing failed."
                            }
                        }
                    } else {
                        AiVaultStore.markSetupWizardCompleted(context, true)
                        onFinish()
                    }
                },
                shape = CircleShape,
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp),
            ) {
                Text(if (step < 2) "Continue" else "Finish Setup")
            }
        }
    }
}
