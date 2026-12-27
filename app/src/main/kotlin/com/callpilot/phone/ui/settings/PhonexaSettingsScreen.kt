package com.callpilot.phone.ui.settings

import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import com.callpilot.phone.ui.components.*
import com.callpilot.phone.ai.GroupLanguage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.ui.ai.AiMicWavTestBenchSheetContent
import com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent
import com.callpilot.phone.ui.ai.GeminiVoicePickerSheetContent
import com.callpilot.phone.ui.ai.PersonaStudioSheetContent
import com.callpilot.phone.ui.ai.TonePresetPickerSheetContent
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

data class SettingsUiSnapshot(
    val isDefaultDialer: Boolean = false,
    val hasCallScreeningRole: Boolean = false,
    val block140Telemarketers: Boolean = false,
    val blockUnknownNumbers: Boolean = false,
    val blockHiddenNumbers: Boolean = false,
    val jarvisAutoAnswerUnknownCalls: Boolean = false,
    val showHomeActionInbox: Boolean = true,
    val showHomeFavorites: Boolean = true,
    val showJarvisModeBar: Boolean = true,
    val openDialPadAtLaunch: Boolean = false,
    val groupSubsequentCalls: Boolean = true,
    val showCallConfirmation: Boolean = false,
    val disableSwipeToAnswer: Boolean = false,
    val alwaysShowFullscreen: Boolean = false,
    val maxRingtoneVolumeIncoming: Boolean = false,
    val vibrateOnConnect: Boolean = false,
    val vibrateOnDisconnect: Boolean = false,
    val dialpadVibration: Boolean = true,
    val dialpadBeeps: Boolean = true,
    val disableProximitySensor: Boolean = false,
    val callVolumeHeartbeat: Boolean = false,
    val formatPhoneNumbers: Boolean = true,
    val startNameWithSurname: Boolean = false,
    val showFrequentContactsShortcuts: Boolean = true,
    val onContactClickLabel: String = "Call contact",
    val contactNameFormatLabel: String = "Default",
    val defaultContactAccountLabel: String = "Device",
    val googleSyncSummary: String = "Tap to link Google account",
    val aiDictionaryCount: Int = 0,
    val languageLabel: String = "English",
    val showAppLanguageRow: Boolean = false,
    val showUseEnglishToggle: Boolean = false,
    val useEnglish: Boolean = false,
    val canLaunchCallingAccounts: Boolean = false,
)

