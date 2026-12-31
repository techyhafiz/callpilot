package com.callpilot.phone.ai.policy

import org.json.JSONArray
import org.json.JSONObject

private const val DEFAULT_MAX_CALL_DURATION_SEC = 300
private const val DEFAULT_ANSWER_DELAY_SEC = 3
private const val DEFAULT_REPEAT_MIN_CALLS = 2
private const val DEFAULT_REPEAT_WINDOW_MIN = 5
private const val DEFAULT_PRIORITY = 100
private const val MIN_DURATION_SEC = 20
private const val MAX_DURATION_SEC = 600
private const val MAX_ANSWER_DELAY_SEC = 25

enum class PolicyTargetScope {
    ANY,
    UNKNOWN,
    SAVED_CONTACTS,
    GROUP,
    CONTACTS,
    ;

    fun specificityTier(): Int = when (this) {
        CONTACTS -> 4
        GROUP -> 3
        UNKNOWN, SAVED_CONTACTS -> 2
        ANY -> 1
    }

    companion object {
        fun parse(raw: String?): PolicyTargetScope =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ANY
    }
}

enum class PolicyRoutingAction {
    RING_DIRECTLY,
    SILENCE_RING,
    REJECT_CALL,
    SCREEN_WITH_AI,
    ;

    companion object {
        fun parse(raw: String?): PolicyRoutingAction =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: RING_DIRECTLY
    }
}

enum class PolicyHandoffMode {
    NEVER,
    EMERGENCY_ONLY,
    TOPICS_ONLY,
    ALWAYS,
    ;

    companion object {
        fun parse(raw: String?): PolicyHandoffMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: EMERGENCY_ONLY
    }
}

enum class PolicyUnknownQuestionAction {
    TAKE_MESSAGE_AND_FLAG,
    TAKE_MESSAGE_ONLY,
    ;

    companion object {
        fun parse(raw: String?): PolicyUnknownQuestionAction =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: TAKE_MESSAGE_AND_FLAG
    }
}

enum class PolicyKind {
    MODE,
    TIMED_EVENT,
    CONTACT_RULE,
    GROUP_RULE,
    UNKNOWN_CALLERS,
    DEFAULT,
    ;

    companion object {
        fun parse(raw: String?): PolicyKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MODE
    }
}

data class OfflineVoiceConfig(
    val enabled: Boolean = true,
    val hindiText: String = "",
    val englishText: String = "",
    val promptLeaveMessage: Boolean = true,
    val recordCallerMessage: Boolean = true,
    val maxMessageSec: Int = 30,
    val voiceOverride: String? = null,
) {
    fun hasCustomScript(): Boolean = hindiText.isNotBlank() || englishText.isNotBlank()

    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled)
        .put("hindi_text", hindiText)
        .put("english_text", englishText)
        .put("prompt_leave_message", promptLeaveMessage)
        .put("record_caller_message", recordCallerMessage)
        .put("max_message_sec", maxMessageSec)
        .put("voice_override", voiceOverride ?: JSONObject.NULL)

    companion object {
        fun fromJson(obj: JSONObject?): OfflineVoiceConfig? {
            if (obj == null) return null
            return OfflineVoiceConfig(
                enabled = obj.optBoolean("enabled", true),
                hindiText = obj.optString("hindi_text", "").trim(),
                englishText = obj.optString("english_text", "").trim(),
                promptLeaveMessage = obj.optBoolean("prompt_leave_message", true),
                recordCallerMessage = obj.optBoolean("record_caller_message", true),
                maxMessageSec = obj.optInt("max_message_sec", 30).coerceIn(10, 90),
                voiceOverride = optNullableString(obj, "voice_override"),
            )
        }
    }
}

