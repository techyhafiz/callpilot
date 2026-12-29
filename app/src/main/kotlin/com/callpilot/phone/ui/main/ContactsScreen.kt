package com.callpilot.phone.ui.main

import com.callpilot.phone.ui.ai.CallerRuleOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.layout.*
import com.callpilot.phone.ui.components.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallerGroup
import com.callpilot.phone.ai.AiDisclosureMode
import com.callpilot.phone.ai.AiPersonaProfile
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GroupCallAction
import com.callpilot.phone.ai.GroupLanguage
import com.callpilot.phone.ai.ReplyLength
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.PolicyContactGroup
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.policy.PolicyTargetScope
import com.callpilot.phone.ui.ai.StudioFieldLabel
import com.callpilot.phone.ui.ai.StudioSelectableChip
import com.callpilot.phone.ui.ai.StudioTextField
import com.callpilot.phone.ui.ai.StudioToneTagRows
import com.callpilot.phone.ui.ai.copyToClipboard
import com.callpilot.phone.ui.ai.parseCommaList
import com.callpilot.phone.ui.ai.readClipboardText
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayFilterChip
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelaySearchBar
import com.callpilot.phone.ui.components.RelaySettingsIconButton
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.contacts.Contact

private sealed class ContactsGroupEntry {
    abstract val key: String
    abstract val name: String

    data class McpGroup(val group: PolicyContactGroup) : ContactsGroupEntry() {
        override val key: String = "mcp_${group.id}"
        override val name: String = group.name
    }

    data class LegacyGroup(val group: AiCallerGroup) : ContactsGroupEntry() {
        override val key: String = "legacy_${group.id}"
        override val name: String = group.name
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    uiState: DialerMainUiState,
    onOpenSettings: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onCallContact: (Contact) -> Unit,
    onOpenContactDetails: (Contact) -> Unit,
    onAddNewContact: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val policyState by CallPolicyStore.state.collectAsStateWithLifecycle()
    val callerGroups by AiVaultStore.callerGroups.collectAsStateWithLifecycle()
    val personas by AiVaultStore.personas.collectAsStateWithLifecycle()
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        CallPolicyStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
        AiSettingsStore.ensureLoaded(context)
    }

    var selectedGroupName by remember { mutableStateOf<String?>(null) }
    var editingGroup by remember { mutableStateOf<AiCallerGroup?>(null) }

    val mcpGroupNamesLower = remember(policyState.groups) {
        policyState.groups.map { it.name.trim().lowercase() }.toSet()
    }
    val unifiedGroups = remember(policyState.groups, callerGroups, mcpGroupNamesLower) {
        buildList<ContactsGroupEntry> {
            policyState.groups.forEach { add(ContactsGroupEntry.McpGroup(it)) }
            callerGroups.forEach { legacy ->
                if (legacy.name.trim().lowercase() !in mcpGroupNamesLower) {
                    add(ContactsGroupEntry.LegacyGroup(legacy))
                }
            }
        }
    }
    val selectedGroup = remember(unifiedGroups, selectedGroupName) {
        unifiedGroups.firstOrNull { it.name.equals(selectedGroupName, ignoreCase = true) }
    }

