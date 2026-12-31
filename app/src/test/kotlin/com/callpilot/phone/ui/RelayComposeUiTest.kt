package com.callpilot.phone.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import com.callpilot.phone.ui.settings.SpeedDialPage
import com.callpilot.phone.ui.settings.BlockedCallersPage
import com.callpilot.phone.ui.settings.BlockedCaller
import com.callpilot.phone.ui.settings.CallFilter
import com.callpilot.phone.models.SpeedDial
import android.app.Application
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets as AndroidXInsets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.AiDictionaryEntry
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiTranscriptEntry
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GeminiLiveVoiceClient
import com.callpilot.phone.ai.GroupCallAction
import com.callpilot.phone.ai.MemoryScope
import com.callpilot.phone.ai.MemoryTimeWindow
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.TranscriptSpeaker
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeStatus
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.helpers.T9SuggestionMatch
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallAudioUiState
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.ui.ai.AiDictionaryContent
import com.callpilot.phone.ui.ai.AiHandlingCallView
import com.callpilot.phone.ui.ai.DictionaryContactOption
import com.callpilot.phone.ui.ai.PhonexaAiInCallSheetContent
import com.callpilot.phone.ui.call.CallParticipantSummary
import com.callpilot.phone.ui.call.RelayCallRootScreen
import com.callpilot.phone.ui.call.RelayCallUiModel
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.main.AssistantScreen
import com.callpilot.phone.ui.main.AskAiToCallSheetContent
import com.callpilot.phone.ui.main.ContactUiItem
import com.callpilot.phone.ui.main.ContactsScreen
import com.callpilot.phone.ui.main.DialerMainUiState
import com.callpilot.phone.ui.main.FavoriteUiItem
import com.callpilot.phone.ui.main.KeypadScreen
import com.callpilot.phone.ui.main.KeypadSuggestion
import com.callpilot.phone.ui.main.RecentCallUiItem
import com.callpilot.phone.ui.main.RecentFilter
import com.callpilot.phone.ui.main.RecentScreen
import com.callpilot.phone.ui.settings.PhonexaSettingsScreen
import com.callpilot.phone.ui.settings.SettingsUiSnapshot
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class RelayComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleContact(): Contact = Contact(
        id = 1,
        prefix = "",
        firstName = "Ada",
        middleName = "",
        surname = "Lovelace",
        suffix = "",
        nickname = "",
        photoUri = "",
        phoneNumbers = arrayListOf(PhoneNumber("+15550101", Phone.TYPE_MOBILE, "", "+15550101", true)),
        emails = ArrayList(),
        addresses = ArrayList(),
        events = ArrayList(),
        source = "",
        starred = 0,
        contactId = 1,
        thumbnailUri = "",
        photo = null,
        notes = "",
        groups = ArrayList(),
        organization = Organization("", ""),
        websites = ArrayList(),
        IMs = ArrayList(),
        mimetype = "",
        ringtone = null,
    )

    @Test
    fun keypadScreenRendersKeysTriggersDigitsBackspaceSuggestionAndCall() {
        val pressedDigits = mutableListOf<Char>()
        var backspaceCount = 0
        var callCount = 0
        var calledSuggestionCount = 0
        val suggestion = KeypadSuggestion(
            contact = sampleContact(),
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            formattedNumber = "+1 555-0101",
            match = T9SuggestionMatch(matchedDigitRange = 3..5, matchedByName = false, score = 100),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                KeypadScreen(
                    uiState = DialerMainUiState(
                        dialedNumber = "555",
                        formattedDialedNumber = "555",
                        keypadSuggestions = listOf(suggestion),
                    ),
                    onOpenSettings = {},
                    onDigitPress = { pressedDigits.add(it) },
                    onDigitLongPress = {},
                    onBackspaceClick = { backspaceCount++ },
                    onBackspaceLongClick = {},
                    onSelectSuggestion = {},
                    onCallSuggestion = { calledSuggestionCount++ },
                    onSaveNumber = {},
                    onCallClick = { callCount++ },
                    onCallLongClick = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#").forEach { keyLabel ->
            composeRule.onAllNodesWithText(keyLabel).onFirst().assertIsDisplayed()
        }
        composeRule.onNodeWithText("Call for me").assertIsDisplayed()

        composeRule.onNodeWithText("2").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Delete last digit").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Call").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(listOf('2'), pressedDigits)
        assertEquals(1, backspaceCount)
        assertEquals(1, callCount)
        assertEquals(1, calledSuggestionCount)
    }

    @Test
    fun recentScreenFiltersAndRequiresBlockConfirmationBeforeCallback() {
        val recent = RecentCall(
            id = 7,
            phoneNumber = "+15550199",
            name = "Unknown Caller",
            photoUri = "",
            startTS = 1_700_000_000_000L,
            duration = 0,
            type = Calls.MISSED_TYPE,
            simID = -1,
            simColor = -1,
            specificNumber = "",
            specificType = "",
            isUnknownNumber = false,
        )
        val item = RecentCallUiItem(
            recentCall = recent,
            displayTitle = "+15550199",
            countSuffix = "",
            typeLabel = "Missed",
            formattedTime = "10:00",
            durationSuffix = "",
            isMissed = true,
            simBadgeLabel = null,
            isSavedContact = false,
        )
        val selectedFilters = mutableListOf<RecentFilter>()
        val blockedNumbers = mutableListOf<String>()

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = DialerMainUiState(
                        isDefaultDialer = true,
                        hasCallLogPermission = true,
                        hasContactsPermission = true,
                        hasCallPhonePermission = true,
                        isLoadingRecents = false,
                        isLoadingContacts = false,
                        recentCalls = listOf(recent),
                        filteredRecents = listOf(item),
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = {},
                    onSelectFilter = { selectedFilters.add(it) },
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = { blockedNumbers.add(it) },
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Missed") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(RecentFilter.MISSED), selectedFilters)

        composeRule.onNodeWithText("+15550199").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Block number").performClick()
        composeRule.waitForIdle()
        assertTrue("Block must await confirmation dialog", blockedNumbers.isEmpty())

        composeRule.onNodeWithText("Block").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("+15550199"), blockedNumbers)
    }

    @Test
    fun assistantScreenChangesModeFromTheVisibleCurrentSelection() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        com.callpilot.phone.ai.mcp.McpCloudConfigStore.resetForTests(app)
        val modes = mutableListOf<AssistantMode>()
        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = DialerMainUiState(assistantMode = AssistantMode.OFF),
                    onOpenSettings = {},
                    onSelectMode = { modes.add(it) },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Disable CallPilot").assertIsDisplayed()
        composeRule.onNodeWithText("Modes").assertIsDisplayed()
        composeRule.onNodeWithText("Let Jarvis handle unknown calls").assertIsDisplayed()
        composeRule.onNodeWithText("Silent AI calls").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Busy").assertDoesNotExist()
        composeRule.onNodeWithText("Turn Off AI").assertDoesNotExist()
        composeRule.onNodeWithText("Disable CallPilot").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enable CallPilot").assertIsDisplayed()
        assertTrue(com.callpilot.phone.ai.policy.CallPolicyStore.state.value.globalAiPaused)
        assertEquals(listOf(AssistantMode.OFF), modes)
        composeRule.onNodeWithText("Enable CallPilot").performClick()
        composeRule.waitForIdle()
        assertTrue(!com.callpilot.phone.ai.policy.CallPolicyStore.state.value.globalAiPaused)
    }

    @Test
    fun callRootScreenHandlesIncomingTapButtonsAndOngoingControls() {
        var accepted = false
        var declined = false
        var muted = false
        var ended = false

        val participant = CallParticipantSummary(
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = true,
        )

        val baseModel = RelayCallUiModel(
            isIncoming = true,
            isEnded = false,
            statusText = "Incoming call",
            durationText = "00:00",
            primaryParticipant = participant,
            isOnHold = false,
            heldParticipant = null,
            waitingParticipant = null,
            isConference = false,
            canManageConference = false,
            canHold = true,
            canAddCall = true,
            canSwap = false,
            canMerge = false,
            activeSimLabel = "SIM 1",
            availableSimsForSelection = emptyList(),
            audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
            showRecordButton = false,
            recordingState = CallRecordingManager.State.Idle,
            disableSwipeToAnswer = true,
        )

        var takeoverRequested = false
        var waitingAccepted = false
        var waitingDeclined = false
        var model by mutableStateOf(baseModel)
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = { accepted = true },
                    onDeclineCall = { declined = true },
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = { ended = true },
                    onToggleMute = { muted = true },
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = { waitingAccepted = true },
                    onHandOverToAiMidCall = { takeoverRequested = true },
                    onDeclineWaitingCall = { waitingDeclined = true },
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Let Jarvis answer").assertIsDisplayed()
        composeRule.onNodeWithText("Answer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Decline").performClick()
        composeRule.waitForIdle()

        assertTrue(accepted)
        assertTrue(declined)

        composeRule.runOnIdle {
            model = baseModel.copy(isIncoming = false, connected = true, statusText = "00:42")
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Mute").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("End call").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Let Jarvis take over").performClick()
        assertTrue(takeoverRequested)
        composeRule.runOnIdle { model = model.copy(waitingParticipant = participant.copy(displayName = "Grace Hopper")) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Grace Hopper").assertIsDisplayed()
        composeRule.onNodeWithText("Hold & answer").performClick()
        composeRule.onNodeWithText("Decline").performClick()
        assertTrue(waitingAccepted && waitingDeclined)

        assertTrue(muted)
        assertTrue(ended)
    }

    @Test
    fun askAiRequiresInstructionsAndExplicitConfirmationBeforeCalling() {
        var placedNumber = ""
        var placedObjective = ""
        composeRule.setContent {
            RelayTheme {
                AskAiToCallSheetContent(
                    recipientName = "Select or type number",
                    recipientNumber = "+15550101",
                    recipientPhoto = null,
                    allowEditingNumber = true,
                    onPlaceAiCall = { num, _, obj ->
                        placedNumber = num
                        placedObjective = obj
                    },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Review call").assertIsNotEnabled()
        composeRule.onNodeWithText("Quick suggestions").assertIsDisplayed()
        composeRule.onNodeWithText("Reschedule").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Review call").assertIsEnabled().performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", placedNumber)
        composeRule.onNodeWithText("Place call").performClick()
        composeRule.waitForIdle()

        assertEquals("+15550101", placedNumber)
        assertTrue(placedObjective.contains("reschedule", ignoreCase = true))
    }

    @Test
    fun schedulingCanBeReviewedAndEditedWithoutDialingOrSaving() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)
        var placed = false
        composeRule.setContent {
            RelayTheme {
                AskAiToCallSheetContent(
                    recipientName = "Morgan", recipientNumber = "5550102", recipientPhoto = null,
                    initialPrompt = "Confirm the appointment", startScheduled = true,
                    onPlaceAiCall = { _, _, _ -> placed = true }, onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("Review call").performClick()
        composeRule.onNodeWithText("Review scheduled call").assertIsDisplayed()
        composeRule.onNodeWithText("Schedule call").assertIsDisplayed()
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onNodeWithText("Review call").assertIsDisplayed()
        assertTrue(!placed && AiVaultStore.scheduledCalls.value.isEmpty())
    }

    @Test
    fun speedDialOpensTheRightSlotAndClearsOnlyTheChosenShortcut() {
        var requested = 0
        var removed = emptySet<Int>()
        composeRule.setContent {
            RelayTheme {
                SpeedDialPage(listOf(SpeedDial(1, "", ""), SpeedDial(2, "5550102", "Morgan")),
                    assign = { requested = it.id }, remove = { removed = it }, back = {})
            }
        }
        composeRule.onNodeWithText("Assign contact").performClick()
        assertEquals(1, requested)
        composeRule.onNodeWithContentDescription("Remove shortcut 2").performClick()
        assertEquals(setOf(2), removed)
        assertEquals(1, requested)
    }

    @Test
    fun blockListShowsNamesAndRoutesTheOriginalNumberToConfirmation() {
        var filter: CallFilter? = null
        var target = ""
        composeRule.setContent {
            RelayTheme {
                BlockedCallersPage(listOf(BlockedCaller("5550102", "555 0102", "Morgan")),
                    filters = emptySet(), update = { value, on -> if (on) filter = value },
                    add = {}, unblock = { target = it }, back = {})
            }
        }
        composeRule.onNodeWithText("Hidden numbers").performClick()
        assertEquals(CallFilter.HIDDEN, filter)
        composeRule.onNodeWithText("Morgan").assertIsDisplayed()
        composeRule.onNodeWithText("555 0102").assertIsDisplayed()
        composeRule.onNodeWithText("Unblock").performClick()
        assertEquals("5550102", target)
    }

    @Test
    fun assistantScreenRendersAndTriggersSelfCallTile() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        com.callpilot.phone.ai.mcp.McpCloudConfigStore.resetForTests(app)
        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = DialerMainUiState(assistantMode = AssistantMode.OFF),
                    onOpenSettings = {},
                    onOpenKeypad = {},
                    onSelectMode = {},
                    onToggleBlockUnknown = {},
                    onToggleBlockHidden = {},
                    onStartSelfCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Compact status dashboard: Disable CallPilot on top, Modes below, 3-icon setup strip
        composeRule.onNodeWithText("Talk to Jarvis").assertDoesNotExist()
        composeRule.onNodeWithText("Offline Busy").assertDoesNotExist()
        composeRule.onNodeWithText("Turn Off AI").assertDoesNotExist()
        composeRule.onNodeWithText("Disable CallPilot").assertIsDisplayed()
        composeRule.onNodeWithText("Modes").assertIsDisplayed()
        composeRule.onNodeWithText("MCP").assertIsDisplayed()
        composeRule.onNodeWithText("Bridge").assertIsDisplayed()
        composeRule.onNodeWithText("Key").assertIsDisplayed()
    }

    @Test
    fun selfCallAiHandlingViewHidesWhisperAndRendersChatPermissionsAndControls() {
        var speakerToggled = 0
        var muteToggled = 0
        var ended = 0
        var permsRequested = 0
        var trainingOpened = 0
        var sentChat = ""

        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Jarvis • Self Call",
                        phoneNumber = "Busy mode",
                        numberLabel = "Live Voice & Chat",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:12",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is on Self Call",
                        isSelfCall = true,
                        selfCallSpeakerOn = true,
                        selfCallMicMuted = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = { ended++ },
                    isSelfCall = true,
                    isSpeakerOn = true,
                    isMicMuted = false,
                    onToggleSpeaker = { speakerToggled++ },
                    onToggleMicMute = { muteToggled++ },
                    selfCallMissingPermissionsCount = 3,
                    assistantName = "Jarvis",
                    voiceDisplayName = "Calm",
                    onSendSelfCallChat = { sentChat = it },
                    onRequestAllPermissions = { permsRequested++ },
                    onOpenTraining = { trainingOpened++ },
                )
            }
        }
        composeRule.waitForIdle()

        // Purpose of Self Call changed: NO Whisper UI or stealth whisper chips
        composeRule.onNodeWithText("Guide Jarvis privately").assertDoesNotExist()
        composeRule.onNodeWithText("Take a message").assertDoesNotExist()

        composeRule.onNodeWithText("Calm", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Allow (3)").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Self Call options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Train Jarvis").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Message Jarvis").assertIsDisplayed()
        composeRule.onNodeWithText("Daily briefing").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Mute").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Speaker").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("End Call").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(1, permsRequested)
        assertEquals(1, trainingOpened)
        assertEquals("Daily briefing", sentChat)
        assertEquals(1, muteToggled)
        assertEquals(1, speakerToggled)
        assertEquals(1, ended)
    }

    @Test
    fun externalCallAiHandlingViewRendersWhisperChipsAndTakeOver() {
        var whispered = ""
        var tookOver = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Caller",
                        phoneNumber = "+919800000001",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:18",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is screening",
                        isSelfCall = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = { whispered = it },
                    onTakeOverCall = { tookOver++ },
                    onEndCall = {},
                    isSelfCall = false,
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Guide Jarvis privately").assertIsDisplayed()
        composeRule.onNodeWithText("Take a message").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Take over").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertTrue(whispered.contains("message", ignoreCase = true))
        assertEquals(1, tookOver)
    }

    @Test
    fun dictionaryScreenAddsWordSelectsContactAndRemovesEntry() {
        var entries by mutableStateOf(listOf(AiDictionaryEntry("InitialTerm", source = "word")))
        val removed = mutableListOf<String>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiDictionaryContent(
                    entries = entries,
                    contacts = listOf(
                        DictionaryContactOption("Ada Lovelace", "+15550101"),
                        DictionaryContactOption("Grace Hopper", "+15550102"),
                    ),
                    isLoadingContacts = false,
                    hasContactsPermission = true,
                    onRequestContactsPermission = {},
                    onRefreshContacts = {},
                    onAddWord = { word ->
                        entries = listOf(AiDictionaryEntry(word.trim(), source = "word")) + entries
                    },
                    onAddContacts = { names ->
                        entries = names.map { AiDictionaryEntry(it, source = "contact") } + entries
                    },
                    onRemoveWord = { word ->
                        removed.add(word)
                        entries = entries.filterNot { it.word == word }
                    },
                    onClearAll = { entries = emptyList() },
                    onBack = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Add new word").performTextInput("Mujawar")
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Add").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Mujawar").assertIsDisplayed()

        composeRule.onNodeWithText("Add from Contacts").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Add (1)").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Remove InitialTerm").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(listOf("InitialTerm"), removed)
    }

    @Test
    fun ongoingCallScreenRendersHeartbeatAvatarOnAndOffWithoutGreenWaveIcon() {
        val participant = CallParticipantSummary(
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = false,
        )
        var model by mutableStateOf(
            RelayCallUiModel(
                isIncoming = false,
                isEnded = false,
                statusText = "Ongoing call",
                durationText = "00:18",
                primaryParticipant = participant,
                isOnHold = false,
                heldParticipant = null,
                waitingParticipant = null,
                isConference = false,
                canManageConference = false,
                canHold = true,
                canAddCall = true,
                canSwap = false,
                canMerge = false,
                activeSimLabel = "SIM 1",
                availableSimsForSelection = emptyList(),
                audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
                showRecordButton = false,
                recordingState = CallRecordingManager.State.Idle,
                showCallHeartbeat = true,
                callAudioLevel = 0.7f,
                callVolumeFraction = 0.8f,
                hasLiveAudioLevel = true,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Caller avatar").assertIsDisplayed()
        composeRule.onNodeWithText("+15550101 · Mobile · SIM 1").assertIsDisplayed()

        composeRule.runOnIdle {
            model = model.copy(showCallHeartbeat = false, callAudioLevel = 0f, hasLiveAudioLevel = false)
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Caller avatar").assertIsDisplayed()
        composeRule.onNodeWithText("Mute").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("End call").assertIsDisplayed()
    }

    @Test
    fun incomingCallDisplays3SecondAutoAnswerBannerAndAllowsCancel() {
        var cancelled = 0
        val participant = CallParticipantSummary(
            displayName = "Kunal Bankhele",
            phoneNumber = "+919876543210",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = false,
        )
        val model = RelayCallUiModel(
            isIncoming = true,
            isEnded = false,
            statusText = "Incoming call",
            durationText = "00:00",
            primaryParticipant = participant,
            isOnHold = false,
            heldParticipant = null,
            waitingParticipant = null,
            isConference = false,
            canManageConference = false,
            canHold = true,
            canAddCall = true,
            canSwap = false,
            canMerge = false,
            activeSimLabel = "SIM 1",
            availableSimsForSelection = emptyList(),
            audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
            showRecordButton = false,
            recordingState = CallRecordingManager.State.Idle,
            disableSwipeToAnswer = true,
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                    aiState = AiCallSessionState(
                        activePreset = AssistantMode.EXAM,
                        autoAnswerSecondsRemaining = 3,
                    ),
                    onCancelAutoAnswer = { cancelled++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Exam · Jarvis answers in 3s").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(1, cancelled)
    }

    @Test
    fun incomingCallUnknownAutoAnswerShowsUnknownCallerPrefixWhenModeOff() {
        val participant = CallParticipantSummary(
            displayName = "+919999000111",
            phoneNumber = "+919999000111",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = false,
        )
        val model = RelayCallUiModel(
            isIncoming = true,
            isEnded = false,
            statusText = "Incoming call",
            durationText = "00:00",
            primaryParticipant = participant,
            isOnHold = false,
            heldParticipant = null,
            waitingParticipant = null,
            isConference = false,
            canManageConference = false,
            canHold = true,
            canAddCall = true,
            canSwap = false,
            canMerge = false,
            activeSimLabel = "SIM 1",
            availableSimsForSelection = emptyList(),
            audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
            showRecordButton = false,
            recordingState = CallRecordingManager.State.Idle,
            disableSwipeToAnswer = true,
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                    aiState = AiCallSessionState(
                        activePreset = AssistantMode.OFF,
                        autoAnswerSecondsRemaining = 3,
                    ),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Unknown caller · Jarvis answers in 3s").assertIsDisplayed()
    }

    @Test
    fun geminiLiveSetupEnforcesManualTurnControlAndExcludesHandoffInExamMode() {
        val client = GeminiLiveVoiceClient()
        val examSetup = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = false,
            manualTurnControl = true,
        ).getJSONObject("setup")

        assertTrue(
            examSetup
                .getJSONObject("realtimeInputConfig")
                .getJSONObject("automaticActivityDetection")
                .getBoolean("disabled"),
        )
        val examDecls = examSetup
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val examToolNames = (0 until examDecls.length()).map { examDecls.getJSONObject(it).getString("name") }
        assertTrue("handoff_to_user" !in examToolNames)

        val normalDecls = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = true,
            manualTurnControl = true,
        ).getJSONObject("setup")
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val normalToolNames = (0 until normalDecls.length()).map { normalDecls.getJSONObject(it).getString("name") }
        assertTrue("handoff_to_user" in normalToolNames)
    }

    @Test
    fun urgentHandoffOverlayDisplaysReasonAndHandlesAcceptAndDecline() {
        var accepted = 0
        var declined = 0
        var ended = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Kunal Bankhele",
                        phoneNumber = "+919876543210",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:32",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        activePreset = AssistantMode.BUSY,
                        statusText = "Ringing you to take over...",
                        handoffPending = true,
                        handoffReason = "Caller says urgent medical emergency at home",
                        handoffCallerLabel = "Kunal Bankhele",
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = { accepted++ },
                    onEndCall = { ended++ },
                    onAcceptHandoff = { accepted++ },
                    onDeclineHandoff = { declined++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Urgent request").assertIsDisplayed()
        composeRule.onNodeWithText("Caller says urgent medical emergency at home").assertIsDisplayed()
        composeRule.onNodeWithText("Take over").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Keep Jarvis on the call").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("End call").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(1, accepted)
        assertEquals(1, declined)
        assertEquals(1, ended)
    }

    @Test
    fun recentScreenRendersStackedCapsulesAndOpensAiCallTranscriptSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearAllCallRecords(app)
        AiVaultStore.clearAllMemories(app)
        AiSettingsStore.clearNotes(app)
        val existingScheds = AiVaultStore.scheduledCalls.value.toList()
        existingScheds.forEach { AiVaultStore.deleteScheduledCall(app, it.id) }

        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Confirm dinner time",
            scheduledAtMs = System.currentTimeMillis() + 600_000L,
        )
        val callTsSec = 1_764_320_000L
        val record = AiVaultStore.addCallRecord(
            context = app,
            record = AiCallRecord(
                id = 0L,
                callerName = "Ayush",
                phoneNumber = "+919876543210",
                direction = "incoming",
                startedAtMs = callTsSec * 1000L,
                durationSec = 38,
                modeLabel = "Busy",
                shortSummary = "Ayush asked to meet at football ground at 6 PM",
                needsAttention = true,
                callbackRequested = true,
                attentionReason = "Requested callback after 6 PM",
                transcript = listOf(
                    AiTranscriptEntry(1L, TranscriptSpeaker.CALLER, "Tell Harsh I will wait at the ground."),
                ),
            ),
        )
        AiSettingsStore.addNote(
            context = app,
            kind = "reminder",
            title = "Electricity bill",
            detail = "Pay electricity bill tonight",
            urgency = "high",
        )

        val recentUiItem = RecentCallUiItem(
            recentCall = RecentCall(
                id = 101,
                phoneNumber = "+919876543210",
                name = "Ayush",
                photoUri = "",
                startTS = callTsSec * 1000L,
                duration = 38,
                type = Calls.INCOMING_TYPE,
                simID = 1,
                simColor = -1,
                specificNumber = "",
                specificType = "",
                isUnknownNumber = false,
            ),
            displayTitle = "Ayush",
            countSuffix = "",
            typeLabel = "Incoming",
            formattedTime = "6:00 PM",
            durationSuffix = " • 38s",
            isMissed = false,
            isSavedContact = true,
            simBadgeLabel = null,
        )

        try {
            var targetScrollIndex by mutableStateOf(-1)
            var targetScrollOffset by mutableStateOf(0)
            composeRule.setContent {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                androidx.compose.runtime.LaunchedEffect(targetScrollIndex, targetScrollOffset) {
                    if (targetScrollIndex >= 0) {
                        listState.scrollToItem(targetScrollIndex, targetScrollOffset)
                    }
                }
                RelayTheme {
                    RecentScreen(
                        uiState = DialerMainUiState(
                            activeFilter = RecentFilter.ALL,
                            hasCallLogPermission = true,
                            filteredRecents = listOf(recentUiItem),
                        ),
                        listState = listState,
                        onOpenSettings = {},
                        onSearchQueryChange = {},
                        onSelectFilter = {},
                        onSetDefaultDialer = {},
                        onDismissDefaultDialerBanner = {},
                        onRequestPermissions = {},
                        onReturnToOngoingCall = {},
                        onCallNumber = { _, _, _ -> },
                        onCallContact = {},
                        onOpenContactDetails = {},
                        onViewOrAddContactByNumber = {},
                        onAddNewContact = {},
                        onOpenCallHistoryDetails = {},
                        onSendSms = {},
                        onCopyNumber = {},
                        onBlockNumber = {},
                        onDeleteRecentCall = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Scheduled AI call").assertIsDisplayed()
            composeRule.onNodeWithText("Callback requested").assertIsDisplayed()

            targetScrollIndex = 0
            targetScrollOffset = 450
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Urgent message").assertIsDisplayed()

            targetScrollIndex = 2
            targetScrollOffset = 0
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ayush asked to meet at football ground at 6 PM").assertIsDisplayed()
            composeRule.onNodeWithText("Ayush asked to meet at football ground at 6 PM").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Transcript").performClick()
            composeRule.onNodeWithText("Transcript").assertIsDisplayed()
            composeRule.onNodeWithText("Tell Harsh I will wait at the ground.").assertIsDisplayed()
        } finally {
            AiVaultStore.deleteScheduledCall(app, sched.id)
            AiVaultStore.deleteCallRecord(app, record.id)
            AiSettingsStore.clearNotes(app)
        }
    }

    @Test
    fun jarvisOffersTalkChatAndScheduledCalls() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        AiVaultStore.clearAllMemories(app)
        AiVaultStore.scheduledCalls.value.toList().forEach { AiVaultStore.deleteScheduledCall(app, it.id) }

        val mem = AiVaultStore.addMemory(
            context = app,
            instruction = "Tell Ayush I am at football.",
            scope = MemoryScope.CONTACT_SPECIFIC,
            targetContactName = "Ayush",
            targetPhoneNumber = "+919876543210",
            timeWindow = MemoryTimeWindow.EVENING,
        )
        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Ask about dinner",
            scheduledAtMs = System.currentTimeMillis() + 900_000L,
        )
        var selfCallClicked = 0

        try {
            composeRule.setContent {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        listState = listState,
                        onOpenSettings = {},
                        onOpenKeypad = {},
                        onSelectMode = {},
                        onToggleBlockUnknown = {},
                        onToggleBlockHidden = {},
                        onStartSelfCall = { selfCallClicked++ },
                    )
                }
            }
            composeRule.waitForIdle()

            // Status dashboard omits in-app Chat/Self Call/Memory editors and surfaces compact setup icons & schedules
            composeRule.onNodeWithContentDescription("Open full Jarvis chat").assertDoesNotExist()
            composeRule.onNodeWithText("Talk to Jarvis").assertDoesNotExist()
            composeRule.onAllNodesWithText("Jarvis").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("Disable CallPilot").assertIsDisplayed()
            composeRule.onNodeWithText("MCP").assertIsDisplayed()
            composeRule.onNodeWithText("Bridge").assertIsDisplayed()
            composeRule.onNodeWithText("Key").assertIsDisplayed()
            composeRule.onNodeWithTag("jarvis_list").performScrollToNode(hasText("Mom"))
            composeRule.onNodeWithText("Mom").assertIsDisplayed()
        } finally {
            AiVaultStore.clearChatMessages(app)
            AiVaultStore.deleteMemory(app, mem.id)
            AiVaultStore.deleteScheduledCall(app, sched.id)
        }
    }

    @Test
    fun assistantScreenQuickPillsOpenMemoryAndPersonasSheets() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        com.callpilot.phone.ai.mcp.McpCloudConfigStore.resetForTests(app)
        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = DialerMainUiState(assistantMode = AssistantMode.OFF),
                    onOpenSettings = {},
                    onSelectMode = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("MCP").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MCP Cloud Link").assertIsDisplayed()
        composeRule.onNodeWithText("Not Linked").assertIsDisplayed()
        composeRule.onNodeWithText("Admin Passphrase").assertIsDisplayed()
        composeRule.onNodeWithText("Connect & Auto-Pair").assertIsDisplayed()
    }

    @Test
    fun contactsScreenDisplaysFavoritesGroupsPolicyCardAndContacts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ada = sampleContact()
        val group = AiVaultStore.upsertCallerGroup(
            context = app,
            name = "College",
            tonePrompt = "Friendly campus tone",
        )
        AiVaultStore.addMembersToGroup(app, "College", listOf("Ada Lovelace" to "+15550101"))

        try {
            composeRule.setContent {
                RelayTheme {
                    ContactsScreen(
                        uiState = DialerMainUiState(
                            hasContactsPermission = true,
                            isLoadingContacts = false,
                            favorites = listOf(FavoriteUiItem(ada, "Ada Lovelace", "Ada")),
                            filteredContacts = listOf(ContactUiItem(ada, "Ada Lovelace", "+15550101")),
                        ),
                        onOpenSettings = {},
                        onSearchQueryChange = {},
                        onRequestPermissions = {},
                        onCallContact = {},
                        onOpenContactDetails = {},
                        onAddNewContact = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Frequent contacts").assertIsDisplayed()
            composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
            composeRule.onNodeWithText("Groups").performClick()
            composeRule.onNode(hasText("College") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("College AI Policy").assertIsDisplayed()
            composeRule.onNodeWithText("Edit Rule").assertIsDisplayed()
        } finally {
            AiVaultStore.deleteCallerGroup(app, group.name)
        }
    }

    @Test
    fun settingsHubRendersSixCategoriesAndToggles140BlockingAndCardPins() {
        var block140Toggled = false
        var blockUnknownToggled = false
        var actionInboxToggled = false
        var jarvisModeBarToggled = false

        composeRule.setContent {
            RelayTheme {
                PhonexaSettingsScreen(
                    snapshot = SettingsUiSnapshot(
                        block140Telemarketers = false,
                        blockUnknownNumbers = false,
                        showHomeActionInbox = true,
                        showJarvisModeBar = true,
                    ),
                    onBack = {},
                    onSetDefaultDialer = {},
                    onEnableCallScreening = {},
                    onOpenCallingAccounts = {},
                    onToggleBlock140 = { block140Toggled = it },
                    onToggleBlockUnknown = { blockUnknownToggled = it },
                    onToggleBlockHidden = {},
                    onOpenManageBlocked = {},
                    onToggleShowHomeActionInbox = { actionInboxToggled = it },
                    onToggleShowHomeFavorites = {},
                    onToggleShowJarvisModeBar = { jarvisModeBarToggled = it },
                    onToggleOpenDialpadAtLaunch = {},
                    onToggleGroupSubsequentCalls = {},
                    onToggleShowCallConfirmation = {},
                    onToggleDisableSwipeToAnswer = {},
                    onToggleAlwaysShowFullscreen = {},
                    onToggleMaxVolumeIncoming = {},
                    onToggleVibrateOnConnect = {},
                    onToggleVibrateOnDisconnect = {},
                    onToggleDialpadVibration = {},
                    onToggleDialpadBeeps = {},
                    onToggleDisableProximity = {},
                    onToggleCallVolumeHeartbeat = {},
                    onToggleFormatPhoneNumbers = {},
                    onToggleStartNameWithSurname = {},
                    onToggleFrequentShortcuts = {},
                    onPickOnContactClick = {},
                    onPickContactNameFormat = {},
                    onPickDefaultContactAccount = {},
                    onSyncGoogleContacts = {},
                    onOpenSpeedDial = {},
                    onOpenCallRecordingSetup = {},
                    onOpenSavedRecordings = {},
                    onOpenAiDictionary = {},
                    onExportContacts = {},
                    onImportContacts = {},
                    onExportCallHistory = {},
                    onImportCallHistory = {},
                    onOpenDateTimeFormat = {},
                    onOpenLanguageSettings = {},
                    onToggleUseEnglish = {},
                    onPinJarvisWidget = {},
                    onPinInboxWidget = {},
                    onRerunSetupWizard = {},
                    onStartMicTest = {},
                    onPickWavForTest = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Settings lands on 5 grouped categories (Jarvis unknown/silent switches live ONLY on Jarvis page)
        composeRule.onNodeWithText("Let Jarvis handle unknown calls").assertDoesNotExist()
        composeRule.onNodeWithText("Silent AI calls").assertDoesNotExist()
        composeRule.onNodeWithText("Connection & audio").assertIsDisplayed()
        composeRule.onNodeWithText("Contacts").assertIsDisplayed()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Privacy & blocking").assertIsDisplayed()
        composeRule.onNodeWithText("Calls").assertIsDisplayed()
        composeRule.onNodeWithText("Block all 140 telemarketers").assertDoesNotExist()

        // Tapping Connection & audio opens ONLY MCP/Bridge/key subpage (no Personality/Voice editors)
        composeRule.onNodeWithText("Connection & audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MCP Cloud Link").assertIsDisplayed()
        composeRule.onNodeWithText("Personality").assertDoesNotExist()
        composeRule.onNodeWithText("Block all 140 telemarketers").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Appearance").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Urgent messages and upcoming calls"))
        composeRule.onNodeWithText("Urgent messages and upcoming calls").performClick()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Answering mode shortcut"))
        composeRule.onNodeWithText("Answering mode shortcut").performClick()
        composeRule.waitForIdle()

        // Back button returns cleanly to the group hub
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        // Tapping Privacy & blocking opens ONLY the blocking rules subpage
        composeRule.onNodeWithText("Privacy & blocking").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Block all 140 telemarketers").performClick()
        composeRule.onNodeWithText("Block unknown numbers").performClick()
        composeRule.waitForIdle()

        assertTrue(block140Toggled)
        assertTrue(blockUnknownToggled)
        assertTrue(!actionInboxToggled)
        assertTrue(!jarvisModeBarToggled)
    }

    @Test
    fun aiHandlingCallViewCollapsesEngineChipsBehindEnginesToggle() {
        var groqToggled = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Caller",
                        phoneNumber = "+919876543210",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:10",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is on the call",
                        useGroqRescue = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = { groqToggled = it },
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithText("Hinglish recognition", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithContentDescription("Call audio options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Hinglish recognition", substring = true).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(groqToggled)
    }

    @Test
    fun setupWizardImportsCommonPersonasGroupsAndAssignsContacts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        AiVaultStore.markSetupWizardCompleted(app, false)
        val contact = sampleContact()
        var finished = 0

        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.PhonexaSetupWizardSheetContent(
                        settings = com.callpilot.phone.ai.AiSettingsSnapshot(),
                        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(),
                        contacts = listOf(contact),
                        onRequestDefaultDialer = {},
                        onRequestPermissions = {},
                        onOpenExactAlarmSettings = {},
                        onOpenAdbSetup = {},
                        onFinishAndOpenChat = { finished++ },
                        onSkip = {},
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("CallPilot Setup (1/3)").assertIsDisplayed()
            composeRule.onNodeWithText("Basic Phone Access").assertIsDisplayed()
            composeRule.onNodeWithText("Continue").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("CallPilot Setup (2/3)").assertIsDisplayed()
            composeRule.onNodeWithText("Live Call Audio & Voice Key").assertIsDisplayed()
            composeRule.onNodeWithText("Continue").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("CallPilot Setup (3/3)").assertIsDisplayed()
            composeRule.onNodeWithText("Connect Your AI via MCP").assertIsDisplayed()
            composeRule.onNodeWithText("Admin Passphrase").assertIsDisplayed()
            composeRule.onNodeWithText("Connect & Auto-Pair").assertIsDisplayed()
            composeRule.onNodeWithText("Device Pairing Token").assertDoesNotExist()
            composeRule.onNodeWithText("Finish Setup").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 3_000L) { finished == 1 }
            assertTrue(AiVaultStore.setupWizardCompleted.value)
        } finally {
            AiVaultStore.deleteCallerGroup(app, "College")
            AiVaultStore.deleteCallerGroup(app, "Family")
            AiVaultStore.deleteCallerGroup(app, "Faculties")
            AiVaultStore.deleteCallerGroup(app, "Friends")
            AiVaultStore.deleteCallerGroup(app, "Relatives")
            AiVaultStore.deleteCallerGroup(app, "Work")
            AiVaultStore.deletePersona(app, "friday_common")
            AiVaultStore.deletePersona(app, "executive_common")
            AiVaultStore.deletePersona(app, "buddy_common")
            AiVaultStore.clearChatMessages(app)
        }
    }

    @Test
    fun jarvisFullChatboxRendersBriefingContactSelectionQuickActionsAndSlashMenu() {
        val candidates = listOf(
            com.callpilot.phone.ai.ListedContactCandidate(1, 10L, 10L, "Aman College", "+919800000001"),
            com.callpilot.phone.ai.ListedContactCandidate(2, 11L, 11L, "Riya College", "+919800000002"),
        )
        val msgs = listOf(
            com.callpilot.phone.ai.JarvisChatMessage(
                id = 1L,
                isUser = true,
                text = "List contacts having College as last name",
            ),
            com.callpilot.phone.ai.JarvisChatMessage(
                id = 2L,
                isUser = false,
                text = "Found 2 matching contacts, Sir.",
                actionBadges = listOf("Found 2 contacts"),
                listedContacts = candidates,
                quickActions = listOf(
                    com.callpilot.phone.ai.JarvisQuickAction("Switch to Exam", "SWITCH_MODE", payload = "EXAM"),
                ),
            ),
        )
        var assignedGroup = ""
        var assignedCount = 0
        var quickClicked = ""
        var inputValue by mutableStateOf("")

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.JarvisFullChatSheetContent(
                    assistantName = "Jarvis",
                    ownerName = "Hafiz",
                    activeMode = AssistantMode.BUSY,
                    messages = msgs,
                    inputText = inputValue,
                    isBusy = false,
                    isListening = false,
                    voiceNotice = null,
                    onInputChange = { inputValue = it },
                    onSend = {},
                    onMicClick = {},
                    onClearChat = {},
                    onDismiss = {},
                    pendingSchedulesCount = 2,
                    attentionCount = 1,
                    memoriesCount = 3,
                    onQuickAction = { quickClicked = it.label },
                    onAssignSelectedContacts = { gName, picks ->
                        assignedGroup = gName
                        assignedCount = picks.size
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Aman College").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add 1 to College").performClick()
        composeRule.waitForIdle()
        assertEquals("College", assignedGroup)
        assertEquals(1, assignedCount)

        composeRule.onNodeWithText("Switch to Exam").performClick()
        composeRule.waitForIdle()
        assertEquals("Switch to Exam", quickClicked)

        composeRule.onNodeWithText("/").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("/group").assertIsDisplayed()
        composeRule.onNodeWithText("/persona").assertIsDisplayed()
    }

    @Test
    fun personaStudioGeneratesOfflineDraftAndSavesCustomPersona() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.ensureLoaded(app)
        var tryLiveTriggered = 0

        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.PersonaStudioSheetContent(
                        settings = com.callpilot.phone.ai.AiSettingsSnapshot(ownerName = "Aarav"),
                        personas = AiVaultStore.personas.collectAsState().value,
                        activePersonaId = AiVaultStore.activePersonaId.collectAsState().value,
                        onSwitchPersona = { AiVaultStore.switchActivePersona(app, it) },
                        onTryLiveSelfCall = { tryLiveTriggered++ },
                        onDismiss = {},
                        onGenerateMagic = { desc ->
                            com.callpilot.phone.ai.AiCommandAndSummaryClient.buildOfflineFallbackPersonaDraft(desc)
                        },
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Personality").assertIsDisplayed()
            composeRule.onNodeWithText("+ Create Persona").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Suggest a speaking style").performClick()
            composeRule.onNodeWithText("e.g. Strict executive secretary for clients in crisp English")
                .performTextInput("Strict executive secretary for clients")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Generate with AI").performClick()

            composeRule.waitUntil(timeoutMillis = 3_000L) {
                composeRule.onAllNodesWithText("Drafted offline preset").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onAllNodesWithText("Executive").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("Customize caller tone separately").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Hear Greeting").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Save Persona").performScrollTo().performClick()
            composeRule.waitForIdle()

            assertTrue(AiVaultStore.personas.value.any { it.name == "Executive" })
        } finally {
            AiVaultStore.deletePersona(app, "Executive")
            AiVaultStore.resetToDefaultPersona(app)
        }
    }

    @Test
    fun contactPersonaOverrideSheetSavesAndResetsRule() {
        var savedTags: List<String> = emptyList()
        var resetCalled = false
        val profile = com.callpilot.phone.ai.ResolvedCallProfile(
            persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            sourceLabel = "Inherited: Faculties • Jarvis",
            contactOverride = com.callpilot.phone.ai.AiContactPersonaOverride(
                id = 1L,
                contactKey = "num:9900112233",
                contactName = "Prof. Sharma",
                phoneNumber = "+919900112233",
            ),
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Prof. Sharma",
                    phoneNumber = "+919900112233",
                    resolvedProfile = profile,
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, tags, _, _, _, _, _ -> savedTags = tags },
                    onResetToInherited = { resetCalled = true },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Prof. Sharma").assertIsDisplayed()
        composeRule.onNodeWithText("Formal").assertDoesNotExist()
        composeRule.onNodeWithText("Speaking style").performScrollTo().performClick()
        composeRule.onNodeWithText("Formal").performScrollTo().performClick()
        composeRule.onNodeWithText("Save rules").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Formal" in savedTags)

        composeRule.onNodeWithText("Reset to default").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(resetCalled)
    }

    @Test
    fun contactsScreenBuiltInUnknownGroupRendersPolicyAndCopy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.ensureLoaded(app)
        val contact = sampleContact()

        composeRule.setContent {
            RelayTheme {
                ContactsScreen(
                    uiState = DialerMainUiState(
                        contacts = listOf(contact),
                        filteredContacts = listOf(
                            ContactUiItem(contact, "Ada Lovelace", "+919876543210"),
                        ),
                        hasContactsPermission = true,
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = {},
                    onRequestPermissions = {},
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onAddNewContact = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Groups").performClick()
            composeRule.onNodeWithText("Unknown").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unknown Callers AI Policy").assertIsDisplayed()
        composeRule.onNodeWithText("Applies to all unsaved callers").assertIsDisplayed()
    }

    @Test
    fun askAiToCallSheetClearsPickedContactWhenPhoneNumberEdited() {
        val contact = sampleContact()
        composeRule.setContent {
            RelayTheme {
                AskAiToCallSheetContent(
                    recipientName = "",
                    recipientNumber = "",
                    recipientPhoto = null,
                    allowEditingNumber = true,
                    contacts = listOf(contact),
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Pick contact or enter number").onFirst().assertIsDisplayed()
        composeRule.onAllNodes(
            androidx.compose.ui.test.hasSetTextAction(),
            useUnmergedTree = true,
        )[0].performTextInput("Ada")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Ada Lovelace").onFirst().assertIsDisplayed()

        // Editing the dialed digits must clear stale picked contact metadata.
        composeRule.onAllNodes(androidx.compose.ui.test.hasSetTextAction(), useUnmergedTree = true)[0]
            .performTextInput("9")
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Pick contact or enter number").onFirst().assertIsDisplayed()
    }

    @Test
    fun contactPersonaOverrideSheetEditsMultiModePolicies() {
        var savedPolicies: Map<AssistantMode, GroupCallAction> = emptyMap()
        val profile = com.callpilot.phone.ai.ResolvedCallProfile(
            persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            sourceLabel = "Active: Jarvis",
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Dr. Sen",
                    phoneNumber = "+919900112244",
                    resolvedProfile = profile,
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, _, _, _, _, _, _ -> },
                    onResetToInherited = {},
                    onDismiss = {},
                    onSaveModePolicies = { savedPolicies = it },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Let Jarvis answer").performClick()
        composeRule.onNodeWithText("Rules by mode").performScrollTo().performClick()
        composeRule.onNodeWithText("Driving").performScrollTo().performClick()
        composeRule.onNodeWithText("Ring my phone").performScrollTo().performClick()
        composeRule.onNodeWithText("Save rules").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(GroupCallAction.RING_DIRECTLY, savedPolicies[AssistantMode.DRIVING])
        assertEquals(GroupCallAction.SCREEN_FIRST, savedPolicies[AssistantMode.BUSY])
        assertTrue(AssistantMode.OFF !in savedPolicies)
    }

    @Test
    fun indicEngineChipShowsDownloadAndProgressInsteadOfMisleadingOff() {
        var indicState by mutableStateOf<IndicModelState>(IndicModelState.NotInstalled)
        composeRule.setContent {
            RelayTheme {
                PhonexaAiInCallSheetContent(
                    aiState = AiCallSessionState(),
                    indicState = indicState,
                    onToggleCaptions = {},
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onHandOverToAi = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Download IndicConformer-HI").assertIsDisplayed()

        indicState = IndicModelState.Downloading("model.int8.onnx", 50L, 100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("IndicConformer-HI (Downloading 50%)").assertIsDisplayed()
    }

    @Test
    fun assistantScreenInlineModeTimerBarTriggersPresetTimerAndClear() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.callpilot.phone.ai.policy.CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = com.callpilot.phone.ai.policy.VoiceIdentity(ownerName = "Hafiz"),
            groups = emptyList(),
            policies = listOf(
                com.callpilot.phone.ai.policy.CallPolicy(
                    id = "mode_busy",
                    name = "Busy Mode",
                    kind = com.callpilot.phone.ai.policy.PolicyKind.MODE,
                    active = true,
                    matcher = com.callpilot.phone.ai.policy.PolicyMatcher(
                        target = com.callpilot.phone.ai.policy.PolicyTargetScope.ANY,
                    ),
                    routing = com.callpilot.phone.ai.policy.PolicyRoutingConfig(
                        action = com.callpilot.phone.ai.policy.PolicyRoutingAction.SCREEN_WITH_AI,
                    ),
                ),
            ),
        )
        try {
            val selectedModes = mutableListOf<AssistantMode>()
            composeRule.setContent {
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        onOpenSettings = {},
                        onSelectMode = { selectedModes.add(it) },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Modes").assertIsDisplayed()
            composeRule.onAllNodesWithText("Busy Mode").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("Off").assertIsDisplayed()
            composeRule.onNodeWithText("Disable CallPilot").performClick()
            composeRule.waitForIdle()
            assertTrue(com.callpilot.phone.ai.policy.CallPolicyStore.state.value.globalAiPaused)
            composeRule.onNodeWithText("Enable CallPilot").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertTrue(!com.callpilot.phone.ai.policy.CallPolicyStore.state.value.globalAiPaused)
            composeRule.onNodeWithText("Off").performClick()
            composeRule.waitForIdle()
            assertTrue(com.callpilot.phone.ai.policy.CallPolicyStore.state.value.policies.none { it.active })
            assertTrue(AssistantMode.OFF in selectedModes)
        } finally {
            com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        }
    }

    @Test
    fun keypadScreenAskAiSearchesContactsWhenNumberBlank() {
        var placedCall: Triple<String, String?, String>? = null
        composeRule.setContent {
            RelayTheme {
                KeypadScreen(
                    uiState = DialerMainUiState(
                        dialedNumber = "",
                        formattedDialedNumber = "",
                        contacts = listOf(sampleContact()),
                    ),
                    onOpenSettings = {},
                    onDigitPress = {},
                    onDigitLongPress = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onSelectSuggestion = {},
                    onCallSuggestion = {},
                    onSaveNumber = {},
                    onCallClick = {},
                    onCallLongClick = {},
                    onPlaceAiCall = { num, name, obj -> placedCall = Triple(num, name, obj) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Call for me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Quick pick from contacts").assertIsDisplayed()
        composeRule.onNodeWithTag("ask_ai_number_input").performTextInput("Ada")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Check status").performScrollTo().performClick()
        composeRule.onNodeWithText("Review call").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(placedCall == null)
        composeRule.onNodeWithText("Place call").performClick()
        composeRule.waitForIdle()

        assertEquals("+15550101", placedCall?.first)
        assertEquals("Ada Lovelace", placedCall?.second)
        assertTrue((placedCall?.third ?: "").isNotBlank())
    }

    @Test
    fun recentScreenEmptySearchBlockedSheetAndFrequentLabelWork() {
        val blockedRecent = RecentCall(
            id = 42,
            phoneNumber = "+919876543210",
            name = "Spam Caller",
            photoUri = "",
            startTS = 1_700_000_000_000L,
            duration = 0,
            type = Calls.BLOCKED_TYPE,
            simID = -1,
            simColor = -1,
            specificNumber = "",
            specificType = "",
            isUnknownNumber = false,
        )
        val blockedItem = RecentCallUiItem(
            recentCall = blockedRecent,
            displayTitle = "Spam Caller",
            countSuffix = "",
            typeLabel = "Blocked",
            formattedTime = "11:00 AM",
            durationSuffix = "",
            isMissed = false,
            simBadgeLabel = null,
            isSavedContact = false,
        )
        val favItem = FavoriteUiItem(
            contact = sampleContact(),
            displayName = "Ada Lovelace",
            shortName = "Ada",
        )
        var clearedSearch = false
        var unblocked: String? = null
        var showEmptySearch by mutableStateOf(true)

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = if (showEmptySearch) {
                        DialerMainUiState(
                            isDefaultDialer = true,
                            hasCallLogPermission = true,
                            hasContactsPermission = true,
                            hasCallPhonePermission = true,
                            isLoadingRecents = false,
                            searchQuery = "zz",
                            filteredRecents = emptyList(),
                        )
                    } else {
                        DialerMainUiState(
                            isDefaultDialer = true,
                            hasCallLogPermission = true,
                            hasContactsPermission = true,
                            hasCallPhonePermission = true,
                            isLoadingRecents = false,
                            favorites = listOf(favItem),
                            filteredRecents = listOf(blockedItem),
                        )
                    },
                    onOpenSettings = {},
                    onSearchQueryChange = { if (it.isEmpty()) clearedSearch = true },
                    onSelectFilter = {},
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = {},
                    onUnblockNumber = { unblocked = it },
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Clear search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(clearedSearch)

        showEmptySearch = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Frequent contacts").assertIsDisplayed()
        composeRule.onNodeWithText("Spam Caller").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Call for me").assertIsDisplayed()
        composeRule.onNodeWithText("Unblock number").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("+919876543210", unblocked)
    }

    @Test
    fun contactsScreenEmptySearchAndGroupOfferRecoveryActions() {
        var clearedQuery = false
        composeRule.setContent {
            RelayTheme {
                ContactsScreen(
                    uiState = DialerMainUiState(
                        hasContactsPermission = true,
                        isLoadingContacts = false,
                        searchQuery = "nobody",
                        filteredContacts = emptyList(),
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = { if (it.isEmpty()) clearedQuery = true },
                    onRequestPermissions = {},
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onAddNewContact = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Clear search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(clearedQuery)
    }

    @Test
    fun selfCallViewOmitsRedStopComposerMicAndSupportsExitSelfCall() {
        var exitedCount = 0
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Jarvis • Self Call",
                        phoneNumber = "Busy mode",
                        numberLabel = "Live Voice & Chat",
                        photoUri = null,
                    ),
                    durationText = "00:05",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is listening",
                        isSelfCall = true,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = {},
                    isSelfCall = true,
                    isMicMuted = false,
                    onExitSelfCall = { exitedCount++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Stop listening").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Minimize Self Call").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("End Self Call").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, exitedCount)
    }

    @Test
    fun addMemoryRuleSheetSupportsDurationOptions() {
        var savedExpiry: Long? = -1L
        var savedText = ""
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.AddMemoryRuleSheetContent(
                    contacts = emptyList(),
                    onSave = { instr, _, _, _, _, exp ->
                        savedText = instr
                        savedExpiry = exp
                    },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All callers").performClick()
        composeRule.onNodeWithTag("memory_rule_instruction_input")
            .performTextInput("Tell them I am in a workshop")
        composeRule.onNodeWithText("2 hours").performClick()
        composeRule.onNodeWithText("Save AI Memory").performClick()
        composeRule.waitForIdle()

        assertEquals("Tell them I am in a workshop", savedText)
        assertTrue((savedExpiry ?: 0L) > System.currentTimeMillis() + 100 * 60_000L)
    }

    @Test
    fun ongoingBannerAndChildScreenClearTopStatusInsetsWithoutDoublePadding() {
        var hostView: android.view.View? = null
        composeRule.setContent {
            RelayTheme {
                hostView = LocalView.current
                Column(modifier = Modifier.fillMaxSize()) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        com.callpilot.phone.ui.components.RelayOngoingCallBanner(
                            callerName = "Alice Johnson",
                            statusText = "Ongoing • 00:42",
                            onReturnToCall = {},
                            modifier = Modifier
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                    ) {
                        ContactsScreen(
                            uiState = DialerMainUiState(
                                selectedTab = com.callpilot.phone.ui.components.RelayTab.CONTACTS,
                                hasContactsPermission = true,
                            ),
                            onOpenSettings = {},
                            onSearchQueryChange = {},
                            onRequestPermissions = {},
                            onCallContact = {},
                            onOpenContactDetails = {},
                            onAddNewContact = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val view = requireNotNull(hostView)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), AndroidXInsets.of(0, 120, 0, 0))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        composeRule.waitForIdle()

        val bannerBounds = composeRule.onNodeWithText("Alice Johnson").getBoundsInRoot()
        val searchBounds = composeRule.onNodeWithText("Search contacts").getBoundsInRoot()
        val statusBarDp = with(composeRule.density) { 120.toDp() }
        assertTrue(
            "Ongoing call banner (${bannerBounds.top}) must sit below status bar ($statusBarDp)",
            bannerBounds.top >= statusBarDp,
        )
        val gapBetweenBannerAndSearch = searchBounds.top - bannerBounds.bottom
        assertTrue(
            "Child header must not double-pad another status bar height ($gapBetweenBannerAndSearch)",
            gapBetweenBannerAndSearch < statusBarDp + 28.dp,
        )
    }

    @Test
    fun contactPersonaOverrideRespectsTopSafeDrawingInsets() {
        var hostView: android.view.View? = null
        composeRule.setContent {
            RelayTheme {
                hostView = LocalView.current
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Ada Lovelace",
                    phoneNumber = "9998887776",
                    resolvedProfile = com.callpilot.phone.ai.ResolvedCallProfile(
                        persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
                        sourceLabel = "Default",
                    ),
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, _, _, _, _, _, _ -> },
                    onResetToInherited = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val view = requireNotNull(hostView)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), AndroidXInsets.of(0, 120, 0, 0))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        composeRule.waitForIdle()

        val titleBounds = composeRule.onNodeWithText("Ada Lovelace").getBoundsInRoot()
        val statusBarDp = with(composeRule.density) { 120.toDp() }
        assertTrue(
            "Contact persona header (${titleBounds.top}) must sit below status bar ($statusBarDp)",
            titleBounds.top >= statusBarDp,
        )
    }

    @Test
    fun jarvisFloatingDockReflectsActiveSelfCallInButton() {
        var clicks = 0
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.main.JarvisFloatingDock(
                    assistantName = "Jarvis",
                    activeMode = AssistantMode.BUSY,
                    isOnJarvisTab = true,
                    voiceName = "Charon",
                    attentionCount = 0,
                    pendingSchedulesCount = 0,
                    isCallActive = true,
                    onSelfCallClick = { clicks++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Live Self Call active • Tap to resume voice & chat").assertIsDisplayed()
        composeRule.onNodeWithText("Self Call (AI)").assertIsDisplayed().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun geminiVoicePickerShowsSampleDialogsVoicesAndSelectsChosenVoice() {
        var pickedVoice: String? = null
        var dismissed = false
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.GeminiVoicePickerSheetContent(
                    initialVoiceId = "Charon",
                    ownerName = "Alex",
                    activePersonaLabel = "Jarvis",
                    onSelectVoice = { pickedVoice = it },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Voice").assertIsDisplayed()
        composeRule.onNodeWithText("Calm").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Preview Friendly").assertIsDisplayed()
        composeRule.onNodeWithText("Puck").assertDoesNotExist()
        composeRule.onNodeWithText("Change sample text").performScrollTo().performClick()
        composeRule.onNodeWithText("Voice Intro").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Busy / Party").performScrollTo().performClick()
        composeRule.onNodeWithText("Hinglish").performScrollTo().performClick()
        composeRule.onNodeWithText("Friendly").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Puck", pickedVoice)
        assertTrue(dismissed)
    }

    @Test
    fun bridgeHealthClassifiesOnOffAndBrokenStatesDeterministically() {
        val activeOk = BridgeUiState(
            status = BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = true,
        )
        assertEquals(BridgeHealth.ON, activeOk.health)

        val pairedOff = BridgeUiState(
            status = BridgeStatus.NOT_READY,
            isPaired = true,
            daemonRunning = false,
        )
        assertEquals(BridgeHealth.OFF, pairedOff.health)

        val runningNoIntercept = BridgeUiState(
            status = BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = false,
        )
        assertEquals(BridgeHealth.BROKEN, runningNoIntercept.health)

        val errorStopped = BridgeUiState(
            status = BridgeStatus.ERROR,
            isPaired = true,
            daemonRunning = false,
            errorMessage = "Call Bridge stopped unexpectedly.",
        )
        assertEquals(BridgeHealth.BROKEN, errorStopped.health)
    }

    @Test
    fun recentScreenSurfacesCallBridgeOffAndBrokenBannersImmediately() {
        var bridgeState by mutableStateOf(
            com.callpilot.phone.ai.bridge.BridgeUiState(
                status = com.callpilot.phone.ai.bridge.BridgeStatus.NOT_READY,
                isPaired = true,
                daemonRunning = false,
            ),
        )
        var openSetupCount = 0

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = DialerMainUiState(isDefaultDialer = true),
                    bridgeState = bridgeState,
                    onOpenSettings = {},
                    onOpenBridgeSetup = { openSetupCount++ },
                    onSearchQueryChange = {},
                    onSelectFilter = {},
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = {},
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        // OFF state shows Turn On and can be dismissed temporarily
        composeRule.onNodeWithText("Call Bridge is OFF").assertIsDisplayed()
        composeRule.onNodeWithText("Turn On").assertIsDisplayed().performClick()
        assertEquals(1, openSetupCount)
        composeRule.onNodeWithText("Not now").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Call Bridge is OFF").fetchSemanticsNodes().size)

        // Switching to BROKEN always surfaces the red Fix Bridge banner (never hidden by OFF dismissal)
        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(
            status = com.callpilot.phone.ai.bridge.BridgeStatus.ERROR,
            isPaired = true,
            daemonRunning = false,
            errorMessage = "Call Bridge stopped unexpectedly.",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Call Bridge Broken").assertIsDisplayed()
        composeRule.onNodeWithText("Call Bridge stopped unexpectedly.").assertIsDisplayed()
        composeRule.onNodeWithText("Fix Bridge").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Not now").fetchSemanticsNodes().size)

        // Switching to healthy ON hides the banner
        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(
            status = com.callpilot.phone.ai.bridge.BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = true,
        )
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Call Bridge Broken").fetchSemanticsNodes().size)
    }

    @Test
    fun adaptiveButtonRowWrapsOnNarrowViewportWithoutSquishingIntoMultiLineColumns() {
        var boxWidth by mutableStateOf(380.dp)
        composeRule.setContent {
            RelayTheme {
                Box(modifier = Modifier.width(boxWidth)) {
                    com.callpilot.phone.ui.components.RelayAdaptiveButtonRow {
                        Button(onClick = {}) {
                            Text("Save Training Rule", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {}) {
                            Text("Add Starter Pack", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val wideFirst = composeRule.onNodeWithText("Save Training Rule").getBoundsInRoot()
        val wideSecond = composeRule.onNodeWithText("Add Starter Pack").getBoundsInRoot()
        val wideFirstH = wideFirst.bottom - wideFirst.top
        val wideSecondH = wideSecond.bottom - wideSecond.top
        assertEquals(wideFirst.top, wideSecond.top)
        assertTrue(wideSecond.left > wideFirst.right)

        // Force narrow container (< 140dp sum): wraps to row 2 while keeping exact 1-line height
        boxWidth = 110.dp
        composeRule.waitForIdle()
        val firstBounds = composeRule.onNodeWithText("Save Training Rule").getBoundsInRoot()
        val secondBounds = composeRule.onNodeWithText("Add Starter Pack").getBoundsInRoot()
        val firstHeight = firstBounds.bottom - firstBounds.top
        val secondHeight = secondBounds.bottom - secondBounds.top
        assertTrue(
            "Buttons should wrap onto separate rows at 110.dp (first=$firstBounds, second=$secondBounds)",
            secondBounds.top >= firstBounds.bottom,
        )
        assertEquals("First button height must not grow vertically on narrow width", wideFirstH, firstHeight)
        assertEquals("Second button height must not grow vertically on narrow width", wideSecondH, secondHeight)
    }

    @Test
    fun aiSetupSheetDisablesManualBridgeSetupAndReflectsEffectiveVoice() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)
        AiVaultStore.updateActivePersonaVoice(app, "Aoede")
        val settings = com.callpilot.phone.ai.AiSettingsStore.ensureLoaded(app)
        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent(
                        settings = settings,
                        aiState = com.callpilot.phone.ai.AiCallSessionState(),
                        indicState = com.callpilot.phone.ai.stt.IndicModelState.NotInstalled,
                        onToggleGroqRescue = {},
                        onToggleIndicHindi = {},
                        onDownloadIndic = {},
                        onCancelIndicDownload = {},
                        onDeleteIndic = {},
                        onSaveKeys = { _, _ -> },
                        onSavePersona = { _, _, _, _ -> },
                        onDismiss = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("CallPilot Call Bridge").assertIsDisplayed()
            composeRule.onNodeWithText("Auto-Setup Call Bridge (Guided)").assertIsDisplayed()
            composeRule.onNodeWithText("Re-check Bridge Status").assertIsDisplayed()

            // Manual Bridge Setup UI must not be shown anywhere
            composeRule.onNodeWithText("Manual Setup (Without Accessibility)").assertDoesNotExist()
            composeRule.onNodeWithText("Hide Manual Setup").assertDoesNotExist()
            composeRule.onNodeWithText("1. Open Wireless Debugging Settings").assertDoesNotExist()
            composeRule.onNodeWithText("6-digit code").assertDoesNotExist()

            // Effective updated voice is shown in the Persona & Voice section
            composeRule.onNodeWithText("Gentle", substring = true).performScrollTo().assertIsDisplayed()
        } finally {
            AiVaultStore.resetForTest(app)
        }
    }

    @Test
    fun bridgeSetupTriggerOpensBridgeSetupWithoutReopeningConsumedFullChat() {
        val bridgeTrigger = kotlinx.coroutines.flow.MutableStateFlow(0L)
        var showAssistant by mutableStateOf(true)

        composeRule.setContent {
            RelayTheme {
                if (showAssistant) {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        onOpenSettings = {},
                        onSelectMode = {},
                        openBridgeSetupTriggerFlow = bridgeTrigger,
                        onConsumeBridgeSetupTrigger = { bridgeTrigger.value = 0L },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Simulate leaving Jarvis tab and tapping Turn On Bridge
        showAssistant = false
        composeRule.waitForIdle()
        bridgeTrigger.value = 202L
        showAssistant = true
        composeRule.waitForIdle()

        // Must open minimal Call Audio & Key sheet (NO legacy persona/Groq/Indic clutter) and consume trigger cleanly
        assertEquals(0L, bridgeTrigger.value)
        composeRule.onNodeWithText("Call Audio & Key").assertIsDisplayed()
        composeRule.onNodeWithText("CallPilot Call Bridge").assertIsDisplayed()
        composeRule.onNodeWithText("Auto-Setup Call Bridge (Guided)").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini API Key").assertIsDisplayed()
        composeRule.onNodeWithText("Personality").assertDoesNotExist()
        composeRule.onNodeWithText("IndicConformer", substring = true).assertDoesNotExist()
    }

    @Test
    fun aiHandlingCallViewTogglesCallAudioMuteAndDisplaysMutedStatus() {
        var callAudioMuted by mutableStateOf(false)
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Alex",
                        phoneNumber = "+919876543210",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:24",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is on the call",
                        isCallAudioActive = true,
                        isMicMutedByAi = true,
                        isCallAudioMutedByUser = callAudioMuted,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onToggleCallAudioMute = { callAudioMuted = !callAudioMuted },
                    onEndCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Jarvis is handling the call").assertIsDisplayed()
        composeRule.onNodeWithText("Your mic is off").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Mute call audio").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(callAudioMuted)
        composeRule.onNodeWithContentDescription("Unmute call audio").assertIsDisplayed()
        composeRule.onNodeWithText("Jarvis is handling silently · Phone audio muted").assertIsDisplayed()
        composeRule.onNodeWithText("Your mic is off · Phone muted").assertIsDisplayed()

        // Also accessible inside the Call audio options sheet
        composeRule.onNodeWithContentDescription("Call audio options").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mute call audio on phone: ON").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(!callAudioMuted)
        composeRule.onNodeWithText("Mute call audio on phone: OFF").assertIsDisplayed()
    }

    @Test
    fun voiceAndTonePickerShowsTonePresetsAlongsideVoicesAndPairsRecommendedVoice() {
        var pickedVoice: String? = null
        var pickedTone: String? = null
        var dismissed = false

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.GeminiVoicePickerSheetContent(
                    initialVoiceId = "Charon",
                    ownerName = "Alex",
                    activePersonaLabel = "Jarvis",
                    onSelectVoice = { pickedVoice = it },
                    onDismiss = { dismissed = true },
                    initialTonePresetId = "balanced",
                    onSelectTonePreset = { pickedTone = it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Voice & tone").assertIsDisplayed()
        composeRule.onNodeWithText("Tone preset").assertIsDisplayed()
        composeRule.onNodeWithText("Professional").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("professional", pickedTone)

        composeRule.onNodeWithText("Pair with Bright voice").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Kore", pickedVoice)

        composeRule.onNodeWithText("Done").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun contactPersonaOverrideSheetSelectsTonePresetAndVoiceOverride() {
        var savedTone: String? = null
        var savedVoice: String? = null
        val profile = com.callpilot.phone.ai.ResolvedCallProfile(
            persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            sourceLabel = "Inherited: Global • Jarvis",
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Boss Raj",
                    phoneNumber = "+919877700011",
                    resolvedProfile = profile,
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, _, _, _, _, _, _ -> },
                    onResetToInherited = {},
                    onDismiss = {},
                    onSaveToneAndVoice = { tone, voice ->
                        savedTone = tone
                        savedVoice = voice
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Tone preset").performScrollTo().performClick()
        composeRule.onNodeWithText("Professional").performScrollTo().performClick()
        composeRule.onNodeWithText("Voice").performScrollTo().performClick()
        composeRule.onNodeWithText("Deep").performScrollTo().performClick()
        composeRule.onNodeWithText("Save rules").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("professional", savedTone)
        assertEquals("Fenrir", savedVoice)
    }

    @Test
    fun jarvisScreenExposesUnknownAndSilentTogglesWhileSettingsOmitsThem() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = com.callpilot.phone.helpers.Config.newInstance(app)
        val origUnknown = cfg.jarvisAutoAnswerUnknownCalls
        val origSilent = cfg.silentAiCallsByDefault
        cfg.jarvisAutoAnswerUnknownCalls = false
        cfg.silentAiCallsByDefault = false
        try {
            composeRule.setContent {
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.OFF),
                        onOpenSettings = {},
                        onSelectMode = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Let Jarvis handle unknown calls").assertIsDisplayed().performClick()
            composeRule.onNodeWithText("Silent AI calls").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertTrue(cfg.jarvisAutoAnswerUnknownCalls)
            assertTrue(cfg.silentAiCallsByDefault)
        } finally {
            cfg.jarvisAutoAnswerUnknownCalls = origUnknown
            cfg.silentAiCallsByDefault = origSilent
        }
    }

    @Test
    fun contactsScreenDisplaysSyncedMcpGroupsAndDynamicRules() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val mom = sampleContact().copy(
            id = 10,
            firstName = "Mom",
            surname = "",
            phoneNumbers = arrayListOf(PhoneNumber("+919811111111", Phone.TYPE_MOBILE, "", "+919811111111", true)),
            contactId = 10,
        )
        val sir = sampleContact().copy(
            id = 11,
            firstName = "Sharma",
            surname = "Sir",
            phoneNumbers = arrayListOf(PhoneNumber("+919822222222", Phone.TYPE_MOBILE, "", "+919822222222", true)),
            contactId = 11,
        )
        com.callpilot.phone.ai.policy.CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = com.callpilot.phone.ai.policy.VoiceIdentity(ownerName = "Hafiz"),
            groups = listOf(
                com.callpilot.phone.ai.policy.PolicyContactGroup(
                    id = "family",
                    name = "Family",
                    memberNumbers = listOf("+919811111111"),
                ),
                com.callpilot.phone.ai.policy.PolicyContactGroup(
                    id = "faculties",
                    name = "Faculties",
                    nameSuffixes = listOf("sir"),
                ),
            ),
            policies = emptyList(),
        )
        try {
            composeRule.setContent {
                RelayTheme {
                    ContactsScreen(
                        uiState = DialerMainUiState(
                            hasContactsPermission = true,
                            isLoadingContacts = false,
                            contacts = listOf(mom, sir),
                            filteredContacts = listOf(
                                ContactUiItem(mom, "Mom", "+919811111111"),
                                ContactUiItem(sir, "Sharma Sir", "+919822222222"),
                            ),
                        ),
                        onOpenSettings = {},
                        onSearchQueryChange = {},
                        onRequestPermissions = {},
                        onCallContact = {},
                        onOpenContactDetails = {},
                        onAddNewContact = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Family · 1").assertIsDisplayed()
            composeRule.onNodeWithText("Faculties · 1").assertIsDisplayed()
            composeRule.onNodeWithText("Family · 1").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Synced via MCP").assertIsDisplayed()
            composeRule.onNodeWithText("Mom").assertIsDisplayed()
            composeRule.onNodeWithText("Sharma Sir").assertDoesNotExist()

            composeRule.onNodeWithText("Faculties · 1").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ends with: sir").assertIsDisplayed()
            composeRule.onNodeWithText("Sharma Sir").assertIsDisplayed()
            composeRule.onNodeWithText("Mom").assertDoesNotExist()
        } finally {
            com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        }
    }

    @Test
    fun assistantScreenDisplaysSyncedMcpGroupsVoiceIdentityAndUpdatesShieldsLive() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cfg = com.callpilot.phone.helpers.Config.newInstance(app)
        val origUnknown = cfg.jarvisAutoAnswerUnknownCalls
        cfg.jarvisAutoAnswerUnknownCalls = false
        com.callpilot.phone.ai.mcp.McpSyncEvents.resetForTests()
        com.callpilot.phone.ai.policy.CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = com.callpilot.phone.ai.policy.VoiceIdentity(
                ownerName = "Hafiz",
                assistantName = "Jarvis",
                defaultVoice = "Charon",
                defaultTone = "friendly",
                defaultLanguage = "HINDI",
            ),
            groups = listOf(
                com.callpilot.phone.ai.policy.PolicyContactGroup(
                    id = "family",
                    name = "Family",
                    memberNumbers = listOf("+919811111111"),
                    memberNames = listOf("Mom"),
                ),
            ),
            policies = emptyList(),
        )
        AiSettingsStore.addDictionaryWord(app, "Kulkarni", source = "word")
        try {
            composeRule.setContent {
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.OFF),
                        onOpenSettings = {},
                        onSelectMode = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("jarvis_list").performScrollToNode(hasText("Offline Voice & STT"))
            composeRule.onNodeWithText("Voice & Identity").assertIsDisplayed()
            composeRule.onNodeWithText("Charon · friendly").assertIsDisplayed()
            composeRule.onNodeWithText("AI Dictionary").assertIsDisplayed()
            composeRule.onNodeWithText("Offline Voice & STT").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("On-Device Offline STT (Hindi + English)").assertIsDisplayed()
            composeRule.onNodeWithText("Mode Offline Greetings").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Close").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("jarvis_list").performScrollToNode(hasText("Family"))
            composeRule.onNodeWithText("Contact Groups (1)").assertIsDisplayed()
            composeRule.onNodeWithText("Family").assertIsDisplayed()

            cfg.jarvisAutoAnswerUnknownCalls = true
            com.callpilot.phone.ai.mcp.McpSyncEvents.notifyShieldsChanged(app)
            composeRule.waitForIdle()
            assertTrue(cfg.jarvisAutoAnswerUnknownCalls)
        } finally {
            cfg.jarvisAutoAnswerUnknownCalls = origUnknown
            AiSettingsStore.removeDictionaryWord(app, "Kulkarni")
            com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
            com.callpilot.phone.ai.mcp.McpSyncEvents.resetForTests()
        }
    }

    @Test
    fun contactProfileScreenMergesMcpGroupsAndPolicies() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.callpilot.phone.ai.policy.CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = com.callpilot.phone.ai.policy.VoiceIdentity(ownerName = "Hafiz"),
            groups = listOf(
                com.callpilot.phone.ai.policy.PolicyContactGroup(
                    id = "family",
                    name = "Family",
                    memberNumbers = listOf("+919811111111"),
                ),
            ),
            policies = listOf(
                com.callpilot.phone.ai.policy.CallPolicy(
                    id = "family_ring",
                    name = "Family Direct Ring",
                    kind = com.callpilot.phone.ai.policy.PolicyKind.GROUP_RULE,
                    enabled = true,
                    active = true,
                    matcher = com.callpilot.phone.ai.policy.PolicyMatcher(
                        target = com.callpilot.phone.ai.policy.PolicyTargetScope.GROUP,
                        groupId = "family",
                    ),
                    routing = com.callpilot.phone.ai.policy.PolicyRoutingConfig(
                        action = com.callpilot.phone.ai.policy.PolicyRoutingAction.RING_DIRECTLY,
                    ),
                ),
            ),
        )
        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.contacts.ContactProfileScreen(
                        profile = com.callpilot.phone.ui.contacts.ContactProfile(
                            name = "Mom",
                            photo = null,
                            numbers = listOf(
                                com.callpilot.phone.ui.contacts.ProfilePhone(
                                    number = "+919811111111",
                                    display = "+91 98111 11111",
                                    type = "Mobile",
                                ),
                            ),
                            groups = emptyList(),
                            favourite = true,
                        ),
                        onAction = { _, _ -> },
                        onJarvisCall = { _, _, _ -> },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onAllNodesWithText("Family").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("MCP · Family Direct Ring (Ring)").assertIsDisplayed()
        } finally {
            com.callpilot.phone.ai.policy.CallPolicyStore.resetForTests(app)
        }
    }
}
