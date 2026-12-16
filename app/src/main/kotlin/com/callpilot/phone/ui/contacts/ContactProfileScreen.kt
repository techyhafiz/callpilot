package com.callpilot.phone.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ui.components.*
import com.callpilot.phone.ui.main.AskAiToCallSheetContent
import com.callpilot.phone.ui.theme.RelayTextTokens

internal data class ProfilePhone(val number: String, val display: String, val type: String)

internal data class ContactProfile(
    val name: String,
    val photo: String?,
    val numbers: List<ProfilePhone>,
    val groups: List<String>,
    val favourite: Boolean,
    val rules: String = "Use default",
    val ringtone: String = "Default",
    val wallpaper: String = "Default",
)

internal enum class ProfileAction {
    BACK, FAVOURITE, EDIT, GROUPS, CALL, MESSAGE, HISTORY, RULES, WALLPAPER, RINGTONE,
    VIDEO, WHATSAPP, TELEGRAM, SHARE, QR, DELETE,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContactProfileScreen(
    profile: ContactProfile,
    onAction: (ProfileAction, String) -> Unit,
    onJarvisCall: (String, String?, String) -> Unit,
) {
    val context = LocalContext.current
    val aliases by AiVaultStore.contactAliases.collectAsState()
    val primary = profile.numbers.firstOrNull()?.number.orEmpty()
    var selected by remember(profile.numbers) { mutableStateOf(primary) }
    var pickNumber by remember { mutableStateOf(false) }
    var callForMe by remember { mutableStateOf(false) }
    var nicknameOpen by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val alias = aliases.firstOrNull { primary.isNotBlank() &&
        android.telephony.PhoneNumberUtils.compare(it.phoneNumber, primary) }
    val act: (ProfileAction) -> Unit = { onAction(it, selected) }

    Column(
        Modifier.fillMaxSize().callPilotBackground().relayTopBarInsets().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { act(ProfileAction.BACK) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { act(ProfileAction.FAVOURITE) }) {
                Icon(if (profile.favourite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    if (profile.favourite) "Remove from favourites" else "Add to favourites",
                    tint = if (profile.favourite) Color(0xFFAC6900) else MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = { act(ProfileAction.EDIT) }) { Text("Edit") }
        }
        RelayAvatar(profile.photo, profile.name, size = 90.dp, borderColor = Color.White)
        Text(profile.name, style = RelayTextTokens.displayLgMobile, textAlign = TextAlign.Center)
        if (profile.groups.isNotEmpty()) Text(profile.groups.joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = RelayTextTokens.bodyLg)
        if (primary.isNotBlank()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileButton("Call", Icons.Outlined.Call, true) { act(ProfileAction.CALL) }
                ProfileButton("Message", Icons.Outlined.ChatBubbleOutline) { act(ProfileAction.MESSAGE) }
                ProfileButton("Call for me", Icons.Outlined.AutoAwesome) { callForMe = true }
            }
            PilotGroup {
                profile.numbers.forEach { phone ->
                    PilotRow(phone.display, Icons.Outlined.Call, phone.type,
                        selected = if (profile.numbers.size > 1) selected == phone.number else null) {
                        selected = phone.number
                        pickNumber = true
                    }
                }
                PilotRow("Call history", Icons.Outlined.History, divider = false) { act(ProfileAction.HISTORY) }
            }
            PilotHeading("Jarvis")
            PilotGroup {
                PilotRow("Caller rules", Icons.Outlined.Tune, profile.rules) { act(ProfileAction.RULES) }
                PilotRow("Nickname", Icons.Outlined.Badge, alias?.alias ?: "Add", divider = false) { nicknameOpen = true }
            }
        }
        PilotHeading("Personalise")
        PilotGroup {
            PilotRow("Groups", Icons.Outlined.Group, profile.groups.joinToString().ifBlank { "Add" }) { act(ProfileAction.GROUPS) }
            PilotRow("Call wallpaper", Icons.Outlined.Image, profile.wallpaper) { act(ProfileAction.WALLPAPER) }
            PilotRow("Ringtone", Icons.Outlined.MusicNote, profile.ringtone, divider = false) { act(ProfileAction.RINGTONE) }
        }
        TextButton(onClick = { more = true }) { Text("More actions") }
    }
    if (pickNumber) PilotSheet(selected, { pickNumber = false }) {
        PilotGroup {
            PilotRow("Call", Icons.Outlined.Call) { pickNumber = false; act(ProfileAction.CALL) }
            PilotRow("Message", Icons.Outlined.ChatBubbleOutline) { pickNumber = false; act(ProfileAction.MESSAGE) }
            PilotRow("Call for me", Icons.Outlined.AutoAwesome, divider = false) { pickNumber = false; callForMe = true }
        }
    }
    if (callForMe) RelayModalBottomSheet(
        onDismissRequest = { callForMe = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        AskAiToCallSheetContent(
            recipientName = profile.name, recipientNumber = selected, recipientPhoto = profile.photo,
            onPlaceAiCall = { number, name, objective ->
                callForMe = false
                onJarvisCall(number, name, objective)
            },
            onDismiss = { callForMe = false },
        )
    }
    if (nicknameOpen) PilotSheet("Nickname", { nicknameOpen = false }) {
        var draft by remember(alias) { mutableStateOf(alias?.alias.orEmpty()) }
        val conflict = aliases.any { it.id != alias?.id && it.alias.equals(draft.trim(), true) }
        OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text("What do you call ${profile.name}?") },
            singleLine = true, isError = conflict, modifier = Modifier.fillMaxWidth())
        if (conflict) Text("That nickname is already in use.", color = MaterialTheme.colorScheme.error)
        Button(enabled = draft.isNotBlank() && !conflict, modifier = Modifier.fillMaxWidth(), onClick = {
            val saved = AiVaultStore.upsertContactAlias(context, draft, profile.name, primary, alias?.notes.orEmpty())
            if (alias != null && saved.id != alias.id) AiVaultStore.deleteContactAlias(context, alias.id)
            nicknameOpen = false
        }) { Text("Save") }
        if (alias != null) TextButton(onClick = { AiVaultStore.deleteContactAlias(context, alias.id); nicknameOpen = false }) {
            Text("Remove nickname", color = MaterialTheme.colorScheme.error)
        }
    }
    if (more) PilotSheet("More actions", { more = false }) {
        val select: (ProfileAction) -> Unit = { more = false; act(it) }
        PilotGroup {
            if (selected.isNotBlank()) {
                PilotRow("Video call", Icons.Outlined.Videocam) { select(ProfileAction.VIDEO) }
                PilotRow("WhatsApp", Icons.Outlined.Chat) { select(ProfileAction.WHATSAPP) }
                PilotRow("Telegram", Icons.Outlined.ChatBubbleOutline) { select(ProfileAction.TELEGRAM) }
            }
            PilotRow("Share contact", Icons.Outlined.Share) { select(ProfileAction.SHARE) }
            PilotRow("QR code", Icons.Outlined.QrCode, divider = false) { select(ProfileAction.QR) }
        }
        TextButton(onClick = { select(ProfileAction.DELETE) }) {
            Text("Delete contact", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun RowScope.ProfileButton(label: String, icon: ImageVector, primary: Boolean = false, action: () -> Unit) {
    Surface(onClick = action, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp),
        color = if (primary) MaterialTheme.colorScheme.primary else Color.White,
        contentColor = if (primary) Color.White else MaterialTheme.colorScheme.primary) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, style = RelayTextTokens.labelLg, textAlign = TextAlign.Center)
        }
    }
}
