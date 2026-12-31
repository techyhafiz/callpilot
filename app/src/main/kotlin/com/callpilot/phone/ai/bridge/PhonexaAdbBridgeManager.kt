package com.callpilot.phone.ai.bridge

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.callpilot.phone.R
import com.callpilot.phone.recorder.PhonexaShellDaemon
import io.github.muntashirakon.adb.LocalServices
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class BridgeHealth {
    ON,
    OFF,
    BROKEN,
}

enum class BridgeStatus {
    NOT_READY,
    SEARCHING_PAIRING,
    PAIRING_PORT_FOUND,
    PAIRING_IN_PROGRESS,
    STARTING_BRIDGE,
    ACTIVE,
    ERROR,
}

data class BridgeUiState(
    val status: BridgeStatus = BridgeStatus.NOT_READY,
    val isPaired: Boolean = false,
    val daemonRunning: Boolean = false,
    val isInterceptable: Boolean = false,
    val daemonUid: Int? = null,
    val pairingHost: String? = null,
    val pairingPort: Int? = null,
    val connectPort: Int? = null,
    val statusDetail: String = "Call Bridge is OFF — 1-time Wireless Debugging setup needed for SIM call audio",
    val errorMessage: String? = null,
)

val BridgeUiState.health: BridgeHealth
    get() = when {
        status == BridgeStatus.ERROR || !errorMessage.isNullOrBlank() -> BridgeHealth.BROKEN
        daemonRunning && !isInterceptable -> BridgeHealth.BROKEN
        daemonRunning -> BridgeHealth.ON
        else -> BridgeHealth.OFF
    }

/**
 * Coordinates Phonexa's lightweight self-contained Call Bridge (`PhonexaShellDaemon` @ `uid=2000`):
 * - Discovers Wireless Debugging pairing & connect ports via mDNS
 * - Posts an interactive Direct-Reply notification so users can type the 6-digit pairing code right on top of Settings
 * - Pairs & launches `PhonexaShellDaemon` directly out of Phonexa's own APK without any external Shizuku app.
 */
object PhonexaAdbBridgeManager {
    private const val TAG = "CallPilotBridge"
    private const val PREFS_NAME = "phonexa_bridge_prefs"
    private const val KEY_SECRET_TOKEN = "daemon_secret_token"
    private const val KEY_IS_PAIRED = "wireless_adb_paired"
    private const val KEY_EXPECTED_ACTIVE = "bridge_expected_active"
    private const val KEY_EXPECTED_BOOT_COUNT = "bridge_expected_boot_count"

    private const val CHANNEL_ID = "phonexa_bridge_pairing"
    private const val PAIRING_NOTIF_ID = 42092
    const val EXTRA_PAIRING_HOST = "extra_pairing_host"
    const val EXTRA_PAIRING_PORT = "extra_pairing_port"
    const val REMOTE_INPUT_CODE_KEY = "pairing_code"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(BridgeUiState())
    val state: StateFlow<BridgeUiState> = _state.asStateFlow()

    // AdbMdns is constructed strictly with applicationContext in startDiscovery().
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var pairingMdns: AdbMdns? = null

    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var connectMdns: AdbMdns? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateSecretToken(context: Context): String {
        val p = prefs(context)
        val existing = p.getString(KEY_SECRET_TOKEN, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "")
        p.edit().putString(KEY_SECRET_TOKEN, generated).apply()
        return generated
    }

    fun isDevicePaired(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_PAIRED, false)

