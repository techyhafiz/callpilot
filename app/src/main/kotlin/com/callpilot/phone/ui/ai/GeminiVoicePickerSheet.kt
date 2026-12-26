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
import com.callpilot.phone.ai.AiTonePreset
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GeminiTtsPreviewClient
import com.callpilot.phone.ai.GeminiVoiceOption
import com.callpilot.phone.ui.components.PilotHeading
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.theme.RelayTextTokens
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
    initialTonePresetId: String? = null,
    onSelectTonePreset: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }
    val showTonePicker = onSelectTonePreset != null

    var selectedVoice by remember(initialVoiceId) {
        mutableStateOf(AiSettingsStore.voiceOptionFor(initialVoiceId).id)
    }
    var selectedToneId by remember(initialTonePresetId) {
        mutableStateOf(AiVaultStore.tonePresetFor(initialTonePresetId).id)
    }
    var selectedPreset by remember { mutableStateOf(VoiceSamplePreset.INTRO) }
    var useCustomText by remember { mutableStateOf(false) }
    var customLine by remember {
        mutableStateOf("Hi! $ownerFirst isn't available right now. Tell me how I can help.")
    }

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    fun playVoiceSample(opt: GeminiVoiceOption, toneOverride: AiTonePreset? = null) {
        val activeTone = toneOverride ?: if (showTonePicker) {
            AiVaultStore.tonePresetFor(selectedToneId)
        } else {
            null
        }
        val script = when {
            useCustomText && customLine.isNotBlank() -> customLine.trim()
            selectedPreset == VoiceSamplePreset.INTRO && activeTone != null ->
                activeTone.sampleDialogue.replace("{owner}", ownerFirst)
            else -> selectedPreset.buildLine(opt, ownerFirst)
        }
        val isHindiLine = (!useCustomText && selectedPreset.isHindiLocale) ||
            (selectedPreset == VoiceSamplePreset.INTRO && activeTone?.id == "respectful")
        val locale = if (isHindiLine) Locale.forLanguageTag("en-IN") else Locale.UK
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
            Text(
                if (showTonePicker) "Voice & tone" else "Voice",
                Modifier.weight(1f),
                style = RelayTextTokens.headlineLg,
            )
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close") }
        }
        if (showTonePicker) {
            val activeTone = AiVaultStore.tonePresetFor(selectedToneId)
            PilotHeading("Tone preset")
            TonePresetGroupList(
                selectedToneId = selectedToneId,
                activeVoiceId = selectedVoice,
                previewState = previewState,
                onSelectTone = { preset ->
                    GeminiTtsPreviewClient.stop()
                    selectedToneId = preset.id
                    onSelectTonePreset(preset.id)
                },
                onPreviewTone = { preset ->
                    val voiceOpt = AiSettingsStore.voiceOptionFor(selectedVoice)
                    playVoiceSample(voiceOpt, toneOverride = preset)
                },
            )
            if (!activeTone.recommendedVoiceId.equals(selectedVoice, ignoreCase = true)) {
                val recLabel = AiSettingsStore.voiceDisplayLabel(activeTone.recommendedVoiceId)
                OutlinedButton(
                    onClick = {
                        GeminiTtsPreviewClient.stop()
                        selectedVoice = activeTone.recommendedVoiceId
                        onSelectVoice(activeTone.recommendedVoiceId)
                        playVoiceSample(AiSettingsStore.voiceOptionFor(activeTone.recommendedVoiceId), activeTone)
                    },
                    shape = CircleShape,
                ) {
                    Text("Pair with $recLabel voice", style = RelayTextTokens.labelMd)
                }
            }
            PilotHeading("Voice")
        }
        PilotGroup {
            AiSettingsStore.VOICE_CATALOG.forEachIndexed { index, voice ->
                val picked = selectedVoice == voice.id
                val label = AiSettingsStore.voiceDisplayLabel(voice.id)
                val playing = previewState.activeVoiceId.equals(voice.id, true) &&
                    (previewState.isLoading || previewState.isPlaying)
                Row(
                    Modifier.fillMaxWidth()
                        .background(
                            if (picked) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                        )
                        .selectable(picked, role = Role.RadioButton) {
                            GeminiTtsPreviewClient.stop()
                            selectedVoice = voice.id
                            onSelectVoice(voice.id)
                            if (!showTonePicker) onDismiss()
                        }
                        .padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { if (playing) GeminiTtsPreviewClient.stop() else playVoiceSample(voice) }) {
                        if (playing && previewState.isLoading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                if (playing) "Stop $label" else "Preview $label",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(label, Modifier.weight(1f), style = RelayTextTokens.titleMd)
                    if (picked) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
                if (index < AiSettingsStore.VOICE_CATALOG.lastIndex) {
                    HorizontalDivider(Modifier.padding(start = 62.dp))
                }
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
        if (showTonePicker) {
            Text(
                "You can also override tone and voice per contact or caller group.",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    GeminiTtsPreviewClient.stop()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = CircleShape,
            ) {
                Text("Done", style = RelayTextTokens.titleMd)
            }
        }
    }
}

@Composable
fun TonePresetPickerSheetContent(
    selectedTonePresetId: String,
    activeVoiceId: String,
    ownerName: String,
    onSelectTonePreset: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectVoice: ((String) -> Unit)? = null,
    onOpenVoicePicker: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }
    var currentToneId by remember(selectedTonePresetId) {
        mutableStateOf(AiVaultStore.tonePresetFor(selectedTonePresetId).id)
    }
    var currentVoiceId by remember(activeVoiceId) {
        mutableStateOf(AiSettingsStore.voiceOptionFor(activeVoiceId).id)
    }

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    fun previewTone(preset: AiTonePreset, voiceId: String = currentVoiceId) {
        val locale = if (preset.id == "respectful") Locale.forLanguageTag("en-IN") else Locale.UK
        GeminiTtsPreviewClient.speakPreview(
            context = context,
            text = preset.sampleDialogue.replace("{owner}", ownerFirst),
            voiceName = voiceId,
            fallbackLocale = locale,
        )
    }

    val activeTone = AiVaultStore.tonePresetFor(currentToneId)
    Column(
        modifier.fillMaxWidth().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tone", style = RelayTextTokens.headlineLg)
                Text(
                    "Speaking style with ${AiSettingsStore.voiceDisplayLabel(currentVoiceId)} voice",
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close") }
        }
        TonePresetGroupList(
            selectedToneId = currentToneId,
            activeVoiceId = currentVoiceId,
            previewState = previewState,
            onSelectTone = { preset ->
                GeminiTtsPreviewClient.stop()
                currentToneId = preset.id
                onSelectTonePreset(preset.id)
            },
            onPreviewTone = { preset -> previewTone(preset) },
        )
        if (onSelectVoice != null && !activeTone.recommendedVoiceId.equals(currentVoiceId, ignoreCase = true)) {
            val recLabel = AiSettingsStore.voiceDisplayLabel(activeTone.recommendedVoiceId)
            OutlinedButton(
                onClick = {
                    GeminiTtsPreviewClient.stop()
                    currentVoiceId = activeTone.recommendedVoiceId
                    onSelectVoice(activeTone.recommendedVoiceId)
                    previewTone(activeTone, activeTone.recommendedVoiceId)
                },
                shape = CircleShape,
            ) {
                Text("Pair with $recLabel voice", style = RelayTextTokens.labelMd)
            }
        }
        Text(
            "Contact and caller-group rules can override this default tone anytime.",
            style = RelayTextTokens.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onOpenVoicePicker != null) {
                OutlinedButton(
                    onClick = {
                        GeminiTtsPreviewClient.stop()
                        onOpenVoicePicker()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = CircleShape,
                ) {
                    Text("Change voice", style = RelayTextTokens.labelLg)
                }
            }
            Button(
                onClick = {
                    GeminiTtsPreviewClient.stop()
                    onDismiss()
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = CircleShape,
            ) {
                Text("Done", style = RelayTextTokens.labelLg)
            }
        }
    }
}

@Composable
private fun TonePresetGroupList(
    selectedToneId: String,
    activeVoiceId: String,
    previewState: com.callpilot.phone.ai.VoicePreviewState,
    onSelectTone: (AiTonePreset) -> Unit,
    onPreviewTone: (AiTonePreset) -> Unit,
) {
    var previewingToneId by remember { mutableStateOf<String?>(null) }
    val previewBusy = previewState.isLoading || previewState.isPlaying
    if (!previewBusy && previewingToneId != null) {
        previewingToneId = null
    }
    PilotGroup {
        AiVaultStore.TONE_PRESET_CATALOG.forEachIndexed { index, preset ->
            val picked = selectedToneId.equals(preset.id, ignoreCase = true)
            val playingThis = previewBusy &&
                previewingToneId == preset.id &&
                previewState.activeVoiceId.equals(activeVoiceId, ignoreCase = true)
            val rowBg = if (picked) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(rowBg)
                    .selectable(picked, role = Role.RadioButton) { onSelectTone(preset) }
                    .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = {
                        if (playingThis) {
                            previewingToneId = null
                            GeminiTtsPreviewClient.stop()
                        } else {
                            previewingToneId = preset.id
                            onPreviewTone(preset)
                        }
                    },
                ) {
                    if (playingThis && previewState.isLoading) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            if (playingThis) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            if (playingThis) "Stop ${preset.label} tone" else "Preview ${preset.label} tone",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(preset.label, style = RelayTextTokens.titleMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        preset.tagline,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (picked) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
            if (index < AiVaultStore.TONE_PRESET_CATALOG.lastIndex) {
                HorizontalDivider(Modifier.padding(start = 62.dp))
            }
        }
    }
}
