package com.callpilot.phone.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.mcp.CallPilotFirebaseMessagingService
import com.callpilot.phone.ai.mcp.McpCloudClient
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ai.mcp.McpCommandExecutor
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun McpCloudLinkSheetContent(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mcpState by McpCloudConfigStore.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        McpCloudConfigStore.ensureLoaded(context)
        if (mcpState.isPaired) {
            CallPilotFirebaseMessagingService.refreshAndRegisterTokenAsync(context)
        }
    }

    var workerUrl by remember(mcpState.workerUrl) { mutableStateOf(mcpState.workerUrl) }
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val badgeText = when {
        mcpState.isReadyForPush -> "Push Ready"
        mcpState.isPaired -> "Paired"
        else -> "Not Linked"
    }
    val badgeBg = when {
        mcpState.isReadyForPush -> RelayTheme.colors.successContainer
        mcpState.isPaired -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when {
        mcpState.isReadyForPush -> RelayTheme.colors.onSuccessContainer
        mcpState.isPaired -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("MCP Cloud Link", style = RelayTextTokens.headlineMd)
            Surface(shape = CircleShape, color = badgeBg) {
                Text(
                    text = badgeText,
                    style = RelayTextTokens.labelSm,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Text(
            text = "Enter your Cloudflare MCP Worker URL and Admin Passphrase — CallPilot automatically fetches the pairing token and links itself.",
            style = RelayTextTokens.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (mcpState.isPaired) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("MCP Endpoint (API Key Auth)", style = RelayTextTokens.labelSm)
                        Text("${mcpState.workerUrl}/mcp", style = RelayTextTokens.bodySm)
                        Text(
                            "API Key: your Admin Passphrase (Authorization: Bearer or X-API-Key)",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (mcpState.lastSyncMs > 0L) {
                            Text(
                                "Last synced: ${McpCommandExecutor.formatIsoIst(mcpState.lastSyncMs)}",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("CallPilot MCP URL", "${mcpState.workerUrl}/mcp"))
                            Toast.makeText(context, "Copied MCP URL", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy MCP URL")
                    }
                }
            }
        }

        OutlinedTextField(
            value = workerUrl,
            onValueChange = { workerUrl = it },
            label = { Text("Cloudflare Worker URL") },
            placeholder = { Text("https://callpilot-mcp.your-subdomain.workers.dev") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = passphrase,
            onValueChange = { passphrase = it },
            label = { Text("Admin Passphrase") },
            placeholder = { Text("Enter your private passphrase") },
            singleLine = true,
            visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassphrase = !showPassphrase }) {
                    Icon(
                        imageVector = if (showPassphrase) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        val displayMsg = statusMessage ?: mcpState.lastError
        if (!displayMsg.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = displayMsg,
                    style = RelayTextTokens.bodySm,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Button(
            enabled = !busy && workerUrl.trim().isNotEmpty() && passphrase.trim().isNotEmpty(),
            onClick = {
                busy = true
                statusMessage = null
                val urlInput = workerUrl
                val passInput = passphrase
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        McpCloudClient.autoPairWithPassphrase(context, urlInput, passInput)
                    }
                    if (res.ok) {
                        passphrase = ""
                        statusMessage = "Auto-paired & registered with Cloudflare MCP."
                    } else {
                        statusMessage = res.error ?: "Pairing failed."
                    }
                    busy = false
                }
            },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (mcpState.isPaired) "Re-Pair Automatically" else "Connect & Auto-Pair")
            }
        }

        if (mcpState.isPaired) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        statusMessage = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                McpCloudClient.drainPendingQueue(context, timeoutMs = 8_000L)
                            }
                            statusMessage = if (res.ok) {
                                "Synced: applied ${res.appliedCount}, skipped ${res.skippedExpiredCount} expired."
                            } else {
                                res.error ?: "Sync failed."
                            }
                            busy = false
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Queue")
                }

                TextButton(
                    enabled = !busy,
                    onClick = {
                        McpCloudConfigStore.clearPairing(context)
                        passphrase = ""
                        statusMessage = "Unlinked from Cloudflare MCP."
                    },
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.CloudOff, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Unlink", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
            Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Done")
        }
    }
}
