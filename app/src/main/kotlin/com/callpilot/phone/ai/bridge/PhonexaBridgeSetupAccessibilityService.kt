package com.callpilot.phone.ai.bridge

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Automated Settings navigator for CallPilot's guided Call Bridge Auto-Setup.
 * Immediately returns without scanning or inspecting any screen whenever
 * [BridgeAutoSetupController.isSessionActive] is `false`.
 *
 * Hardened for Realme UI / ColorOS, AOSP, OneUI, and MIUI:
 * - Scans ALL interactive windows (top-layer dialogs first) so pairing/allow dialogs are never
 *   missed even when an overlay is active or ColorOS hosts dialogs in separate windows.
 * - Extracts 6-digit pairing code + pairing IP:port per-window first so the pairing port is never
 *   confused with the connect port on the Wireless debugging screen behind the dialog.
 * - Detects Wireless debugging detail screens even when the toggle is OFF and ColorOS hides
 *   sub-items ("Pair device with pairing code", "Paired devices").
 * - Uses [dispatchGesture] center-tap fallback (with overlay dodging) if ColorOS custom switches
 *   or rows ignore Accessibility `ACTION_CLICK`.
 */
class PhonexaBridgeSetupAccessibilityService : AccessibilityService() {

    private data class WindowSnapshot(
        val root: AccessibilityNodeInfo,
        val nodes: List<AccessibilityNodeInfo>,
        val texts: List<String>,
    )

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var lastActionAtMs: Long = 0L

        @Volatile
        private var lastToggleAtMs: Long = 0L

        @Volatile
        private var switchClickAttempts: Int = 0

        @Volatile
        private var tappedVersionSubmenu: Boolean = false

        @Volatile
        private var devOptionsScrollAttempts: Int = 0

        @Volatile
        private var wirelessDetailScrollAttempts: Int = 0

        @Volatile
        private var instance: PhonexaBridgeSetupAccessibilityService? = null

        @Volatile
        private var lastPairingClickAtMs: Long = 0L

        @Volatile
        private var pairingClickAttempts: Int = 0

        @Volatile
        private var knownConnectPort: Int? = null

        fun resetStepState() {
            tappedVersionSubmenu = false
            devOptionsScrollAttempts = 0
            wirelessDetailScrollAttempts = 0
            switchClickAttempts = 0
            pairingClickAttempts = 0
            lastPairingClickAtMs = 0L
            lastActionAtMs = 0L
            lastToggleAtMs = 0L
            knownConnectPort = null
        }

        fun requestRescan(resetPairingClick: Boolean = true) {
            if (!BridgeAutoSetupController.isSessionActive) return
            if (resetPairingClick) {
                pairingClickAttempts = 0
                lastPairingClickAtMs = 0L
                wirelessDetailScrollAttempts = 0
            }
            Handler(Looper.getMainLooper()).post {
                val svc = instance ?: return@post
                if (!BridgeAutoSetupController.isSessionActive) return@post
                svc.inspectAndAct(System.currentTimeMillis(), allowThrottledActions = true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isConnected = true
        BridgeAutoSetupController.onAccessibilityServiceConnected(applicationContext)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        isConnected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        isConnected = false
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!BridgeAutoSetupController.isSessionActive) return

        // Ignore events originating from our own floating guide overlay or app.
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty() && pkg == applicationContext.packageName) return

        inspectAndAct(System.currentTimeMillis(), allowThrottledActions = false)
    }

    private fun inspectAndAct(now: Long, allowThrottledActions: Boolean) {
        val snapshots = collectWindowSnapshots()
        if (snapshots.isEmpty()) return

        when (BridgeAutoSetupController.state.value.phase) {
            AutoSetupPhase.WAITING_DEV_OPTIONS -> {
                val allNodes = snapshots.flatMap { it.nodes }
                val allTexts = snapshots.flatMap { it.texts }
                if (allowThrottledActions || now - lastActionAtMs >= 450L) {
                    handleWaitingDevOptions(allNodes, allTexts, now)
                }
            }
            AutoSetupPhase.NAVIGATING_WIRELESS_DEBUG -> {
                handleWirelessDebugNavigation(snapshots, now, allowThrottledActions)
            }
            else -> Unit
        }
    }