data class VoiceIdentity(
    val ownerName: String = "Owner",
    val assistantName: String = "Jarvis",
    val defaultVoice: String = "Charon",
    val defaultTone: String = "friendly",
    val defaultLanguage: String = "HINDI",
    val replyLength: String = "BALANCED",
    val disclosureMode: String = "ADAPTIVE",
    val globalNeverShare: List<String> = listOf("OTPs", "passwords", "banking details"),
    val baseStyleNotes: String = "",
    val defaultOfflineVoice: OfflineVoiceConfig? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("owner_name", ownerName)
        .put("assistant_name", assistantName)
        .put("default_voice", defaultVoice)
        .put("default_tone", defaultTone)
        .put("default_language", defaultLanguage)
        .put("reply_length", replyLength)
        .put("disclosure_mode", disclosureMode)
        .put("global_never_share", JSONArray(globalNeverShare))
        .put("base_style_notes", baseStyleNotes)
        .apply {
            if (defaultOfflineVoice != null) {
                put("default_offline_voice", defaultOfflineVoice.toJson())
            }
        }

    companion object {
        fun fromJson(obj: JSONObject?): VoiceIdentity {
            if (obj == null) return VoiceIdentity()
            return VoiceIdentity(
                ownerName = obj.optString("owner_name", "Owner").trim().ifEmpty { "Owner" },
                assistantName = obj.optString("assistant_name", "Jarvis").trim().ifEmpty { "Jarvis" },
                defaultVoice = obj.optString("default_voice", "Charon").trim().ifEmpty { "Charon" },
                defaultTone = obj.optString("default_tone", "friendly").trim().ifEmpty { "friendly" },
                defaultLanguage = obj.optString("default_language", "HINDI").trim().ifEmpty { "HINDI" },
                replyLength = obj.optString("reply_length", "BALANCED").trim().ifEmpty { "BALANCED" },
                disclosureMode = obj.optString("disclosure_mode", "ADAPTIVE").trim().ifEmpty { "ADAPTIVE" },
                globalNeverShare = jsonStringList(obj.optJSONArray("global_never_share"))
                    .ifEmpty { listOf("OTPs", "passwords", "banking details") },
                baseStyleNotes = obj.optString("base_style_notes", "").trim(),
                defaultOfflineVoice = OfflineVoiceConfig.fromJson(obj.optJSONObject("default_offline_voice")),
            )
        }
    }
}

data class PolicyContactGroup(
    val id: String,
    val name: String,
    val memberNumbers: List<String> = emptyList(),
    val memberNames: List<String> = emptyList(),
    val namePrefixes: List<String> = emptyList(),
    val nameSuffixes: List<String> = emptyList(),
    val nameContains: List<String> = emptyList(),
    val notes: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("member_numbers", JSONArray(memberNumbers))
        .put("member_names", JSONArray(memberNames))
        .put("name_prefixes", JSONArray(namePrefixes))
        .put("name_suffixes", JSONArray(nameSuffixes))
        .put("name_contains", JSONArray(nameContains))
        .put("notes", notes)

    companion object {
        fun fromJson(obj: JSONObject): PolicyContactGroup = PolicyContactGroup(
            id = obj.optString("id", "").trim(),
            name = obj.optString("name", "").trim(),
            memberNumbers = jsonStringList(obj.optJSONArray("member_numbers")),
            memberNames = jsonStringList(obj.optJSONArray("member_names")),
            namePrefixes = jsonStringList(obj.optJSONArray("name_prefixes")),
            nameSuffixes = jsonStringList(obj.optJSONArray("name_suffixes")),
            nameContains = jsonStringList(obj.optJSONArray("name_contains")),
            notes = obj.optString("notes", "").trim(),
        )
    }
}

data class RepeatCallerBypass(
    val enabled: Boolean = false,
    val minCalls: Int = DEFAULT_REPEAT_MIN_CALLS,
    val windowMinutes: Int = DEFAULT_REPEAT_WINDOW_MIN,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled)
        .put("min_calls", minCalls)
        .put("window_minutes", windowMinutes)

    companion object {
        fun fromJson(obj: JSONObject?): RepeatCallerBypass {
            if (obj == null) return RepeatCallerBypass()
            return RepeatCallerBypass(
                enabled = obj.optBoolean("enabled", false),
                minCalls = obj.optInt("min_calls", DEFAULT_REPEAT_MIN_CALLS).coerceIn(2, 5),
                windowMinutes = obj.optInt("window_minutes", DEFAULT_REPEAT_WINDOW_MIN).coerceIn(1, 60),
            )
        }
    }
}

