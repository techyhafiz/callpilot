package com.callpilot.phone.activities

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ui.components.*
import com.callpilot.phone.ui.theme.RelayTheme
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.settings.SettingsListPage
import com.callpilot.phone.ui.settings.SettingsSwitchRow
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.lifecycleScope
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.R
import com.callpilot.phone.helpers.ScrcpyServerImporter
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.recorder.ShizukuAuthKeyStore
import com.callpilot.phone.recorder.ShizukuConnectionManager
import com.callpilot.phone.recorder.scrcpy.ServerExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.toast
import rikka.shizuku.Shizuku

/**
 * Call recording configuration: Shizuku status, Shizuku authorization key, recording notice and options.
 *
 * Authorization flow (unchanged): the user acknowledges the notice and enters the Shizuku auth key (Shizuku ->
 * "Control Shizuku using automation apps" -> "Show intents"). "Connect Shizuku" runs
 * [ShizukuConnectionManager.testConnection]: starts Shizuku with the key if it is not running, binds the recorder
 * service (Shizuku shows its permission dialog if CallPilot is not authorized), then stops Shizuku again if the test
 * started it. Only a successful test saves the key and enables recording. The key is never logged.
 */
class CallRecordingSettingsActivity : SimpleActivity() {
    private var isTesting by mutableStateOf(false)
    private var isNoticeExpanded by mutableStateOf(false)
    private var acknowledged by mutableStateOf(false)
    private var enabled by mutableStateOf(false)
    private var requestPermission by mutableStateOf(false)
    private var showConnection by mutableStateOf(false)
    private var keyInput by mutableStateOf("")
    private var battery by mutableStateOf("")
    private var resultMessage by mutableStateOf<Pair<String, Boolean>?>(null)
    private val statuses = mutableStateMapOf<Int, Pair<Level, Int>>()
    private val serverImporter = ScrcpyServerImporter(this) { refreshServerStatus() }