enum class SettingsGroupPage(
    val pageTitle: String,
    val pageSubtitle: String,
    val terms: String = "",
) {
    ROOT("Settings", ""),
    JARVIS_PERSONAS("Jarvis", "Voice, personality and language", "persona dictionary words name"),
    AI_ENGINES("Advanced", "AI services and call setup", "key api gemini groq connection bridge wireless microphone test offline hindi audio speech"),
    SPAM_BLOCKING("Privacy & blocking", "Spam and blocked numbers", "unknown hidden private caller id telemarketers filters 140"),
    CALLING_DIALER("Calls", "SIM, keypad and recordings", "phone default dialer speed dial confirmation swipe ringtone vibrate audio beeps sensor proximity fullscreen volume history"),
    CONTACTS_BACKUP("Contacts", "Accounts, sync and backups", "google surname name format import export history restore vcf number shortcuts"),
    APPEARANCE("Appearance", "Home screen and widgets", "language english date time mode inbox favourites favorites cards"),
    ;

    fun matches(query: String): Boolean = query.trim().split(' ').all { word ->
        "$pageTitle $pageSubtitle $terms".contains(word, ignoreCase = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhonexaSettingsScreen(
    snapshot: SettingsUiSnapshot,
    onBack: () -> Unit,
    onSetDefaultDialer: () -> Unit,
    onEnableCallScreening: () -> Unit,
    onOpenCallingAccounts: () -> Unit,
    onToggleBlock140: (Boolean) -> Unit,
    onToggleBlockUnknown: (Boolean) -> Unit,
    onToggleBlockHidden: (Boolean) -> Unit,
    onOpenManageBlocked: () -> Unit,
    onToggleShowHomeActionInbox: (Boolean) -> Unit,
    onToggleShowHomeFavorites: (Boolean) -> Unit,
    onToggleShowJarvisModeBar: (Boolean) -> Unit,
    onToggleOpenDialpadAtLaunch: (Boolean) -> Unit,
    onToggleGroupSubsequentCalls: (Boolean) -> Unit,
    onToggleShowCallConfirmation: (Boolean) -> Unit,
    onToggleDisableSwipeToAnswer: (Boolean) -> Unit,
    onToggleAlwaysShowFullscreen: (Boolean) -> Unit,
    onToggleMaxVolumeIncoming: (Boolean) -> Unit,
    onToggleVibrateOnConnect: (Boolean) -> Unit,
    onToggleVibrateOnDisconnect: (Boolean) -> Unit,
    onToggleDialpadVibration: (Boolean) -> Unit,
    onToggleDialpadBeeps: (Boolean) -> Unit,
    onToggleDisableProximity: (Boolean) -> Unit,
    onToggleCallVolumeHeartbeat: (Boolean) -> Unit,
    onToggleFormatPhoneNumbers: (Boolean) -> Unit,
    onToggleStartNameWithSurname: (Boolean) -> Unit,
    onToggleFrequentShortcuts: (Boolean) -> Unit,
    onPickOnContactClick: () -> Unit,
    onPickContactNameFormat: () -> Unit,
    onPickDefaultContactAccount: () -> Unit,
    onSyncGoogleContacts: () -> Unit,
    onOpenSpeedDial: () -> Unit,
    onOpenCallRecordingSetup: () -> Unit,
    onOpenSavedRecordings: () -> Unit,
    onOpenAiDictionary: () -> Unit,
    onExportContacts: () -> Unit,
    onImportContacts: () -> Unit,
    onExportCallHistory: () -> Unit,
    onImportCallHistory: () -> Unit,
    onOpenDateTimeFormat: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onToggleUseEnglish: (Boolean) -> Unit,
    onPinJarvisWidget: () -> Unit,
    onPinInboxWidget: () -> Unit,
    onRerunSetupWizard: () -> Unit,
    onStartMicTest: (withVoiceReply: Boolean) -> Unit,
    onPickWavForTest: (withVoiceReply: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onToggleJarvisUnknownCalls: (Boolean) -> Unit = {},
    onTryLiveSelfCall: () -> Unit = {},
    initialGroup: SettingsGroupPage = SettingsGroupPage.ROOT,
) {
    val context = LocalContext.current
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
    val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
    val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val activePersonaId by AiVaultStore.activePersonaId.collectAsStateWithLifecycle()
    val personas by AiVaultStore.personas.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        AiSettingsStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
        PhonexaAdbBridgeManager.refreshStatus(context)
    }

    var query by rememberSaveable { mutableStateOf("") }
    var showLanguage by rememberSaveable { mutableStateOf(false) }
    val language = personas.firstOrNull { it.id == activePersonaId }?.defaultLanguage ?: GroupLanguage.HINDI
    var activePage by rememberSaveable(initialGroup) { mutableStateOf(initialGroup) }
    var showAiSetupSheet by remember { mutableStateOf(false) }
    var focusPersonaSectionOnSetup by remember { mutableStateOf(false) }
    var showPersonaStudioSheet by remember { mutableStateOf(false) }
    var showVoicePickerSheet by remember { mutableStateOf(false) }
    var showTonePickerSheet by remember { mutableStateOf(false) }
    var showTestBenchSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = activePage != SettingsGroupPage.ROOT) {
        activePage = SettingsGroupPage.ROOT
    }

    val activePersonaObj = personas.firstOrNull { it.id == activePersonaId } ?: AiVaultStore.DEFAULT_JARVIS_PERSONA
    val activePersonaName = activePersonaObj.name.ifBlank { aiSettings.assistantName.ifBlank { "Jarvis" } }
    val activeVoiceId = AiVaultStore.effectiveVoiceName(context, activePersonaObj)
    val resolvedVoiceLabel = AiSettingsStore.voiceDisplayLabel(activeVoiceId)
    val activeTone = AiVaultStore.tonePresetFor(activePersonaObj.tonePresetId)
    val bridgeBroken = bridgeState.status == com.callpilot.phone.ai.bridge.BridgeStatus.ERROR ||
        !bridgeState.errorMessage.isNullOrBlank() ||
        (bridgeState.daemonRunning && !bridgeState.isInterceptable)
    val bridgeOn = bridgeState.daemonRunning && bridgeState.isInterceptable
    val bridgeBadge = when {
        bridgeBroken -> "Broken"
        bridgeOn -> "ON"
        else -> "OFF"
    }
    val activeBlockCount = listOf(
        snapshot.block140Telemarketers,
        snapshot.blockUnknownNumbers,
        snapshot.blockHiddenNumbers,
    ).count { it }

    Column(
        modifier = modifier
            .fillMaxSize()
            .callPilotBackground(),
    ) {
        // Light Top App Bar
        Surface(
            color = Color.Transparent,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .relayTopBarInsets()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            if (activePage != SettingsGroupPage.ROOT) {
                                activePage = SettingsGroupPage.ROOT
                            } else {
                                onBack()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = activePage.pageTitle, modifier = Modifier.weight(1f),
                        style = if (activePage == SettingsGroupPage.ROOT) RelayTextTokens.displayLgMobile else RelayTextTokens.headlineLg,
                    )
                }
            }
        }

        AnimatedContent(
            targetState = activePage,
            transitionSpec = {
                if (targetState != SettingsGroupPage.ROOT && initialState == SettingsGroupPage.ROOT) {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            label = "settings_group_page",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { targetPage ->
            val listState = remember(targetPage) { LazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("settings_list")
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = RelayDimens.pageMargin, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (targetPage) {
                    SettingsGroupPage.ROOT -> {
                        item("search") {
                            RelaySearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search settings")
                        }
                        val pages = listOf(
                            SettingsGroupPage.JARVIS_PERSONAS, SettingsGroupPage.CALLING_DIALER,
                            SettingsGroupPage.CONTACTS_BACKUP, SettingsGroupPage.SPAM_BLOCKING,
                            SettingsGroupPage.APPEARANCE, SettingsGroupPage.AI_ENGINES,
                        )
                        val needle = query.trim().lowercase()
                        val unknownSearchMatch = needle.isEmpty() ||
                            needle.split(' ').all { word ->
                                "jarvis unknown unsaved calls auto answer screen handle".contains(word)
                            }
                        if (unknownSearchMatch) {
                            item("jarvis_unknown_calls_top") {
                                PilotGroup {
                                    SettingsSwitchRow(
                                        icon = Icons.Outlined.AutoAwesome,
                                        title = "Let Jarvis handle unknown calls",
                                        subtitle = "Auto-answer unsaved numbers after 3s, even when Answering mode is Off",
                                        checked = snapshot.jarvisAutoAnswerUnknownCalls,
                                        onCheckedChange = onToggleJarvisUnknownCalls,
                                    )
                                }
                            }
                        }
                        val results = pages.filter { it.matches(needle) }
                        if (needle.isNotEmpty()) {
                            val shortcuts = listOf<Pair<String, () -> Unit>>(
                                "Voice" to { showVoicePickerSheet = true },
                                "Tone" to { showTonePickerSheet = true },
                                "Personality" to { showPersonaStudioSheet = true },
                                "Jarvis language" to { showLanguage = true },
                                "Dictionary" to onOpenAiDictionary,
                                "Speed dial" to onOpenSpeedDial,
                                "Saved recordings" to onOpenSavedRecordings,
                                "Call recording" to onOpenCallRecordingSetup,
                                "Blocked numbers" to onOpenManageBlocked,
                                "Date and time" to onOpenDateTimeFormat,
                                "Call setup" to onRerunSetupWizard,
                            ).filter { it.first.contains(needle, ignoreCase = true) }
                            if (shortcuts.isNotEmpty()) item("direct") {
                                PilotGroup {
                                    shortcuts.forEachIndexed { i, (label, action) ->
                                        PilotRow(label, Icons.Outlined.Search, divider = i != shortcuts.lastIndex, action = action)
                                    }
                                }
                            }
                            if (shortcuts.isEmpty() && results.isEmpty() && !unknownSearchMatch) item("empty") {
                                Text("No matching settings", Modifier.padding(16.dp), style = RelayTextTokens.bodyLg)
                            }
                        }
                        listOf(pages.take(1), pages.subList(1, 4), pages.takeLast(2)).forEachIndexed { index, section ->
                            val visible = section.filter { it in results }
                            if (visible.isNotEmpty()) item("group_$index") {
                                PilotGroup {
                                    visible.forEachIndexed { i, page ->
                                        val summary = when (page) {
                                            SettingsGroupPage.JARVIS_PERSONAS ->
                                                "$activePersonaName · ${activeTone.label} · $resolvedVoiceLabel"
                                            SettingsGroupPage.SPAM_BLOCKING -> if (activeBlockCount > 0) "$activeBlockCount filters on · Blocked numbers" else page.pageSubtitle
                                            SettingsGroupPage.CALLING_DIALER -> if (snapshot.isDefaultDialer) "Default phone · Keypad and recordings" else page.pageSubtitle
                                            else -> page.pageSubtitle
                                        }
                                        SettingsCategory(page, summary) { activePage = page }
                                        if (i < visible.lastIndex) HorizontalDivider(Modifier.padding(start = 67.dp))
                                    }
                                }
                            }
                        }
                    }

                    SettingsGroupPage.JARVIS_PERSONAS -> {
                        item(key = "jarvis_persona_voice") {
                            var silentByDefault by remember { mutableStateOf(context.config.silentAiCallsByDefault) }
                            PilotGroup {
                                PilotRow("Voice", Icons.Outlined.GraphicEq, resolvedVoiceLabel) { showVoicePickerSheet = true }
                                PilotRow(
                                    "Tone",
                                    Icons.Outlined.RecordVoiceOver,
                                    activeTone.label,
                                ) { showTonePickerSheet = true }
                                PilotRow("Personality", Icons.Outlined.Psychology, activePersonaName) { showPersonaStudioSheet = true }
                                PilotRow("Language", Icons.Outlined.Language, if (language == GroupLanguage.ADAPTIVE) "Match the caller" else language.label) { showLanguage = true }
                                PilotRow("Your name", Icons.Outlined.Person, aiSettings.ownerName) {
                                    focusPersonaSectionOnSetup = true
                                    showAiSetupSheet = true
                                }
                                PilotRow("Dictionary", Icons.Outlined.MenuBook, snapshot.aiDictionaryCount.toString(),
                                    divider = true, action = onOpenAiDictionary)
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.MicOff,
                                    title = "Silent AI calls",
                                    subtitle = "Mute phone speaker/earpiece while Jarvis handles calls",
                                    checked = silentByDefault,
                                    onCheckedChange = { enabled ->
                                        silentByDefault = enabled
                                        context.config.silentAiCallsByDefault = enabled
                                    },
                                )
                            }
                        }
                    }

                    SettingsGroupPage.APPEARANCE -> {
                        item(key = "jarvis_cards_widgets") {
                            SettingsSectionGroup(title = "Home screen") {
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Urgent messages and upcoming calls",
                                    subtitle = "Pin upcoming scheduled AI calls & urgent caller notes on Home",
                                    checked = snapshot.showHomeActionInbox,
                                    onCheckedChange = onToggleShowHomeActionInbox,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Call,
                                    title = "Favourites",
                                    subtitle = "Show 1-tap Favorites strip at top of Home",
                                    checked = snapshot.showHomeFavorites,
                                    onCheckedChange = onToggleShowHomeFavorites,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Answering mode shortcut",
                                    subtitle = "Keep answering mode near the top of Jarvis",
                                    checked = snapshot.showJarvisModeBar,
                                    onCheckedChange = onToggleShowJarvisModeBar,
                                )
                            }
                        }
                        item(key = "jarvis_widgets") {
                            SettingsSectionGroup(title = "Home Screen Widgets") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.Widgets,
                                    title = "Jarvis widget",
                                    subtitle = "Switch modes & open Ask Jarvis / Self Call from your home screen",
                                    onClick = onPinJarvisWidget,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Widgets,
                                    title = "Inbox widget",
                                    subtitle = "View scheduled AI calls & urgent summaries on your home screen",
                                    onClick = onPinInboxWidget,
                                )
                            }
                        }
                        item("formats") {
                            SettingsSectionGroup("Language and time") {
                                SettingsNavRow(
                                    title = "Date & time format",
                                    subtitle = "Customize timestamps across call history",
                                    onClick = onOpenDateTimeFormat,
                                )
                                if (snapshot.showAppLanguageRow) {
                                    SettingsDivider()
                                    SettingsNavRow(
                                        title = "App language",
                                        subtitle = snapshot.languageLabel,
                                        onClick = onOpenLanguageSettings,
                                    )
                                }
                                if (snapshot.showUseEnglishToggle) {
                                    SettingsDivider()
                                    SettingsSwitchRow(
                                        title = "Use English",
                                        checked = snapshot.useEnglish,
                                        onCheckedChange = onToggleUseEnglish,
                                    )
                                }
                            }
                        }
                    }

                    SettingsGroupPage.AI_ENGINES -> {
                        item(key = "ai_engines_bridge") {
                            SettingsSectionGroup(title = "Keys & Call Bridge") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.SettingsEthernet,
                                    title = "AI services and call audio",
                                    subtitle = when {
                                        bridgeBroken -> bridgeState.errorMessage ?: bridgeState.statusDetail
                                        aiSettings.geminiApiKey.isNotBlank() ->
                                            "Gemini key configured • Call Bridge $bridgeBadge"
                                        else ->
                                            "Add Gemini API key & configure cellular Call Bridge"
                                    },
                                    badgeText = bridgeBadge,
                                    badgeSuccess = bridgeOn,
                                    badgeError = bridgeBroken,
                                    badgeWarning = !bridgeOn && !bridgeBroken,
                                    onClick = {
                                        focusPersonaSectionOnSetup = false
                                        showAiSetupSheet = true
                                    },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.RestartAlt,
                                    title = "Run setup again",
                                    subtitle = "Walk through permissions, AI keys, personas & caller groups again",
                                    onClick = onRerunSetupWizard,
                                )
                            }
                        }
                        item(key = "ai_speech_diagnostics") {
                            SettingsSectionGroup(title = "Speech & Diagnostics") {
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Improve Hinglish recognition",
                                    subtitle = "Refines mixed Hindi/English & digits during live calls",
                                    checked = aiState.useGroqRescue,
                                    onCheckedChange = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                                )
                                SettingsDivider()
                                val curIndic = indicState
                                val indicReady = curIndic is IndicModelState.Ready
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Offline Hindi recognition",
                                    subtitle = when (curIndic) {
                                        is IndicModelState.Ready -> "Installed (${curIndic.sizeMb} MB)"
                                        is IndicModelState.Downloading -> "Downloading..."
                                        else -> "Tap Keys & Call Bridge above to download optional 188 MB pack"
                                    },
                                    checked = aiState.useIndicHindi && indicReady,
                                    enabled = indicReady,
                                    onCheckedChange = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Mic,
                                    title = "Test the microphone or a recording",
                                    subtitle = "Test Jarvis STT & voice latency safely without placing a call",
                                    onClick = { showTestBenchSheet = true },
                                )
                            }
                        }
                    }

                    SettingsGroupPage.SPAM_BLOCKING -> {
                        item(key = "spam_blocking_card") {
                            SettingsSectionGroup(title = "Caller ID & Blocking") {
                                if (!snapshot.hasCallScreeningRole) {
                                    Surface(
                                        onClick = onEnableCallScreening,
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Shield,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Caller ID & Spam Shield needed",
                                                    style = RelayTextTokens.labelMd,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = "Tap to allow silent pre-ring screening without delay.",
                                                    style = RelayTextTokens.bodySm,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = "Enable",
                                                style = RelayTextTokens.labelMd,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    SettingsDivider()
                                }
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Block,
                                    title = "Block all 140 telemarketers",
                                    subtitle = "Silently reject 140-series promotional calls before a single ring",
                                    checked = snapshot.block140Telemarketers,
                                    onCheckedChange = onToggleBlock140,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Shield,
                                    title = "Block unknown numbers",
                                    subtitle = "Screen or block calls from numbers not in Contacts",
                                    checked = snapshot.blockUnknownNumbers,
                                    onCheckedChange = onToggleBlockUnknown,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Shield,
                                    title = "Block hidden / private numbers",
                                    subtitle = "Reject restricted or suppressed caller IDs automatically",
                                    checked = snapshot.blockHiddenNumbers,
                                    onCheckedChange = onToggleBlockHidden,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Block,
                                    title = "Manage blocked numbers",
                                    subtitle = "Add or remove blocked phone numbers",
                                    onClick = onOpenManageBlocked,
                                )
                            }
                        }
                    }

                    SettingsGroupPage.CALLING_DIALER -> {
                        item(key = "calling_core") {
                            SettingsSectionGroup(title = "Phone and recordings") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.PhoneAndroid,
                                    title = "Default Phone App",
                                    subtitle = if (snapshot.isDefaultDialer) "CallPilot (Default)" else "System Default (Tap to set CallPilot)",
                                    badgeText = if (snapshot.isDefaultDialer) "Default" else "Set",
                                    badgeSuccess = snapshot.isDefaultDialer,
                                    onClick = onSetDefaultDialer,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Dialpad,
                                    title = "Open keypad at launch",
                                    subtitle = "Slide up the T9 keypad automatically when opening CallPilot",
                                    checked = snapshot.openDialPadAtLaunch,
                                    onCheckedChange = onToggleOpenDialpadAtLaunch,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Call,
                                    title = "Call recording",
                                    subtitle = "Set up recording on this device",
                                    onClick = onOpenCallRecordingSetup,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Saved recordings",
                                    subtitle = "Listen, share, or manage saved call recordings",
                                    onClick = onOpenSavedRecordings,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Dialpad,
                                    title = "Speed dial",
                                    subtitle = "Assign quick-call contacts to keys 2–9",
                                    onClick = onOpenSpeedDial,
                                )
                                if (snapshot.canLaunchCallingAccounts) {
                                    SettingsDivider()
                                    SettingsNavRow(
                                        icon = Icons.Outlined.PhoneAndroid,
                                        title = "SIM & Calling Accounts",
                                        subtitle = "Choose default SIM cards and carrier preferences",
                                        onClick = onOpenCallingAccounts,
                                    )
                                }
                            }
                        }
                        item(key = "calling_behavior_audio") {
                            SettingsSectionGroup(title = "Call controls and sound") {
                                SettingsSwitchRow(
                                    title = "Group subsequent calls",
                                    subtitle = "Combine repeated calls from the same contact in History",
                                    checked = snapshot.groupSubsequentCalls,
                                    onCheckedChange = onToggleGroupSubsequentCalls,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Show call confirmation dialog",
                                    subtitle = "Confirm before dialing a contact or number",
                                    checked = snapshot.showCallConfirmation,
                                    onCheckedChange = onToggleShowCallConfirmation,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Disable swipe to answer",
                                    subtitle = "Replace swipe gesture with single Answer / Decline buttons",
                                    checked = snapshot.disableSwipeToAnswer,
                                    onCheckedChange = onToggleDisableSwipeToAnswer,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Always display incoming calls full-screen",
                                    checked = snapshot.alwaysShowFullscreen,
                                    onCheckedChange = onToggleAlwaysShowFullscreen,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Max ringtone volume on incoming calls",
                                    checked = snapshot.maxRingtoneVolumeIncoming,
                                    onCheckedChange = onToggleMaxVolumeIncoming,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Vibrate on call connect",
                                    checked = snapshot.vibrateOnConnect,
                                    onCheckedChange = onToggleVibrateOnConnect,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Vibrate on call disconnect",
                                    checked = snapshot.vibrateOnDisconnect,
                                    onCheckedChange = onToggleVibrateOnDisconnect,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Dialpad vibrations",
                                    checked = snapshot.dialpadVibration,
                                    onCheckedChange = onToggleDialpadVibration,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Dialpad beeps",
                                    checked = snapshot.dialpadBeeps,
                                    onCheckedChange = onToggleDialpadBeeps,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Disable proximity sensor",
                                    checked = snapshot.disableProximitySensor,
                                    onCheckedChange = onToggleDisableProximity,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Call volume heartbeat animation",
                                    checked = snapshot.callVolumeHeartbeat,
                                    onCheckedChange = onToggleCallVolumeHeartbeat,
                                )
                            }
                        }
                    }

                    SettingsGroupPage.CONTACTS_BACKUP -> {
                        item(key = "contacts_display_sync") {
                            SettingsSectionGroup(title = "Names and accounts") {
                                SettingsNavRow(
                                    title = "On contact click",
                                    subtitle = snapshot.onContactClickLabel,
                                    onClick = onPickOnContactClick,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Start name with surname",
                                    checked = snapshot.startNameWithSurname,
                                    onCheckedChange = onToggleStartNameWithSurname,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Contact name format",
                                    subtitle = snapshot.contactNameFormatLabel,
                                    onClick = onPickContactNameFormat,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Format phone numbers",
                                    checked = snapshot.formatPhoneNumbers,
                                    onCheckedChange = onToggleFormatPhoneNumbers,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Frequent contacts launcher shortcuts",
                                    checked = snapshot.showFrequentContactsShortcuts,
                                    onCheckedChange = onToggleFrequentShortcuts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Default account for new contacts",
                                    subtitle = snapshot.defaultContactAccountLabel,
                                    onClick = onPickDefaultContactAccount,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Sync Google contacts",
                                    subtitle = snapshot.googleSyncSummary,
                                    onClick = onSyncGoogleContacts,
                                )
                            }
                        }
                        item(key = "formats_backup") {
                            SettingsSectionGroup(title = "Backups") {
                                SettingsNavRow(
                                    title = "Export contacts (.vcf)",
                                    onClick = onExportContacts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Import contacts (.vcf)",
                                    onClick = onImportContacts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Export call history (.json)",
                                    onClick = onExportCallHistory,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Import call history (.json)",
                                    onClick = onImportCallHistory,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguage) {
        PilotSheet("Language", { showLanguage = false }) {
            PilotGroup {
                GroupLanguage.entries.forEach { choice ->
                    PilotRow(if (choice == GroupLanguage.ADAPTIVE) "Match the caller" else choice.label,
                        Icons.Outlined.Language, selected = choice == language, divider = choice != GroupLanguage.entries.last()) {
                        AiVaultStore.updateActivePersonaLanguage(context, choice)
                        showLanguage = false
                    }
                }
            }
        }
    }
    if (showAiSetupSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAiSetupSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiSetupAndPersonaSheetContent(
                settings = aiSettings,
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                onToggleIndicHindi = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                onDownloadIndic = { IndicConformerManager.startDownload(context) },
                onCancelIndicDownload = { IndicConformerManager.cancelDownload(context) },
                onDeleteIndic = { IndicConformerManager.deleteModel(context) },
                onSaveKeys = { gemKey, groqKey -> AiSettingsStore.updateApiKeys(context, gemKey, groqKey) },
                onSavePersona = { name, owner, voice, inst ->
                    AiSettingsStore.updatePersona(context, name, owner, voice, inst)
                    AiVaultStore.updateActivePersonaVoice(context, voice)
                },
                onDismiss = { showAiSetupSheet = false },
                initialFocusPersona = focusPersonaSectionOnSetup,
            )
        }
    }

    if (showPersonaStudioSheet) {
        val studioSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showPersonaStudioSheet = false },
            sheetState = studioSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PersonaStudioSheetContent(
                settings = aiSettings,
                personas = personas,
                activePersonaId = activePersonaId,
                onSwitchPersona = { pid -> AiVaultStore.switchActivePersona(context, pid) },
                onTryLiveSelfCall = {
                    showPersonaStudioSheet = false
                    onTryLiveSelfCall()
                },
                onDismiss = { showPersonaStudioSheet = false },
            )
        }
    }

    if (showTestBenchSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showTestBenchSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiMicWavTestBenchSheetContent(
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                onToggleIndicHindi = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                onStartMicTest = onStartMicTest,
                onPickWavFile = onPickWavForTest,
                onStopTest = { AiCallSessionManager.stopTestBench(context) },
                onOpenSetup = {
                    showTestBenchSheet = false
                    showAiSetupSheet = true
                },
                onDismiss = { showTestBenchSheet = false },
            )
        }
    }

    if (showVoicePickerSheet) {
        val voiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showVoicePickerSheet = false },
            sheetState = voiceSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            GeminiVoicePickerSheetContent(
                initialVoiceId = activeVoiceId,
                ownerName = aiSettings.ownerName,
                activePersonaLabel = activePersonaName,
                onSelectVoice = { chosenVoice ->
                    AiVaultStore.updateActivePersonaVoice(context, chosenVoice)
                },
                onDismiss = { showVoicePickerSheet = false },
                initialTonePresetId = activeTone.id,
                onSelectTonePreset = { chosenTone ->
                    AiVaultStore.updateActivePersonaTonePreset(context, chosenTone)
                },
            )
        }
    }

    if (showTonePickerSheet) {
        val toneSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showTonePickerSheet = false },
            sheetState = toneSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TonePresetPickerSheetContent(
                selectedTonePresetId = activeTone.id,
                activeVoiceId = activeVoiceId,
                ownerName = aiSettings.ownerName,
                onSelectTonePreset = { chosenTone ->
                    AiVaultStore.updateActivePersonaTonePreset(context, chosenTone)
                },
                onSelectVoice = { chosenVoice ->
                    AiVaultStore.updateActivePersonaVoice(context, chosenVoice)
                },
                onOpenVoicePicker = {
                    showTonePickerSheet = false
                    showVoicePickerSheet = true
                },
                onDismiss = { showTonePickerSheet = false },
            )
        }
    }
}

