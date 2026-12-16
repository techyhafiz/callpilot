package com.callpilot.phone.activities

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ui.components.PilotGroup
import com.callpilot.phone.ui.theme.RelayTheme
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.settings.SettingsListPage
import androidx.lifecycle.Lifecycle
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.R
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.recorder.RecordingPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import java.io.File
import java.util.Locale

/**
 * Call recording history: lists the files in [RecordingPaths.dir] (the recorder's only storage location)
 * with contact name / number, date, time and duration, and plays them with an inline player.
 */
class RecordingsActivity : SimpleActivity() {

    private data class RecordingItem(
        val file: File,
        val title: String,
        val subtitle: String,
        val durationMs: Long,
    )

    private var recordings by mutableStateOf<List<RecordingItem>?>(null)
    private var loadVersion = 0
    private var positionMs by mutableIntStateOf(0)
    private var lengthMs by mutableIntStateOf(0)
    private var playing by mutableStateOf(false)

    private var player: MediaPlayer? = null
    private var playingFile by mutableStateOf<File?>(null)
    private var isPlayerPrepared = false
    private var focusRequest: AudioFocusRequest? = null
    private var isNoisyReceiverRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pausePlayback()
            }
        }
    }
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pausePlayback()
        }
    }
    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressTask = object : Runnable {
        override fun run() {
            updateProgress()
            if (playing) progressHandler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RelayTheme {
                SettingsListPage(getString(R.string.call_recordings), back = { finish() }) {
                    val list = recordings
                    if (list == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (list.isEmpty()) item {
                        PilotGroup {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(getString(R.string.no_call_recordings), style = RelayTextTokens.titleLg)
                                Text(getString(R.string.no_call_recordings_subtitle), style = RelayTextTokens.bodyMd)
                            }
                        }
                    } else items(list, key = { it.file.absolutePath }) { recording -> RecordingRow(recording) }
                }
            }
        }
    }

    @Composable
    private fun RecordingRow(item: RecordingItem) {
        val active = item.file == playingFile
        val audible = active && playing
        var menu by remember(item.file) { mutableStateOf(false) }
        val action = getString(if (audible) R.string.call_recording_pause else R.string.call_recording_play)
        PilotGroup {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = action) { togglePlayback(item) }
                .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (audible) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, action,
                    Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, style = RelayTextTokens.titleMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.subtitle, style = RelayTextTokens.bodyMd)
                }
                Text(formatDuration(item.durationMs), style = RelayTextTokens.monoSm)
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreVert, "Options for ${item.title}")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(getString(R.string.call_recording_share)) },
                            onClick = { menu = false; share(item.file) })
                        DropdownMenuItem(text = { Text(getString(R.string.delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; confirmDelete(item) })
                    }
                }
            }
            if (active) PlayerPosition(item)
        }
    }

    @Composable
    private fun PlayerPosition(item: RecordingItem) {
        var dragged by remember(item.file) { mutableStateOf<Float?>(null) }
        val maximum = lengthMs.coerceAtLeast(1).toFloat()
        val position = (dragged ?: positionMs.toFloat()).coerceIn(0f, maximum)
        val seekLabel = getString(R.string.call_recording_seek)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Slider(
                value = position, onValueChange = { dragged = it }, valueRange = 0f..maximum, enabled = lengthMs > 0,
                onValueChangeFinished = {
                    val target = dragged?.toInt()
                    if (playingFile == item.file && isPlayerPrepared && target != null) {
                        player?.seekTo(target)
                        positionMs = target
                    }
                    dragged = null
                },
                modifier = Modifier.semantics { contentDescription = seekLabel },
            )
            Text("${formatDuration(position.toLong())} / ${formatDuration(lengthMs.toLong())}", style = RelayTextTokens.monoSm)
        }
    }

    override fun onResume() {
        super.onResume()
        loadRecordings()
    }

    override fun onPause() {
        super.onPause()
        pausePlayback()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun loadRecordings() {
        val version = ++loadVersion
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                // A file still being written is incomplete; it appears once the recorder has finalized it.
                val inProgress = (CallRecordingManager.state.value as? CallRecordingManager.State.Recording)?.fileName
                val nameCache = HashMap<String, String?>()
                RecordingPaths.listRecordings(this@RecordingsActivity)
                    .filter { it.name != inProgress }
                    .map { file -> toItem(file, nameCache) }
                    .sortedByDescending { RecordingPaths.getStartTime(it.file) }
            }
            if (version != loadVersion) return@launch
            recordings = loaded
            if (playingFile != null && loaded.none { it.file == playingFile }) releasePlayer()
        }
    }

    private fun toItem(file: File, nameCache: HashMap<String, String?>): RecordingItem {
        val number = RecordingPaths.getNumber(this, file)
        val name = number?.let { nameCache.getOrPut(it) { lookupContactName(it) } }
        val start = RecordingPaths.getStartTime(file)
        val date = DateFormat.getMediumDateFormat(this).format(start)
        val time = DateFormat.getTimeFormat(this).format(start)
        val subtitle = if (name != null) "$number · $date · $time" else "$date · $time"
        return RecordingItem(
            file = file,
            title = name ?: number ?: getString(R.string.unknown_caller),
            subtitle = subtitle,
            durationMs = readDurationMs(file),
        )
    }

    private fun lookupContactName(number: String): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: -1L
        } catch (_: Exception) {
            -1L
        } finally {
            runCatching { retriever.release() }
        }
    }

    // -- Playback --------------------------------------------------------------------------------

    private fun togglePlayback(item: RecordingItem) {
        val current = player
        if (current != null && playingFile == item.file) {
            if (!isPlayerPrepared) return
            if (current.isPlaying) pausePlayback() else resumePlayback()
            return
        }

        releasePlayer()
        if (!item.file.exists()) {
            toast(R.string.call_recording_unavailable)
            loadRecordings()
            return
        }
        val newPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
        }
        try {
            newPlayer.setDataSource(item.file.absolutePath)
            newPlayer.setOnPreparedListener { mp ->
                if (player !== mp) return@setOnPreparedListener
                isPlayerPrepared = true
                updateProgress()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) resumePlayback()
            }
            newPlayer.setOnErrorListener { mp, _, _ ->
                if (player === mp) {
                    releasePlayer()
                    toast(R.string.call_recording_unavailable)
                }
                true
            }
            newPlayer.setOnCompletionListener {
                it.seekTo(0)
                abandonAudioFocus()
                unregisterNoisyReceiver()
                progressHandler.removeCallbacks(progressTask)
                updateProgress()
            }
            isPlayerPrepared = false
            player = newPlayer
            playingFile = item.file
            updateProgress()
            newPlayer.prepareAsync()
        } catch (_: Exception) {
            newPlayer.release()
            releasePlayer()
            toast(R.string.call_recording_unavailable)
        }
    }

    private fun requestAudioFocus(): Boolean {
        val am = getSystemService(AudioManager::class.java) ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        val am = getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(audioFocusListener)
        }
    }

    private fun registerNoisyReceiver() {
        if (isNoisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isNoisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!isNoisyReceiverRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        isNoisyReceiverRegistered = false
    }

    private fun resumePlayback() {
        if (!isPlayerPrepared) return
        if (!requestAudioFocus()) {
            toast(R.string.call_recording_unavailable)
            return
        }
        registerNoisyReceiver()
        player?.start()
        progressHandler.removeCallbacks(progressTask)
        progressHandler.post(progressTask)
        updateProgress()
    }

    private fun pausePlayback() {
        if (isPlayerPrepared && player?.isPlaying == true) player?.pause()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        progressHandler.removeCallbacks(progressTask)
        updateProgress()
    }

    private fun releasePlayer() {
        progressHandler.removeCallbacks(progressTask)
        abandonAudioFocus()
        unregisterNoisyReceiver()
        isPlayerPrepared = false
        runCatching { player?.release() }
        player = null
        playingFile = null
        playing = false
        positionMs = 0
        lengthMs = 0
    }

    private fun updateProgress() {
        val current = player ?: return
        if (!isPlayerPrepared) return
        playing = current.isPlaying
        positionMs = current.currentPosition.coerceAtLeast(0)
        lengthMs = current.duration.coerceAtLeast(0)
    }

    private fun share(file: File) {
        if (!file.exists()) {
            toast(R.string.call_recording_unavailable)
            return
        }
        val uri = FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.provider", file)
        val mime = if (file.extension.equals("m4a", ignoreCase = true)) "audio/mp4" else "audio/ogg"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Recording", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.call_recording_share)))
        } catch (_: ActivityNotFoundException) {
            toast(R.string.no_app_found)
        }
    }

    private fun confirmDelete(item: RecordingItem) {
        ConfirmationDialog(this, message = getString(R.string.call_recording_delete_confirmation)) {
            if (playingFile == item.file) releasePlayer()
            lifecycleScope.launch {
                val removed = withContext(Dispatchers.IO) {
                    val deleted = item.file.delete() || !item.file.exists()
                    if (deleted) RecordingPaths.removeMetadata(applicationContext, item.file.name)
                    deleted
                }
                if (isDestroyed || isFinishing) return@launch
                if (!removed) toast("Couldn’t delete recording")
                loadRecordings()
            }
        }
    }

    private fun formatDuration(durationMs: Long): String {
        if (durationMs < 0) return "--:--"
        val totalSeconds = durationMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }
}