    val contactGroupLabels = remember(uiState.filteredContacts, unifiedGroups) {
        val map = HashMap<Int, List<String>>()
        for (item in uiState.filteredContacts) {
            val phoneDigits = item.contact.phoneNumbers.map {
                CallPolicyStore.normalizeLast10(it.normalizedNumber.ifBlank { it.value })
            }.filter { it.length >= 6 }
            val androidGroupNames = item.contact.groups.map { it.title.trim().lowercase() }.toSet()
            val matched = LinkedHashSet<String>()
            val matchedLower = HashSet<String>()
            fun addUnique(label: String) {
                val key = label.trim().lowercase()
                if (key.isNotEmpty() && matchedLower.add(key)) {
                    matched.add(label)
                }
            }
            for (entry in unifiedGroups) {
                when (entry) {
                    is ContactsGroupEntry.McpGroup -> {
                        val grp = entry.group
                        val titleMatch = grp.name.trim().lowercase() in androidGroupNames
                        val ruleMatch = PolicyEvaluator.matchesGroup(grp, "", item.displayName) ||
                            phoneDigits.any { pd -> PolicyEvaluator.matchesGroup(grp, pd, item.displayName) }
                        if (titleMatch || ruleMatch) addUnique(grp.name)
                    }
                    is ContactsGroupEntry.LegacyGroup -> {
                        val grp = entry.group
                        if (!grp.isBuiltInUnknown) {
                            val titleMatch = grp.name.trim().lowercase() in androidGroupNames
                            val nameMatch = grp.memberNames.any { it.equals(item.displayName, ignoreCase = true) }
                            val phoneMatch = phoneDigits.any { pd ->
                                grp.memberPhones.any { gp -> CallPolicyStore.normalizeLast10(gp) == pd }
                            }
                            if (titleMatch || nameMatch || phoneMatch) addUnique(grp.name)
                        }
                    }
                }
            }
            if (matched.isNotEmpty()) {
                map[item.contact.rawId] = matched.toList()
            }
        }
        map
    }

    val displayedContacts = remember(uiState.filteredContacts, selectedGroup, contactGroupLabels) {
        when {
            selectedGroup == null -> uiState.filteredContacts
            selectedGroup is ContactsGroupEntry.LegacyGroup && selectedGroup.group.isBuiltInUnknown -> emptyList()
            else -> uiState.filteredContacts.filter { item ->
                contactGroupLabels[item.contact.rawId]?.any {
                    it.equals(selectedGroup.name, ignoreCase = true)
                } == true
            }
        }
    }

