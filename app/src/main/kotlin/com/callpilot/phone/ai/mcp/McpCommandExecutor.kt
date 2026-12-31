package com.callpilot.phone.ai.mcp

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiDictionaryEntry
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.JarvisAgentTools
import com.callpilot.phone.ai.OfflineVoiceManager
import com.callpilot.phone.ai.ScheduledAiCallReceiver
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.policy.CallPolicy
import com.callpilot.phone.ai.policy.CallPolicyStore
import com.callpilot.phone.ai.policy.OfflineVoiceConfig
import com.callpilot.phone.ai.policy.PolicyContactGroup
import com.callpilot.phone.ai.policy.PolicyEvaluator
import com.callpilot.phone.ai.policy.PolicyRoutingAction
import com.callpilot.phone.ai.policy.VoiceIdentity
import com.callpilot.phone.ai.stt.IndicConformerManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.extensions.safeExtractTelNumber
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getBlockedNumbers
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val IST_ZONE = "Asia/Kolkata"
private const val MAX_CONTACT_RESULTS = 50
private const val DEFAULT_CONTACT_LIMIT = 15
private const val DEFAULT_CALL_LIMIT = 10
private const val MAX_CALL_LIMIT = 40
private const val FALLBACK_CALL_CHANNEL_ID = "callpilot_mcp_call_fallback"
private const val FALLBACK_CALL_NOTIF_ID = 8842

data class DeviceContactEntry(
    val contactId: Long,
    val name: String,
    val phoneNumber: String,
    val starred: Boolean = false,
    val allNumbers: List<String> = listOf(phoneNumber).filter { it.isNotBlank() },
    val androidGroups: List<String> = emptyList(),
    val email: String = "",
    val company: String = "",
    val notes: String = "",
)

private val ALLOWED_CONTACT_FIELDS = setOf(
    "name",
    "phone_number",
    "all_numbers",
    "starred",
    "groups",
    "alias",
    "contact_id",
    "email",
    "company",
    "notes",
)
private val DEFAULT_CONTACT_FIELDS = listOf("name", "phone_number")

data class McpExecutionResult(
    val ok: Boolean,
    val data: JSONObject = JSONObject(),
    val error: String? = null,
    val skippedExpired: Boolean = false,
)

/**
 * Deterministic local executor for validated MCP commands delivered from the Cloudflare Worker.
 * Performs ZERO NLP/fuzzy parsing: only applies strictly typed payloads, enforces staleness &
 * idempotency guards, and reads back verified local phone state.
 */
object McpCommandExecutor {

    @Volatile
    internal var contactsOverrideProvider: ((Context) -> List<DeviceContactEntry>)? = null

    @Volatile
    internal var contactMutationOverride: ((action: String, args: JSONObject) -> McpExecutionResult?)? = null

    @Volatile
    internal var deviceCallLogOverrideProvider: ((Context) -> List<com.callpilot.phone.models.RecentCall>)? = null

    @Volatile
    internal var placeCallOverride: ((mode: String, recipient: String, number: String, objective: String) -> McpExecutionResult?)? = null

    @Volatile
    internal var blockedNumbersOverride: MutableSet<String>? = null

    fun execute(
        context: Context,
        tool: String,
        args: JSONObject,
        commandId: String? = null,
        expiresAtMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): McpExecutionResult {
        val appCtx = context.applicationContext ?: context
        if (expiresAtMs != null && expiresAtMs <= nowMs) {
            return McpExecutionResult(
                ok = true,
                data = JSONObject()
                    .put("skipped", true)
                    .put("reason", "Command expired at ${formatIsoIst(expiresAtMs)} before phone received it."),
                skippedExpired = true,
            )
        }
        val isWriteTool = isMutatingToolCall(tool, args)
        if (isWriteTool && McpCloudConfigStore.hasExecutedCommand(appCtx, commandId)) {
            return McpExecutionResult(
                ok = true,
                data = JSONObject().put("deduplicated", true).put("command_id", commandId),
            )
        }

        val result = dispatchTool(appCtx, tool, args, nowMs)
        if (result.ok && isWriteTool) {
            McpCloudConfigStore.markCommandExecuted(appCtx, commandId)
            runCatching { CallPilotWidgetUpdater.refreshAll(appCtx) }
        }
        return result
    }

    internal fun isMutatingToolCall(tool: String, args: JSONObject): Boolean = when (tool) {
        "get_status", "list_policies", "search_contacts", "list_contacts" -> false
        "get_call_history" -> args.optString("action", "ai_summaries") == "dismiss_attention"
        "manage_contact_groups", "manage_dictionary", "manage_speed_dial", "manage_scheduled_calls" ->
            args.optString("action", "list") != "list"
        else -> true
    }

    private fun dispatchTool(
        ctx: Context,
        tool: String,
        args: JSONObject,
        nowMs: Long,
    ): McpExecutionResult = when (tool) {
        "get_status" -> handleGetStatus(ctx, nowMs)
        "initialize_callpilot" -> handleInitialize(ctx, args)
        "list_policies" -> handleListPolicies(ctx)
        "upsert_policy" -> handleUpsertPolicy(ctx, args)
        "activate_policy" -> handleActivatePolicy(ctx, args)
        "delete_policy" -> handleDeletePolicy(ctx, args)
        "manage_contact_groups" -> handleContactGroups(ctx, args)
        "configure_voice_identity" -> handleVoiceIdentity(ctx, args)
        "configure_offline_voice" -> handleConfigureOfflineVoice(ctx, args)
        "manage_dictionary" -> handleDictionary(ctx, args)
        "search_contacts" -> handleSearchContacts(ctx, args)
        "list_contacts" -> handleListContacts(ctx, args)
        "manage_contact" -> handleManageContact(ctx, args)
        "manage_speed_dial" -> handleSpeedDial(ctx, args)
        "configure_call_shields" -> handleCallShields(ctx, args)
        "get_call_history" -> handleCallHistory(ctx, args)
        "manage_scheduled_calls" -> handleScheduledCalls(ctx, args, nowMs)
        "place_call_now" -> handlePlaceCallNow(ctx, args)
        else -> McpExecutionResult(ok = false, error = "Unsupported tool '$tool'.")
    }

