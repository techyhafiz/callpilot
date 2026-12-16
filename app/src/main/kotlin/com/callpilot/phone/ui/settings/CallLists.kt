package com.callpilot.phone.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.callpilot.phone.models.SpeedDial
import com.callpilot.phone.ui.components.*
import com.callpilot.phone.ui.theme.RelayTextTokens

@Composable
internal fun SettingsListPage(
    title: String,
    back: () -> Unit,
    action: @Composable () -> Unit = {},
    items: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().callPilotBackground().relayTopBarInsets().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(title, Modifier.weight(1f), style = RelayTextTokens.headlineMd)
            action()
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = items,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpeedDialPage(
    entries: List<SpeedDial>,
    assign: (SpeedDial) -> Unit,
    remove: (Set<Int>) -> Unit,
    back: () -> Unit,
) {
    var selection by remember { mutableStateOf(emptySet<Int>()) }
    fun toggle(id: Int) {
        selection = if (id in selection) selection - id else selection + id
    }
    val selecting = selection.isNotEmpty()
    BackHandler(enabled = selecting) { selection = emptySet() }
    SettingsListPage(
        if (selecting) "${selection.size} selected" else "Speed dial",
        back = { if (selecting) selection = emptySet() else back() },
        action = {
            if (selecting) TextButton(onClick = {
                remove(selection)
                selection = emptySet()
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
    ) {
        item {
            Text("Hold a digit on the keypad to call. Voicemail takes priority on 1.",
                Modifier.padding(vertical = 8.dp), style = RelayTextTokens.bodyMd)
        }
        item {
            PilotGroup {
                entries.forEachIndexed { index, entry ->
                    val assigned = entry.isValid()
                    val picked = entry.id in selection
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (picked) MaterialTheme.colorScheme.secondaryContainer else Color.White)
                            .semantics { selected = picked }
                            .combinedClickable(
                                enabled = !selecting || assigned,
                                role = Role.Button,
                                onLongClickLabel = if (assigned) "Select shortcut" else null,
                                onLongClick = if (assigned) ({ toggle(entry.id) }) else null,
                                onClick = { if (selecting) toggle(entry.id) else assign(entry) },
                            ).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Text(entry.id.toString(), style = RelayTextTokens.titleLg, color = MaterialTheme.colorScheme.primary)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if (assigned) entry.getName(LocalContext.current) else "Assign contact",
                                style = RelayTextTokens.titleMd,
                                color = if (assigned) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
                            if (assigned) Text(entry.number, style = RelayTextTokens.bodyMd)
                        }
                        when {
                            selecting && assigned -> Checkbox(checked = picked, onCheckedChange = null)
                            assigned -> IconButton(onClick = { remove(setOf(entry.id)) }) {
                                Icon(Icons.Outlined.RemoveCircleOutline, "Remove shortcut ${entry.id}")
                            }
                            !selecting -> Icon(Icons.Outlined.Add, null)
                        }
                    }
                    if (index < entries.lastIndex) HorizontalDivider(Modifier.padding(start = 66.dp),
                        color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

internal data class BlockedCaller(val number: String, val label: String, val name: String?)
internal enum class CallFilter(val title: String) {
    UNKNOWN("Numbers outside Contacts"), HIDDEN("Hidden numbers"), PROMOTIONAL("140 telemarketers")
}

@Composable
internal fun BlockedCallersPage(
    entries: List<BlockedCaller>?,
    filters: Set<CallFilter>,
    update: (CallFilter, Boolean) -> Unit,
    add: () -> Unit,
    unblock: (String) -> Unit,
    back: () -> Unit,
) {
    SettingsListPage("Blocked numbers", back, action = {
        IconButton(onClick = add) { Icon(Icons.Outlined.Add, "Block a number") }
    }) {
        item {
            PilotHeading("Call filters")
            PilotGroup {
                CallFilter.entries.forEach { filter ->
                    SettingsSwitchRow(filter.title, checked = filter in filters) { update(filter, it) }
                }
            }
        }
        item { PilotHeading("Blocked numbers", "Add", add) }
        if (entries == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (entries.isEmpty()) item { Text("No numbers blocked", style = RelayTextTokens.bodyLg) }
        else items(entries) { entry ->
            Row(
                Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    val name = entry.name?.takeIf { it.isNotBlank() && it != entry.number }
                    Text(name ?: entry.label, style = RelayTextTokens.titleMd)
                    if (name != null) Text(entry.label, style = RelayTextTokens.bodyMd)
                }
                TextButton(onClick = { unblock(entry.number) }) { Text("Unblock") }
            }
        }
    }
}
