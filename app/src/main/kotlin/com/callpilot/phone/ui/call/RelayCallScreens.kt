package com.callpilot.phone.ui.call

import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import com.callpilot.phone.ui.components.PilotGroup
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.callpilot.phone.ui.components.JarvisOrb
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BluetoothAudio
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapCalls
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import java.util.Locale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.models.AudioEndpointOption
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallAudioUiState
import com.callpilot.phone.models.SIMAccount
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.ui.ai.AiHandlingCallView
import com.callpilot.phone.ui.ai.PhonexaAiInCallSheetContent
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelayUnderDevelopmentDialog
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class CallParticipantSummary(
    val displayName: String,
    val phoneNumber: String,
    val numberLabel: String,
    val photoUri: String?,
    val isFavorite: Boolean = false,
    val wallpaper: String? = null,
)

data class RelayCallUiModel(
    val isIncoming: Boolean,
    val isEnded: Boolean,
    val statusText: String,
    val durationText: String = "00:00",
    val primaryParticipant: CallParticipantSummary,
    val isOnHold: Boolean,
    val heldParticipant: CallParticipantSummary?,
    val waitingParticipant: CallParticipantSummary?,
    val isConference: Boolean,
    val canManageConference: Boolean,
    val canHold: Boolean,
    val canAddCall: Boolean,
    val canSwap: Boolean,
    val canMerge: Boolean,
    val activeSimLabel: String?,
    val availableSimsForSelection: List<SIMAccount>,
    val audioState: CallAudioUiState,
    val showRecordButton: Boolean,
    val recordingState: CallRecordingManager.State,
    val disableSwipeToAnswer: Boolean = false,
    val showCallHeartbeat: Boolean = true,
    val connected: Boolean = false,
    val callAudioLevel: Float = 0f,
    val callVolumeFraction: Float = 0.6f,
    val hasLiveAudioLevel: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayCallRootScreen(
    model: RelayCallUiModel,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onDeclineWithMessage: (String) -> Unit,
    onScheduleRemindMe: (minutes: Int) -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeakerOrOpenAudio: () -> Unit,
    onSelectAudioEndpoint: (AudioEndpointOption) -> Unit,
    onToggleHold: () -> Unit,
    onSwapCalls: () -> Unit,
    onMergeCalls: () -> Unit,
    onEndHeldCall: () -> Unit,
    onAddCall: () -> Unit,
    onManageConference: () -> Unit,
    onAcceptWaitingCall: () -> Unit,
    onDeclineWaitingCall: () -> Unit,
    onSendDtmf: (Char) -> Unit,
    onToggleRecording: () -> Unit,
    onSelectSimForPendingCall: (SIMAccount) -> Unit,
    onCancelSimSelection: () -> Unit,
    aiState: AiCallSessionState = AiCallSessionState(),
    indicState: IndicModelState = IndicModelState.NotInstalled,
    onAcceptForAi: () -> Unit = {},
    onTakeOverCall: () -> Unit = {},
    onSendWhisper: (String) -> Unit = {},
    onToggleLiveCaptions: (Boolean) -> Unit = {},
    onHandOverToAiMidCall: () -> Unit = {},
    onToggleGroqRescue: (Boolean) -> Unit = {},
    onToggleIndicHindi: (Boolean) -> Unit = {},
    onCancelAutoAnswer: () -> Unit = {},
    onAcceptHandoff: () -> Unit = onTakeOverCall,
    onDeclineHandoff: () -> Unit = {},
    onMinimize: () -> Unit = {},
) {
    var underDevFeature by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showQuickReplySheet by remember { mutableStateOf(false) }
    var showRemindMeSheet by remember { mutableStateOf(false) }
    var showDtmfSheet by remember { mutableStateOf(false) }
    var showAudioEndpointSheet by remember { mutableStateOf(false) }
    var showPhonexaAiSheet by remember { mutableStateOf(false) }
    var customReplyText by remember { mutableStateOf("") }
    var dtmfDigits by remember { mutableStateOf("") }

    LaunchedEffect(model.waitingParticipant, aiState.handoffPending, aiState.mode) {
        if (model.waitingParticipant != null || aiState.handoffPending || aiState.mode == AiCallMode.AI_HANDLING) {
            showDtmfSheet = false
            showAudioEndpointSheet = false
            showPhonexaAiSheet = false
        }
    }

    LaunchedEffect(model.isIncoming, model.isEnded) {
        if (!model.isIncoming || model.isEnded) {
            showQuickReplySheet = false
            showRemindMeSheet = false
        }
        if (model.isEnded) {
            showDtmfSheet = false
            showAudioEndpointSheet = false
            showPhonexaAiSheet = false
            dtmfDigits = ""
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        if (model.waitingParticipant != null && !model.isEnded && !aiState.handoffPending) {
            WaitingCallContent(model, model.waitingParticipant, onAcceptWaitingCall, onDeclineWaitingCall)
        } else if (model.isIncoming) {
            IncomingCallContent(
                model = model,
                autoAnswerSeconds = aiState.autoAnswerSecondsRemaining,
                activeModeLabel = aiState.activePreset.label,
                onAcceptCall = onAcceptCall,
                onDeclineCall = onDeclineCall,
                onOpenMessageSheet = { showQuickReplySheet = true },
                onOpenRemindMeSheet = { showRemindMeSheet = true },
                onAcceptForAiClick = onAcceptForAi,
                onCancelAutoAnswer = onCancelAutoAnswer,
            )
        } else if (aiState.mode == AiCallMode.AI_HANDLING && !model.isEnded) {
            AiHandlingCallView(
                onMinimize = onMinimize,
                participant = model.primaryParticipant,
                durationText = model.durationText,
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = onToggleGroqRescue,
                onToggleIndicHindi = onToggleIndicHindi,
                onSendWhisper = onSendWhisper,
                onTakeOverCall = onTakeOverCall,
                onEndCall = onEndCall,
                onAcceptHandoff = onAcceptHandoff,
                onDeclineHandoff = onDeclineHandoff,
            )
        } else {
            val hasMultiAudioChoices = model.audioState.availableEndpoints.size > 2 ||
                model.audioState.availableEndpoints.any { it.route == AudioRoute.BLUETOOTH }

            OngoingCallContent(
                model = model,
                captionsActive = aiState.mode == AiCallMode.CAPTIONS_ONLY,
                onToggleMute = onToggleMute,
                onOpenKeypad = { showDtmfSheet = true },
                onAudioTileClick = {
                    if (hasMultiAudioChoices) {
                        showAudioEndpointSheet = true
                    } else {
                        onToggleSpeakerOrOpenAudio()
                    }
                },
                onAddCall = onAddCall,
                onToggleHold = onToggleHold,
                onRelayAiClick = { showPhonexaAiSheet = true },
                onSwapCalls = onSwapCalls,
                onMergeCalls = onMergeCalls,
                onEndHeldCall = onEndHeldCall,
                onManageConference = onManageConference,
                onMinimize = onMinimize,
                onGiveToJarvis = onHandOverToAiMidCall,
                onToggleRecording = onToggleRecording,
                onEndCall = onEndCall,
            )
        }
    }

    // ── Quick Decline SMS Bottom Sheet ──
    if (showQuickReplySheet) {
        val quickReplies = listOf(
            stringResource(R.string.relay_quick_reply_1),
            stringResource(R.string.relay_quick_reply_2),
            stringResource(R.string.relay_quick_reply_3),
            stringResource(R.string.relay_quick_reply_4),
        )
        RelayModalBottomSheet(
            onDismissRequest = { showQuickReplySheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Decline with message",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                quickReplies.forEach { reply ->
                    Surface(
                        onClick = {
                            showQuickReplySheet = false
                            onDeclineWithMessage(reply)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = reply,
                            style = RelayTextTokens.bodyLg,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = customReplyText,
                        onValueChange = { customReplyText = it },
                        placeholder = { Text("Write custom message...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Button(
                        onClick = {
                            val msg = customReplyText.trim()
                            if (msg.isNotEmpty()) {
                                showQuickReplySheet = false
                                customReplyText = ""
                                onDeclineWithMessage(msg)
                            }
                        },
                        enabled = customReplyText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text("Send")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── Remind Me Sheet ──
    if (showRemindMeSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showRemindMeSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.relay_remind_me_title),
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Set a callback reminder for ${model.primaryParticipant.displayName}",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(15 to "In 15 minutes", 30 to "In 30 minutes", 60 to "In 1 hour").forEach { (mins, label) ->
                    Surface(
                        onClick = {
                            showRemindMeSheet = false
                            onScheduleRemindMe(mins)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = label,
                                style = RelayTextTokens.bodyLg,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── In-Call DTMF Keypad Sheet ──
    if (showDtmfSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            val dtmfScroll = rememberScrollState()
            LaunchedEffect(dtmfDigits) {
                dtmfScroll.scrollTo(dtmfScroll.maxValue)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = dtmfDigits.ifEmpty { "Keypad" },
                        style = RelayTextTokens.monoDisplay.copy(fontSize = 24.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(dtmfScroll),
                    )
                    if (dtmfDigits.isNotEmpty()) {
                        IconButton(onClick = { dtmfDigits = "" }) {
                            Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Clear display")
                        }
                    }
                }

                val rows = listOf(
                    listOf('1' to " ", '2' to "ABC", '3' to "DEF"),
                    listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
                    listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
                    listOf('*' to null, '0' to "+", '#' to null),
                )
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { (ch, sub) ->
                            Surface(
                                onClick = {
                                    if (dtmfDigits.length < 32) {
                                        dtmfDigits += ch
                                    }
                                    onSendDtmf(ch)
                                },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = ch.toString(),
                                        style = RelayTextTokens.keypadDigit,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (sub != null) {
                                        Text(
                                            text = sub,
                                            style = RelayTextTokens.labelSm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // ── Audio Route / Bluetooth CallEndpoint Picker Sheet ──
    if (showAudioEndpointSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAudioEndpointSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.choose_audio_route),
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                model.audioState.availableEndpoints.forEach { endpoint ->
                    val icon = when (endpoint.route) {
                        AudioRoute.SPEAKER -> Icons.AutoMirrored.Outlined.VolumeUp
                        AudioRoute.BLUETOOTH -> Icons.Outlined.BluetoothAudio
                        AudioRoute.WIRED_HEADSET -> Icons.Outlined.Headset
                        AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> Icons.Outlined.PhoneInTalk
                    }
                    Surface(
                        onClick = {
                            showAudioEndpointSheet = false
                            onSelectAudioEndpoint(endpoint)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (endpoint.isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            RelayTheme.colors.surfaceContainerLow
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { selected = endpoint.isSelected },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = endpoint.label,
                                style = RelayTextTokens.bodyLg,
                                fontWeight = if (endpoint.isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (endpoint.isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── Dual-SIM Call-Time Picker Modal (STATE_SELECT_PHONE_ACCOUNT / Fossify #473 #476) ──
    if (model.availableSimsForSelection.isNotEmpty()) {
        RelayModalBottomSheet(
            onDismissRequest = onCancelSimSelection,
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            var simTapped by remember(model.availableSimsForSelection) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Choose SIM card",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Select which SIM to place this call on",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                model.availableSimsForSelection.forEach { sim ->
                    Surface(
                        onClick = {
                            if (!simTapped) {
                                simTapped = true
                                onSelectSimForPendingCall(sim)
                            }
                        },
                        enabled = !simTapped,
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = sim.id.toString(),
                                        style = RelayTextTokens.titleMd,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sim.label,
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (sim.phoneNumber.isNotBlank()) {
                                    Text(
                                        text = sim.phoneNumber,
                                        style = RelayTextTokens.monoSm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Outlined.Call,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onCancelSimSelection,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Cancel call")
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showPhonexaAiSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showPhonexaAiSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PhonexaAiInCallSheetContent(
                aiState = aiState,
                indicState = indicState,
                onToggleCaptions = onToggleLiveCaptions,
                onToggleGroqRescue = onToggleGroqRescue,
                onToggleIndicHindi = onToggleIndicHindi,
                onHandOverToAi = onHandOverToAiMidCall,
                onDismiss = { showPhonexaAiSheet = false },
            )
        }
    }

    underDevFeature?.let { (title, detail) ->
        RelayUnderDevelopmentDialog(
            featureName = title,
            description = detail,
            onDismiss = { underDevFeature = null },
        )
    }
}

@Composable
private fun IncomingCallContent(
    model: RelayCallUiModel,
    autoAnswerSeconds: Int? = null,
    activeModeLabel: String = "",
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onOpenMessageSheet: () -> Unit,
    onOpenRemindMeSheet: () -> Unit,
    onAcceptForAiClick: () -> Unit,
    onCancelAutoAnswer: () -> Unit = {},
) {
    CallStage(Color(0xFFC8F2EA), model.primaryParticipant.wallpaper) {
        val caller = model.primaryParticipant
        Text(listOfNotNull("Incoming call", model.activeSimLabel).joinToString(" · "),
            style = RelayTextTokens.titleMd, color = MaterialTheme.colorScheme.primary)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CallIdentity(caller, diameter = 126.dp)
            if (caller.isFavorite) Text("Favourite", style = RelayTextTokens.labelLg)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = onOpenMessageSheet) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Message")
                }
                TextButton(onClick = onOpenRemindMeSheet) {
                    Icon(Icons.Outlined.NotificationsNone, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remind me")
                }
            }
            if (autoAnswerSeconds != null) {
                Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JarvisOrb(32.dp)
                    Text("$activeModeLabel · Jarvis answers in ${autoAnswerSeconds}s", Modifier.weight(1f), style = RelayTextTokens.titleMd)
                    TextButton(onClick = onCancelAutoAnswer) { Text("Cancel") }
                }
            } else {
                JarvisCallButton("Let Jarvis answer", onAcceptForAiClick)
            }
            Spacer(Modifier.height(8.dp))
            if (model.disableSwipeToAnswer) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    CallAction("Decline", Icons.Outlined.CallEnd, Color(0xFFE73B48), onDeclineCall)
                    CallAction("Answer", Icons.Outlined.Call, Color(0xFF00896D), onAcceptCall)
                }
            } else {
                key(caller.phoneNumber, caller.displayName) {
                    IncomingSwipeTrack(onAcceptCall, onDeclineCall)
                }
                Text("Swipe left to decline or right to answer", style = RelayTextTokens.bodyMd)
            }
        }
    }
}

@Composable
private fun CallViewport(
    tint: Color,
    wallpaper: String?,
    padding: Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint, Color(0xFFF3F6F7))))) {
        if (!wallpaper.isNullOrBlank()) {
            AsyncImage(
                model = wallpaper,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = .24f,
                modifier = Modifier.matchParentSize(),
            )
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().relayTopBarInsets().navigationBarsPadding().then(padding),
            content = content,
        )
    }
}

@Composable
private fun CallStage(tint: Color, wallpaper: String?, content: @Composable ColumnScope.() -> Unit) {
    CallViewport(tint, wallpaper, Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
        val viewport = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = viewport),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
private fun CallIdentity(
    person: CallParticipantSummary,
    diameter: Dp,
    extra: String? = null,
    level: Float = 0f,
    waiting: Boolean = false,
) {
    val accent = if (waiting) Color(0xFF4165A8) else Color(0xFF006867)
    val response by animateFloatAsState(level.coerceIn(0f, 1f), label = "Voice level")
    Box(Modifier.size(diameter + 44.dp).semantics { contentDescription = "Caller avatar" }, contentAlignment = Alignment.Center) {
        repeat(3) { ring ->
            Box(Modifier.size(diameter + (10 + ring * 13 + response * 7).dp)
                .border(1.dp, accent.copy(alpha = .15f - ring * .032f), CircleShape))
        }
        if (person.photoUri.isNullOrBlank()) {
            Box(Modifier.size(diameter).background(Brush.linearGradient(listOf(
                if (waiting) Color(0xFF92B3EC) else Color(0xFF39B8AC), accent, accent.copy(alpha = .95f)
            )), CircleShape), contentAlignment = Alignment.Center) {
                val initials = person.displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                    .take(2).joinToString("") { it.take(1) }.uppercase()
                if (initials.isBlank() || person.displayName == person.phoneNumber) {
                    Icon(Icons.Outlined.Person, null, tint = Color.White, modifier = Modifier.size(diameter / 2))
                } else Text(initials, color = Color.White, style = RelayTextTokens.displayLg, maxLines = 1)
            }
        } else RelayAvatar(photoUri = person.photoUri, name = person.displayName, size = diameter)
    }
    Text(person.displayName.ifBlank { person.phoneNumber }, style = RelayTextTokens.displayLgMobile, textAlign = TextAlign.Center,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
    val subtitle = listOfNotNull(person.phoneNumber.takeIf { person.displayName.isNotBlank() && it != person.displayName },
        person.numberLabel, extra).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    if (subtitle.isNotBlank()) Text(subtitle, style = RelayTextTokens.bodyLg,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun JarvisCallButton(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = Color.White, shadowElevation = 1.dp) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            JarvisOrb(32.dp)
            Text(label, style = RelayTextTokens.titleMd, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun CallAction(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(68.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(28.dp), tint = Color.White)
        }
        Text(label, style = RelayTextTokens.labelLg)
    }
}

@Composable
private fun WaitingCallContent(
    model: RelayCallUiModel, waiting: CallParticipantSummary,
    accept: () -> Unit, decline: () -> Unit,
) {
    CallStage(Color(0xFFE0ECF9), waiting.wallpaper) {
        Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RelayAvatar(model.primaryParticipant.photoUri, model.primaryParticipant.displayName)
            Column(Modifier.weight(1f)) {
                Text(model.primaryParticipant.displayName, style = RelayTextTokens.titleMd)
                Text("On this call", style = RelayTextTokens.bodyMd)
            }
            Text(model.durationText, style = RelayTextTokens.monoMd)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Call waiting", style = RelayTextTokens.titleLg)
            CallIdentity(waiting, 112.dp, waiting = true)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (model.canHold) Text("Answering puts ${model.primaryParticipant.displayName} on hold.", style = RelayTextTokens.bodyMd)
            Button(onClick = accept, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(if (model.canHold) "Hold & answer" else "Answer", style = RelayTextTokens.titleMd)
            }
            TextButton(onClick = decline, modifier = Modifier.fillMaxWidth().background(Color.White, CircleShape)) {
                Text("Decline", color = MaterialTheme.colorScheme.error, style = RelayTextTokens.titleMd)
            }
        }
    }
}

@Composable
private fun IncomingSwipeTrack(
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }
    var triggered by remember { mutableStateOf(false) }

    LaunchedEffect(triggered) {
        if (triggered) {
            delay(1500L)
            triggered = false
            dragOffset.snapTo(0f)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(RelayTheme.colors.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), CircleShape)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val handleSizePx = with(density) { 64.dp.toPx() }
        val maxOffsetPx = ((constraints.maxWidth - handleSizePx) / 2f).coerceAtLeast(40f)
        val thresholdPx = maxOffsetPx * 0.6f
        val progress = (dragOffset.value / maxOffsetPx).coerceIn(-1f, 1f)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !triggered, role = Role.Button) {
                            triggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDeclineCall()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Icon(
                        imageVector = Icons.Outlined.CallEnd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Decline",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !triggered, role = Role.Button) {
                            triggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAcceptCall()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "Accept",
                        style = RelayTextTokens.labelMd,
                        color = RelayTheme.colors.success,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Call,
                        contentDescription = null,
                        tint = RelayTheme.colors.success,
                        modifier = Modifier.size(18.dp),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = RelayTheme.colors.success,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        val knobColor = when {
            progress > 0.4f -> RelayTheme.colors.success
            progress < -0.4f -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(dragOffset.value.roundToInt(), 0) }
                .size(64.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(RelayTheme.colors.surfaceContainerLowest)
                .padding(4.dp)
                .clip(CircleShape)
                .background(knobColor)
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !triggered,
                    state = rememberDraggableState { delta ->
                        scope.launch {
                            val next = (dragOffset.value + delta).coerceIn(-maxOffsetPx, maxOffsetPx)
                            dragOffset.snapTo(next)
                        }
                    },
                    onDragStopped = {
                        when {
                            dragOffset.value >= thresholdPx -> {
                                triggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onAcceptCall()
                            }
                            dragOffset.value <= -thresholdPx -> {
                                triggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDeclineCall()
                            }
                            else -> {
                                scope.launch {
                                    dragOffset.animateTo(0f, spring(dampingRatio = 0.7f))
                                }
                            }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.SwapHoriz,
                contentDescription = "Slide left to decline or right to accept",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun OngoingCallContent(
    model: RelayCallUiModel,
    captionsActive: Boolean = false,
    onToggleMute: () -> Unit,
    onOpenKeypad: () -> Unit,
    onAudioTileClick: () -> Unit,
    onAddCall: () -> Unit,
    onToggleHold: () -> Unit,
    onRelayAiClick: () -> Unit,
    onSwapCalls: () -> Unit,
    onMergeCalls: () -> Unit,
    onEndHeldCall: () -> Unit,
    onManageConference: () -> Unit,
    onMinimize: () -> Unit,
    onGiveToJarvis: () -> Unit,
    onToggleRecording: () -> Unit,
    onEndCall: () -> Unit,
) {
    val audioLabel = when (model.audioState.activeRoute) {
        AudioRoute.SPEAKER -> "Speaker"
        AudioRoute.BLUETOOTH -> "Bluetooth"
        AudioRoute.WIRED_HEADSET -> "Headset"
        AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> "Speaker"
    }
    val audioIcon = when (model.audioState.activeRoute) {
        AudioRoute.SPEAKER -> Icons.AutoMirrored.Outlined.VolumeUp
        AudioRoute.BLUETOOTH -> Icons.Outlined.BluetoothAudio
        AudioRoute.WIRED_HEADSET -> Icons.Outlined.Headset
        AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> Icons.AutoMirrored.Outlined.VolumeUp
    }
    val audioActive = model.audioState.activeRoute == AudioRoute.SPEAKER ||
        model.audioState.activeRoute == AudioRoute.BLUETOOTH

    val rec = model.recordingState
    val recording = rec is CallRecordingManager.State.Recording
    val ready = !model.isEnded
    CallViewport(
        Color(0xFFDDF5F2),
        if (model.isConference) null else model.primaryParticipant.wallpaper,
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val compact = maxHeight < 650.dp
        val landscape = maxHeight < 430.dp && maxWidth > 510.dp
        val viewport = maxHeight
        val top: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                FilledTonalIconButton(onClick = onMinimize) { Icon(Icons.Outlined.KeyboardArrowDown, "Minimise call") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (model.connected && !model.isOnHold) model.durationText else model.statusText,
                        style = RelayTextTokens.titleLg, color = MaterialTheme.colorScheme.primary)
                    if (rec is CallRecordingManager.State.Recording) {
                        val elapsed = ((android.os.SystemClock.elapsedRealtime() - rec.startedAtElapsed) / 1000L).coerceAtLeast(0)
                        Text(String.format(Locale.US, "Recording %02d:%02d", elapsed / 60, elapsed % 60),
                            style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.error)
                    }
                }
                FilledTonalIconButton(onClick = onRelayAiClick, enabled = ready) {
                    Icon(if (captionsActive) Icons.Outlined.ClosedCaption else Icons.Outlined.MoreHoriz, "Captions and call options")
                }
            }
        }
        val identity: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 9.dp)) {
                CallIdentity(model.primaryParticipant, if (compact) 78.dp else 112.dp, model.activeSimLabel,
                    if (model.showCallHeartbeat && model.connected && model.hasLiveAudioLevel) model.callAudioLevel else 0f)
                if (model.canManageConference && model.isConference) {
                    TextButton(onClick = onManageConference) { Text("Manage conference") }
                }
                model.heldParticipant?.let { held ->
                    PilotGroup {
                        Text("On hold · ${held.displayName}", Modifier.padding(start = 14.dp, top = 10.dp),
                            style = RelayTextTokens.titleMd)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            if (model.canSwap) TextButton(onClick = onSwapCalls) { Text("Swap") }
                            if (model.canMerge) TextButton(onClick = onMergeCalls) { Text("Merge") }
                            TextButton(onClick = onEndHeldCall) { Text("End held call", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                if (model.connected && !model.isOnHold && !model.isConference && model.heldParticipant == null) {
                    JarvisCallButton("Let Jarvis take over", onGiveToJarvis)
                }
            }
        }
        val controls: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    OngoingControlTile(if (model.audioState.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        if (model.audioState.isMuted) "Unmute" else "Mute", model.audioState.isMuted, ready, onToggleMute, Modifier.weight(1f))
                    OngoingControlTile(Icons.Outlined.Dialpad, "Keypad", false, ready, onOpenKeypad, Modifier.weight(1f))
                    OngoingControlTile(audioIcon, audioLabel, audioActive, ready, onAudioTileClick, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    OngoingControlTile(Icons.Outlined.PersonAdd, "Add call", false, ready && model.canAddCall,
                        onAddCall, Modifier.weight(1f))
                    when {
                        model.heldParticipant != null && model.canMerge -> OngoingControlTile(
                            Icons.AutoMirrored.Outlined.CallMerge, "Merge", false, ready, onMergeCalls, Modifier.weight(1f))
                        model.heldParticipant != null && model.canSwap -> OngoingControlTile(
                            Icons.Outlined.SwapCalls, "Swap", false, ready, onSwapCalls, Modifier.weight(1f))
                        else -> OngoingControlTile(if (model.isOnHold) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            if (model.isOnHold) "Resume" else "Hold", model.isOnHold, ready && model.canHold, onToggleHold, Modifier.weight(1f))
                    }
                    if (model.showRecordButton) {
                        val label = when (rec) {
                            CallRecordingManager.State.Idle -> "Record"
                            CallRecordingManager.State.Starting -> "Starting…"
                            CallRecordingManager.State.Stopping -> "Stopping…"
                            is CallRecordingManager.State.Recording -> "Stop recording"
                        }
                        OngoingControlTile(if (recording) Icons.Outlined.Stop else Icons.Outlined.RadioButtonChecked,
                            label, recording, ready && (recording || rec == CallRecordingManager.State.Idle),
                            onToggleRecording, Modifier.weight(1f))
                    } else {
                        OngoingControlTile(Icons.Outlined.ClosedCaption, "Captions", captionsActive, ready, onRelayAiClick, Modifier.weight(1f))
                    }
                }
            }
        }
        val endButton: @Composable () -> Unit = {
            FilledIconButton(
                onClick = onEndCall, enabled = ready,
                modifier = Modifier.padding(vertical = 6.dp).size(if (compact) 60.dp else 68.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE63847), contentColor = Color.White),
            ) { Icon(Icons.Outlined.CallEnd, "End call", Modifier.size(28.dp)) }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { top(); identity() }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
                    endButton()
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                top()
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .heightIn(min = (viewport - if (compact) 124.dp else 136.dp).coerceAtLeast(0.dp)),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    identity()
                    controls()
                }
                endButton()
            }
        }
    }
}

@Composable
private fun OngoingControlTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.alpha(if (enabled) 1f else .45f).clip(RoundedCornerShape(20.dp))
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(58.dp).background(if (selected) MaterialTheme.colorScheme.primary else Color.White, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(25.dp), tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
        }
        Text(label, style = RelayTextTokens.labelLg, textAlign = TextAlign.Center)
    }
}