    private fun collectWindowSnapshots(): List<WindowSnapshot> {
        val ownPkg = applicationContext.packageName
        val roots = ArrayList<AccessibilityNodeInfo>(6)
        val seenWindowIds = HashSet<Int>()

        // Scan highest-layer (foreground dialog) windows first so AlertDialogs take priority.
        val interactiveWindows = runCatching { this.windows }.getOrNull().orEmpty()
            .sortedByDescending { it.layer }

        for (win in interactiveWindows) {
            val root = runCatching { win.root }.getOrNull() ?: continue
            val rootPkg = root.packageName?.toString().orEmpty()
            if (rootPkg == ownPkg) continue
            if (seenWindowIds.add(root.windowId)) {
                roots.add(root)
            }
        }

        val activeRoot = runCatching { this.rootInActiveWindow }.getOrNull()
        if (activeRoot != null) {
            val rootPkg = activeRoot.packageName?.toString().orEmpty()
            if (rootPkg != ownPkg && seenWindowIds.add(activeRoot.windowId)) {
                roots.add(0, activeRoot)
            }
        }

        return roots.mapNotNull { root ->
            val nodes = collectNodes(root)
            if (nodes.isEmpty()) return@mapNotNull null
            val texts = extractNodeTexts(nodes)
            WindowSnapshot(root = root, nodes = nodes, texts = texts)
        }
    }

    private fun extractNodeTexts(nodes: List<AccessibilityNodeInfo>): List<String> {
        val out = ArrayList<String>(nodes.size)
        for (n in nodes) {
            val txt = n.text?.toString()?.trim()
            val desc = n.contentDescription?.toString()?.trim()
            if (!txt.isNullOrEmpty()) out.add(txt)
            if (!desc.isNullOrEmpty() && desc != txt) out.add(desc)
        }
        return out
    }

    private fun handleWaitingDevOptions(
        nodes: List<AccessibilityNodeInfo>,
        texts: List<String>,
        now: Long,
    ) {
        if (BridgeAutoSetupController.isDeveloperOptionsEnabled(applicationContext)) {
            BridgeAutoSetupController.startWirelessDebugPhase(applicationContext)
            return
        }

        val buildNodeVisible = texts.any { BridgeAutoSetupParser.isBuildNumberLabel(it) }
        if (buildNodeVisible) {
            BridgeAutoSetupController.updateOverlayMessage(
                context = applicationContext,
                title = "Tap 7 Times Now",
                message = "Tap 'Build number' / 'Version number' 7 times right below, and enter your PIN if prompted.",
            )
            return
        }

        if (!tappedVersionSubmenu) {
            val submenuLabel = nodes.firstOrNull { node ->
                val txt = node.text?.toString().orEmpty()
                BridgeAutoSetupParser.isVersionSubmenuLabel(txt)
            }
            if (submenuLabel != null && clickRow(submenuLabel)) {
                tappedVersionSubmenu = true
                lastActionAtMs = now
            }
        }
    }

