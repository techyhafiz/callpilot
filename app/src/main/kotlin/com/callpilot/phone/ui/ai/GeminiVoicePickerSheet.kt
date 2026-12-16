package com.callpilot.phone.ui.ai

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.Check
import com.callpilot.phone.ui.components.PilotGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.GeminiTtsPreviewClient
import com.callpilot.phone.ai.GeminiVoiceOption
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import java.util.Locale

private enum class VoiceSamplePreset(
    val label: String,
    val buildLine: (option: GeminiVoiceOption, ownerFirst: String) -> String,
    val isHindiLocale: Boolean = false,
) {
    INTRO(
        label = "Voice Intro",
        buildLine = { opt, owner -> opt.sampleDialogue.replace("{owner}", owner) },
    ),
    PARTY(
        label = "Busy / Party",
        buildLine = { _, owner ->
            "Hey! $owner is at a party for the next couple of hours and can't answer right now. Tell me if it's urgent or leave a quick message."
        },
    ),
    HINGLISH(
        label = "Hinglish",
        buildLine = { _, owner ->
            "Namaste! Main Jarvis bol raha hoon. $owner abhi thode busy hain—aap apna message bata dijiye, main note kar leta hoon."
        },
        isHindiLocale = true,
    ),
}

/**
 * Clean, uncomplicated inline Voice selector card that displays the current Gemini voice,
 * lets the user play a quick sample right away, or open the full Voice Picker & Sample Dialog sheet.
 */
@Composable
fun GeminiVoicePickerCard(
    selectedVoiceId: String,
    ownerName: String,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Jarvis Voice",
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val voiceOpt = remember(selectedVoiceId) { AiSettingsStore.voiceOptionFor(selectedVoiceId) }
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }
    val isPreviewingThis = previewState.activeVoiceId.equals(voiceOpt.id, ignoreCase = true) &&
        (previewState.isLoading || previewState.isPlaying)

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    PilotGroup(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable { GeminiTtsPreviewClient.stop(); onOpenPicker() }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = RelayTextTokens.titleMd)
            Text(AiSettingsStore.voiceDisplayLabel(voiceOpt.id), style = RelayTextTokens.bodyLg)
            IconButton(onClick = {
                if (isPreviewingThis) GeminiTtsPreviewClient.stop()
                else GeminiTtsPreviewClient.speakPreview(
                    context = context, text = voiceOpt.sampleDialogue.replace("{owner}", ownerFirst),
                    voiceName = voiceOpt.id, fallbackLocale = Locale.UK,
                )
            }) {
                Icon(if (isPreviewingThis) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    if (isPreviewingThis) "Stop sample" else "Play sample")
            }
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}

@Composable
fun GeminiVoicePickerSheetContent(
    initialVoiceId: String,
    ownerName: String,
    onSelectVoice: (String) -> Unit,
    onDismiss: () -> Unit,
    activePersonaLabel: String? = null,
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }

    var selectedVoice by remember(initialVoiceId) {
        mutableStateOf(AiSettingsStore.voiceOptionFor(initialVoiceId).id)
    }
    var selectedPreset by remember { mutableStateOf(VoiceSamplePreset.INTRO) }
    var useCustomText by remember { mutableStateOf(false) }
    var customLine by remember {
        mutableStateOf("Hi! $ownerFirst isn't available right now. Tell me how I can help.")
    }

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    fun playVoiceSample(opt: GeminiVoiceOption) {
        val script = if (useCustomText && customLine.isNotBlank()) {
            customLine.trim()
        } else {
            selectedPreset.buildLine(opt, ownerFirst)
        }
        val locale = if (!useCustomText && selectedPreset.isHindiLocale) {
            Locale.forLanguageTag("en-IN")
        } else {
            Locale.UK
        }
        GeminiTtsPreviewClient.speakPreview(
            context = context,
            text = script,
            voiceName = opt.id,
            fallbackLocale = locale,
        )
    }

    var editSample by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Voice", Modifier.weight(1f), style = RelayTextTokens.headlineLg)
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close") }
        }
        PilotGroup {
            AiSettingsStore.VOICE_CATALOG.forEachIndexed { index, voice ->
                val picked = selectedVoice == voice.id
                val label = AiSettingsStore.voiceDisplayLabel(voice.id)
                val playing = previewState.activeVoiceId.equals(voice.id, true) &&
                    (previewState.isLoading || previewState.isPlaying)
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
                        .selectable(picked, role = Role.RadioButton) {
                            GeminiTtsPreviewClient.stop()
                            selectedVoice = voice.id
                            onSelectVoice(voice.id)
                            onDismiss()
                        }
                        .padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { if (playing) GeminiTtsPreviewClient.stop() else playVoiceSample(voice) }) {
                        if (playing && previewState.isLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(
                            if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            if (playing) "Stop $label" else "Preview $label", tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(label, Modifier.weight(1f), style = RelayTextTokens.titleMd)
                    if (picked) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
                if (index < AiSettingsStore.VOICE_CATALOG.lastIndex) HorizontalDivider(Modifier.padding(start = 62.dp))
            }
        }
        previewState.statusMessage?.takeIf { it.isNotBlank() && !previewState.isPlaying && !previewState.isLoading }?.let {
            Text(it, style = RelayTextTokens.bodySm)
        }
        TextButton(onClick = { editSample = !editSample }) {
            Text(if (editSample) "Hide sample options" else "Change sample text")
        }
        if (editSample) {
            RelayFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 4.dp, modifier = Modifier.fillMaxWidth()) {
                VoiceSamplePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = !useCustomText && selectedPreset == preset,
                        onClick = { GeminiTtsPreviewClient.stop(); selectedPreset = preset; useCustomText = false },
                        label = { Text(preset.label) },
                    )
                }
                FilterChip(selected = useCustomText, onClick = { useCustomText = true }, label = { Text("Custom") })
            }
            if (useCustomText) OutlinedTextField(
                value = customLine, onValueChange = { customLine = it.take(240) },
                label = { Text("Sample text") }, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