    var groupsOpen by remember { mutableStateOf(false) }
    if (groupsOpen) PilotSheet("Groups", { groupsOpen = false }) {
        PilotGroup {
            PilotRow("All contacts", Icons.Outlined.People, selected = selectedGroup == null) {
                selectedGroupName = null
                groupsOpen = false
            }
            unifiedGroups.forEach { entry ->
                val isUnknown = entry is ContactsGroupEntry.LegacyGroup && entry.group.isBuiltInUnknown
                val count = contactGroupLabels.values.count { names -> names.any { it.equals(entry.name, true) } }
                val detail = if (entry is ContactsGroupEntry.McpGroup) {
                    val rules = buildMcpGroupRuleSummary(entry.group)
                    rules.ifBlank { "Synced via MCP" }
                } else {
                    null
                }
                PilotRow(
                    title = entry.name,
                    icon = Icons.Outlined.Group,
                    value = if (isUnknown) null else count.toString(),
                    detail = detail,
                    selected = entry.key == selectedGroup?.key,
                    divider = entry != unifiedGroups.last(),
                ) {
                    selectedGroupName = entry.name
                    groupsOpen = false
                }
            }
        }
    }
    LaunchedEffect(selectedGroupName) { listState.scrollToItem(0) }
    Column(modifier.fillMaxSize().callPilotBackground()) {
        Column(Modifier.fillMaxWidth().relayTopBarInsets().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Contacts", Modifier.weight(1f), style = RelayTextTokens.displayLgMobile)
                IconButton(onClick = onAddNewContact) { Icon(Icons.Outlined.Add, "Add contact") }
                RelaySettingsIconButton(onClick = onOpenSettings)
            }
            RelaySearchBar(uiState.searchQuery, onSearchQueryChange, placeholder = "Search contacts")
        }
        LazyColumn(
            state = listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 18.dp),
        ) {
            // Favorites strip on "All" view
            if (selectedGroup == null && uiState.searchQuery.isBlank() && uiState.favorites.isNotEmpty()) {
                item(key = "contacts_favorites") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (uiState.favorites.any { it.contact.starred == 1 }) "Favourites" else "Frequent contacts",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            uiState.favorites.forEach { fav ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(role = Role.Button) { onCallContact(fav.contact) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                ) {
                                    RelayAvatar(
                                        photoUri = fav.contact.photoUri.takeIf { it.isNotBlank() },
                                        name = fav.displayName,
                                        size = 52.dp,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = fav.shortName,
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            item("directory") {
                PilotHeading(selectedGroup?.name ?: "All contacts", "Groups") { groupsOpen = true }
            }
            if (policyState.groups.isNotEmpty()) {
                item(key = "mcp_group_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedGroup == null,
                            onClick = { selectedGroupName = null },
                            label = { Text("All") },
                        )
                        policyState.groups.forEach { group ->
                            val count = contactGroupLabels.values.count { names ->
                                names.any { it.equals(group.name, ignoreCase = true) }
                            }
                            FilterChip(
                                selected = selectedGroup is ContactsGroupEntry.McpGroup &&
                                    selectedGroup.group.id == group.id,
                                onClick = { selectedGroupName = group.name },
                                label = { Text("${group.name} · $count") },
                            )
                        }
                    }
                }
            }
            // Inline Group AI Policy Card when a group chip is selected
            when (val activeEntry = selectedGroup) {
                is ContactsGroupEntry.McpGroup -> {
                    item(key = "mcp_group_policy_${activeEntry.group.id}") {
                        val memberCount = contactGroupLabels.values.count { names ->
                            names.any { it.equals(activeEntry.group.name, ignoreCase = true) }
                        }
                        val linkedPolicies = policyState.policies.filter {
                            it.matcher.target == PolicyTargetScope.GROUP &&
                                it.matcher.groupId == activeEntry.group.id
                        }
                        McpGroupSummaryCard(
                            group = activeEntry.group,
                            memberCount = memberCount,
                            linkedPolicies = linkedPolicies,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
                is ContactsGroupEntry.LegacyGroup -> {
                    val group = activeEntry.group
                    item(key = "group_policy_${group.id}") {
                        val assignedPersonaName = group.assignedPersonaId?.let { pid ->
                            personas.firstOrNull { it.id == pid || it.name.equals(pid, ignoreCase = true) }?.name
                        }
                        GroupAiPolicyCard(
                            group = group,
                            assignedPersonaName = assignedPersonaName,
                            onEditRule = { editingGroup = group },
                        )
                    }
                }
                null -> Unit
            }

            when {
                selectedGroup is ContactsGroupEntry.LegacyGroup && selectedGroup.group.isBuiltInUnknown -> {
                    item(key = "contacts_unknown_info") {
                        ContactsEmptyCard(
                            title = "Applies to all unsaved callers",
                            subtitle = "Incoming calls from numbers not in your Contacts use these rules automatically.",
                        )
                    }
                }
                !uiState.hasContactsPermission -> {
                    item(key = "contacts_perm_empty") {
                        ContactsEmptyCard(
                            title = "Contacts permission needed",
                            subtitle = "Grant Contacts permission so CallPilot can display your address book and sync caller groups.",
                            actionLabel = "Grant permission",
                            onAction = onRequestPermissions,
                        )
                    }
                }
                uiState.isLoadingContacts && displayedContacts.isEmpty() -> {
                    items(5, key = { "c_skel_$it" }) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp),
                        ) {}
                    }
                }
                displayedContacts.isEmpty() -> {
                    item(key = "contacts_empty") {
                        ContactsEmptyCard(
                            title = when {
                                selectedGroup != null -> "No contacts in ${selectedGroup.name}"
                                uiState.searchQuery.isNotBlank() -> "No matching contacts"
                                else -> "No contacts yet"
                            },
                            subtitle = when {
                                selectedGroup != null -> "Ask Jarvis (\"Add Aman and Riya to ${selectedGroup.name}\") or open a contact to add them."
                                uiState.searchQuery.isNotBlank() -> "No contacts match \"${uiState.searchQuery}\"."
                                else -> "Create a new contact or adjust your search."
                            },
                            actionLabel = when {
                                uiState.searchQuery.isNotBlank() -> "Clear search"
                                selectedGroup != null -> "Show all contacts"
                                else -> "Add contact"
                            },
                            onAction = when {
                                uiState.searchQuery.isNotBlank() -> { { onSearchQueryChange("") } }
                                selectedGroup != null -> { { selectedGroupName = null } }
                                else -> onAddNewContact
                            },
                        )
                    }
                }
                else -> {
                    itemsIndexed(
                        items = displayedContacts,
                        key = { _, it -> "cg_${it.contact.rawId}_${it.contact.contactId}" },
                    ) { index, item ->
                        val groupsForContact = contactGroupLabels[item.contact.rawId].orEmpty()
                        ContactsListRow(
                            first = index == 0,
                            last = index == displayedContacts.lastIndex,
                            item = item,
                            groupNames = groupsForContact,
                            onRowClick = {
                                if (uiState.clickOpensDetails) onOpenContactDetails(item.contact) else onCallContact(item.contact)
                            },
                            onCallClick = { onCallContact(item.contact) },
                        )
                    }
                }
            }
        }
    }

    editingGroup?.let { grp ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { editingGroup = null },
            sheetState = sheetState,
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            EditGroupRuleSheetContent(
                group = grp,
                personas = personas,
                ownerName = aiSettings.ownerName,
                onSave = { updated ->
                    AiVaultStore.upsertCallerGroup(
                        context = context,
                        name = updated.name,
                        defaultLanguage = updated.defaultLanguage,
                        tonePrompt = updated.tonePrompt,
                        handoffPriority = updated.handoffPriority,
                        modePolicies = updated.modePolicies,
                        assignedPersonaId = updated.assignedPersonaId,
                        clearAssignedPersona = updated.assignedPersonaId == null,
                        tonePresetId = updated.tonePresetId,
                        clearTonePreset = updated.tonePresetId == null,
                        voiceName = updated.voiceName,
                        clearVoiceName = updated.voiceName == null,
                        toneTags = updated.toneTags,
                        replyLength = updated.replyLength,
                        clearReplyLength = updated.replyLength == null,
                        aiDisclosure = updated.aiDisclosure,
                        clearAiDisclosure = updated.aiDisclosure == null,
                        customGreeting = updated.customGreeting,
                        catchphrases = updated.catchphrases,
                        avoidRules = updated.avoidRules,
                    )
                    editingGroup = null
                },
                onImportJson = { rawJson ->
                    val imported = AiVaultStore.importGroupPresetJson(context, rawJson)
                    if (imported != null) {
                        editingGroup = null
                    }
                    imported != null
                },
                onDismiss = { editingGroup = null },
            )
        }
    }
}

