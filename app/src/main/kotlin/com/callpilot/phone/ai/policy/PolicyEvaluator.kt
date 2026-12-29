package com.callpilot.phone.ai.policy

import java.util.Calendar
import java.util.TimeZone

private const val MS_PER_MINUTE = 60_000L
private const val IST_ZONE_ID = "Asia/Kolkata"
private const val WRAP_UP_LEAD_SEC = 15

data class PolicyEvaluationResult(
    val action: PolicyRoutingAction,
    val winningPolicy: CallPolicy? = null,
    val matchedGroup: PolicyContactGroup? = null,
    val repeatBypassTriggered: Boolean = false,
    val reason: String,
    val effectiveForbiddenTopics: List<String> = emptyList(),
    val allowHandoffTool: Boolean = false,
    val effectiveVoice: String = "Charon",
    val effectiveTone: String = "friendly",
    val effectiveLanguage: String = "HINDI",
    val answerDelaySec: Int = 3,
    val silentSpeaker: Boolean = true,
    val maxCallDurationSec: Int = 300,
    val politeWrapUpAtSec: Int = 285,
)

/**
 * Deterministic Kotlin Policy Engine.
 * Evaluates compiled [CallPolicy] objects strictly by specificity and priority BEFORE Gemini Live starts:
 *   1. Exact Contact > Contact Group > Unknown / Saved Contacts > Any
 *   2. Higher priority wins within the same specificity tier
 *   3. Global `never_share` safety locks ALWAYS stay merged into every winning policy
 *   4. Per-policy `repeatCallerBypass` overrides screening to RING_DIRECTLY in Kotlin
 *   5. Handoff mode `NEVER` physically disables `request_handoff` tool exposure to Gemini Live
 */
object PolicyEvaluator {

    fun evaluate(
        state: CompiledPolicyState,
        callerNumber: String?,
        callerName: String?,
        isSavedContact: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        recentRingTimestampsMs: List<Long> = emptyList(),
        autoAnswerUnknownToggle: Boolean = false,
    ): PolicyEvaluationResult {
        val identity = state.voiceIdentity
        val globalLocks = identity.globalNeverShare.distinct()

        if (state.globalAiPaused) {
            return PolicyEvaluationResult(
                action = PolicyRoutingAction.RING_DIRECTLY,
                reason = "All AI screening is paused",
                effectiveForbiddenTopics = globalLocks,
                effectiveVoice = identity.defaultVoice,
                effectiveTone = identity.defaultTone,
                effectiveLanguage = identity.defaultLanguage,
            )
        }

        val callerDigits = CallPolicyStore.normalizeLast10(callerNumber)
        val matchedGroups = findMatchingGroups(state.groups, callerDigits, callerName)
        val matchedGroupIds = matchedGroups.map { it.id }.toSet()

        val candidatePolicies = buildList {
            addAll(state.policies)
            if (state.offlineBusyFallbackActive) {
                add(CallPolicyStore.buildOfflineBusyFallbackPolicy(identity))
            }
        }

        val matching = candidatePolicies.filter { policy ->
            isPolicyActiveNow(policy, nowMs) &&
                matchesCaller(policy.matcher, callerDigits, callerName, isSavedContact, matchedGroupIds)
        }

        val winner = matching.maxWithOrNull(
            compareBy<CallPolicy>(
                { it.matcher.target.specificityTier() },
                { it.priority },
                { it.updatedAtMs },
            ),
        )

        if (winner == null) {
            return evaluateNoPolicyFallback(identity, globalLocks, isSavedContact, autoAnswerUnknownToggle)
        }

        val matchedGroup = winner.matcher.groupId?.let { gid ->
            matchedGroups.firstOrNull { it.id == gid }
        } ?: matchedGroups.firstOrNull()

        val mergedForbidden = (globalLocks + winner.dialogue.forbiddenTopics).distinct()
        val effectiveVoice = winner.dialogue.voiceOverride?.takeIf { it.isNotBlank() } ?: identity.defaultVoice
        val effectiveTone = winner.dialogue.toneOverride?.takeIf { it.isNotBlank() } ?: identity.defaultTone
        val effectiveLanguage = winner.dialogue.languageOverride?.takeIf { it.isNotBlank() } ?: identity.defaultLanguage

        // Deterministic repeat-caller breakthrough check (per-policy)
        val bypass = winner.routing.repeatCallerBypass
        if (bypass.enabled && winner.routing.action != PolicyRoutingAction.RING_DIRECTLY) {
            val cutoffMs = nowMs - bypass.windowMinutes * MS_PER_MINUTE
            val countInWindow = recentRingTimestampsMs.count { it in cutoffMs..nowMs }
            if (countInWindow >= bypass.minCalls) {
                return PolicyEvaluationResult(
                    action = PolicyRoutingAction.RING_DIRECTLY,
                    winningPolicy = winner,
                    matchedGroup = matchedGroup,
                    repeatBypassTriggered = true,
                    reason = "Repeat-caller breakthrough ($countInWindow calls in ${bypass.windowMinutes}m) on '${winner.name}'",
                    effectiveForbiddenTopics = mergedForbidden,
                    allowHandoffTool = true,
                    effectiveVoice = effectiveVoice,
                    effectiveTone = effectiveTone,
                    effectiveLanguage = effectiveLanguage,
                )
            }
        }

        val maxSec = winner.routing.maxCallDurationSec.coerceAtLeast(20)
        val wrapUpSec = (maxSec - WRAP_UP_LEAD_SEC).coerceAtLeast(maxSec / 2)
        val branchAllowsHandoff = winner.dialogue.branches.any { it.allowHandoff }
        val allowHandoffTool = winner.handoff.mode != PolicyHandoffMode.NEVER || branchAllowsHandoff

        return PolicyEvaluationResult(
            action = winner.routing.action,
            winningPolicy = winner,
            matchedGroup = matchedGroup,
            repeatBypassTriggered = false,
            reason = "Matched policy '${winner.name}' (${winner.routing.action.name})",
            effectiveForbiddenTopics = mergedForbidden,
            allowHandoffTool = allowHandoffTool,
            effectiveVoice = effectiveVoice,
            effectiveTone = effectiveTone,
            effectiveLanguage = effectiveLanguage,
            answerDelaySec = winner.routing.answerDelaySec,
            silentSpeaker = winner.routing.silentSpeaker,
            maxCallDurationSec = maxSec,
            politeWrapUpAtSec = wrapUpSec,
        )
    }