@Composable
private fun SettingsCategory(page: SettingsGroupPage, summary: String, action: () -> Unit) {
    val (icon, tint) = when (page) {
        SettingsGroupPage.JARVIS_PERSONAS -> Icons.Outlined.AutoAwesome to Color(0xFF007E78)
        SettingsGroupPage.CALLING_DIALER -> Icons.Outlined.Call to Color(0xFF238955)
        SettingsGroupPage.CONTACTS_BACKUP -> Icons.Outlined.People to Color(0xFF3976BB)
        SettingsGroupPage.SPAM_BLOCKING -> Icons.Outlined.Shield to Color(0xFF725BBE)
        SettingsGroupPage.APPEARANCE -> Icons.Outlined.Palette to Color(0xFFB56A25)
        else -> Icons.Outlined.Tune to Color(0xFF536773)
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 14.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(tint, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text(page.pageTitle, style = RelayTextTokens.titleLg)
            Text(summary, style = RelayTextTokens.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = RelayTextTokens.titleMd,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        onClick = { if (enabled) onCheckedChange(!checked) },
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = RelayTextTokens.bodyLg,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    badgeText: String? = null,
    badgeSuccess: Boolean = false,
    badgeError: Boolean = false,
    badgeWarning: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = RelayTextTokens.bodyLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!badgeText.isNullOrBlank()) {
                val badgeBg = when {
                    badgeError -> MaterialTheme.colorScheme.errorContainer
                    badgeSuccess -> RelayTheme.colors.successContainer
                    badgeWarning -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when {
                    badgeError -> MaterialTheme.colorScheme.onErrorContainer
                    badgeSuccess -> RelayTheme.colors.onSuccessContainer
                    badgeWarning -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = CircleShape,
                    color = badgeBg,
                ) {
                    Text(
                        text = badgeText,
                        style = RelayTextTokens.labelSm,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