    private enum class Level { OK, WARNING, ERROR }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refreshStatus() } }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refreshStatus() } }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == PERMISSION_REQUEST_CODE) {
            runOnUiThread {
                if (grantResult != PackageManager.PERMISSION_GRANTED) toast(R.string.call_recording_error_permission_denied)
                refreshStatus()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        keyInput = ShizukuAuthKeyStore.getAuthKey(this)
        acknowledged = ShizukuAuthKeyStore.isRecordingAllowed(this)
        showConnection = !acknowledged
        Shizuku.addBinderReceivedListener(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        setContent { RelayTheme { RecordingOptions() } }
    }

    @Composable
    private fun RecordingOptions() {
        SettingsListPage(getString(R.string.call_recording_status_enabled), back = { finish() }) {
            item {
                PilotGroup {
                    SettingsSwitchRow(
                        title = getString(R.string.call_recording_enable),
                        checked = enabled, enabled = !isTesting,
                    ) { turnOn ->
                        if (!turnOn) disableRecording()
                        else {
                            showConnection = true
                            if (acknowledged) connect()
                            else showResult(getString(R.string.call_recording_accept_notice_first), false)
                        }
                    }
                    PilotRow("Saved recordings", Icons.Outlined.Folder, divider = false) {
                        startActivity(Intent(this@CallRecordingSettingsActivity, RecordingsActivity::class.java))
                    }
                }
            }
            item {
                PilotHeading(getString(R.string.call_recording_notice_title))
                PilotGroup {
                    Text(getString(R.string.call_recording_notice_summary), Modifier.padding(16.dp), style = RelayTextTokens.bodyMd)
                    TextButton(onClick = { isNoticeExpanded = !isNoticeExpanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(if (isNoticeExpanded) "Hide notice" else getString(R.string.call_recording_notice_read))
                    }
                    if (isNoticeExpanded) Text(getString(R.string.call_recording_info),
                        Modifier.padding(horizontal = 16.dp), style = RelayTextTokens.bodyMd)
                    SettingsSwitchRow(getString(R.string.call_recording_agree), checked = acknowledged, enabled = !isTesting) {
                        acknowledged = it
                        resultMessage = null
                        if (!it && enabled) disableRecording()
                    }
                }
            }
            item {
                PilotGroup {
                    PilotRow("Connection", Icons.Outlined.Tune, if (showConnection) "Hide" else "Manage", divider = false) {
                        showConnection = !showConnection
                    }
                    if (showConnection) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(getString(R.string.call_recording_key_help), style = RelayTextTokens.bodyMd)
                            OutlinedTextField(
                                value = keyInput, onValueChange = { keyInput = it; resultMessage = null },
                                label = { Text(getString(R.string.call_recording_key_hint)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = PasswordVisualTransformation(), singleLine = true,
                                enabled = !isTesting, modifier = Modifier.fillMaxWidth(),
                            )
                            Button(onClick = { connect() }, enabled = !isTesting && acknowledged, modifier = Modifier.fillMaxWidth()) {
                                Text(getString(if (isTesting) R.string.call_recording_connecting else R.string.call_recording_connect))
                            }
                        }
                    }
                }
                if (isTesting) LinearProgressIndicator(Modifier.fillMaxWidth())
                resultMessage?.let { (message, success) ->
                    Text(message, Modifier.padding(12.dp), style = RelayTextTokens.bodyMd,
                        color = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
            }
            item {
                PilotHeading(getString(R.string.call_recording_status))
                PilotGroup {
                    if (requestPermission) {
                        PilotRow(getString(R.string.call_recording_grant_permission), Icons.Outlined.Security,
                            detail = getString(R.string.call_recording_grant_permission_summary)) { requestShizukuPermission() }
                    }
                    val server = R.string.call_recording_status_server
                    listOf(R.string.call_recording_status_installed, R.string.call_recording_status_running,
                        R.string.call_recording_status_authorized, R.string.call_recording_status_key, server).forEach { label ->
                        val (level, value) = statuses[label] ?: return@forEach
                        if (label == server && !BuildConfig.SCRCPY_BUNDLED) {
                            PilotRow(getString(label), Icons.Outlined.FileDownload, getString(value)) { serverImporter.showMissingDialog() }
                        } else {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(when (level) {
                                    Level.OK -> Icons.Outlined.CheckCircleOutline
                                    Level.WARNING -> Icons.Outlined.Info
                                    Level.ERROR -> Icons.Outlined.ErrorOutline
                                }, null, tint = if (level == Level.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                Text(getString(label), Modifier.weight(1f), style = RelayTextTokens.titleMd)
                                Text(getString(value), Modifier.weight(1f, fill = false), style = RelayTextTokens.bodyMd)
                            }
                        }
                    }
                    PilotRow(getString(R.string.call_recording_battery), Icons.Outlined.Settings,
                        detail = battery, divider = false) { openShizukuAppSettings() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshServerStatus()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        super.onDestroy()
    }

    // -- Status --------------------------------------------------------------------------------

    private fun refreshStatus() {
        val installed = ShizukuConnectionManager.isInstalled(this)
        val running = ShizukuConnectionManager.isAvailable()
        val automation = installed && ShizukuConnectionManager.supportsAutomationIntents(this)
        val permission = running && ShizukuConnectionManager.hasPermission()
        val permanentlyDenied = running && !permission &&
            runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        val keySaved = ShizukuAuthKeyStore.getAuthKey(this).isNotBlank()
        val keyVerified = keySaved && ShizukuAuthKeyStore.isAuthKeyVerified(this)
        val allowed = ShizukuAuthKeyStore.isRecordingAllowed(this)

        setStatus(
            R.string.call_recording_status_installed,
            if (installed) Level.OK else Level.ERROR,
            if (installed) R.string.call_recording_value_yes else R.string.call_recording_value_not_installed
        )
        setStatus(
            R.string.call_recording_status_running,
            if (running || (keySaved && automation)) Level.OK else Level.WARNING,
            when {
                running -> R.string.call_recording_value_running
                keySaved && automation -> R.string.call_recording_value_starts_automatically
                else -> R.string.call_recording_value_not_running
            }
        )
        setStatus(
            R.string.call_recording_status_authorized,
            when {
                permission -> Level.OK
                permanentlyDenied -> Level.ERROR
                else -> Level.WARNING
            },
            when {
                permission -> R.string.call_recording_value_authorized
                permanentlyDenied -> R.string.call_recording_value_denied
                running -> R.string.call_recording_value_not_authorized
                else -> R.string.call_recording_value_checked_when_running
            }
        )
        setStatus(
            R.string.call_recording_status_key,
            if (keyVerified) Level.OK else Level.WARNING,
            when {
                keyVerified -> R.string.call_recording_value_key_verified
                keySaved -> R.string.call_recording_value_key_not_verified
                installed && !automation -> R.string.call_recording_value_key_unsupported
                else -> R.string.call_recording_value_not_set
            }
        )
        enabled = allowed
        requestPermission = running && !permission && !permanentlyDenied
        battery = getString(
            when {
                !installed -> R.string.call_recording_value_not_installed
                isShizukuBatteryUnrestricted() -> R.string.call_recording_battery_unrestricted
                else -> R.string.call_recording_battery_optimized
            }
        )
    }

    /** Hashes the server file off the main thread, then updates its status row. */
    private fun refreshServerStatus() {
        lifecycleScope.launch {
            val available = withContext(Dispatchers.IO) { ServerExtractor.isServerAvailable(applicationContext) }
            setStatus(
                R.string.call_recording_status_server,
                if (available) Level.OK else Level.ERROR,
                when {
                    BuildConfig.SCRCPY_BUNDLED -> R.string.call_recording_value_server_bundled
                    available -> R.string.call_recording_value_server_imported
                    else -> R.string.call_recording_value_server_missing
                }
            )
        }
    }

    private fun setStatus(labelRes: Int, level: Level, valueRes: Int) {
        statuses[labelRes] = level to valueRes
    }

    // -- Actions -------------------------------------------------------------------------------

    private fun requestShizukuPermission() {
        if (!ShizukuConnectionManager.isAvailable()) {
            toast(R.string.call_recording_error_shizuku_not_running)
            return
        }
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                toast(R.string.call_recording_error_permission_denied_permanently)
            } else {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            }
        } catch (_: Exception) {
            toast(R.string.call_recording_error_shizuku_disconnected)
        }
    }

    /** Validates the setup with [ShizukuConnectionManager.testConnection]; saves the key and enables recording on success. */
    private fun connect() {
        if (isTesting) return
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            showResult(getString(R.string.call_recording_error_android_version), success = false)
            refreshStatus()
            return
        }
        val key = keyInput.trim()
        val error = when {
            !acknowledged -> R.string.call_recording_accept_notice_first
            !ShizukuConnectionManager.isInstalled(this) && !ShizukuConnectionManager.isAvailable() -> R.string.call_recording_error_shizuku_not_installed
            key.isBlank() && !ShizukuConnectionManager.isAvailable() -> R.string.call_recording_key_required
            else -> null
        }
        if (error != null) {
            showResult(getString(error), success = false)
            refreshStatus()
            return
        }

        // When Shizuku is already running, the test cannot use (and so cannot verify) the key.
        val keyWillBeUsed = !ShizukuConnectionManager.isAvailable()
        isTesting = true
        resultMessage = null
        refreshStatus()
        lifecycleScope.launch {
            val result = ShizukuConnectionManager.testConnection(this@CallRecordingSettingsActivity, key)
            isTesting = false
            result.onSuccess {
                val context = this@CallRecordingSettingsActivity
                val keyChanged = key != ShizukuAuthKeyStore.getAuthKey(context)
                ShizukuAuthKeyStore.setAuthKey(context, key)
                if (keyWillBeUsed) {
                    ShizukuAuthKeyStore.setAuthKeyVerified(context, true)
                } else if (keyChanged) {
                    ShizukuAuthKeyStore.setAuthKeyVerified(context, false)
                }
                ShizukuAuthKeyStore.setRecordingAllowed(context, true)
                val verified = key.isBlank() || ShizukuAuthKeyStore.isAuthKeyVerified(context)
                showResult(
                    getString(if (verified) R.string.call_recording_connected else R.string.call_recording_connected_key_not_verified),
                    success = true
                )
                // Recording was just enabled: in the core build, ask for scrcpy-server right away if it is missing.
                serverImporter.checkAndPrompt()
            }.onFailure { e ->
                val message = when {
                    e is ShizukuConnectionManager.ShizukuPermissionDeniedException ->
                        getString(if (e.permanently) R.string.call_recording_error_permission_denied_permanently else R.string.call_recording_error_permission_denied)

                    keyWillBeUsed -> getString(R.string.call_recording_connect_failed_key)
                    else -> getString(R.string.call_recording_test_failed, e.message.orEmpty())
                }
                showResult(message, success = false)
            }
            refreshStatus()
        }
    }

    private fun disableRecording() {
        resultMessage = null
        CallRecordingManager.stop()
        ShizukuAuthKeyStore.setRecordingAllowed(this, false)
        refreshStatus()
    }

    private fun showResult(message: String, success: Boolean) {
        resultMessage = message to success
    }

    private fun isShizukuBatteryUnrestricted(): Boolean {
        val packageName = ShizukuConnectionManager.getManagerPackageName(this) ?: return false
        return runCatching { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)
    }

    /** Opens Shizuku's app info, where battery usage can be set to "Unrestricted". */
    private fun openShizukuAppSettings() {
        val packageName = ShizukuConnectionManager.getManagerPackageName(this)
        if (packageName == null) {
            toast(R.string.call_recording_error_shizuku_not_installed)
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (_: Exception) {
            toast(R.string.no_app_found)
        }
    }

    companion object {
        private const val PERMISSION_REQUEST_CODE = 204847
    }
}