    private fun handleGetStatus(ctx: Context, nowMs: Long): McpExecutionResult {
        val policyState = CallPolicyStore.ensureLoaded(ctx)
        val settings = AiSettingsStore.ensureLoaded(ctx)
        AiVaultStore.ensureLoaded(ctx)
        val bridgeState = PhonexaAdbBridgeManager.state.value
        val activePoliciesArr = JSONArray()
        policyState.policies.filter { PolicyEvaluator.isPolicyActiveNow(it, nowMs) }.forEach { p ->
            activePoliciesArr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("kind", p.kind.name)
                    .put("routing_action", p.routing.action.name)
                    .put("expires_at_ist", p.matcher.expiresAtMs?.let { formatIsoIst(it) } ?: JSONObject.NULL),
            )
        }
        val pendingSchedules = AiVaultStore.scheduledCalls.value.count { it.status == ScheduledCallStatus.PENDING }
        val unreadAttention = AiVaultStore.callRecords.value.count {
            it.direction != "self" && (it.needsAttention || it.callbackRequested) && !it.attentionDismissed
        }
        val data = JSONObject()
            .put("initialized", policyState.initialized)
            .put("global_ai_paused", policyState.globalAiPaused)
            .put("offline_busy_fallback_active", policyState.offlineBusyFallbackActive)
            .put("phone_now_ms", nowMs)
            .put("phone_now_ist", formatIsoIst(nowMs))
            .put("voice_identity", policyState.voiceIdentity.toJson())
            .put("groups_count", policyState.groups.size)
            .put("total_policies_count", policyState.policies.size)
            .put("active_policies", activePoliciesArr)
            .put("auto_answer_unknown_calls", ctx.config.jarvisAutoAnswerUnknownCalls)
            .put("silent_ai_calls", ctx.config.silentAiCallsByDefault)
            .put("gemini_key_configured", settings.geminiApiKey.isNotBlank())
            .put("call_bridge_health", bridgeState.health.name)
            .put("is_default_dialer", isDefaultDialer(ctx))
            .put("pending_scheduled_calls_count", pendingSchedules)
            .put("unread_attention_calls_count", unreadAttention)
            .put("offline_stt_hi_installed", IndicConformerManager.isInstalled(ctx))
            .put("offline_stt_en_installed", IndicConformerManager.isEnglishInstalled(ctx))
            .put(
                "offline_voice_cached_count",
                policyState.policies.count {
                    it.routing.action == PolicyRoutingAction.SCREEN_WITH_AI &&
                        OfflineVoiceManager.isCached(ctx, it, policyState.voiceIdentity)
                },
            )
        return McpExecutionResult(ok = true, data = data)
    }

    private fun handleInitialize(ctx: Context, args: JSONObject): McpExecutionResult {
        val identity = VoiceIdentity.fromJson(args.optJSONObject("voice_identity"))
        val groups = parseGroupsArray(args.optJSONArray("groups"))
        val policies = parsePoliciesArray(args.optJSONArray("policies"))
        val replaceExisting = args.optBoolean("replace_existing", true)

        val dictArr = args.optJSONArray("dictionary_words")
        if (dictArr != null && dictArr.length() > 0) {
            val entries = buildList {
                for (i in 0 until dictArr.length()) {
                    val w = dictArr.optString(i, "").trim()
                    if (w.isNotEmpty()) add(AiDictionaryEntry(w, "word"))
                }
            }
            AiSettingsStore.addDictionaryWords(ctx, entries)
            McpSyncEvents.notifyDictionaryChanged(ctx)
        }

        val updated = CallPolicyStore.initializeAtomic(
            context = ctx,
            voiceIdentity = identity,
            groups = groups,
            policies = policies,
            replaceExisting = replaceExisting,
        )
        OfflineVoiceManager.preRenderAllPoliciesAsync(ctx, updated)
        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("initialized", updated.initialized)
                .put("owner_name", updated.voiceIdentity.ownerName)
                .put("assistant_name", updated.voiceIdentity.assistantName)
                .put("groups_count", updated.groups.size)
                .put("policies_count", updated.policies.size),
        )
    }

    private fun handleListPolicies(ctx: Context): McpExecutionResult {
        val state = CallPolicyStore.ensureLoaded(ctx)
        val settings = AiSettingsStore.ensureLoaded(ctx)
        val dictArr = JSONArray()
        settings.dictionaryEntries.forEach { dictArr.put(it.word) }
        val cachedMap = JSONObject()
        state.policies.forEach { p ->
            cachedMap.put(p.id, OfflineVoiceManager.isCached(ctx, p, state.voiceIdentity))
        }
        val data = state.toJson()
            .put("dictionary_words", dictArr)
            .put("offline_stt_hi_installed", IndicConformerManager.isInstalled(ctx))
            .put("offline_stt_en_installed", IndicConformerManager.isEnglishInstalled(ctx))
            .put("offline_audio_cached_by_policy", cachedMap)
        return McpExecutionResult(ok = true, data = data)
    }

    private fun handleUpsertPolicy(ctx: Context, args: JSONObject): McpExecutionResult {
        val obj = args.optJSONObject("policy")
            ?: return McpExecutionResult(ok = false, error = "Missing policy payload.")
        val policy = CallPolicy.fromJson(obj)
        if (policy.id.isBlank() || policy.name.isBlank()) {
            return McpExecutionResult(ok = false, error = "Policy id and name must be non-empty.")
        }
        val updated = CallPolicyStore.upsertPolicy(ctx, policy)
        val saved = updated.policies.firstOrNull { it.id == policy.id }
        if (saved != null && saved.routing.action == PolicyRoutingAction.SCREEN_WITH_AI) {
            OfflineVoiceManager.preRenderPolicyAsync(ctx, saved, updated.voiceIdentity)
        }
        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("policy", saved?.toJson() ?: policy.toJson())
                .put("total_policies_count", updated.policies.size),
        )
    }

    private fun handleActivatePolicy(ctx: Context, args: JSONObject): McpExecutionResult {
        val policyId = if (args.isNull("policy_id")) null else args.optString("policy_id", "").trim().ifEmpty { null }
        val active = args.optBoolean("active", true)
        val expiresAtMs = if (args.isNull("expires_at_ms") || !args.has("expires_at_ms")) {
            null
        } else {
            args.optLong("expires_at_ms", 0L).takeIf { it > 0L }
        }
        val deactivateOthers = args.optBoolean("deactivate_other_modes", true)
        val globalPaused = if (args.isNull("global_ai_paused") || !args.has("global_ai_paused")) {
            null
        } else {
            args.optBoolean("global_ai_paused")
        }

        if (policyId != null && CallPolicyStore.ensureLoaded(ctx).policies.none { it.id == policyId }) {
            return McpExecutionResult(
                ok = false,
                error = "Policy '$policyId' not found on phone. Call list_policies first.",
            )
        }

        val updated = CallPolicyStore.activatePolicy(
            context = ctx,
            policyId = policyId,
            active = active,
            expiresAtMs = expiresAtMs,
            deactivateOtherModes = deactivateOthers,
            globalAiPaused = globalPaused,
        )
        val target = policyId?.let { id -> updated.policies.firstOrNull { it.id == id } }
        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("global_ai_paused", updated.globalAiPaused)
                .put("policy_id", policyId ?: JSONObject.NULL)
                .put("active", target?.active ?: JSONObject.NULL)
                .put("expires_at_ist", target?.matcher?.expiresAtMs?.let { formatIsoIst(it) } ?: JSONObject.NULL),
        )
    }

    private fun handleDeletePolicy(ctx: Context, args: JSONObject): McpExecutionResult {
        val policyId = args.optString("policy_id", "").trim()
        if (policyId.isEmpty()) return McpExecutionResult(ok = false, error = "policy_id is required.")
        val updated = CallPolicyStore.deletePolicy(ctx, policyId)
        return McpExecutionResult(
            ok = true,
            data = JSONObject().put("deleted_policy_id", policyId).put("remaining_policies", updated.policies.size),
        )
    }

    private fun handleContactGroups(ctx: Context, args: JSONObject): McpExecutionResult {
        val action = args.optString("action", "list")
        var upsertedGroup: PolicyContactGroup? = null
        val state = when (action) {
            "upsert" -> {
                val obj = args.optJSONObject("group")
                    ?: return McpExecutionResult(ok = false, error = "group object required.")
                val group = PolicyContactGroup.fromJson(obj)
                if (group.id.isEmpty() || group.name.isEmpty()) {
                    return McpExecutionResult(ok = false, error = "Group id and name are required.")
                }
                upsertedGroup = group
                CallPolicyStore.upsertGroup(ctx, group)
            }
            "delete" -> {
                val gid = args.optString("group_id", "").trim()
                if (gid.isEmpty()) return McpExecutionResult(ok = false, error = "group_id required.")
                CallPolicyStore.deleteGroup(ctx, gid)
            }
            else -> CallPolicyStore.ensureLoaded(ctx)
        }
        val arr = JSONArray()
        state.groups.forEach { arr.put(it.toJson()) }
        val resp = JSONObject().put("groups", arr)
        upsertedGroup?.let { g ->
            val contacts = loadDeviceContactsSafe(ctx)
            val matched = contacts.filter { c ->
                PolicyEvaluator.matchesGroup(g, CallPolicyStore.normalizeLast10(c.phoneNumber), c.name)
            }
            resp.put("matched_contacts_count", matched.size)
            resp.put("matched_contacts_preview", JSONArray(matched.take(12).map { "${it.name} (${it.phoneNumber})" }))
        }
        return McpExecutionResult(ok = true, data = resp)
    }

    private fun handleVoiceIdentity(ctx: Context, args: JSONObject): McpExecutionResult {
        val obj = args.optJSONObject("voice_identity")
            ?: return McpExecutionResult(ok = false, error = "voice_identity required.")
        val updated = CallPolicyStore.updateVoiceIdentity(ctx, VoiceIdentity.fromJson(obj))
        OfflineVoiceManager.preRenderAllPoliciesAsync(ctx, updated)
        return McpExecutionResult(ok = true, data = JSONObject().put("voice_identity", updated.voiceIdentity.toJson()))
    }

    private fun handleConfigureOfflineVoice(ctx: Context, args: JSONObject): McpExecutionResult {
        val policyId = if (args.isNull("policy_id")) null else args.optString("policy_id", "").trim().ifEmpty { null }
        val cfgObj = args.optJSONObject("offline_voice")
            ?: return McpExecutionResult(ok = false, error = "offline_voice object is required.")
        val cfg = OfflineVoiceConfig.fromJson(cfgObj)
            ?: return McpExecutionResult(ok = false, error = "Invalid offline_voice payload.")
        val current = CallPolicyStore.ensureLoaded(ctx)
        if (policyId != null && current.policies.none { it.id == policyId }) {
            return McpExecutionResult(
                ok = false,
                error = "Policy '$policyId' not found on phone. Call list_policies first.",
            )
        }
        val updated = CallPolicyStore.updateOfflineVoice(ctx, policyId, cfg)
        val targetPolicy = policyId?.let { id -> updated.policies.firstOrNull { it.id == id } }
        val resolved = OfflineVoiceManager.resolveEffectiveConfig(targetPolicy, updated.voiceIdentity)

        val renderResult = if (cfg.enabled) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(10_000L) {
                        OfflineVoiceManager.preRenderPolicy(ctx, targetPolicy, updated.voiceIdentity, forceRegenerate = true)
                    }
                }
            }.getOrNull() ?: run {
                OfflineVoiceManager.preRenderPolicyAsync(ctx, targetPolicy, updated.voiceIdentity)
                null
            }
        } else {
            null
        }

        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("policy_id", policyId ?: JSONObject.NULL)
                .put("offline_voice", cfg.toJson())
                .put("resolved_hindi_text", resolved.hindiText)
                .put("resolved_english_text", resolved.englishText)
                .put("audio_cached", renderResult?.cached ?: OfflineVoiceManager.isCached(ctx, targetPolicy, updated.voiceIdentity))
                .put("audio_duration_sec", renderResult?.durationSec ?: (OfflineVoiceManager.cachedDurationSec(ctx, targetPolicy, updated.voiceIdentity) ?: 0.0))
                .put("audio_source", renderResult?.sourceLabel ?: "rendering_in_background")
                .put("offline_stt_hi_installed", IndicConformerManager.isInstalled(ctx))
                .put("offline_stt_en_installed", IndicConformerManager.isEnglishInstalled(ctx)),
        )
    }

    private fun handleDictionary(ctx: Context, args: JSONObject): McpExecutionResult {
        val action = args.optString("action", "list")
        val wordsArr = args.optJSONArray("words")
        if (action == "add" && wordsArr != null) {
            val entries = buildList {
                for (i in 0 until wordsArr.length()) {
                    val w = wordsArr.optString(i, "").trim()
                    if (w.isNotEmpty()) add(AiDictionaryEntry(w, "word"))
                }
            }
            AiSettingsStore.addDictionaryWords(ctx, entries)
            if (entries.isNotEmpty()) McpSyncEvents.notifyDictionaryChanged(ctx)
        } else if (action == "remove" && wordsArr != null) {
            var removedAny = false
            for (i in 0 until wordsArr.length()) {
                val w = wordsArr.optString(i, "").trim()
                if (w.isNotEmpty()) {
                    AiSettingsStore.removeDictionaryWord(ctx, w)
                    removedAny = true
                }
            }
            if (removedAny) McpSyncEvents.notifyDictionaryChanged(ctx)
        }
        val snap = AiSettingsStore.ensureLoaded(ctx)
        val outArr = JSONArray()
        snap.dictionaryEntries.forEach { outArr.put(it.word) }
        return McpExecutionResult(ok = true, data = JSONObject().put("words", outArr))
    }

    private fun handleSearchContacts(ctx: Context, args: JSONObject): McpExecutionResult {
        val query = args.optString("query", "").trim()
        val limit = args.optInt("limit", DEFAULT_CONTACT_LIMIT).coerceIn(1, MAX_CONTACT_RESULTS)
        AiVaultStore.ensureLoaded(ctx)
        val policyState = CallPolicyStore.ensureLoaded(ctx)
        val contacts = loadDeviceContactsSafe(ctx)
        val aliases = AiVaultStore.contactAliases.value
        val results = JSONArray()

        val matchedAliases = aliases.filter { a ->
            query.isEmpty() ||
                a.alias.contains(query, ignoreCase = true) ||
                a.contactName.contains(query, ignoreCase = true) ||
                a.phoneNumber.contains(query, ignoreCase = true)
        }

        val qLower = query.lowercase()
        val qDigits = CallPolicyStore.normalizeLast10(query)
        val matchedContacts = contacts.filter { c ->
            if (query.isEmpty()) {
                true
            } else {
                c.name.lowercase().contains(qLower) ||
                    (qDigits.length >= 3 && CallPolicyStore.normalizeLast10(c.phoneNumber).contains(qDigits))
            }
        }.sortedWith(compareByDescending<DeviceContactEntry> { it.starred }
            .thenBy { it.name.lowercase() })
            .take(limit)

        matchedContacts.forEach { c ->
            val digits = CallPolicyStore.normalizeLast10(c.phoneNumber)
            val groupNames = policyState.groups
                .filter { g -> PolicyEvaluator.matchesGroup(g, digits, c.name) }
                .map { it.name }
            results.put(
                JSONObject()
                    .put("name", c.name)
                    .put("phone_number", c.phoneNumber)
                    .put("starred", c.starred)
                    .put("groups", JSONArray(groupNames)),
            )
        }

        val aliasArr = JSONArray()
        matchedAliases.take(limit).forEach { a ->
            aliasArr.put(
                JSONObject()
                    .put("alias", a.alias)
                    .put("contact_name", a.contactName)
                    .put("phone_number", a.phoneNumber),
            )
        }

        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("contacts", results)
                .put("aliases", aliasArr)
                .put("total_device_contacts", contacts.size),
        )
    }

    private fun handleListContacts(ctx: Context, args: JSONObject): McpExecutionResult {
        val rawFields = args.optJSONArray("fields")
        val fields = buildList {
            if (rawFields != null) {
                for (i in 0 until rawFields.length()) {
                    val f = rawFields.optString(i, "").trim().lowercase()
                    if (f in ALLOWED_CONTACT_FIELDS && !contains(f)) add(f)
                }
            }
        }.ifEmpty { DEFAULT_CONTACT_FIELDS }
        val fieldSet = fields.toSet()

        val starredOnly = args.optBoolean("starred_only", false)
        val groupFilter = args.optString("group_id", "").trim()
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val limit = if (args.has("limit") && !args.isNull("limit")) {
            args.optInt("limit", 0).takeIf { it > 0 }
        } else {
            null
        }

        val needGroups = "groups" in fieldSet || groupFilter.isNotEmpty()
        val policyState = if (needGroups) CallPolicyStore.ensureLoaded(ctx) else null
        val aliasByDigits = if ("alias" in fieldSet) {
            AiVaultStore.ensureLoaded(ctx)
            AiVaultStore.contactAliases.value
                .associateBy { CallPolicyStore.normalizeLast10(it.phoneNumber) }
                .mapValues { it.value.alias }
        } else {
            emptyMap()
        }

        val allContacts = loadDeviceContactsSafe(ctx, requestedFields = fieldSet)
        val targetMcpGroup = if (groupFilter.isNotEmpty() && policyState != null) {
            policyState.groups.firstOrNull {
                it.id.equals(groupFilter, ignoreCase = true) ||
                    it.name.equals(groupFilter, ignoreCase = true)
            }
        } else {
            null
        }

        fun resolveGroupsFor(c: DeviceContactEntry): List<String> {
            val out = LinkedHashSet<String>()
            val digitsList = (c.allNumbers.ifEmpty { listOf(c.phoneNumber) })
                .map { CallPolicyStore.normalizeLast10(it) }
                .filter { it.isNotEmpty() }
            c.androidGroups.forEach { if (it.isNotBlank()) out.add(it) }
            policyState?.groups?.forEach { g ->
                val matches = if (digitsList.isEmpty()) {
                    PolicyEvaluator.matchesGroup(g, "", c.name)
                } else {
                    digitsList.any { d -> PolicyEvaluator.matchesGroup(g, d, c.name) }
                }
                if (matches) out.add(g.name)
            }
            return out.toList()
        }

        val filtered = allContacts
            .asSequence()
            .filter { !starredOnly || it.starred }
            .filter { c ->
                if (groupFilter.isEmpty()) {
                    true
                } else if (targetMcpGroup != null) {
                    val digitsList = (c.allNumbers.ifEmpty { listOf(c.phoneNumber) })
                        .map { CallPolicyStore.normalizeLast10(it) }
                        .filter { it.isNotEmpty() }
                    val mcpHit = if (digitsList.isEmpty()) {
                        PolicyEvaluator.matchesGroup(targetMcpGroup, "", c.name)
                    } else {
                        digitsList.any { d -> PolicyEvaluator.matchesGroup(targetMcpGroup, d, c.name) }
                    }
                    mcpHit || c.androidGroups.any {
                        it.equals(groupFilter, ignoreCase = true) || it.equals(targetMcpGroup.name, ignoreCase = true)
                    }
                } else {
                    c.androidGroups.any { it.equals(groupFilter, ignoreCase = true) }
                }
            }
            .sortedWith(compareByDescending<DeviceContactEntry> { it.starred }.thenBy { it.name.lowercase() })
            .toList()

        val sliced = when {
            offset >= filtered.size -> emptyList()
            limit == null -> filtered.subList(offset, filtered.size)
            else -> filtered.subList(offset, (offset + limit).coerceAtMost(filtered.size))
        }

        val outArr = JSONArray()
        sliced.forEach { c ->
            val obj = JSONObject()
            val primaryDigits = CallPolicyStore.normalizeLast10(c.phoneNumber)
            val resolvedGroups = if ("groups" in fieldSet) resolveGroupsFor(c) else emptyList()
            fields.forEach { f ->
                when (f) {
                    "name" -> obj.put("name", c.name)
                    "phone_number" -> obj.put("phone_number", c.phoneNumber)
                    "all_numbers" -> obj.put("all_numbers", JSONArray(c.allNumbers.ifEmpty { listOfNotNull(c.phoneNumber.takeIf { it.isNotBlank() }) }))
                    "starred" -> obj.put("starred", c.starred)
                    "groups" -> obj.put("groups", JSONArray(resolvedGroups))
                    "alias" -> obj.put("alias", aliasByDigits[primaryDigits] ?: JSONObject.NULL)
                    "contact_id" -> obj.put("contact_id", c.contactId)
                    "email" -> obj.put("email", c.email)
                    "company" -> obj.put("company", c.company)
                    "notes" -> obj.put("notes", c.notes)
                }
            }
            outArr.put(obj)
        }

        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("total_contacts", filtered.size)
                .put("returned_count", sliced.size)
                .put("offset", offset)
                .put("has_more", offset + sliced.size < filtered.size)
                .put("fields", JSONArray(fields))
                .put("contacts", outArr),
        )
    }

    private fun handleManageContact(ctx: Context, args: JSONObject): McpExecutionResult {
        return when (val action = args.optString("action", "")) {
            "set_alias" -> {
                val alias = args.optString("alias", "").trim()
                val phone = args.optString("phone_number", "").trim()
                val name = args.optString("name", "").trim().ifEmpty { phone }
                val saved = AiVaultStore.upsertContactAlias(ctx, alias, name, phone, args.optString("notes", ""))
                McpExecutionResult(
                    ok = true,
                    data = JSONObject().put("alias", saved.alias).put("contact_name", saved.contactName)
                        .put("phone_number", saved.phoneNumber),
                )
            }
            "delete_alias" -> {
                val alias = args.optString("alias", "").trim()
                val match = AiVaultStore.contactAliases.value.firstOrNull { it.alias.equals(alias, ignoreCase = true) }
                if (match != null) AiVaultStore.deleteContactAlias(ctx, match.id)
                McpExecutionResult(ok = true, data = JSONObject().put("deleted", match != null))
            }
            "set_starred" -> {
                contactMutationOverride?.invoke("set_starred", args)?.let {
                    if (it.ok) McpSyncEvents.notifyContactsChanged(ctx)
                    return it
                }
                val phone = args.optString("phone_number", "").trim()
                val starred = args.optBoolean("starred", true)
                val targetDigits = CallPolicyStore.normalizeLast10(phone)
                val contact = loadDeviceContactsSafe(ctx).firstOrNull {
                    CallPolicyStore.normalizeLast10(it.phoneNumber) == targetDigits
                } ?: return McpExecutionResult(ok = false, error = "Contact not found for number $phone.")
                val ok = JarvisAgentTools.setContactStarredNow(ctx, contact.contactId, starred)
                if (ok) McpSyncEvents.notifyContactsChanged(ctx, contact.contactId)
                McpExecutionResult(ok = ok, data = JSONObject().put("starred", starred), error = if (ok) null else "WRITE_CONTACTS permission denied.")
            }
            "create_or_update" -> {
                contactMutationOverride?.invoke("create_or_update", args)?.let {
                    if (it.ok) McpSyncEvents.notifyContactsChanged(ctx)
                    return it
                }
                createOrUpdateContact(
                    ctx,
                    args.optString("name", "").trim(),
                    args.optString("phone_number", "").trim(),
                )
            }
            else -> McpExecutionResult(ok = false, error = "Unknown contact action '$action'.")
        }
    }

    private fun createOrUpdateContact(ctx: Context, name: String, phone: String): McpExecutionResult {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            return McpExecutionResult(ok = false, error = "WRITE_CONTACTS permission not granted on phone.")
        }
        val targetDigits = CallPolicyStore.normalizeLast10(phone)
        val existing = if (targetDigits.isNotEmpty()) {
            loadDeviceContactsSafe(ctx).firstOrNull { c ->
                c.contactId > 0L && (
                    CallPolicyStore.normalizeLast10(c.phoneNumber) == targetDigits ||
                        c.allNumbers.any { CallPolicyStore.normalizeLast10(it) == targetDigits }
                    )
            }
        } else {
            null
        }
        if (existing != null && name.isNotBlank()) {
            return runCatching {
                val ops = arrayListOf<ContentProviderOperation>()
                var updatedAny = false
                ctx.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(ContactsContract.Data._ID),
                    "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(
                        existing.contactId.toString(),
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                    ),
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        updatedAny = true
                        val dataId = cursor.getLong(0)
                        ops.add(
                            ContentProviderOperation.newUpdate(
                                android.content.ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId),
                            )
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, name)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, "")
                                .build(),
                        )
                    }
                }
                if (!updatedAny) {
                    var rawId = -1L
                    ctx.contentResolver.query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        arrayOf(ContactsContract.RawContacts._ID),
                        "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                        arrayOf(existing.contactId.toString()),
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) rawId = cursor.getLong(0)
                    }
                    if (rawId > 0L) {
                        ops.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                                .withValue(
                                    ContactsContract.Data.MIMETYPE,
                                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                                )
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, name)
                                .build(),
                        )
                    }
                }
                if (ops.isNotEmpty()) {
                    ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                }
                McpSyncEvents.notifyContactsChanged(ctx, existing.contactId)
                McpExecutionResult(
                    ok = true,
                    data = JSONObject()
                        .put("name", name)
                        .put("phone_number", phone)
                        .put("updated_existing", true)
                        .put("contact_id", existing.contactId),
                )
            }.getOrElse { e ->
                McpExecutionResult(ok = false, error = e.message ?: "Failed to update contact.")
            }
        }
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                )
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                )
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                .withValue(
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
                )
                .build(),
        )
        return runCatching {
            ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            McpSyncEvents.notifyContactsChanged(ctx)
            McpExecutionResult(
                ok = true,
                data = JSONObject()
                    .put("name", name)
                    .put("phone_number", phone)
                    .put("updated_existing", false),
            )
        }.getOrElse { e ->
            McpExecutionResult(ok = false, error = e.message ?: "Failed to insert contact.")
        }
    }

    private fun handleSpeedDial(ctx: Context, args: JSONObject): McpExecutionResult {
        val action = args.optString("action", "list")
        if (action == "set") {
            val slot = args.optInt("slot", 0)
            val phone = args.optString("phone_number", "").trim()
            val name = args.optString("name", "").trim().ifEmpty { phone }
            JarvisAgentTools.setSpeedDialSlot(ctx, slot, name, phone)
            McpSyncEvents.notifySpeedDialChanged()
        } else if (action == "clear") {
            JarvisAgentTools.setSpeedDialSlot(ctx, args.optInt("slot", 0), "", "")
            McpSyncEvents.notifySpeedDialChanged()
        }
        val slots = JSONArray()
        ctx.config.getSpeedDialValues().filter { it.id in 2..9 }.forEach { sd ->
            slots.put(JSONObject().put("slot", sd.id).put("name", sd.displayName).put("phone_number", sd.number))
        }
        return McpExecutionResult(ok = true, data = JSONObject().put("slots", slots))
    }

    private fun handleCallShields(ctx: Context, args: JSONObject): McpExecutionResult {
        if (args.has("silent_ai_calls") && !args.isNull("silent_ai_calls")) {
            ctx.config.silentAiCallsByDefault = args.optBoolean("silent_ai_calls")
        }
        if (args.has("auto_answer_unknown_calls") && !args.isNull("auto_answer_unknown_calls")) {
            val enabled = args.optBoolean("auto_answer_unknown_calls")
            ctx.config.jarvisAutoAnswerUnknownCalls = enabled
            if (enabled && ctx.baseConfig.blockUnknownNumbers) {
                ctx.baseConfig.blockUnknownNumbers = false
            }
        }
        if (args.has("block_140_telemarketers") && !args.isNull("block_140_telemarketers")) {
            ctx.config.block140Telemarketers = args.optBoolean("block_140_telemarketers")
        }
        if (args.has("block_unknown_numbers") && !args.isNull("block_unknown_numbers")) {
            val blockUnknown = args.optBoolean("block_unknown_numbers")
            ctx.baseConfig.blockUnknownNumbers = blockUnknown
            if (blockUnknown) ctx.config.jarvisAutoAnswerUnknownCalls = false
        }
        if (args.has("block_hidden_numbers") && !args.isNull("block_hidden_numbers")) {
            ctx.baseConfig.blockHiddenNumbers = args.optBoolean("block_hidden_numbers")
        }

        val blockAction = args.optString("block_action", "none")
        val phone = args.optString("phone_number", "").trim()
        val blockedOverride = blockedNumbersOverride
        if (blockedOverride != null) {
            if (blockAction == "block" && phone.isNotEmpty()) blockedOverride.add(phone)
            if (blockAction == "unblock" && phone.isNotEmpty()) {
                val norm = CallPolicyStore.normalizeLast10(phone)
                blockedOverride.removeAll { it == phone || CallPolicyStore.normalizeLast10(it) == norm }
            }
        } else {
            if (blockAction == "block" && phone.isNotEmpty()) {
                JarvisAgentTools.blockNumberNow(ctx, phone)
            } else if (blockAction == "unblock" && phone.isNotEmpty()) {
                JarvisAgentTools.unblockNumberNow(ctx, phone)
            }
        }

        val blockedArr = JSONArray()
        if (blockAction != "none") {
            if (blockedOverride != null) {
                blockedOverride.forEach { blockedArr.put(it) }
            } else {
                runCatching { ctx.getBlockedNumbers() }.getOrDefault(emptyList()).forEach { bn ->
                    blockedArr.put(bn.number)
                }
            }
        }
        McpSyncEvents.notifyShieldsChanged(ctx, invalidateCallLog = blockAction != "none")
        return McpExecutionResult(
            ok = true,
            data = JSONObject()
                .put("silent_ai_calls", ctx.config.silentAiCallsByDefault)
                .put("auto_answer_unknown_calls", ctx.config.jarvisAutoAnswerUnknownCalls)
                .put("block_140_telemarketers", ctx.config.block140Telemarketers)
                .put("block_unknown_numbers", ctx.baseConfig.blockUnknownNumbers)
                .put("block_hidden_numbers", ctx.baseConfig.blockHiddenNumbers)
                .put("blocked_numbers", blockedArr),
        )
    }

    private fun handleCallHistory(ctx: Context, args: JSONObject): McpExecutionResult {
        AiVaultStore.ensureLoaded(ctx)
        val action = args.optString("action", "ai_summaries")
        val limit = args.optInt("limit", DEFAULT_CALL_LIMIT).coerceIn(1, MAX_CALL_LIMIT)
        return when (action) {
            "dismiss_attention" -> {
                val id = args.optLong("ai_call_id", -1L)
                AiVaultStore.dismissCallAttention(ctx, id)
                McpExecutionResult(ok = true, data = JSONObject().put("dismissed_call_id", id))
            }
            "ai_transcript" -> {
                val id = args.optLong("ai_call_id", -1L)
                val rec = AiVaultStore.callRecords.value.firstOrNull { it.id == id && it.direction != "self" }
                    ?: return McpExecutionResult(ok = false, error = "AI call record $id not found.")
                val lines = JSONArray()
                rec.transcript.forEach { t ->
                    lines.put(JSONObject().put("speaker", t.speaker.name).put("text", t.text))
                }
                McpExecutionResult(
                    ok = true,
                    data = JSONObject()
                        .put("id", rec.id)
                        .put("caller_name", rec.callerName)
                        .put("phone_number", rec.phoneNumber)
                        .put("short_summary", rec.shortSummary)
                        .put("saved_notes", JSONArray(rec.savedNotesSummary))
                        .put("transcript", lines),
                )
            }
            "device_call_log" -> {
                val typeFilter = args.optString("call_type", "all").lowercase()
                val query = args.optString("query", "").trim().lowercase()
                val recents = deviceCallLogOverrideProvider?.invoke(ctx)
                    ?: JarvisAgentTools.getDeviceRecentCalls(ctx, emptyList(), limit = limit * 2)
                val filtered = recents.filter { r ->
                    val typeOk = when (typeFilter) {
                        "missed" -> r.type == android.provider.CallLog.Calls.MISSED_TYPE
                        "incoming" -> r.type == android.provider.CallLog.Calls.INCOMING_TYPE
                        "outgoing" -> r.type == android.provider.CallLog.Calls.OUTGOING_TYPE
                        else -> true
                    }
                    val qOk = query.isEmpty() ||
                        r.name.lowercase().contains(query) ||
                        r.phoneNumber.lowercase().contains(query)
                    typeOk && qOk
                }.take(limit)
                val arr = JSONArray()
                filtered.forEach { r ->
                    arr.put(
                        JSONObject()
                            .put("name", r.name)
                            .put("phone_number", r.phoneNumber)
                            .put("type", r.type)
                            .put("duration_sec", r.duration)
                            .put("started_at_ist", formatIsoIst(r.startTS)),
                    )
                }
                McpExecutionResult(ok = true, data = JSONObject().put("calls", arr))
            }
            else -> {
                val onlyAttn = args.optBoolean("only_needs_attention", false)
                val arr = JSONArray()
                AiVaultStore.callRecords.value
                    .filter { it.direction != "self" }
                    .filter { !onlyAttn || ((it.needsAttention && !it.attentionDismissed) || it.callbackRequested) }
                    .take(limit)
                    .forEach { rec ->
                        arr.put(
                            JSONObject()
                                .put("id", rec.id)
                                .put("caller_name", rec.callerName)
                                .put("phone_number", rec.phoneNumber)
                                .put("direction", rec.direction)
                                .put("duration_sec", rec.durationSec)
                                .put("mode_label", rec.modeLabel)
                                .put("short_summary", rec.shortSummary)
                                .put("needs_attention", rec.needsAttention && !rec.attentionDismissed)
                                .put("callback_requested", rec.callbackRequested)
                                .put("saved_notes", JSONArray(rec.savedNotesSummary))
                                .put("started_at_ist", formatIsoIst(rec.startedAtMs)),
                        )
                    }
                McpExecutionResult(ok = true, data = JSONObject().put("calls", arr))
            }
        }
    }

    private fun handleScheduledCalls(ctx: Context, args: JSONObject, nowMs: Long): McpExecutionResult {
        AiVaultStore.ensureLoaded(ctx)
        when (val action = args.optString("action", "list")) {
            "schedule" -> {
                val phone = args.optString("phone_number", "").trim()
                val objective = args.optString("objective", "").trim()
                val scheduledAtMs = args.optLong("scheduled_at_ms", 0L)
                if (scheduledAtMs <= nowMs) {
                    return McpExecutionResult(ok = false, error = "Scheduled time is already in the past.")
                }
                val created = AiVaultStore.addScheduledCall(
                    context = ctx,
                    recipientName = args.optString("recipient_name", "").trim().ifEmpty { phone },
                    phoneNumber = phone,
                    objective = objective,
                    scheduledAtMs = scheduledAtMs,
                    preset = AssistantMode.BUSY,
                )
                ScheduledAiCallScheduler.schedule(ctx, created)
                return McpExecutionResult(
                    ok = true,
                    data = JSONObject()
                        .put("schedule_id", created.id)
                        .put("recipient_name", created.recipientName)
                        .put("phone_number", created.phoneNumber)
                        .put("scheduled_at_ist", formatIsoIst(created.scheduledAtMs)),
                )
            }
            "cancel" -> {
                val id = args.optLong("schedule_id", -1L)
                ScheduledAiCallScheduler.cancel(ctx, id)
                AiVaultStore.deleteScheduledCall(ctx, id)
                return McpExecutionResult(ok = true, data = JSONObject().put("cancelled_schedule_id", id))
            }
            "trigger_now" -> {
                val id = args.optLong("schedule_id", -1L)
                val ok = ScheduledAiCallReceiver.triggerScheduledCall(ctx, id)
                return McpExecutionResult(
                    ok = ok,
                    data = JSONObject().put("triggered_schedule_id", id),
                    error = if (ok) null else "Could not trigger schedule $id.",
                )
            }
            else -> {
                val arr = JSONArray()
                AiVaultStore.scheduledCalls.value.forEach { s ->
                    arr.put(
                        JSONObject()
                            .put("schedule_id", s.id)
                            .put("recipient_name", s.recipientName)
                            .put("phone_number", s.phoneNumber)
                            .put("objective", s.objective)
                            .put("status", s.status.name)
                            .put("scheduled_at_ist", formatIsoIst(s.scheduledAtMs)),
                    )
                }
                return McpExecutionResult(ok = true, data = JSONObject().put("scheduled_calls", arr))
            }
        }
    }

    /**
     * Places an immediate call through Android TelecomManager.placeCall() so Android binds CallService
     * (InCallService) before starting phoneCall FGS — compliant with Android 15/16 BAL & FGS rules.
     * Source: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
     */
    @SuppressLint("MissingPermission")
    private fun handlePlaceCallNow(ctx: Context, args: JSONObject): McpExecutionResult {
        val mode = args.optString("mode", "ai")
        val recipient = args.optString("recipient_name", "").trim()
        val cleanNum = safeExtractTelNumber(args.optString("phone_number", ""))
        val objective = args.optString("objective", "").trim()
        if (cleanNum.isBlank()) {
            return McpExecutionResult(ok = false, error = "Invalid phone_number.")
        }
        placeCallOverride?.invoke(mode, recipient.ifEmpty { cleanNum }, cleanNum, objective)?.let { return it }
        val hasCallPerm = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCallPerm || !isDefaultDialer(ctx)) {
            postTapToCallFallbackNotification(ctx, recipient.ifEmpty { cleanNum }, cleanNum)
            return McpExecutionResult(
                ok = false,
                error = "CallPilot needs CALL_PHONE permission and Default Dialer role; posted tap-to-call notification on phone.",
            )
        }
        if (mode == "ai") {
            val armed = AiCallSessionManager.armOutboundAiCall(
                context = ctx,
                phoneNumber = cleanNum,
                recipientName = recipient.ifEmpty { cleanNum },
                objective = objective,
                preset = AssistantMode.BUSY,
            )
            if (!armed) {
                return McpExecutionResult(
                    ok = false,
                    error = "Could not arm AI outbound call (ensure Gemini API key is configured in CallPilot).",
                )
            }
        }
        return runCatching {
            val tm = ctx.getSystemService(TelecomManager::class.java)
                ?: error("TelecomManager unavailable")
            val extras = Bundle().apply {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    val handle = runCatching {
                        tm.getDefaultOutgoingPhoneAccount("tel") ?: tm.callCapablePhoneAccounts.firstOrNull()
                    }.getOrNull()
                    if (handle != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
                putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
            }
            tm.placeCall(Uri.fromParts("tel", cleanNum, null), extras)
            McpExecutionResult(
                ok = true,
                data = JSONObject()
                    .put("dialing", true)
                    .put("mode", mode)
                    .put("recipient_name", recipient.ifEmpty { cleanNum })
                    .put("phone_number", cleanNum),
            )
        }.getOrElse { err ->
            if (mode == "ai") AiCallSessionManager.stopCallSession(ctx)
            postTapToCallFallbackNotification(ctx, recipient.ifEmpty { cleanNum }, cleanNum)
            McpExecutionResult(
                ok = false,
                error = "Background call blocked (${err.message}); posted tap-to-call notification on phone.",
            )
        }
    }

    private fun postTapToCallFallbackNotification(ctx: Context, label: String, number: String) {
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        FALLBACK_CALL_CHANNEL_ID,
                        "AI Call Actions",
                        NotificationManager.IMPORTANCE_HIGH,
                    ),
                )
            }
            val intent = Intent(ctx, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_DIAL_NUMBER, number)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                ctx,
                FALLBACK_CALL_NOTIF_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(ctx, FALLBACK_CALL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_phone_vector)
                .setContentTitle("Tap to call $label")
                .setContentText("Dial $number")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(FALLBACK_CALL_NOTIF_ID, notif)
        }
    }

    private fun loadDeviceContactsSafe(
        ctx: Context,
        requestedFields: Set<String> = emptySet(),
    ): List<DeviceContactEntry> {
        contactsOverrideProvider?.let { return it(ctx) }
        val cached = runCatching { ContactsCache.getCachedContacts() }.getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            return cached.mapNotNull { c ->
                val numbers = c.phoneNumbers.map { it.value.trim() }.filter { it.isNotEmpty() }.distinct()
                val phone = numbers.firstOrNull().orEmpty()
                if (phone.isEmpty()) {
                    null
                } else {
                    DeviceContactEntry(
                        contactId = c.contactId.toLong(),
                        name = c.getNameToDisplay(ctx).ifBlank { phone },
                        phoneNumber = phone,
                        starred = c.starred == 1,
                        allNumbers = numbers,
                        androidGroups = c.groups.map { it.title.trim() }.filter { it.isNotEmpty() },
                        email = c.emails.firstOrNull()?.value.orEmpty(),
                        company = c.organization.company,
                        notes = c.notes,
                    )
                }
            }
        }
        // Cold-start fallback when woken by FCM without UI open: query ContactsContract directly
        val hasPerm = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return emptyList()
        return queryContactsContractDirect(ctx, requestedFields)
    }

    private fun queryContactsContractDirect(
        ctx: Context,
        requestedFields: Set<String> = emptySet(),
    ): List<DeviceContactEntry> {
        data class MutableContact(
            val contactId: Long,
            val name: String,
            val primaryPhone: String,
            val starred: Boolean,
            val numbers: LinkedHashSet<String> = linkedSetOf(),
            val groups: LinkedHashSet<String> = linkedSetOf(),
            var email: String = "",
            var company: String = "",
            var notes: String = "",
        )

        val byId = linkedMapOf<Long, MutableContact>()
        val seenByDigits = HashSet<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.STARRED,
        )
        runCatching {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.STARRED} DESC, ${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                while (cursor.moveToNext()) {
                    val number = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    val key = CallPolicyStore.normalizeLast10(number)
                    if (key.isEmpty()) continue
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                    val existing = byId[id]
                    if (existing != null) {
                        if (existing.numbers.none { CallPolicyStore.normalizeLast10(it) == key }) {
                            existing.numbers.add(number)
                        }
                        continue
                    }
                    if (!seenByDigits.add(key) && id <= 0L) continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val starred = starIdx >= 0 && cursor.getInt(starIdx) == 1
                    byId[id] = MutableContact(
                        contactId = id,
                        name = name.ifBlank { number },
                        primaryPhone = number,
                        starred = starred,
                        numbers = linkedSetOf(number),
                    )
                }
            }
        }

        val needEmail = "email" in requestedFields
        val needCompany = "company" in requestedFields
        val needNotes = "notes" in requestedFields
        val needGroups = "groups" in requestedFields
        if (byId.isNotEmpty() && (needEmail || needCompany || needNotes || needGroups)) {
            val groupTitleById = if (needGroups) {
                HashMap<Long, String>().also { map ->
                    runCatching {
                        ctx.contentResolver.query(
                            ContactsContract.Groups.CONTENT_URI,
                            arrayOf(
                                ContactsContract.Groups._ID,
                                ContactsContract.Groups.TITLE,
                                ContactsContract.Groups.SYSTEM_ID,
                                ContactsContract.Groups.AUTO_ADD,
                                ContactsContract.Groups.FAVORITES,
                            ),
                            "${ContactsContract.Groups.DELETED} = 0",
                            null,
                            null,
                        )?.use { gc ->
                            while (gc.moveToNext()) {
                                val gid = gc.getLong(0)
                                val title = gc.getString(1)?.trim().orEmpty()
                                val sysId = gc.getString(2)
                                val autoAdd = gc.getInt(3)
                                val fav = gc.getInt(4)
                                if (gid > 0L && !com.callpilot.phone.helpers.ContactCategoryHelper.isSystemInternalGroup(title, sysId, autoAdd, fav)) {
                                    map[gid] = title
                                }
                            }
                        }
                    }
                }
            } else {
                emptyMap()
            }
            val mimeTypes = buildList {
                if (needEmail) add(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                if (needCompany) add(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                if (needNotes) add(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                if (needGroups && groupTitleById.isNotEmpty()) {
                    add(ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                }
            }
            if (mimeTypes.isNotEmpty()) {
                val placeholders = mimeTypes.joinToString(",") { "?" }
                runCatching {
                    ctx.contentResolver.query(
                        ContactsContract.Data.CONTENT_URI,
                        arrayOf(
                            ContactsContract.Data.CONTACT_ID,
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.Data.DATA1,
                        ),
                        "${ContactsContract.Data.MIMETYPE} IN ($placeholders)",
                        mimeTypes.toTypedArray(),
                        null,
                    )?.use { dc ->
                        while (dc.moveToNext()) {
                            val cid = dc.getLong(0)
                            val entry = byId[cid] ?: continue
                            val mime = dc.getString(1).orEmpty()
                            val val1 = dc.getString(2)?.trim().orEmpty()
                            if (val1.isEmpty()) continue
                            when (mime) {
                                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE ->
                                    if (entry.email.isEmpty()) entry.email = val1
                                ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE ->
                                    if (entry.company.isEmpty()) entry.company = val1
                                ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE ->
                                    if (entry.notes.isEmpty()) entry.notes = val1
                                ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE ->
                                    val1.toLongOrNull()?.let { gid -> groupTitleById[gid]?.let { entry.groups.add(it) } }
                            }
                        }
                    }
                }
            }
        }

        return byId.values.map {
            DeviceContactEntry(
                contactId = it.contactId,
                name = it.name,
                phoneNumber = it.primaryPhone,
                starred = it.starred,
                allNumbers = it.numbers.toList(),
                androidGroups = it.groups.toList(),
                email = it.email,
                company = it.company,
                notes = it.notes,
            )
        }
    }

    private fun isDefaultDialer(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return rm.isRoleHeld(RoleManager.ROLE_DIALER)
            }
        }
        val tm = ctx.getSystemService(TelecomManager::class.java)
        return tm?.defaultDialerPackage == ctx.packageName
    }

    private fun parseGroupsArray(arr: JSONArray?): List<PolicyContactGroup> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val g = PolicyContactGroup.fromJson(it)
                    if (g.id.isNotEmpty() && g.name.isNotEmpty()) add(g)
                }
            }
        }
    }

    private fun parsePoliciesArray(arr: JSONArray?): List<CallPolicy> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val p = CallPolicy.fromJson(it)
                    if (p.id.isNotEmpty() && p.name.isNotEmpty()) add(p)
                }
            }
        }
    }

    internal fun formatIsoIst(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+05:30'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(IST_ZONE)
        }
        return sdf.format(Date(epochMs))
    }
}
