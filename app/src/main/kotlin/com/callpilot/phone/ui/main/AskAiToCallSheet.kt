package com.callpilot.phone.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.contacts.Contact

private const val MIN_DIALABLE_DIGITS = 3
private const val DEFAULT_SCHEDULE_DELAY_MS = 30L * 60_000L

private val QUICK_OBJECTIVES = listOf(
    "Reschedule" to "Ask to reschedule our meeting to a later time.",
    "Check status" to "Check on the latest status and ask when it will be ready.",
    "Running late" to "Let them know I am running about 15 minutes late.",
)

/**
 * Outbound AI-call sheet retained for direct dialer entry points (Keypad / Contacts / Recents),
 * with contact search, quick suggestions, and an explicit confirmation step before dialing.
 */
@Composable
fun AskAiToCallSheetContent(
    recipientName: String,
    recipientNumber: String,
    recipientPhoto: String?,
    allowEditingNumber: Boolean = false,
    initialPrompt: String? = null,
    startScheduled: Boolean = false,
    contacts: List<Contact> = emptyList(),
    onPlaceAiCall: (targetNumber: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var targetNumber by remember(recipientNumber) { mutableStateOf(recipientNumber) }
    var pickedName by remember(recipientName) { mutableStateOf(recipientName) }
    var objective by remember(initialPrompt) { mutableStateOf(initialPrompt.orEmpty()) }
    var isScheduled by remember(startScheduled) { mutableStateOf(startScheduled) }
    var inReview by remember { mutableStateOf(false) }

    val cleanNumber = targetNumber.trim()
    val canReview = cleanNumber.count(Char::isDigit) >= MIN_DIALABLE_DIGITS && objective.trim().isNotEmpty()
    val showNumberEditor = allowEditingNumber || recipientNumber.isBlank()
    val headerTitle = pickedName.takeIf { it.isNotBlank() && it != "Select or type number" }
        ?: if (showNumberEditor) "Pick contact or enter number" else cleanNumber

    val matchingContacts = remember(targetNumber, contacts) {
        if (!showNumberEditor || contacts.isEmpty()) {
            emptyList()
        } else {
            val q = targetNumber.trim().lowercase()
            contacts.filter { c ->
                val name = c.getNameToDisplay().lowercase()
                val phone = c.phoneNumbers.firstOrNull()?.value.orEmpty()
                q.isEmpty() || name.contains(q) || phone.contains(q)
            }.take(4)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (inReview) {
            Text(
                text = if (isScheduled) "Review scheduled call" else "Review AI call",
                style = RelayTextTokens.headlineMd,
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(headerTitle, style = RelayTextTokens.titleMd)
                    Text(
                        text = cleanNumber,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = objective.trim(),
                        style = RelayTextTokens.bodyMd,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { inReview = false },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Edit") }
                Button(
                    onClick = {
                        val resolvedName = pickedName.takeIf {
                            it.isNotBlank() && it != "Select or type number"
                        }
                        if (isScheduled) {
                            val sched = AiVaultStore.addScheduledCall(
                                context = context,
                                recipientName = resolvedName ?: cleanNumber,
                                phoneNumber = cleanNumber,
                                objective = objective.trim(),
                                scheduledAtMs = System.currentTimeMillis() + DEFAULT_SCHEDULE_DELAY_MS,
                            )
                            ScheduledAiCallScheduler.schedule(context, sched)
                        } else {
                            onPlaceAiCall(cleanNumber, resolvedName, objective.trim())
                        }
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1.3f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isScheduled) "Schedule call" else "Place call")
                }
            }
            return
        }

        Text(text = headerTitle, style = RelayTextTokens.headlineMd)

        if (showNumberEditor) {
            OutlinedTextField(
                value = targetNumber,
                onValueChange = { next ->
                    targetNumber = next
                    if (pickedName.isNotBlank() && pickedName != "Select or type number") {
                        pickedName = ""
                    }
                },
                label = { Text("Phone number or contact") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("ask_ai_number_input"),
            )
            if (matchingContacts.isNotEmpty()) {
                Text(
                    text = "Quick pick from contacts",
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    matchingContacts.forEach { contact ->
                        val name = contact.getNameToDisplay()
                        val phone = contact.phoneNumbers.firstOrNull()?.value.orEmpty()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pickedName = name
                                    targetNumber = phone
                                },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(name, style = RelayTextTokens.titleMd)
                                Text(
                                    phone,
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = recipientNumber,
                style = RelayTextTokens.bodyMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            text = "Quick suggestions",
            style = RelayTextTokens.labelMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QUICK_OBJECTIVES.forEach { (label, promptText) ->
                FilterChip(
                    selected = objective.equals(promptText, ignoreCase = true),
                    onClick = { objective = promptText },
                    label = { Text(label) },
                )
            }
        }

        OutlinedTextField(
            value = objective,
            onValueChange = { objective = it },
            label = { Text("What should Jarvis say?") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(
                enabled = canReview,
                onClick = { inReview = true },
                shape = CircleShape,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Review call")
            }
        }
    }
}