data class PolicyMatcher(
    val target: PolicyTargetScope = PolicyTargetScope.ANY,
    val groupId: String? = null,
    val contactNumbers: List<String> = emptyList(),
    val contactNames: List<String> = emptyList(),
    val startsAtMs: Long? = null,
    val expiresAtMs: Long? = null,
    val recurringDays: List<Int> = emptyList(),
    val istStartHour: Int? = null,
    val istEndHour: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("target", target.name)
        .put("group_id", groupId ?: JSONObject.NULL)
        .put("contact_numbers", JSONArray(contactNumbers))
        .put("contact_names", JSONArray(contactNames))
        .put("starts_at_ms", startsAtMs ?: JSONObject.NULL)
        .put("expires_at_ms", expiresAtMs ?: JSONObject.NULL)
        .put("recurring_days", JSONArray(recurringDays))
        .put("ist_start_hour", istStartHour ?: JSONObject.NULL)
        .put("ist_end_hour", istEndHour ?: JSONObject.NULL)

    companion object {
        fun fromJson(obj: JSONObject?): PolicyMatcher {
            if (obj == null) return PolicyMatcher()
            return PolicyMatcher(
                target = PolicyTargetScope.parse(obj.optString("target", "ANY")),
                groupId = optNullableString(obj, "group_id"),
                contactNumbers = jsonStringList(obj.optJSONArray("contact_numbers")),
                contactNames = jsonStringList(obj.optJSONArray("contact_names")),
                startsAtMs = optNullableLong(obj, "starts_at_ms"),
                expiresAtMs = optNullableLong(obj, "expires_at_ms"),
                recurringDays = jsonIntList(obj.optJSONArray("recurring_days")),
                istStartHour = optNullableInt(obj, "ist_start_hour"),
                istEndHour = optNullableInt(obj, "ist_end_hour"),
            )
        }
    }
}

data class PolicyRoutingConfig(
    val action: PolicyRoutingAction = PolicyRoutingAction.SCREEN_WITH_AI,
    val answerDelaySec: Int = DEFAULT_ANSWER_DELAY_SEC,
    val silentSpeaker: Boolean = true,
    val maxCallDurationSec: Int = DEFAULT_MAX_CALL_DURATION_SEC,
    val repeatCallerBypass: RepeatCallerBypass = RepeatCallerBypass(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("action", action.name)
        .put("answer_delay_sec", answerDelaySec)
        .put("silent_speaker", silentSpeaker)
        .put("max_call_duration_sec", maxCallDurationSec)
        .put("repeat_caller_bypass", repeatCallerBypass.toJson())

    companion object {
        fun fromJson(obj: JSONObject?): PolicyRoutingConfig {
            if (obj == null) return PolicyRoutingConfig()
            return PolicyRoutingConfig(
                action = PolicyRoutingAction.parse(obj.optString("action", "SCREEN_WITH_AI")),
                answerDelaySec = obj.optInt("answer_delay_sec", DEFAULT_ANSWER_DELAY_SEC)
                    .coerceIn(0, MAX_ANSWER_DELAY_SEC),
                silentSpeaker = obj.optBoolean("silent_speaker", true),
                maxCallDurationSec = obj.optInt("max_call_duration_sec", DEFAULT_MAX_CALL_DURATION_SEC)
                    .coerceIn(MIN_DURATION_SEC, MAX_DURATION_SEC),
                repeatCallerBypass = RepeatCallerBypass.fromJson(obj.optJSONObject("repeat_caller_bypass")),
            )
        }
    }
}

data class PolicyHandoffConfig(
    val mode: PolicyHandoffMode = PolicyHandoffMode.EMERGENCY_ONLY,
    val allowedTopics: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode.name)
        .put("allowed_topics", JSONArray(allowedTopics))

    companion object {
        fun fromJson(obj: JSONObject?): PolicyHandoffConfig {
            if (obj == null) return PolicyHandoffConfig()
            return PolicyHandoffConfig(
                mode = PolicyHandoffMode.parse(obj.optString("mode", "EMERGENCY_ONLY")),
                allowedTopics = jsonStringList(obj.optJSONArray("allowed_topics")),
            )
        }
    }
}

