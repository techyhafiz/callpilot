package com.callpilot.phone.ai.bridge

data class ExtractedPairingInfo(
    val code: String,
    val host: String,
    val port: Int,
)

data class ExtractedEndpoint(
    val host: String,
    val port: Int,
)

/**
 * Pure text/label parser used by [PhonexaBridgeSetupAccessibilityService] to extract Wireless
 * Debugging IP/port/pairing code and recognize OEM Settings labels reliably across Android skins
 * (ColorOS/Realme UI, AOSP, OneUI, MIUI/HyperOS).
 */
object BridgeAutoSetupParser {
    private val endpointRegex = Regex("""\b((?:\d{1,3}\.){3}\d{1,3})\s*:\s*(\d{4,5})\b""")
    private val ipv4Regex = Regex("""\b((?:\d{1,3}\.){3}\d{1,3})\b""")
    private val standalonePortRegex = Regex("""^\s*(?:port\s*:?\s*|:)?(\d{4,5})\s*$""", RegexOption.IGNORE_CASE)
    private val sixDigitRegex = Regex("""(?<!\d)(\d{6})(?!\d)""")
    private val groupedSixDigitRegex = Regex("""(?<!\d)(\d{3})[\s\-]+(\d{3})(?!\d)""")
    private val spacedSingleDigitsRegex = Regex("""(?<!\d)(\d)\s+(\d)\s+(\d)\s+(\d)\s+(\d)\s+(\d)(?!\d)""")
    private val singleDigitRegex = Regex("""^\s*(\d)\s*$""")

    fun extractEndpoint(texts: List<String>, excludedPort: Int? = null): ExtractedEndpoint? {
        for (raw in texts) {
            findEndpointInString(raw, excludedPort)?.let { return it }
        }
        // Handle OEMs that split IPv4 and ":port" or "port" across consecutive sibling TextViews.
        for (i in texts.indices) {
            val ipMatch = ipv4Regex.find(texts[i]) ?: continue
            val host = ipMatch.groupValues[1]
            if (!isValidIpv4(host)) continue
            for (j in (i + 1)..minOf(i + 2, texts.lastIndex)) {
                val portMatch = standalonePortRegex.matchEntire(texts[j]) ?: continue
                val port = portMatch.groupValues[1].toIntOrNull() ?: continue
                if (port in 1024..65535 && port != excludedPort) {
                    return ExtractedEndpoint(host = host, port = port)
                }
            }
        }
        return null
    }

    private fun findEndpointInString(raw: String, excludedPort: Int? = null): ExtractedEndpoint? {
        for (m in endpointRegex.findAll(raw)) {
            val host = m.groupValues[1]
            val port = m.groupValues[2].toIntOrNull() ?: continue
            if (port in 1024..65535 && port != excludedPort && isValidIpv4(host)) {
                return ExtractedEndpoint(host = host, port = port)
            }
        }
        return null
    }

    fun extractPairingCodeOnly(texts: List<String>): String? {
        for (raw in texts) {
            val cleaned = ipv4Regex.replace(endpointRegex.replace(raw, " "), " ").trim()
            if (cleaned.isEmpty()) continue

            val grouped = groupedSixDigitRegex.find(cleaned)
            if (grouped != null) {
                return grouped.groupValues[1] + grouped.groupValues[2]
            }

            val direct = sixDigitRegex.find(cleaned)
            if (direct != null) {
                return direct.groupValues[1]
            }

            val spacedSingles = spacedSingleDigitsRegex.find(cleaned)
            if (spacedSingles != null) {
                return (1..6).joinToString("") { spacedSingles.groupValues[it] }
            }
        }

        // Handle OEM dialogs rendering 6 separate single-digit TextViews consecutively.
        var consecutiveDigits = StringBuilder()
        for (raw in texts) {
            val m = singleDigitRegex.matchEntire(raw)
            if (m != null) {
                consecutiveDigits.append(m.groupValues[1])
                if (consecutiveDigits.length == 6) {
                    return consecutiveDigits.toString()
                }
            } else if (raw.isNotBlank()) {
                consecutiveDigits = StringBuilder()
            }
        }
        return null
    }