    private fun evaluateNoPolicyFallback(
        identity: VoiceIdentity,
        globalLocks: List<String>,
        isSavedContact: Boolean,
        autoAnswerUnknownToggle: Boolean,
    ): PolicyEvaluationResult {
        if (autoAnswerUnknownToggle && !isSavedContact) {
            val unknownFallback = CallPolicy(
                id = "_unknown_toggle_fallback",
                name = "Screen Unknown Callers",
                kind = PolicyKind.UNKNOWN_CALLERS,
                matcher = PolicyMatcher(target = PolicyTargetScope.UNKNOWN),
                routing = PolicyRoutingConfig(
                    action = PolicyRoutingAction.SCREEN_WITH_AI,
                    answerDelaySec = 3,
                    silentSpeaker = true,
                    maxCallDurationSec = 300,
                ),
                handoff = PolicyHandoffConfig(mode = PolicyHandoffMode.EMERGENCY_ONLY),
                dialogue = DialoguePlan(
                    requiredSlots = listOf("caller_name", "reason"),
                    onUnknownQuestion = PolicyUnknownQuestionAction.TAKE_MESSAGE_AND_FLAG,
                ),
            )
            return PolicyEvaluationResult(
                action = PolicyRoutingAction.SCREEN_WITH_AI,
                winningPolicy = unknownFallback,
                reason = "Top-level unknown caller screening toggle enabled",
                effectiveForbiddenTopics = globalLocks,
                allowHandoffTool = true,
                effectiveVoice = identity.defaultVoice,
                effectiveTone = identity.defaultTone,
                effectiveLanguage = identity.defaultLanguage,
                answerDelaySec = 3,
                silentSpeaker = true,
                maxCallDurationSec = 300,
                politeWrapUpAtSec = 285,
            )
        }
        return PolicyEvaluationResult(
            action = PolicyRoutingAction.RING_DIRECTLY,
            reason = "No active screening policy matched — ringing normally",
            effectiveForbiddenTopics = globalLocks,
            effectiveVoice = identity.defaultVoice,
            effectiveTone = identity.defaultTone,
            effectiveLanguage = identity.defaultLanguage,
        )
    }