data class DialogueBranch(
    val id: String,
    val ifTopics: List<String>,
    val sayDirective: String,
    val saveUrgency: String = "NORMAL",
    val allowHandoff: Boolean = false,
    val endCallAfter: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("if_topics", JSONArray(ifTopics))
        .put("say_directive", sayDirective)
        .put("save_urgency", saveUrgency)
        .put("allow_handoff", allowHandoff)
        .put("end_call_after", endCallAfter)

    companion object {
        fun fromJson(obj: JSONObject): DialogueBranch = DialogueBranch(
            id = obj.optString("id", "branch").trim(),
            ifTopics = jsonStringList(obj.optJSONArray("if_topics")),
            sayDirective = obj.optString("say_directive", "").trim(),
            saveUrgency = obj.optString("save_urgency", "NORMAL").trim().uppercase(),
            allowHandoff = obj.optBoolean("allow_handoff", false),
            endCallAfter = obj.optBoolean("end_call_after", false),
        )
    }
}

data class DialoguePlan(
    val openingLine: String = "",
    val approvedFacts: Map<String, String> = emptyMap(),
    val forbiddenTopics: List<String> = emptyList(),
    val requiredSlots: List<String> = listOf("caller_name", "reason"),
    val branches: List<DialogueBranch> = emptyList(),
    val onUnknownQuestion: PolicyUnknownQuestionAction = PolicyUnknownQuestionAction.TAKE_MESSAGE_AND_FLAG,
    val voiceOverride: String? = null,
    val toneOverride: String? = null,
    val languageOverride: String? = null,
) {
    fun toJson(): JSONObject {
        val factsObj = JSONObject()
        approvedFacts.forEach { (k, v) -> factsObj.put(k, v) }
        val branchArr = JSONArray()
        branches.forEach { branchArr.put(it.toJson()) }
        return JSONObject()
            .put("opening_line", openingLine)
            .put("approved_facts", factsObj)
            .put("forbidden_topics", JSONArray(forbiddenTopics))
            .put("required_slots", JSONArray(requiredSlots))
            .put("branches", branchArr)
            .put("on_unknown_question", onUnknownQuestion.name)
            .put("voice_override", voiceOverride ?: JSONObject.NULL)
            .put("tone_override", toneOverride ?: JSONObject.NULL)
            .put("language_override", languageOverride ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DialoguePlan {
            if (obj == null) return DialoguePlan()
            val facts = linkedMapOf<String, String>()
            val factsObj = obj.optJSONObject("approved_facts")
            if (factsObj != null) {
                val keys = factsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = factsObj.optString(k, "").trim()
                    if (k.isNotBlank() && v.isNotEmpty()) facts[k] = v
                }
            }
            val branchArr = obj.optJSONArray("branches")
            val branches = buildList {
                if (branchArr != null) {
                    for (i in 0 until branchArr.length()) {
                        branchArr.optJSONObject(i)?.let { add(DialogueBranch.fromJson(it)) }
                    }
                }
            }
            return DialoguePlan(
                openingLine = obj.optString("opening_line", "").trim(),
                approvedFacts = facts,
                forbiddenTopics = jsonStringList(obj.optJSONArray("forbidden_topics")),
                requiredSlots = jsonStringList(obj.optJSONArray("required_slots"))
                    .ifEmpty { listOf("caller_name", "reason") },
                branches = branches,
                onUnknownQuestion = PolicyUnknownQuestionAction.parse(obj.optString("on_unknown_question")),
                voiceOverride = optNullableString(obj, "voice_override"),
                toneOverride = optNullableString(obj, "tone_override"),
                languageOverride = optNullableString(obj, "language_override"),
            )
        }
    }
}