    private fun handleWirelessDebugNavigation(
        snapshots: List<WindowSnapshot>,
        now: Long,
        allowThrottledActions: Boolean,
    ) {
        // Record the background Wireless Debugging screen's TLS connect port FIRST so it can
        // never be confused with the pairing dialog's ephemeral pairing port.
        for (snap in snapshots) {
            if (BridgeAutoSetupParser.isWirelessDebuggingDetailScreen(snap.texts) &&
                !BridgeAutoSetupParser.isPairingCodeDialog(snap.texts)
            ) {
                BridgeAutoSetupParser.extractEndpoint(snap.texts)?.let { ep ->
                    knownConnectPort = ep.port
                    PhonexaAdbBridgeManager.updateConnectPort(ep.port)
                }
            }
        }
        val excludedConnectPort = knownConnectPort ?: PhonexaAdbBridgeManager.state.value.connectPort

        // Priority 1 (UNTHROTTLED): Capture 6-digit pairing code + pairing IP:port strictly from
        // a single dialog window, excluding the background connect port.
        for (snap in snapshots) {
            val pairingInfo = BridgeAutoSetupParser.extractPairingInfo(
                texts = snap.texts,
                excludedPort = excludedConnectPort,
            )
            if (pairingInfo != null) {
                BridgeAutoSetupController.onPairingCaptured(applicationContext, pairingInfo)
                return
            }
        }

        // If the pairing dialog already shows the 6-digit code before Android finishes registering
        // the ephemeral pairing port (~0.5-1.5s later), use live mDNS if ready or wait cleanly
        // WITHOUT merging the background connect port or touching the dialog.
        for (snap in snapshots) {
            if (BridgeAutoSetupParser.isPairingCodeDialog(snap.texts)) {
                val code = BridgeAutoSetupParser.extractPairingCodeOnly(snap.texts)
                if (code != null) {
                    val livePort = PhonexaAdbBridgeManager.state.value.pairingPort
                        ?.takeIf { it > 0 && it != excludedConnectPort }
                    if (livePort != null) {
                        val liveHost = PhonexaAdbBridgeManager.state.value.pairingHost
                            ?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
                        BridgeAutoSetupController.onPairingCaptured(
                            applicationContext,
                            ExtractedPairingInfo(code = code, host = liveHost, port = livePort),
                        )
                    } else {
                        BridgeAutoSetupController.updateOverlayMessage(
                            context = applicationContext,
                            title = "Reading Pairing Port...",
                            message = "Code $code detected — waiting for Android to open the pairing port...",
                        )
                    }
                    return
                }
            }
        }

        // Priority 2 (UNTHROTTLED): Handle "Allow wireless debugging on this network?" dialog.
        for (snap in snapshots) {
            if (BridgeAutoSetupParser.isAllowWirelessDialog(snap.texts)) {
                if (now - lastActionAtMs < 350L && !allowThrottledActions) return
                val alwaysAllowNode = snap.nodes.firstOrNull { n ->
                    val txt = n.text?.toString().orEmpty()
                    BridgeAutoSetupParser.isAlwaysAllowCheckboxLabel(txt)
                }
                if (alwaysAllowNode != null) {
                    val checkable = findCheckable(alwaysAllowNode)
                    if (checkable != null && !checkable.isChecked) {
                        if (clickNodeOrGesture(checkable)) {
                            lastActionAtMs = now
                            return
                        }
                    }
                }
                val allowBtn = snap.nodes.firstOrNull { n ->
                    val txt = n.text?.toString().orEmpty().ifBlank { n.contentDescription?.toString().orEmpty() }
                    BridgeAutoSetupParser.isAllowButtonLabel(txt)
                }
                if (allowBtn != null && clickNodeOrGesture(allowBtn)) {
                    lastActionAtMs = now
                    lastToggleAtMs = now
                    return
                }
            }
        }

        if (!allowThrottledActions && now - lastActionAtMs < 450L) return

        // Choose the primary Settings window (prefer one that matches detail screen or dev options).
        val primarySnap = snapshots.firstOrNull { BridgeAutoSetupParser.isWirelessDebuggingDetailScreen(it.texts) }
            ?: snapshots.firstOrNull { BridgeAutoSetupParser.isDeveloperOptionsListScreen(it.texts) }
            ?: snapshots.first()

        val nodes = primarySnap.nodes
        val texts = primarySnap.texts
        val root = primarySnap.root

        // Priority 3: Inside the Wireless debugging detail screen (detected even when toggle is OFF!).
        if (BridgeAutoSetupParser.isWirelessDebuggingDetailScreen(texts)) {
            val wirelessEnabled = BridgeAutoSetupController.isWirelessDebuggingEnabled(applicationContext)
            if (!wirelessEnabled) {
                val cooldownMs = if (switchClickAttempts == 0) 900L else 1_600L
                if (now - lastToggleAtMs > cooldownMs) {
                    val switchTarget = findMainSwitch(nodes) ?: findWirelessDetailToggleRow(nodes)
                    if (switchTarget != null) {
                        val clicked = if (switchClickAttempts == 0) {
                            clickRowOrSwitch(switchTarget) || performGestureTap(switchTarget)
                        } else {
                            // ColorOS COUISwitch often ignores ACTION_CLICK -> tap center coordinates directly!
                            performGestureTap(switchTarget) || clickRowOrSwitch(switchTarget)
                        }
                        if (clicked) {
                            switchClickAttempts++
                            lastActionAtMs = now
                            lastToggleAtMs = now
                        }
                    }
                }
                return
            }

            // Wireless Debugging is ON!
            switchClickAttempts = 0
            val shouldTrySavedConnect = PhonexaAdbBridgeManager.isDevicePaired(applicationContext) &&
                !BridgeAutoSetupController.forcePairingFallback

            if (shouldTrySavedConnect) {
                val endpoint = BridgeAutoSetupParser.extractEndpoint(texts)
                if (endpoint != null) {
                    BridgeAutoSetupController.onConnectEndpointCaptured(applicationContext, endpoint)
                    return
                }
            }

            // Need 6-digit pairing dialog: click "Pair device with pairing code" (with gesture retry).
            val canRetryPairClick = pairingClickAttempts == 0 ||
                (pairingClickAttempts < 3 && now - lastPairingClickAtMs >= 2_200L)

            if (canRetryPairClick) {
                val pairNode = nodes.firstOrNull { n ->
                    val txt = n.text?.toString().orEmpty().ifBlank { n.contentDescription?.toString().orEmpty() }
                    BridgeAutoSetupParser.isPairWithCodeLabel(txt)
                }
                if (pairNode != null) {
                    val clicked = if (pairingClickAttempts == 0) {
                        clickRow(pairNode) || performGestureTap(pairNode)
                    } else {
                        performGestureTap(pairNode) || clickRow(pairNode)
                    }
                    if (clicked) {
                        pairingClickAttempts++
                        lastPairingClickAtMs = now
                        lastActionAtMs = now
                        return
                    }
                }
                if (wirelessDetailScrollAttempts < 5) {
                    val scrollable = nodes.firstOrNull { it.isScrollable }
                    if (scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) {
                        wirelessDetailScrollAttempts++
                        lastActionAtMs = now
                    }
                }
            }
            return
        }

        // Priority 4: Still on Developer options list -> find "Wireless debugging" row & open it.
        val wirelessRowText = nodes.firstOrNull { n ->
            val txt = n.text?.toString().orEmpty()
            BridgeAutoSetupParser.isWirelessDebuggingLabel(txt)
        }
        if (wirelessRowText != null) {
            if (clickRowContainerAvoidingSwitch(wirelessRowText) || performGestureTap(wirelessRowText)) {
                lastActionAtMs = now
                return
            }
        }

        if (devOptionsScrollAttempts < 18) {
            val scrollable = nodes.firstOrNull { it.isScrollable }
                ?: if (root.isScrollable) root else null
            if (scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) {
                devOptionsScrollAttempts++
                lastActionAtMs = now
            }
        }
    }