    fun isPairingCodeDialog(texts: List<String>): Boolean {
        if (isDeveloperOptionsListScreen(texts)) return false
        return texts.any { raw ->
            val norm = normalize(raw)
            norm.contains("wi-fi pairing code") ||
                norm.contains("wifi pairing code") ||
                norm.contains("pair with device") ||
                (norm.contains("pairing code") && !norm.contains("pair device with pairing code"))
        }
    }

    fun extractPairingInfo(texts: List<String>, excludedPort: Int? = null): ExtractedPairingInfo? {
        val endpoint = extractEndpoint(texts, excludedPort) ?: return null
        val code = extractPairingCodeOnly(texts) ?: return null
        return ExtractedPairingInfo(code = code, host = endpoint.host, port = endpoint.port)
    }

    fun isDeveloperOptionsListScreen(texts: List<String>): Boolean {
        return texts.any { raw ->
            val norm = normalize(raw)
            norm == "developer options" ||
                norm == "usb debugging" ||
                norm == "stay awake" ||
                norm == "oem unlocking" ||
                norm == "take bug report" ||
                norm == "default usb configuration" ||
                norm == "running services" ||
                norm.startsWith("revoke usb debugging") ||
                norm.contains("verify apps over usb") ||
                norm.contains("disable adb authorization timeout")
        }
    }

    fun isWirelessDebuggingDetailScreen(texts: List<String>): Boolean {
        if (isDeveloperOptionsListScreen(texts)) return false
        return texts.any { raw ->
            val norm = normalize(raw)
            norm == "wireless debugging" ||
                norm == "use wireless debugging" ||
                norm.contains("pair device with pairing code") ||
                norm.contains("pair device with qr code") ||
                norm.contains("pair using qr code") ||
                norm.contains("ip address & port") ||
                norm.contains("ip address and port") ||
                norm.contains("paired devices") ||
                norm.contains("debug mode when wi-fi") ||
                norm.contains("debug mode when wifi") ||
                norm.contains("debug over wi-fi") ||
                norm.contains("debugging over wi-fi")
        }
    }

    fun isBuildNumberLabel(text: String): Boolean {
        val norm = normalize(text)
        return norm == "build number" ||
            norm == "version number" ||
            norm == "miui version" ||
            norm == "os version" ||
            norm == "hyperos version" ||
            norm.startsWith("build number") ||
            norm.startsWith("version number")
    }

    fun isVersionSubmenuLabel(text: String): Boolean {
        val norm = normalize(text)
        if (norm.contains("android version") || norm.contains("version number")) return false
        return norm == "version" ||
            norm == "software information" ||
            norm == "software info" ||
            norm == "version & baseband" ||
            norm == "baseband & kernel"
    }

    fun isWirelessDebuggingLabel(text: String): Boolean {
        return normalize(text) == "wireless debugging"
    }

    fun isPairWithCodeLabel(text: String): Boolean {
        val norm = normalize(text)
        if (norm.contains("qr")) return false
        return norm.contains("pair device with pairing code") ||
            (norm.contains("pair") && norm.contains("pairing code")) ||
            (norm.contains("pair") && norm.contains("code") && !norm.contains("wi-fi pairing code"))
    }

    fun isAllowWirelessDialog(texts: List<String>): Boolean {
        return texts.any { raw ->
            val norm = normalize(raw)
            norm.contains("allow wireless debugging") ||
                norm.contains("always allow on this network")
        }
    }

    fun isAllowButtonLabel(text: String): Boolean {
        val norm = normalize(text)
        return norm == "allow" || norm == "ok" || norm == "turn on" || norm == "enable"
    }

    fun isAlwaysAllowCheckboxLabel(text: String): Boolean {
        return normalize(text).contains("always allow")
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("""\s+"""), " ")

    private fun isValidIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val v = part.toIntOrNull() ?: return@all false
            v in 0..255
        }
    }
}