    fun markPaired(context: Context, paired: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_PAIRED, paired).apply()
        _state.update { it.copy(isPaired = paired) }
    }

    private fun currentBootCount(context: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(
            context.applicationContext.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
            -1,
        )
    }.getOrDefault(-1)

    suspend fun refreshStatus(context: Context): BridgeUiState = withContext(Dispatchers.IO) {
        val paired = isDevicePaired(context)
        val p = prefs(context)
        val ping = pingDaemon(context)
        if (ping != null) {
            val uid = ping.substringAfter("uid=", "").toIntOrNull()
            val intercept = sendDaemonCommand(context, "CHECK_INTERCEPT") == "OK 1"
            if (intercept) {
                p.edit()
                    .putBoolean(KEY_EXPECTED_ACTIVE, true)
                    .putInt(KEY_EXPECTED_BOOT_COUNT, currentBootCount(context))
                    .apply()
            }
            val updated = BridgeUiState(
                status = if (intercept) BridgeStatus.ACTIVE else BridgeStatus.ERROR,
                isPaired = true,
                daemonRunning = true,
                isInterceptable = intercept,
                daemonUid = uid ?: 2000,
                statusDetail = if (intercept) {
                    "Call Bridge ON (uid=${uid ?: 2000}) — Cellular AI audio ready. You can turn Wireless Debugging off."
                } else {
                    "Call Bridge Broken (uid=${uid ?: 2000}) — PSTN call audio capture is blocked."
                },
                errorMessage = if (intercept) {
                    null
                } else {
                    "Call Bridge daemon lacks call-audio permission (uid=${uid ?: 2000}). Re-activate via Wireless Debugging to fix."
                },
            )
            _state.value = updated
            updated
        } else {
            val cur = _state.value
            val expectedActive = p.getBoolean(KEY_EXPECTED_ACTIVE, false)
            val savedBoot = p.getInt(KEY_EXPECTED_BOOT_COUNT, -1)
            val nowBoot = currentBootCount(context)
            val rebooted = expectedActive && savedBoot > 0 && nowBoot > 0 && savedBoot != nowBoot
            if (rebooted) {
                p.edit().putBoolean(KEY_EXPECTED_ACTIVE, false).apply()
            }
            val inTransientSetup = cur.status == BridgeStatus.SEARCHING_PAIRING ||
                cur.status == BridgeStatus.PAIRING_PORT_FOUND ||
                cur.status == BridgeStatus.PAIRING_IN_PROGRESS ||
                cur.status == BridgeStatus.STARTING_BRIDGE
            val droppedMidSession = !inTransientSetup && ((expectedActive && !rebooted) || cur.status == BridgeStatus.ACTIVE)
            val hasExplicitError = cur.status == BridgeStatus.ERROR || !cur.errorMessage.isNullOrBlank()
            val updated = when {
                inTransientSetup -> cur.copy(
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                )
                droppedMidSession || hasExplicitError -> cur.copy(
                    status = BridgeStatus.ERROR,
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                    statusDetail = "Call Bridge Broken — daemon offline. Cellular AI voice won't work until fixed.",
                    errorMessage = cur.errorMessage
                        ?: "Call Bridge stopped unexpectedly while active. Enable Wireless Debugging briefly and tap Fix Bridge.",
                )
                else -> cur.copy(
                    status = BridgeStatus.NOT_READY,
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                    statusDetail = when {
                        rebooted -> "Call Bridge is OFF after phone restart. Turn Wireless Debugging ON briefly and tap Turn On."
                        paired -> "Call Bridge is OFF. Turn Wireless Debugging ON briefly and tap Turn On for AI voice."
                        else -> "Call Bridge is OFF. Complete 1-time Wireless Debugging setup for SIM call audio."
                    },
                    errorMessage = null,
                )
            }
            _state.value = updated
            updated
        }
    }

    private fun describeThrowable(t: Throwable): String {
        val root = generateSequence(t) { it.cause }.last()
        val msg = root.message?.takeIf { it.isNotBlank() } ?: t.message?.takeIf { it.isNotBlank() }
        return if (msg != null) "${root.javaClass.simpleName}: $msg" else root.javaClass.simpleName
    }

    fun updateConnectPort(port: Int) {
        if (port in 1024..65535) {
            _state.update { it.copy(connectPort = port) }
        }
    }

    /**
     * Tracks live Wireless Debugging pairing & connect ports via mDNS without modifying UI phase
     * or posting a notification — used alongside guided Accessibility Auto-Setup.
     * Source: https://github.com/MuntashirAkon/libadb-android
     */
    fun startMdnsDiscoverySilently(context: Context) {
        val appCtx = context.applicationContext
        stopWatchers()
        _state.update { it.copy(pairingHost = null, pairingPort = null) }
        startMdnsListeners(appCtx, postNotifications = false)
    }

    fun startPairingWatcher(context: Context) {
        val appCtx = context.applicationContext
        stopWatchers()

        _state.update {
            it.copy(
                status = BridgeStatus.SEARCHING_PAIRING,
                isPaired = isDevicePaired(appCtx),
                pairingHost = null,
                pairingPort = null,
                statusDetail = "Searching for Wireless Debugging pairing service... Open 'Pair device with pairing code' in Settings.",
                errorMessage = null,
            )
        }
        postPairingNotification(
            context = appCtx,
            title = "Waiting for Pairing Code screen...",
            body = "Open Settings → Wireless Debugging → Pair device with pairing code.",
            host = null,
            port = null,
            allowReply = false,
        )

        startMdnsListeners(appCtx, postNotifications = true)
    }

    private fun startMdnsListeners(appCtx: Context, postNotifications: Boolean) {
        val mdns = AdbMdns(appCtx, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { hostAddress, port ->
            if (port > 0) {
                val knownConnect = _state.value.connectPort
                if (knownConnect != null && port == knownConnect) {
                    Log.w(TAG, "Ignoring mDNS pairing callback matching connectPort=$port")
                    return@AdbMdns
                }
                val host = hostAddress?.hostAddress ?: "127.0.0.1"
                Log.i(TAG, "mDNS pairing port discovered host=$host port=$port")
                _state.update { cur ->
                    cur.copy(
                        status = if (postNotifications) BridgeStatus.PAIRING_PORT_FOUND else cur.status,
                        pairingHost = host,
                        pairingPort = port,
                        statusDetail = if (postNotifications) {
                            "Pairing port found ($port) — enter the 6-digit code in the notification or below."
                        } else {
                            cur.statusDetail
                        },
                        errorMessage = if (postNotifications) null else cur.errorMessage,
                    )
                }
                if (postNotifications) {
                    postPairingNotification(
                        context = appCtx,
                        title = "Pairing Port Found ($port)",
                        body = "Tap Reply below and enter the 6-digit pairing code.",
                        host = host,
                        port = port,
                        allowReply = true,
                    )
                }
            }
        }
        pairingMdns = mdns
        runCatching { mdns.start() }.onFailure { Log.w(TAG, "Failed starting pairing mDNS", it) }

        val connMdns = AdbMdns(appCtx, AdbMdns.SERVICE_TYPE_TLS_CONNECT) { _, port ->
            if (port > 0) {
                Log.i(TAG, "mDNS connect port discovered port=$port")
                _state.update { it.copy(connectPort = port) }
            }
        }
        connectMdns = connMdns
        runCatching { connMdns.start() }.onFailure { Log.w(TAG, "Failed starting connect mDNS", it) }
    }

    fun stopWatchers() {
        runCatching { pairingMdns?.stop() }
        runCatching { connectMdns?.stop() }
        pairingMdns = null
        connectMdns = null
    }

    suspend fun pairAndStartBridge(
        context: Context,
        pairingCode: String,
        explicitHost: String? = null,
        explicitPort: Int? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val cleanCode = pairingCode.filter { it.isDigit() }
        if (cleanCode.length != 6) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Enter a valid 6-digit Wireless Debugging pairing code.",
                )
            }
            return@withContext false
        }

        val liveMdnsHost = _state.value.pairingHost
        val liveMdnsPort = _state.value.pairingPort
        val knownConnectPort = _state.value.connectPort
        val host = explicitHost?.takeIf { it.isNotBlank() }
            ?: liveMdnsHost
            ?: "127.0.0.1"
        val port = explicitPort ?: liveMdnsPort
        if (port == null || port <= 0) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing port not found yet. Open 'Pair device with pairing code' in Settings (or enter port manually).",
                )
            }
            return@withContext false
        }
        if (explicitPort != null && knownConnectPort != null && explicitPort == knownConnectPort) {
            Log.w(TAG, "explicitPort=$explicitPort matches known connectPort; prioritizing live mDNS pairingPort=$liveMdnsPort")
        }

        _state.update {
            it.copy(
                status = BridgeStatus.PAIRING_IN_PROGRESS,
                statusDetail = "Pairing with Wireless Debugging ($host:$port)...",
                errorMessage = null,
            )
        }

        val attempts = buildList {
            if (explicitPort != null && explicitPort != knownConnectPort) {
                add(host to explicitPort)
                if (host != "127.0.0.1") add("127.0.0.1" to explicitPort)
            }
            if (liveMdnsPort != null && liveMdnsPort > 0 && liveMdnsPort != knownConnectPort) {
                val mdnsHost = liveMdnsHost?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
                add(mdnsHost to liveMdnsPort)
                if (mdnsHost != "127.0.0.1") add("127.0.0.1" to liveMdnsPort)
            }
            if (isEmpty()) {
                add(host to port)
                if (host != "127.0.0.1") add("127.0.0.1" to port)
            }
        }.distinct()

        val adb = try {
            PhonexaAdbConnectionManager.getInstance(appCtx)
        } catch (t: Throwable) {
            val detail = describeThrowable(t)
            Log.e(TAG, "stage=getInstance failed: $detail", t)
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing init failed: $detail",
                )
            }
            return@withContext false
        }

        var paired = false
        var lastError: Throwable? = null
        var lastHost = host
        var lastPort = port

        for ((idx, target) in attempts.withIndex()) {
            val (tryHost, tryPort) = target
            lastHost = tryHost
            lastPort = tryPort
            Log.i(TAG, "stage=pair attempt=${idx + 1}/${attempts.size} host=$tryHost port=$tryPort")
            try {
                paired = adb.pair(tryHost, tryPort, cleanCode)
                if (paired) {
                    Log.i(TAG, "stage=pair succeeded on $tryHost:$tryPort")
                    lastError = null
                    break
                } else {
                    Log.w(TAG, "stage=pair returned false on $tryHost:$tryPort")
                }
            } catch (t: Throwable) {
                lastError = t
                Log.e(TAG, "stage=pair exception on $tryHost:$tryPort: ${describeThrowable(t)}", t)
                // Only fall back to loopback / refreshed mDNS port on socket/connectivity errors.
                if (t !is IOException) {
                    break
                }
            }
        }

        if (lastError != null) {
            val detail = describeThrowable(lastError)
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing failed ($lastHost:$lastPort): $detail",
                )
            }
            val replyPort = liveMdnsPort?.takeIf { it > 0 && it != knownConnectPort }
                ?: lastPort.takeIf { it != knownConnectPort }
            val replyHost = if (replyPort == liveMdnsPort) {
                liveMdnsHost?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
            } else {
                lastHost
            }
            postPairingNotification(
                context = appCtx,
                title = "Pairing Failed",
                body = detail,
                host = replyHost,
                port = replyPort,
                allowReply = replyPort != null,
            )
            return@withContext false
        }

        if (!paired) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing rejected on $lastHost:$lastPort — double-check the 6-digit code and port.",
                )
            }
            return@withContext false
        }

        markPaired(appCtx, true)
        stopPairingWatchOnly()
        return@withContext startBridgeViaWirelessAdb(appCtx)
    }

    suspend fun startBridgeViaWirelessAdb(
        context: Context,
        explicitConnectHost: String? = null,
        explicitConnectPort: Int? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (pingDaemon(appCtx) != null) {
            refreshStatus(appCtx)
            cancelPairingNotification(appCtx)
            return@withContext true
        }

        _state.update {
            it.copy(
                status = BridgeStatus.STARTING_BRIDGE,
                statusDetail = "Connecting via Wireless Debugging to start Call Bridge...",
                errorMessage = null,
            )
        }

        val adb: PhonexaAdbConnectionManager
        val connected = try {
            adb = PhonexaAdbConnectionManager.getInstance(appCtx)
            val portHint = explicitConnectPort?.takeIf { it > 0 } ?: _state.value.connectPort
            val hostHint = explicitConnectHost?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
            if (adb.isConnected) {
                true
            } else {
                var ok = if (explicitConnectPort != null && explicitConnectPort > 0) {
                    Log.i(TAG, "stage=connect trying $hostHint:$explicitConnectPort")
                    runCatching { adb.connect(hostHint, explicitConnectPort) }
                        .onFailure { Log.w(TAG, "stage=connect failed on $hostHint:$explicitConnectPort", it) }
                        .getOrDefault(false)
                } else {
                    false
                }
                if (!ok && explicitConnectPort != null && explicitConnectPort > 0 && hostHint != "127.0.0.1") {
                    Log.i(TAG, "stage=connect trying loopback 127.0.0.1:$explicitConnectPort")
                    ok = runCatching { adb.connect("127.0.0.1", explicitConnectPort) }
                        .onFailure { Log.w(TAG, "stage=connect loopback failed", it) }
                        .getOrDefault(false)
                }
                if (!ok) {
                    Log.i(TAG, "stage=connect trying autoConnect()")
                    ok = runCatching { adb.autoConnect(appCtx, 6_000) }
                        .onFailure { Log.w(TAG, "stage=connect autoConnect failed", it) }
                        .getOrDefault(false)
                }
                if (!ok && portHint != null && portHint > 0) {
                    Log.i(TAG, "stage=connect trying portHint $hostHint:$portHint")
                    ok = runCatching { adb.connect(hostHint, portHint) }
                        .onFailure { Log.w(TAG, "stage=connect portHint failed", it) }
                        .getOrDefault(false)
                }
                ok
            }
        } catch (t: Throwable) {
            val detail = describeThrowable(t)
            Log.e(TAG, "stage=connect exception: $detail", t)
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Connect failed: $detail",
                )
            }
            return@withContext false
        }

        if (!connected) {
            Log.w(TAG, "stage=connect all attempts returned false")
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Could not connect to Wireless Debugging. Turn Wireless Debugging ON briefly, then tap Fix / Turn On.",
                )
            }
            return@withContext false
        }

        markPaired(appCtx, true)
        val secret = getOrCreateSecretToken(appCtx)
        val pkg = appCtx.packageName
        val apkPath = appCtx.applicationInfo?.sourceDir?.takeIf { it.isNotBlank() }

        try {
            val stream = adb.openStream(LocalServices.SHELL, "")
            val apkExpr = if (apkPath != null) "'$apkPath'" else "\$(pm path $pkg | head -n 1 | cut -d: -f2 | tr -d '\\r')"
            val launchCmd = "pkill -f PhonexaShellDaemon 2>/dev/null || true; " +
                "pkill -f CallPilotShellDaemon 2>/dev/null || true; " +
                "sleep 0.1; " +
                "CLASSPATH=$apkExpr setsid app_process /system/bin " +
                "com.callpilot.phone.recorder.PhonexaShellDaemon '$secret' '${PhonexaShellDaemon.DEFAULT_CONTROL_PORT}' " +
                ">/data/local/tmp/callpilot_bridge.log 2>&1 </dev/null & " +
                "sleep 0.4; echo CALLPILOT_LAUNCH_DONE\n" +
                "exit\n"
            val writer = BufferedWriter(OutputStreamWriter(stream.openOutputStream(), StandardCharsets.UTF_8))
            writer.write(launchCmd)
            writer.flush()
            // Drain shell output briefly so adbd completes setsid spawn before stream teardown.
            runCatching {
                stream.openInputStream().use { inStream ->
                    val buf = ByteArray(1024)
                    val deadline = System.currentTimeMillis() + 2_000L
                    while (System.currentTimeMillis() < deadline) {
                        val avail = inStream.available()
                        if (avail > 0) {
                            val n = inStream.read(buf, 0, minOf(avail, buf.size))
                            if (n <= 0) break
                            if (String(buf, 0, n, StandardCharsets.UTF_8).contains("CALLPILOT_LAUNCH_DONE")) break
                        } else {
                            Thread.sleep(50)
                        }
                    }
                }
            }
            runCatching { stream.close() }
        } catch (t: Throwable) {
            val detail = describeThrowable(t)
            Log.e(TAG, "stage=shell failed: $detail", t)
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Failed starting daemon over ADB shell: $detail",
                )
            }
            return@withContext false
        }

        // Wait briefly for PhonexaShellDaemon to bind 127.0.0.1:47291
        var alive = false
        for (i in 0 until 25) {
            if (pingDaemon(appCtx) != null) {
                alive = true
                break
            }
            delay(150)
        }

        if (!alive) {
            val logTail = runCatching {
                adb.openStream(LocalServices.SHELL, "tail -n 10 /data/local/tmp/callpilot_bridge.log 2>/dev/null || true")
                    .openInputStream()
                    .bufferedReader(StandardCharsets.UTF_8)
                    .use { it.readText().trim() }
            }.getOrDefault("")
            Log.e(TAG, "stage=shell daemon did not respond on 47291; logTail=$logTail")
        }

        runCatching { adb.disconnect() }
        stopWatchers()

        if (!alive) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Daemon did not respond after launch. Check Wireless Debugging and retry.",
                )
            }
            return@withContext false
        }

        refreshStatus(appCtx)
        postSuccessNotification(appCtx)
        return@withContext true
    }

    @Volatile
    internal var bridgeReadyOverrideForTest: ((Context) -> Boolean)? = null

    /**
     * Fast, authoritative local loopback check (~2-10 ms when running, <5 ms ECONNREFUSED when off)
     * verifying whether PSTN call audio interception is actually live right now.
     * Used to prevent auto-answering or silencing calls when Call Bridge is OFF or BROKEN.
     */
    fun isBridgeReadyFast(context: Context): Boolean {
        val appCtx = context.applicationContext ?: context
        bridgeReadyOverrideForTest?.let { return it(appCtx) }
        val daemonOk = pingDaemon(appCtx, connectTimeoutMs = 250) != null &&
            sendDaemonCommand(appCtx, "CHECK_INTERCEPT", connectTimeoutMs = 250) == "OK 1"
        if (daemonOk) return true
        return runCatching {
            com.callpilot.phone.recorder.ShizukuConnectionManager.isAvailable() &&
                com.callpilot.phone.recorder.ShizukuConnectionManager.hasPermission()
        }.getOrDefault(false)
    }

    fun pingDaemon(context: Context, connectTimeoutMs: Int = 400): String? {
        val resp = sendDaemonCommand(context, "PING", connectTimeoutMs = connectTimeoutMs) ?: return null
        return if (resp.startsWith("OK PONG")) resp else null
    }

    fun sendDaemonCommand(context: Context, command: String, connectTimeoutMs: Int = 400): String? {
        val token = getOrCreateSecretToken(context)
        val socket = Socket()
        return try {
            socket.connect(
                InetSocketAddress(
                    InetAddress.getByName("127.0.0.1"),
                    PhonexaShellDaemon.DEFAULT_CONTROL_PORT,
                ),
                connectTimeoutMs,
            )
            socket.soTimeout = 1_800
            socket.tcpNoDelay = true
            BufferedWriter(OutputStreamWriter(socket.outputStream, StandardCharsets.UTF_8)).use { w ->
                BufferedReader(InputStreamReader(socket.inputStream, StandardCharsets.UTF_8)).use { r ->
                    w.write("$token $command")
                    w.newLine()
                    w.flush()
                    r.readLine()
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    fun openWirelessDebuggingSettings(context: Context): Boolean {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(devIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                false
            }.getOrDefault(false)
        }
    }

    private fun stopPairingWatchOnly() {
        runCatching { pairingMdns?.stop() }
        pairingMdns = null
    }

    private fun postPairingNotification(
        context: Context,
        title: String,
        body: String,
        host: String?,
        port: Int?,
        allowReply: Boolean,
    ) {
        ensureNotificationChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_vector)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(false)
            .setOngoing(true)

        if (allowReply && port != null) {
            val remoteInput = RemoteInput.Builder(REMOTE_INPUT_CODE_KEY)
                .setLabel("Enter 6-digit pairing code")
                .build()
            val replyIntent = Intent(context, AdbPairingReplyReceiver::class.java).apply {
                putExtra(EXTRA_PAIRING_HOST, host ?: "127.0.0.1")
                putExtra(EXTRA_PAIRING_PORT, port)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingReply = PendingIntent.getBroadcast(context, PAIRING_NOTIF_ID, replyIntent, flags)
            val action = NotificationCompat.Action.Builder(
                R.drawable.ic_phone_vector,
                "Enter Code",
                pendingReply,
            ).addRemoteInput(remoteInput).build()
            builder.addAction(action)
        }

        nm.notify(PAIRING_NOTIF_ID, builder.build())
    }

    private fun postSuccessNotification(context: Context) {
        ensureNotificationChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_vector)
            .setContentTitle("CallPilot Call Bridge Active!")
            .setContentText("Ready for AI calls. You can turn Wireless Debugging OFF now.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOngoing(false)
        nm.notify(PAIRING_NOTIF_ID, builder.build())
    }

    fun cancelPairingNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(PAIRING_NOTIF_ID)
    }

    private fun ensureNotificationChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "CallPilot Call Bridge Pairing",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        }
    }
}
