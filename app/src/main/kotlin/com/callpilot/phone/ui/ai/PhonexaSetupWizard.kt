package com.callpilot.phone.ui.ai

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Color
import com.callpilot.phone.ui.components.*
import com.callpilot.phone.ai.GroupCallAction
import com.callpilot.phone.ui.main.AssistantMode
import android.Manifest
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiSettingsSnapshot
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GroupLanguage
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.models.contacts.Contact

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

    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var key by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var optionalKey by remember(settings.groqApiKey) { mutableStateOf(settings.groqApiKey) }
    var owner by rememberSaveable { mutableStateOf(settings.ownerName.takeUnless { it == "Owner" }.orEmpty()) }
    val profiles by AiVaultStore.personas.collectAsState()
    val activeId by AiVaultStore.activePersonaId.collectAsState()
    val active = profiles.firstOrNull { it.id == activeId } ?: AiVaultStore.DEFAULT_JARVIS_PERSONA
    val choices = (profiles + AiVaultStore.COMMON_PERSONA_TEMPLATES).distinctBy { it.id }
    var profileId by rememberSaveable { mutableStateOf(active.id) }
    val chosen = choices.firstOrNull { it.id == profileId } ?: active
    var language by rememberSaveable(profileId) { mutableStateOf(chosen.defaultLanguage) }
    var voice by rememberSaveable(profileId) {
        mutableStateOf(if (chosen.isLockedDefault) settings.voiceName else chosen.voiceName)
    }
    var tonePresetId by rememberSaveable(profileId) { mutableStateOf(chosen.tonePresetId) }
    val groups by AiVaultStore.callerGroups.collectAsState()
    val templates = AiVaultStore.COMMON_GROUP_TEMPLATES
    val priority = remember { mutableStateMapOf<String, Boolean>() }
    val selectedGroupsToCreate = remember { mutableStateMapOf<String, Boolean>() }
    val customGroupNames = remember { mutableStateListOf<String>() }
    var newGroupNameInput by remember { mutableStateOf("") }
    val assignments = remember { mutableStateMapOf<String, List<Contact>>() }
    var assignmentGroup by rememberSaveable { mutableStateOf("") }
    var includeCommon by rememberSaveable { mutableStateOf(true) }
    var formalFaculty by rememberSaveable { mutableStateOf(true) }
    val wizardGroups = (groups.filterNot { it.isBuiltInUnknown }.map { it.name } +
        customGroupNames +
        selectedGroupsToCreate.filterValues { it }.keys).distinct()
    LaunchedEffect(Unit) { AiVaultStore.ensureLoaded(context) }

    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick += 1
            }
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
        ).all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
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

    fun saveConnection() {
        if (key.trim() != settings.geminiApiKey || optionalKey.trim() != settings.groqApiKey) {
            AiSettingsStore.updateApiKeys(context, key.trim(), optionalKey.trim())
        }
    }

    fun complete(openChat: Boolean) {
        if (saving) return
        saving = true
        error = null
        val assignmentsToSave = assignments.toMap()
        val rules = priority.toMap()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val existing = AiVaultStore.personas.value.map { it.id }.toSet()
                    val toImport = AiVaultStore.COMMON_PERSONA_TEMPLATES.filter {
                        it.id !in existing && (includeCommon || it.id == chosen.id)
                    }.map { it.id }.toSet()
                    AiVaultStore.importPersonaTemplates(context, toImport)
                    if (chosen.id != active.id) AiVaultStore.switchActivePersona(context, chosen.id)
                    AiSettingsStore.updatePersona(
                        context, if (chosen.id == active.id) settings.assistantName else chosen.name,
                        owner.trim().ifBlank { settings.ownerName }, voice,
                        if (chosen.id == active.id) settings.customInstructions else chosen.ownerStylePrompt,
                    )
                    AiVaultStore.updateActivePersonaVoice(context, voice)
                    AiVaultStore.updateActivePersonaTonePreset(context, tonePresetId)
                    AiVaultStore.updateActivePersonaLanguage(context, language)
                    val chosenTemplateNames = selectedGroupsToCreate.filterValues { it }.keys
                        .filter { chosenName -> groups.none { it.name.equals(chosenName, true) } }
                        .toSet()
                    if (chosenTemplateNames.isNotEmpty()) {
                        AiVaultStore.importGroupTemplates(
                            context,
                            chosenTemplateNames,
                            familyRingInBusy = rules["Family"] ?: true,
                            facultiesFormalEnglish = formalFaculty,
                        )
                    }
                    customGroupNames.forEach { customName ->
                        val clean = customName.trim()
                        if (clean.isNotEmpty() && groups.none { it.name.equals(clean, true) }) {
                            val busyAct = if (rules[clean] == true) {
                                GroupCallAction.RING_DIRECTLY
                            } else {
                                GroupCallAction.SCREEN_FIRST
                            }
                            AiVaultStore.upsertCallerGroup(
                                context,
                                clean,
                                modePolicies = mapOf(AssistantMode.BUSY to busyAct),
                            )
                        }
                    }
                    rules.forEach { (name, ring) ->
                        val existsOrCreated = groups.any { it.name.equals(name, true) } ||
                            name in chosenTemplateNames ||
                            customGroupNames.any { it.equals(name, true) }
                        if (existsOrCreated) {
                            val action = if (ring) GroupCallAction.RING_DIRECTLY else GroupCallAction.SCREEN_FIRST
                            AiVaultStore.upsertCallerGroup(
                                context,
                                name,
                                modePolicies = mapOf(AssistantMode.BUSY to action),
                            )
                        }
                    }
                    assignmentsToSave.forEach { (name, selected) ->
                        val members = selected.mapNotNull { c ->
                            val phone = c.phoneNumbers.firstOrNull() ?: return@mapNotNull null
                            val number = phone.normalizedNumber.ifBlank { phone.value }
                            c.name.ifBlank { number } to number
                        }
                        if (members.isNotEmpty()) {
                            AiVaultStore.addMembersToGroup(context, name, members)
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                                ContactCategoryHelper.assignContactsToGroup(context, selected.map { it.contactId.toLong() }, name)
                            }
                        }
                    }
                    AiVaultStore.markSetupWizardCompleted(context, true)
                }
                if (openChat) onFinishAndOpenChat() else onFinish()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Couldn’t finish setup. Check contact access and try again."
            } finally {
                saving = false
            }
        }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(currentStep) { scroll.scrollTo(0) }
    BackHandler(enabled = currentStep > 0 && sheet == null) { if (!saving) currentStep-- }
    Column(Modifier.then(if (fullScreen) Modifier.fillMaxSize().relayTopBarInsets() else Modifier.fillMaxWidth().fillMaxHeight(.94f))
        .callPilotBackground().navigationBarsPadding().imePadding().padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (currentStep > 0) IconButton(enabled = !saving, onClick = { currentStep-- }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(4) { index ->
                    Box(Modifier.width(21.dp).height(4.dp).background(
                        if (index <= currentStep) MaterialTheme.colorScheme.primary else Color(0xFFC4DCDA), CircleShape))
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                TextButton(enabled = !saving, onClick = { AiVaultStore.markSetupWizardCompleted(context, true); onSkip() }) {
                    Text("Skip setup", style = RelayTextTokens.labelMd)
                }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (currentStep) {
                0 -> {
                    Image(painterResource(R.drawable.callpilot_logo), null,
                        Modifier.padding(vertical = 18.dp).size(108.dp).background(Color.White, RoundedCornerShape(30.dp)).padding(14.dp))
                    SetupTitle("Welcome to CallPilot", "Take calls yourself or let Jarvis answer when you’re busy.")
                    PilotGroup {
                        PilotRow("Default phone app", Icons.Outlined.Call, if (isDefaultDialer) "CallPilot" else "Set up",
                            action = onRequestDefaultDialer)
                        PilotRow("Phone access", Icons.Outlined.Lock, if (hasCorePermissions) "Ready" else "Review",
                            detail = "Calls, contacts and microphone", divider = false, action = onRequestPermissions)
                    }
                    TextButton(onClick = { sheet = "optional" }) { Text("Spam protection and scheduled calls") }
                }
                1 -> {
                    JarvisOrb(126.dp, Modifier.padding(vertical = 12.dp))
                    SetupTitle("Meet Jarvis", "Jarvis can take messages and let you know when a caller needs you.")
                    PilotGroup {
                        PilotRow("Voice and chat", Icons.Outlined.Mic, if (key.isBlank()) "Set up" else "Key saved") { sheet = "keys" }
                        PilotRow("Call audio", Icons.Outlined.GraphicEq, when (bridgeState.health) {
                            BridgeHealth.ON -> "Ready"
                            BridgeHealth.BROKEN -> "Check audio"
                            BridgeHealth.OFF -> "Set up"
                        }, divider = false) { saveConnection(); onOpenAdbSetup() }
                    }
                    Text("Choose when Jarvis answers in Answering mode.", style = RelayTextTokens.bodyMd)
                }
                2 -> {
                    JarvisOrb(94.dp)
                    SetupTitle("Make it yours", "Choose how Jarvis sounds and what to call you.")
                    PilotGroup {
                        PilotRow("Your name", Icons.Outlined.Person, owner.ifBlank { "Add" }) { sheet = "name" }
                        PilotRow("Voice", Icons.Outlined.GraphicEq, AiSettingsStore.voiceDisplayLabel(voice)) { sheet = "voice" }
                        PilotRow(
                            "Tone",
                            Icons.Outlined.RecordVoiceOver,
                            AiVaultStore.tonePresetFor(tonePresetId).label,
                        ) { sheet = "tone" }
                        PilotRow("Personality", Icons.Outlined.Psychology, chosen.name) { sheet = "style" }
                        PilotRow("Language", Icons.Outlined.Language, if (language == GroupLanguage.ADAPTIVE) "Match the caller" else language.label, divider = false) { sheet = "language" }
                    }
                }
                else -> {
                    Icon(
                        Icons.Outlined.Groups,
                        null,
                        Modifier.size(68.dp).background(
                            MaterialTheme.colorScheme.secondaryContainer,
                            CircleShape,
                        ).padding(14.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    SetupTitle(
                        "Create caller groups",
                        "Groups are optional — none are added by default. Create your own or pick suggestions below.",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newGroupNameInput,
                            onValueChange = { newGroupNameInput = it },
                            placeholder = { Text("e.g. Family, Clients, Gym") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = newGroupNameInput.trim().isNotEmpty(),
                            onClick = {
                                val clean = newGroupNameInput.trim()
                                if (wizardGroups.none { it.equals(clean, ignoreCase = true) }) {
                                    customGroupNames.add(clean)
                                    priority[clean] = false
                                    if (assignmentGroup.isBlank()) assignmentGroup = clean
                                }
                                newGroupNameInput = ""
                            },
                            shape = CircleShape,
                        ) { Text("Add") }
                    }
                    PilotHeading("Quick suggestions (optional)")
                    RelayFlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalSpacing = 6.dp,
                        verticalSpacing = 6.dp,
                    ) {
                        templates.forEach { tpl ->
                            val active = selectedGroupsToCreate[tpl.name] == true ||
                                groups.any { it.name.equals(tpl.name, true) }
                            FilterChip(
                                selected = active,
                                onClick = {
                                    val next = !active
                                    selectedGroupsToCreate[tpl.name] = next
                                    if (next && assignmentGroup.isBlank()) assignmentGroup = tpl.name
                                },
                                label = { Text(tpl.name) },
                            )
                        }
                    }
                    if (wizardGroups.isNotEmpty()) {
                        PilotGroup {
                            wizardGroups.forEach { gName ->
                                val saved = groups.firstOrNull { it.name.equals(gName, true) }
                                val checked = priority[gName]
                                    ?: (saved?.modePolicies?.get(AssistantMode.BUSY) == GroupCallAction.RING_DIRECTLY)
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(gName, Modifier.weight(1f), style = RelayTextTokens.titleMd)
                                    Switch(
                                        checked = checked,
                                        onCheckedChange = { priority[gName] = it },
                                        enabled = !saving,
                                        modifier = Modifier.semantics {
                                            contentDescription = "Let $gName ring in Busy mode"
                                        },
                                    )
                                }
                            }
                            PilotRow(
                                "Choose contacts",
                                Icons.Outlined.PersonAdd,
                                assignments.values.sumOf { it.size }.toString(),
                                divider = false,
                            ) {
                                if (assignmentGroup.isBlank()) assignmentGroup = wizardGroups.first()
                                sheet = "people"
                            }
                        }
                    } else {
                        Text(
                            "No groups added yet. You can also create groups anytime in Contacts.",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (wizardGroups.any { it.equals("Faculties", true) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(formalFaculty, { formalFaculty = it })
                            Text("Use formal English with faculty", style = RelayTextTokens.bodyMd)
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !saving, onClick = {
            when (currentStep) {
                0 -> when {
                    !isDefaultDialer -> onRequestDefaultDialer()
                    !hasCorePermissions -> onRequestPermissions()
                    else -> currentStep++
                }
                1 -> if (key.isBlank()) sheet = "keys" else { saveConnection(); currentStep++ }
                2 -> currentStep++
                else -> complete(false)
            }
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(when (currentStep) {
                0 -> if (isDefaultDialer && hasCorePermissions) "Continue" else "Set up calling"
                1 -> if (key.isBlank()) "Connect Jarvis" else "Continue"
                2 -> "Continue"
                else -> if (saving) "Saving…" else "Open Jarvis"
            })
        }
        if (currentStep != 2) TextButton(enabled = !saving, onClick = {
            if (currentStep == 3) complete(true) else currentStep++
        }) { Text(if (currentStep == 3) "Start a chat" else "Set up later") }
    }

    val close = { sheet = null }
    when (sheet) {
        "optional" -> PilotSheet("More call options", close) {
            PilotGroup {
                PilotRow("Spam protection", Icons.Outlined.Shield, if (effectiveScreeningRole) "Ready" else "Allow", action = onRequestCallScreeningRole)
                PilotRow("Scheduled calls", Icons.Outlined.Schedule, if (exactAlarmsAllowed) "Ready" else "Allow",
                    detail = "Allow exact alarms for scheduled calls.", divider = false, action = onOpenExactAlarmSettings)
            }
        }
        "name" -> PilotSheet("Your name", close) {
            var draft by remember { mutableStateOf(owner) }
            OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name callers will hear") })
            Button(onClick = { owner = draft.trim(); close() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
        "keys" -> PilotSheet("Connect Jarvis", close) {
            var gemini by remember { mutableStateOf(key) }
            var groq by remember { mutableStateOf(optionalKey) }
            OutlinedTextField(gemini, { gemini = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Gemini API key") },
                visualTransformation = PasswordVisualTransformation())
            OutlinedTextField(groq, { groq = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Groq API key (optional)") },
                visualTransformation = PasswordVisualTransformation())
            Button(enabled = gemini.isNotBlank(), onClick = {
                key = gemini.trim()
                optionalKey = groq.trim()
                saveConnection()
                close()
            }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
        "voice" -> RelayModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            GeminiVoicePickerSheetContent(
                initialVoiceId = voice,
                ownerName = owner,
                onSelectVoice = { voice = it },
                onDismiss = close,
                initialTonePresetId = tonePresetId,
                onSelectTonePreset = { tonePresetId = it },
            )
        }
        "tone" -> RelayModalBottomSheet(
            onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TonePresetPickerSheetContent(
                selectedTonePresetId = tonePresetId,
                activeVoiceId = voice,
                ownerName = owner,
                onSelectTonePreset = { tonePresetId = it },
                onSelectVoice = { voice = it },
                onOpenVoicePicker = { sheet = "voice" },
                onDismiss = close,
            )
        }
        "style" -> PilotSheet("Personality", close) {
            PilotGroup {
                choices.forEach { option ->
                    PilotRow(option.name, Icons.Outlined.AutoAwesome, selected = option.id == profileId) {
                        profileId = option.id
                        close()
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(includeCommon, { includeCommon = it })
                Text("Keep the suggested personalities in Jarvis")
            }
            Text("You can create your own in Jarvis under Personality.", style = RelayTextTokens.bodyMd)
        }
        "language" -> PilotSheet("Language", close) {
            PilotGroup {
                GroupLanguage.entries.forEach { lang ->
                    PilotRow(if (lang == GroupLanguage.ADAPTIVE) "Match the caller" else lang.label, Icons.Outlined.Language, selected = language == lang) { language = lang; close() }
                }
            }
        }
        "people" -> PilotSheet("Choose contacts", close) {
            var query by remember { mutableStateOf("") }
            val pickableGroups = wizardGroups
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pickableGroups.forEach { gName ->
                    FilterChip(assignmentGroup == gName, { assignmentGroup = gName }, { Text(gName) })
                }
            }
            RelaySearchBar(query, { query = it }, placeholder = "Search contacts")
            if (contacts.isEmpty()) TextButton(onClick = onRequestPermissions) { Text("Allow contact access") }
            else {
                val matches = contacts.filter { it.phoneNumbers.isNotEmpty() && (it.name.contains(query, true) ||
                    it.phoneNumbers.any { phone -> phone.value.contains(query) }) }
                val selected = assignments[assignmentGroup].orEmpty()
                Text("Adds selected contacts to the $assignmentGroup group in your phone and Jarvis.", style = RelayTextTokens.bodyMd)
                Box(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    LazyColumn {
                        items(matches) { contact ->
                            val added = selected.any { it.contactId == contact.contactId }
                            PilotRow(contact.name, Icons.Outlined.Person, selected = added) {
                                assignments[assignmentGroup] = if (added) selected.filterNot { it.contactId == contact.contactId } else selected + contact
                            }
                        }
                    }
                }
                Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}

@Composable
private fun SetupTitle(title: String, description: String) {
    Text(title, style = RelayTextTokens.displayLgMobile, textAlign = TextAlign.Center)
    Text(description, style = RelayTextTokens.bodyLg, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
}