    private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>(128)
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && result.size < 550) {
            val curr = stack.removeLast()
            result.add(curr)
            for (i in curr.childCount - 1 downTo 0) {
                curr.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return result
    }

    private fun findMainSwitch(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        // 1. Prefer explicit Switch / COUISwitch / CompoundButton / CheckBox that is currently unchecked.
        val uncheckedSwitch = nodes.firstOrNull { n ->
            val cls = n.className?.toString().orEmpty()
            val isSwitchClass = cls.contains("Switch", ignoreCase = true) ||
                cls.contains("CompoundButton", ignoreCase = true) ||
                cls.contains("CheckBox", ignoreCase = true) ||
                cls.contains("Toggle", ignoreCase = true)
            (n.isCheckable || isSwitchClass) && !n.isChecked && isVisibleOnScreen(n)
        }
        if (uncheckedSwitch != null) return uncheckedSwitch

        // 2. Fallback to any visible checkable node.
        return nodes.firstOrNull { n ->
            n.isCheckable && isVisibleOnScreen(n)
        }
    }

    private fun findWirelessDetailToggleRow(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val screenH = resources.displayMetrics.heightPixels
        val candidates = nodes.filter { n ->
            val txt = n.text?.toString().orEmpty()
            val norm = txt.trim().lowercase()
            (norm == "wireless debugging" || norm == "use wireless debugging") && isVisibleOnScreen(n)
        }
        // Skip the top ActionBar title (typically near y < 12% of screen) when a second row label exists.
        return candidates.firstOrNull { n ->
            val r = Rect()
            n.getBoundsInScreen(r)
            r.top > (screenH * 0.12f)
        } ?: candidates.lastOrNull()
    }

    private fun isVisibleOnScreen(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect.width() > 4 && rect.height() > 4 && rect.centerX() > 0 && rect.centerY() > 0
    }

    private fun findCheckable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isCheckable) return cur
            for (i in 0 until cur.childCount) {
                val child = cur.getChild(i) ?: continue
                if (child.isCheckable) return child
            }
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun clickRow(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.isEnabled) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun clickRowContainerAvoidingSwitch(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            val cls = cur.className?.toString().orEmpty()
            val isSwitchWidget = cur.isCheckable && cls.contains("Switch", ignoreCase = true)
            if (cur.isClickable && cur.isEnabled && !isSwitchWidget) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        return clickRow(node)
    }

    private fun clickRowOrSwitch(switchNode: AccessibilityNodeInfo): Boolean {
        if (switchNode.isClickable && switchNode.isEnabled) {
            if (switchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return clickRow(switchNode)
    }

    private fun clickNodeOrGesture(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        if (clickRow(node)) return true
        return performGestureTap(node)
    }

    private fun performGestureTap(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 4 || rect.height() <= 4) return false

        val tapX = rect.exactCenterX().coerceIn(8f, (resources.displayMetrics.widthPixels - 8).toFloat())
        val tapY = rect.exactCenterY().coerceIn(8f, (resources.displayMetrics.heightPixels - 8).toFloat())

        // Ensure our floating guide overlay moves to the opposite screen half before tapping.
        BridgeGuideOverlay.dodgeTargetY(applicationContext, tapY.toInt())

        val path = Path().apply { moveTo(tapX, tapY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 65L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }
}