    fun isPolicyActiveNow(policy: CallPolicy, nowMs: Long): Boolean {
        if (!policy.enabled || !policy.active) return false
        val m = policy.matcher
        if (m.startsAtMs != null && nowMs < m.startsAtMs) return false
        if (m.expiresAtMs != null && nowMs >= m.expiresAtMs) return false

        if (m.recurringDays.isNotEmpty() || m.istStartHour != null || m.istEndHour != null) {
            val cal = Calendar.getInstance(TimeZone.getTimeZone(IST_ZONE_ID)).apply {
                timeInMillis = nowMs
            }
            // Convert Calendar.DAY_OF_WEEK (Sun=1..Sat=7) to ISO (Mon=1..Sun=7)
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val isoDay = if (dow == Calendar.SUNDAY) 7 else dow - 1
            val prevIsoDay = if (isoDay == 1) 7 else isoDay - 1
            val startH = m.istStartHour
            val endH = m.istEndHour

            if (startH != null && endH != null) {
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                if (startH <= endH) {
                    if (hour !in startH until endH) return false
                    if (m.recurringDays.isNotEmpty() && isoDay !in m.recurringDays) return false
                } else {
                    // Overnight wrap-around window (e.g. 23:00 -> 07:00):
                    // hours >= startH belong to today's recurringDay;
                    // hours < endH belong to yesterday's recurringDay (e.g. Friday night -> Saturday 02:30).
                    val matchesEvening = hour >= startH &&
                        (m.recurringDays.isEmpty() || isoDay in m.recurringDays)
                    val matchesAfterMidnight = hour < endH &&
                        (m.recurringDays.isEmpty() || prevIsoDay in m.recurringDays)
                    if (!matchesEvening && !matchesAfterMidnight) return false
                }
            } else if (m.recurringDays.isNotEmpty() && isoDay !in m.recurringDays) {
                return false
            }
        }
        return true
    }

    fun matchesGroup(
        group: PolicyContactGroup,
        callerDigits: String,
        callerName: String?,
    ): Boolean {
        val cleanName = callerName?.trim().orEmpty()
        val numHit = callerDigits.isNotEmpty() && group.memberNumbers.any {
            CallPolicyStore.normalizeLast10(it) == callerDigits
        }
        if (numHit) return true
        val exactNameHit = cleanName.isNotEmpty() && group.memberNames.any {
            it.equals(cleanName, ignoreCase = true)
        }
        if (exactNameHit) return true
        if (cleanName.isEmpty()) return false
        return matchesNamePatterns(cleanName, group.namePrefixes, group.nameSuffixes, group.nameContains)
    }

    internal fun matchesNamePatterns(
        rawName: String,
        prefixes: List<String>,
        suffixes: List<String>,
        contains: List<String>,
    ): Boolean {
        val normalized = rawName.trim().lowercase().replace(Regex("\\s+"), " ")
            .trimEnd('.', ',', ';', ':')
        if (normalized.isEmpty()) return false

        val prefixHit = prefixes.any { rawP ->
            val p = rawP.trim().lowercase().trimEnd('.')
            p.isNotEmpty() && (
                normalized == p ||
                    normalized.startsWith("$p ") ||
                    normalized.startsWith("$p.") ||
                    normalized.startsWith("$p-") ||
                    normalized.startsWith("${p}_")
                )
        }
        if (prefixHit) return true

        val suffixHit = suffixes.any { rawS ->
            val s = rawS.trim().lowercase().trimEnd('.')
            s.isNotEmpty() && (
                normalized == s ||
                    normalized.endsWith(" $s") ||
                    normalized.endsWith(".$s") ||
                    normalized.endsWith("-$s") ||
                    normalized.endsWith("_$s")
                )
        }
        if (suffixHit) return true

        return contains.any { rawC ->
            val c = rawC.trim().lowercase()
            c.isNotEmpty() && Regex("(?<![a-z0-9])${Regex.escape(c)}(?![a-z0-9])").containsMatchIn(normalized)
        }
    }

    private fun findMatchingGroups(
        groups: List<PolicyContactGroup>,
        callerDigits: String,
        callerName: String?,
    ): List<PolicyContactGroup> = groups.filter { matchesGroup(it, callerDigits, callerName) }