data class CallPolicy(
    val id: String,
    val name: String,
    val kind: PolicyKind = PolicyKind.MODE,
    val priority: Int = DEFAULT_PRIORITY,
    val enabled: Boolean = true,
    val active: Boolean = true,
    val matcher: PolicyMatcher = PolicyMatcher(),
    val routing: PolicyRoutingConfig = PolicyRoutingConfig(),
    val handoff: PolicyHandoffConfig = PolicyHandoffConfig(),
    val dialogue: DialoguePlan = DialoguePlan(),
    val offlineVoice: OfflineVoiceConfig? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("kind", kind.name)
        .put("priority", priority)
        .put("enabled", enabled)
        .put("active", active)
        .put("matcher", matcher.toJson())
        .put("routing", routing.toJson())
        .put("handoff", handoff.toJson())
        .put("dialogue", dialogue.toJson())
        .apply {
            if (offlineVoice != null) put("offline_voice", offlineVoice.toJson())
        }
        .put("updated_at_ms", updatedAtMs)

    companion object {
        fun fromJson(obj: JSONObject): CallPolicy = CallPolicy(
            id = obj.optString("id", "").trim(),
            name = obj.optString("name", "").trim(),
            kind = PolicyKind.parse(obj.optString("kind", "MODE")),
            priority = obj.optInt("priority", DEFAULT_PRIORITY),
            enabled = obj.optBoolean("enabled", true),
            active = obj.optBoolean("active", true),
            matcher = PolicyMatcher.fromJson(obj.optJSONObject("matcher")),
            routing = PolicyRoutingConfig.fromJson(obj.optJSONObject("routing")),
            handoff = PolicyHandoffConfig.fromJson(obj.optJSONObject("handoff")),
            dialogue = DialoguePlan.fromJson(obj.optJSONObject("dialogue")),
            offlineVoice = OfflineVoiceConfig.fromJson(obj.optJSONObject("offline_voice")),
            updatedAtMs = obj.optLong("updated_at_ms", System.currentTimeMillis()),
        )
    }
}

data class CompiledPolicyState(
    val initialized: Boolean = false,
    val globalAiPaused: Boolean = false,
    val offlineBusyFallbackActive: Boolean = false,
    val voiceIdentity: VoiceIdentity = VoiceIdentity(),
    val groups: List<PolicyContactGroup> = emptyList(),
    val policies: List<CallPolicy> = emptyList(),
    val updatedAtMs: Long = 0L,
) {
    fun toJson(): JSONObject {
        val groupsArr = JSONArray()
        groups.forEach { groupsArr.put(it.toJson()) }
        val policiesArr = JSONArray()
        policies.forEach { policiesArr.put(it.toJson()) }
        return JSONObject()
            .put("initialized", initialized)
            .put("global_ai_paused", globalAiPaused)
            .put("offline_busy_fallback_active", offlineBusyFallbackActive)
            .put("voice_identity", voiceIdentity.toJson())
            .put("groups", groupsArr)
            .put("policies", policiesArr)
            .put("updated_at_ms", updatedAtMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): CompiledPolicyState {
            val groupsArr = obj.optJSONArray("groups")
            val groups = buildList {
                if (groupsArr != null) {
                    for (i in 0 until groupsArr.length()) {
                        groupsArr.optJSONObject(i)?.let {
                            val g = PolicyContactGroup.fromJson(it)
                            if (g.id.isNotEmpty()) add(g)
                        }
                    }
                }
            }
            val policiesArr = obj.optJSONArray("policies")
            val policies = buildList {
                if (policiesArr != null) {
                    for (i in 0 until policiesArr.length()) {
                        policiesArr.optJSONObject(i)?.let {
                            val p = CallPolicy.fromJson(it)
                            if (p.id.isNotEmpty()) add(p)
                        }
                    }
                }
            }
            return CompiledPolicyState(
                initialized = obj.optBoolean("initialized", false),
                globalAiPaused = obj.optBoolean("global_ai_paused", false),
                offlineBusyFallbackActive = obj.optBoolean("offline_busy_fallback_active", false),
                voiceIdentity = VoiceIdentity.fromJson(obj.optJSONObject("voice_identity")),
                groups = groups,
                policies = policies,
                updatedAtMs = obj.optLong("updated_at_ms", 0L),
            )
        }
    }
}

private fun jsonStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) add(s)
        }
    }
}

private fun jsonIntList(arr: JSONArray?): List<Int> {
    if (arr == null) return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            add(arr.optInt(i))
        }
    }
}

private fun optNullableString(obj: JSONObject, key: String): String? {
    if (obj.isNull(key)) return null
    return obj.optString(key, "").trim().takeIf { it.isNotEmpty() }
}

private fun optNullableLong(obj: JSONObject, key: String): Long? {
    if (obj.isNull(key) || !obj.has(key)) return null
    val v = obj.optLong(key, Long.MIN_VALUE)
    return if (v == Long.MIN_VALUE) null else v
}

private fun optNullableInt(obj: JSONObject, key: String): Int? {
    if (obj.isNull(key) || !obj.has(key)) return null
    val v = obj.optInt(key, Int.MIN_VALUE)
    return if (v == Int.MIN_VALUE) null else v
}
