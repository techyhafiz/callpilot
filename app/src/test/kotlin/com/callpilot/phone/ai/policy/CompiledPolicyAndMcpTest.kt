package com.callpilot.phone.ai.policy

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.mcp.McpCloudConfigStore
import com.callpilot.phone.ai.mcp.McpCommandExecutor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompiledPolicyAndMcpTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        CallPolicyStore.resetForTests(app)
        McpCloudConfigStore.resetForTests(app)
    }

    @Test
    fun startsBlankWithZeroHardcodedModesOrGroupsAndRingsNormally() {
        val state = CallPolicyStore.ensureLoaded(app)
        assertFalse(state.initialized)
        assertTrue(state.groups.isEmpty())
        assertTrue(state.policies.isEmpty())

        val eval = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919876543210",
            callerName = "Rahul",
            isSavedContact = true,
        )
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, eval.action)
    }

    @Test
    fun initializeCallPilotViaMcpPopulatesStoreAndEnforcesPrecedenceSafetyAndToolGating() {
        val nowMs = 1_800_000_000_000L
        val initArgs = JSONObject()
            .put(
                "voice_identity",
                JSONObject()
                    .put("owner_name", "Hafiz")
                    .put("assistant_name", "Jarvis")
                    .put("default_voice", "Charon")
                    .put("default_tone", "friendly")
                    .put("default_language", "HINDI")
                    .put("global_never_share", JSONArray(listOf("OTP", "Flat 402"))),
            )
            .put(
                "groups",
                JSONArray().put(
                    JSONObject()
                        .put("id", "family")
                        .put("name", "Family")
                        .put("member_numbers", JSONArray(listOf("+919811111111")))
                        .put("member_names", JSONArray(listOf("Mom"))),
                ),
            )
            .put(
                "policies",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", "mode_exam")
                            .put("name", "Exam")
                            .put("kind", "MODE")
                            .put("priority", 200)
                            .put("enabled", true)
                            .put("active", true)
                            .put("matcher", JSONObject().put("target", "ANY"))
                            .put(
                                "routing",
                                JSONObject()
                                    .put("action", "SCREEN_WITH_AI")
                                    .put("answer_delay_sec", 3)
                                    .put("silent_speaker", true)
                                    .put("max_call_duration_sec", 300)
                                    .put(
                                        "repeat_caller_bypass",
                                        JSONObject().put("enabled", false).put("min_calls", 2).put("window_minutes", 5),
                                    ),
                            )
                            .put("handoff", JSONObject().put("mode", "NEVER"))
                            .put(
                                "dialogue",
                                JSONObject()
                                    .put("approved_facts", JSONObject().put("status", "in exam until 5 PM"))
                                    .put("forbidden_topics", JSONArray(listOf("exam center")))
                                    .put("required_slots", JSONArray(listOf("caller_name", "reason"))),
                            ),
                    )
                    .put(
                        JSONObject()
                            .put("id", "group_family_ring")
                            .put("name", "Family Direct Ring")
                            .put("kind", "GROUP_RULE")
                            .put("priority", 100)
                            .put("enabled", true)
                            .put("active", true)
                            .put("matcher", JSONObject().put("target", "GROUP").put("group_id", "family"))
                            .put("routing", JSONObject().put("action", "RING_DIRECTLY")),
                    )
                    .put(
                        JSONObject()
                            .put("id", "contact_rahul")
                            .put("name", "Rahul Charger Rule")
                            .put("kind", "CONTACT_RULE")
                            .put("priority", 50)
                            .put("enabled", true)
                            .put("active", true)
                            .put(
                                "matcher",
                                JSONObject()
                                    .put("target", "CONTACTS")
                                    .put("contact_numbers", JSONArray(listOf("+919822222222"))),
                            )
                            .put("routing", JSONObject().put("action", "SCREEN_WITH_AI").put("max_call_duration_sec", 300))
                            .put("handoff", JSONObject().put("mode", "EMERGENCY_ONLY"))
                            .put(
                                "dialogue",
                                JSONObject()
                                    .put("approved_facts", JSONObject().put("charger", "in my backpack")),
                            ),
                    ),
            )

        val initRes = McpCommandExecutor.execute(
            context = app,
            tool = "initialize_callpilot",
            args = initArgs,
            commandId = "cmd_init_1",
            nowMs = nowMs,
        )
        assertTrue(initRes.ok)
        assertTrue(initRes.data.getBoolean("initialized"))

        val state = CallPolicyStore.ensureLoaded(app)

        // 1. Mom (Group) rings directly even while Exam mode is active
        val momEval = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919811111111",
            callerName = "Mom",
            isSavedContact = true,
            nowMs = nowMs,
        )
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, momEval.action)

        // 2. Unknown caller hits Exam mode: handoff tool physically disabled, global + policy redactions merged, 5-min polite wrap-up
        val unknownEval = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919833333333",
            callerName = null,
            isSavedContact = false,
            nowMs = nowMs,
            recentRingTimestampsMs = listOf(nowMs - 60_000L, nowMs - 20_000L, nowMs),
        )
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, unknownEval.action)
        assertFalse(unknownEval.allowHandoffTool)
        assertFalse(unknownEval.repeatBypassTriggered)
        assertEquals(300, unknownEval.maxCallDurationSec)
        assertEquals(285, unknownEval.politeWrapUpAtSec)
        assertTrue(unknownEval.effectiveForbiddenTopics.containsAll(listOf("OTP", "Flat 402", "exam center")))

        // 3. Rahul (Contact rule) wins over Exam mode, AND still keeps global safety locks ("OTP", "Flat 402")
        val rahulEval = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919822222222",
            callerName = "Rahul",
            isSavedContact = true,
            nowMs = nowMs,
        )
        assertEquals("contact_rahul", rahulEval.winningPolicy?.id)
        assertTrue(rahulEval.allowHandoffTool)
        assertTrue(rahulEval.effectiveForbiddenTopics.containsAll(listOf("OTP", "Flat 402")))
        val compiledPrompt = PolicyEvaluator.buildCompiledVoicePrompt(
            identity = state.voiceIdentity,
            eval = rahulEval,
            callerName = "Rahul",
            callerNumber = "+919822222222",
        )
        assertTrue(compiledPrompt.contains("charger: in my backpack"))
        assertTrue(compiledPrompt.contains("HARD NEVER SHARE"))
        assertTrue(compiledPrompt.contains("ZERO GUESSING"))
    }

    @Test
    fun perPolicyRepeatCallerBreakthroughAndAllFourRoutingActionsWork() {
        val nowMs = 1_800_000_000_000L
        val sleepPolicy = CallPolicy(
            id = "sleep",
            name = "Sleeping",
            kind = PolicyKind.MODE,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(
                action = PolicyRoutingAction.SCREEN_WITH_AI,
                repeatCallerBypass = RepeatCallerBypass(enabled = true, minCalls = 2, windowMinutes = 5),
            ),
            handoff = PolicyHandoffConfig(mode = PolicyHandoffMode.EMERGENCY_ONLY),
        )
        val silenceSpam = CallPolicy(
            id = "silence_sales",
            name = "Quiet Sales",
            kind = PolicyKind.CONTACT_RULE,
            matcher = PolicyMatcher(target = PolicyTargetScope.CONTACTS, contactNumbers = listOf("+919844444444")),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SILENCE_RING),
        )
        val rejectSpam = CallPolicy(
            id = "reject_spam",
            name = "Reject Spam",
            kind = PolicyKind.CONTACT_RULE,
            matcher = PolicyMatcher(target = PolicyTargetScope.CONTACTS, contactNumbers = listOf("+919855555555")),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.REJECT_CALL),
        )
        val state = CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = VoiceIdentity(ownerName = "Hafiz"),
            groups = emptyList(),
            policies = listOf(sleepPolicy, silenceSpam, rejectSpam),
        )

        val firstRing = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919899999999",
            callerName = "Friend",
            isSavedContact = true,
            nowMs = nowMs,
            recentRingTimestampsMs = listOf(nowMs),
        )
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, firstRing.action)

        val secondRing = PolicyEvaluator.evaluate(
            state = state,
            callerNumber = "+919899999999",
            callerName = "Friend",
            isSavedContact = true,
            nowMs = nowMs,
            recentRingTimestampsMs = listOf(nowMs - 120_000L, nowMs),
        )
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, secondRing.action)
        assertTrue(secondRing.repeatBypassTriggered)

        assertEquals(
            PolicyRoutingAction.SILENCE_RING,
            PolicyEvaluator.evaluate(state, "+919844444444", "Sales", true, nowMs).action,
        )
        assertEquals(
            PolicyRoutingAction.REJECT_CALL,
            PolicyEvaluator.evaluate(state, "+919855555555", "Spam", false, nowMs).action,
        )
    }

    @Test
    fun stalenessGuardSkipsExpiredQueuedCommandAndIdempotencyDeduplicates() {
        val nowMs = 1_800_000_000_000L
        val expiredRes = McpCommandExecutor.execute(
            context = app,
            tool = "activate_policy",
            args = JSONObject().put("global_ai_paused", true),
            commandId = "cmd_stale_1",
            expiresAtMs = nowMs - 1_000L,
            nowMs = nowMs,
        )
        assertTrue(expiredRes.ok)
        assertTrue(expiredRes.skippedExpired)
        assertFalse(CallPolicyStore.ensureLoaded(app).globalAiPaused)

        val first = McpCommandExecutor.execute(
            context = app,
            tool = "activate_policy",
            args = JSONObject().put("global_ai_paused", true),
            commandId = "cmd_dedup_1",
            nowMs = nowMs,
        )
        assertTrue(first.ok)
        assertTrue(CallPolicyStore.ensureLoaded(app).globalAiPaused)

        val dup = McpCommandExecutor.execute(
            context = app,
            tool = "activate_policy",
            args = JSONObject().put("global_ai_paused", false),
            commandId = "cmd_dedup_1",
            nowMs = nowMs + 1000L,
        )
        assertTrue(dup.ok)
        assertTrue(dup.data.optBoolean("deduplicated"))
        assertTrue(CallPolicyStore.ensureLoaded(app).globalAiPaused)
    }

    @Test
    fun parsesPairingDeepLinkAndOfflineFallbackWorks() {
        val parsed = McpCloudConfigStore.parsePairingUri(
            "callpilot-mcp://pair?url=https%3A%2F%2Fcallpilot-mcp.test.workers.dev%2Fmcp&token=cpdev_abc123",
        )
        assertNotNull(parsed)
        assertEquals("https://callpilot-mcp.test.workers.dev", parsed!!.workerUrl)
        assertEquals("cpdev_abc123", parsed.deviceToken)

        CallPolicyStore.setOfflineBusyFallback(app, true)
        val eval = PolicyEvaluator.evaluate(
            state = CallPolicyStore.ensureLoaded(app),
            callerNumber = "+919876543210",
            callerName = "Caller",
            isSavedContact = true,
        )
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, eval.action)
        assertEquals("Busy (Offline Fallback)", eval.winningPolicy?.name)

        CallPolicyStore.setGlobalAiPaused(app, true)
        val pausedEval = PolicyEvaluator.evaluate(
            state = CallPolicyStore.ensureLoaded(app),
            callerNumber = "+919876543210",
            callerName = "Caller",
            isSavedContact = true,
        )
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, pausedEval.action)
    }

    @Test
    fun dynamicNamePatternsMatchExistingAndFutureFacultiesWithoutFalsePositives() {
        val nowMs = 1_800_000_000_000L
        val facultyGroup = PolicyContactGroup(
            id = "faculties",
            name = "Faculties",
            nameSuffixes = listOf("mam", "ma'am", "madam", "sir"),
            namePrefixes = listOf("prof", "dr"),
        )
        val examPolicy = CallPolicy(
            id = "exam",
            name = "Exam",
            kind = PolicyKind.MODE,
            priority = 100,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )
        val facultyRing = CallPolicy(
            id = "faculty_ring",
            name = "Faculties Always Ring",
            kind = PolicyKind.GROUP_RULE,
            priority = 100,
            matcher = PolicyMatcher(target = PolicyTargetScope.GROUP, groupId = "faculties"),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.RING_DIRECTLY),
        )
        val state = CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = VoiceIdentity(ownerName = "Hafiz"),
            groups = listOf(facultyGroup),
            policies = listOf(examPolicy, facultyRing),
        )

        // Existing & future contacts ending with Sir / Mam / Ma'am or starting with Dr. / Prof match!
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000001", "Sharma Sir", true, nowMs).action)
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000002", "Kulkarni Mam", true, nowMs).action)
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000003", "New Joshi Ma'am", true, nowMs).action)
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000004", "Dr. Mehta", true, nowMs).action)

        // False-positive traps: "Nasir", "Imam", "Drew" MUST NOT match "sir", "mam", "dr"!
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000005", "Nasir", true, nowMs).action)
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000006", "Imam", true, nowMs).action)
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000007", "Drew", true, nowMs).action)
    }

    @Test
    fun overnightRecurringScheduleHandlesMidnightWrapAroundAndUpsertDeactivatesOtherModes() {
        val nightGuard = CallPolicy(
            id = "night_guard",
            name = "Night Guard",
            kind = PolicyKind.TIMED_EVENT,
            priority = 150,
            matcher = PolicyMatcher(
                target = PolicyTargetScope.ANY,
                recurringDays = listOf(1, 2, 3, 4, 5), // Mon-Fri nights
                istStartHour = 23,
                istEndHour = 7,
            ),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )
        val state = CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = VoiceIdentity(ownerName = "Hafiz"),
            groups = emptyList(),
            policies = listOf(nightGuard),
        )

        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
        fun istEpoch(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long {
            cal.set(year, monthZeroBased, day, hour, min, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        // 2027-01-04 is Monday, 2027-01-05 Tue, 2027-01-06 Wed, 2027-01-09 Sat
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 4, 2, 30)).action)
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 5, 23, 30)).action)
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 6, 2, 30)).action)
        assertEquals(PolicyRoutingAction.SCREEN_WITH_AI, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 9, 2, 30)).action)
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 6, 9, 0)).action)
        assertEquals(PolicyRoutingAction.RING_DIRECTLY, PolicyEvaluator.evaluate(state, "+919800000001", "Friend", true, istEpoch(2027, 0, 9, 23, 30)).action)

        // Upserting a new active MODE deactivates existing active MODEs
        val oldMode = CallPolicy(
            id = "mode_old",
            name = "Old Mode",
            kind = PolicyKind.MODE,
            priority = 300,
            active = true,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SILENCE_RING),
        )
        val newMode = CallPolicy(
            id = "mode_new",
            name = "New Mode",
            kind = PolicyKind.MODE,
            priority = 100,
            active = true,
            matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )
        CallPolicyStore.upsertPolicy(app, oldMode)
        val updated = CallPolicyStore.upsertPolicy(app, newMode)
        assertFalse(updated.policies.first { it.id == "mode_old" }.active)
        assertTrue(updated.policies.first { it.id == "mode_new" }.active)
    }
}