    private fun matchesCaller(
        matcher: PolicyMatcher,
        callerDigits: String,
        callerName: String?,
        isSavedContact: Boolean,
        matchedGroupIds: Set<String>,
    ): Boolean = when (matcher.target) {
        PolicyTargetScope.ANY -> true
        PolicyTargetScope.UNKNOWN -> !isSavedContact
        PolicyTargetScope.SAVED_CONTACTS -> isSavedContact
        PolicyTargetScope.GROUP -> !matcher.groupId.isNullOrBlank() && matcher.groupId in matchedGroupIds
        PolicyTargetScope.CONTACTS -> {
            val numHit = callerDigits.isNotEmpty() && matcher.contactNumbers.any {
                CallPolicyStore.normalizeLast10(it) == callerDigits
            }
            val cleanName = callerName?.trim().orEmpty()
            val nameHit = cleanName.isNotEmpty() && matcher.contactNames.any {
                it.equals(cleanName, ignoreCase = true)
            }
            numHit || nameHit
        }
    }

    /**
     * Builds a compact, zero-contradiction micro-prompt for Gemini Live from the single winning policy.
     * Hard routing, tool locks, and max call duration are enforced in Kotlin — NOT left to prose.
     */
    fun buildCompiledVoicePrompt(
        identity: VoiceIdentity,
        eval: PolicyEvaluationResult,
        callerName: String?,
        callerNumber: String?,
    ): String {
        val policy = eval.winningPolicy
        val dialogue = policy?.dialogue ?: DialoguePlan()
        val callerLabel = callerName?.takeIf { it.isNotBlank() } ?: callerNumber?.takeIf { it.isNotBlank() } ?: "Unknown caller"
        val sb = StringBuilder()

        sb.appendLine("You are ${identity.assistantName}, answering a live phone call for ${identity.ownerName}.")
        sb.appendLine("Caller: $callerLabel" + (eval.matchedGroup?.let { " (Group: ${it.name})" }.orEmpty()))
        sb.appendLine("Style: tone=${eval.effectiveTone}, language=${eval.effectiveLanguage}, length=${identity.replyLength}, disclosure=${identity.disclosureMode}.")
        if (identity.baseStyleNotes.isNotBlank()) {
            sb.appendLine("Base style: ${identity.baseStyleNotes}")
        }
        if (policy != null) {
            sb.appendLine("Active policy: ${policy.name}")
        }
        if (dialogue.openingLine.isNotBlank()) {
            sb.appendLine("Opening line: \"${dialogue.openingLine}\"")
        }
        if (dialogue.approvedFacts.isNotEmpty()) {
            sb.appendLine("Approved facts ONLY (state accurately, do not invent anything else):")
            dialogue.approvedFacts.forEach { (k, v) -> sb.appendLine("- $k: $v") }
        }
        if (eval.effectiveForbiddenTopics.isNotEmpty()) {
            sb.appendLine("HARD NEVER SHARE (refuse politely if asked): ${eval.effectiveForbiddenTopics.joinToString(", ")}")
        }
        if (dialogue.requiredSlots.isNotEmpty()) {
            sb.appendLine("Collect these details naturally: ${dialogue.requiredSlots.joinToString(", ")}")
        }
        if (dialogue.branches.isNotEmpty()) {
            sb.appendLine("Decision branches:")
            dialogue.branches.forEach { b ->
                val flags = buildList {
                    add("urgency=${b.saveUrgency}")
                    if (b.allowHandoff) add("allow_handoff=true")
                    if (b.endCallAfter) add("end_call_after=true")
                }.joinToString(", ")
                sb.appendLine("- IF caller mentions [${b.ifTopics.joinToString("/")}]: ${b.sayDirective} ($flags)")
            }
        }
        val handoffLine = when (policy?.handoff?.mode ?: PolicyHandoffMode.EMERGENCY_ONLY) {
            PolicyHandoffMode.NEVER -> "Handoff: FORBIDDEN. Never transfer or wake ${identity.ownerName}."
            PolicyHandoffMode.EMERGENCY_ONLY -> "Handoff: Only call request_handoff_to_user for true emergencies."
            PolicyHandoffMode.TOPICS_ONLY -> "Handoff: Only for topics [${policy?.handoff?.allowedTopics?.joinToString(", ").orEmpty()}]."
            PolicyHandoffMode.ALWAYS -> "Handoff: Transfer if the caller asks to speak to ${identity.ownerName}."
        }
        sb.appendLine(handoffLine)
        sb.appendLine(
            "Uncovered questions: ZERO GUESSING. Never invent schedules, availability, or facts. " +
                "Say you don't have that info right now, save a clear note with save_caller_message, and end politely.",
        )
        return sb.toString().trim()
    }
}