private fun buildMcpGroupRuleSummary(group: PolicyContactGroup): String {
    val parts = buildList {
        if (group.namePrefixes.isNotEmpty()) add("Starts with: ${group.namePrefixes.joinToString(", ")}")
        if (group.nameSuffixes.isNotEmpty()) add("Ends with: ${group.nameSuffixes.joinToString(", ")}")
        if (group.nameContains.isNotEmpty()) add("Contains: ${group.nameContains.joinToString(", ")}")
    }
    return parts.joinToString(" · ")
}

@Composable
private fun McpGroupSummaryCard(
    group: PolicyContactGroup,
    memberCount: Int,
    linkedPolicies: List<CallPolicy>,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Group,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = group.name,
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PolicyChip("Synced via MCP")
            }
            Text(
                text = "$memberCount contacts matched",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val hasChips = group.namePrefixes.isNotEmpty() ||
                group.nameSuffixes.isNotEmpty() ||
                group.nameContains.isNotEmpty() ||
                linkedPolicies.isNotEmpty()
            if (hasChips) {
                RelayFlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                ) {
                    if (group.namePrefixes.isNotEmpty()) {
                        PolicyChip("Starts with: ${group.namePrefixes.joinToString(", ")}")
                    }
                    if (group.nameSuffixes.isNotEmpty()) {
                        PolicyChip("Ends with: ${group.nameSuffixes.joinToString(", ")}")
                    }
                    if (group.nameContains.isNotEmpty()) {
                        PolicyChip("Contains: ${group.nameContains.joinToString(", ")}")
                    }
                    linkedPolicies.forEach { pol ->
                        val actionLabel = when (pol.routing.action) {
                            PolicyRoutingAction.SCREEN_WITH_AI -> "AI Screen"
                            PolicyRoutingAction.RING_DIRECTLY -> "Ring"
                            PolicyRoutingAction.SILENCE_RING -> "Silence"
                            PolicyRoutingAction.REJECT_CALL -> "Reject"
                        }
                        PolicyChip("${pol.name}: $actionLabel")
                    }
                }
            }
            if (group.notes.isNotBlank()) {
                Text(
                    text = group.notes,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GroupAiPolicyCard(
    group: AiCallerGroup,
    assignedPersonaName: String? = null,
    onEditRule: () -> Unit,
) {
    val busyPolicy = group.modePolicies[AssistantMode.BUSY] ?: GroupCallAction.SCREEN_FIRST
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (group.isBuiltInUnknown) "Unknown Callers AI Policy" else "${group.name} AI Policy",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onEditRule,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Edit Rule",
                            style = RelayTextTokens.labelSm.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            RelayFlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 6.dp,
                verticalSpacing = 6.dp,
            ) {
                if (!assignedPersonaName.isNullOrBlank()) {
                    PolicyChip("Persona: $assignedPersonaName")
                }
                group.tonePresetId?.let { tid ->
                    PolicyChip("Tone: ${AiVaultStore.tonePresetFor(tid).label}")
                }
                group.voiceName?.let { vid ->
                    PolicyChip("Voice: ${AiSettingsStore.voiceDisplayLabel(vid)}")
                }
                PolicyChip("Language: ${group.defaultLanguage.label}")
                PolicyChip("Busy mode: ${busyPolicy.label}")
                group.replyLength?.let { PolicyChip(it.label) }
            }
            if (group.tonePrompt.isNotBlank()) {
                Text(
                    text = group.tonePrompt,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PolicyChip(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            style = RelayTextTokens.labelSm,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ContactsListRow(
    first: Boolean,
    last: Boolean,
    item: ContactUiItem,
    groupNames: List<String>,
    onRowClick: () -> Unit,
    onCallClick: () -> Unit,
) {
    Surface(onClick = onRowClick, shape = groupedRowShape(first, last), color = Color.White) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RelayAvatar(item.contact.photoUri.takeIf { it.isNotBlank() }, item.displayName, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.displayName, style = RelayTextTokens.titleMd, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (groupNames.isNotEmpty()) Text(groupNames.joinToString(" · "), style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.primaryNumber.isNotBlank()) IconButton(onClick = onCallClick) {
                    Icon(Icons.Outlined.Call, "Call ${item.displayName}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (!last) HorizontalDivider(Modifier.padding(start = 64.dp))
        }
    }
}

@Composable
private fun EditGroupRuleSheetContent(
    group: AiCallerGroup,
    personas: List<AiPersonaProfile>,
    ownerName: String,
    onSave: (AiCallerGroup) -> Unit,
    onImportJson: (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var selectedPersonaId by remember(group.id) { mutableStateOf(group.assignedPersonaId) }
    var selectedTonePresetId by remember(group.id) { mutableStateOf(group.tonePresetId) }
    var selectedVoiceName by remember(group.id) { mutableStateOf(group.voiceName) }
    var selectedLang by remember(group.id) { mutableStateOf(group.defaultLanguage) }
    var modePolicies by remember(group.id) { mutableStateOf(group.modePolicies) }
    var toneTags by remember(group.id) { mutableStateOf(group.toneTags) }
    var replyLength by remember(group.id) { mutableStateOf(group.replyLength) }
    var aiDisclosure by remember(group.id) { mutableStateOf(group.aiDisclosure) }
    var toneInput by remember(group.id) { mutableStateOf(group.tonePrompt) }
    var greetingInput by remember(group.id) { mutableStateOf(group.customGreeting) }
    var avoidInput by remember(group.id) { mutableStateOf(group.avoidRules.joinToString(", ")) }
    var showImportBox by remember { mutableStateOf(false) }
    var importJsonDraft by remember { mutableStateOf("") }
    var presetFeedback by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 24.dp)
            .imePadding()
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    imageVector = Icons.Outlined.Group,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "${group.name} rules",
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        presetFeedback?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        CallerRuleOptions(
            inherited = "Follow answering mode",
            modePolicies = modePolicies,
            onPolicies = { modePolicies = it },
            personas = personas,
            selectedPersonaId = selectedPersonaId,
            onPersona = { selectedPersonaId = it },
            selectedLang = selectedLang,
            onLanguage = { if (it != null) selectedLang = it },
            allowDefaultLanguage = false,
            selectedTonePresetId = selectedTonePresetId,
            onTonePreset = { selectedTonePresetId = it },
            selectedVoiceName = selectedVoiceName,
            onVoiceName = { selectedVoiceName = it },
            previewOwnerName = ownerName,
        ) {
            StudioFieldLabel("Tone")
            StudioToneTagRows(
                selectedTags = toneTags,
                onToggleTag = { tag ->
                    toneTags = if (tag in toneTags) toneTags - tag else toneTags + tag
                },
            )

            StudioFieldLabel("Reply length")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioSelectableChip(
                    label = "Use default",
                    selected = replyLength == null,
                    onClick = { replyLength = null },
                )
                ReplyLength.entries.forEach { len ->
                    StudioSelectableChip(
                        label = len.label,
                        selected = replyLength == len,
                        onClick = { replyLength = len },
                    )
                }
            }

            StudioFieldLabel("How Jarvis introduces itself")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioSelectableChip(
                    label = "Use default",
                    selected = aiDisclosure == null,
                    onClick = { aiDisclosure = null },
                )
                AiDisclosureMode.entries.forEach { disc ->
                    StudioSelectableChip(
                        label = disc.label,
                        selected = aiDisclosure == disc,
                        onClick = { aiDisclosure = disc },
                    )
                }
            }

            StudioFieldLabel("Instructions for ${group.name}")
            StudioTextField(
                value = toneInput,
                onValueChange = { toneInput = it },
                placeholder = "What should Jarvis know?",
                minHeight = 70,
            )

            StudioFieldLabel("Greeting")
            StudioTextField(
                value = greetingInput,
                onValueChange = { greetingInput = it },
                placeholder = "Leave blank for adaptive greeting",
                minHeight = 46,
            )

            StudioFieldLabel("Things to avoid, separated by commas")
            StudioTextField(
                value = avoidInput,
                onValueChange = { avoidInput = it },
                placeholder = "e.g. Never use yaar or bro",
                minHeight = 44,
            )
        }

        RelayAdaptiveButtonRow(
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            TextButton(
                onClick = {
                    val json = AiVaultStore.exportGroupPresetJson(group, ownerName)
                    copyToClipboard(context, "CallPilot Group ${group.name}", json)
                    presetFeedback = "Copied ${group.name} rules without phone numbers"
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("Copy rules", maxLines = 1, softWrap = false)
            }
            TextButton(
                onClick = {
                    val clip = readClipboardText(context)
                    if (!clip.isNullOrBlank() && clip.contains("callpilot_group")) {
                        importJsonDraft = clip
                    }
                    showImportBox = !showImportBox
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("Import rules", maxLines = 1, softWrap = false)
            }
        }

        if (showImportBox) {
            StudioTextField(
                value = importJsonDraft,
                onValueChange = { importJsonDraft = it },
                placeholder = """{"type":"callpilot_group_v1",...}""",
                minHeight = 76,
            )
            Button(
                onClick = {
                    val ok = onImportJson(importJsonDraft)
                    if (!ok) presetFeedback = "Invalid group JSON preset"
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Apply Imported Group Preset")
            }
        }

        RelayAdaptiveButtonRow(
            horizontalSpacing = 10.dp,
            verticalSpacing = 8.dp,
            equalizeWhenSingleRow = false,
        ) {
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    onSave(
                        group.copy(
                            assignedPersonaId = selectedPersonaId,
                            tonePresetId = selectedTonePresetId,
                            voiceName = selectedVoiceName,
                            defaultLanguage = selectedLang,
                            tonePrompt = toneInput.trim(),
                            toneTags = toneTags,
                            replyLength = replyLength,
                            aiDisclosure = aiDisclosure,
                            customGreeting = greetingInput.trim(),
                            avoidRules = parseCommaList(avoidInput),
                            modePolicies = modePolicies,
                        ),
                    )
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Save rules", style = RelayTextTokens.labelLg, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ContactsEmptyCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = RelayTextTokens.titleMd, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            Text(subtitle, style = RelayTextTokens.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Text(actionLabel, style = RelayTextTokens.labelMd)
                }
            }
        }
    }
}
