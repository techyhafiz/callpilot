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

    @Test
    fun listContactsProjectsRequestedFieldsFiltersAndPaginates() {
        com.callpilot.phone.ai.mcp.McpSyncEvents.resetForTests()
        val prevOverride = McpCommandExecutor.contactsOverrideProvider
        try {
            val facultyGroup = PolicyContactGroup(
                id = "faculties",
                name = "Faculties",
                nameSuffixes = listOf("sir"),
            )
            val familyGroup = PolicyContactGroup(
                id = "family",
                name = "Family",
                memberNumbers = listOf("+919811111111"),
            )
            CallPolicyStore.initializeAtomic(
                context = app,
                voiceIdentity = VoiceIdentity(ownerName = "Hafiz"),
                groups = listOf(familyGroup, facultyGroup),
                policies = emptyList(),
            )
            com.callpilot.phone.ai.AiVaultStore.upsertContactAlias(
                context = app,
                alias = "Mamma",
                contactName = "Mom",
                phoneNumber = "+919811111111",
                notes = "",
            )
            McpCommandExecutor.contactsOverrideProvider = {
                listOf(
                    com.callpilot.phone.ai.mcp.DeviceContactEntry(
                        contactId = 1L,
                        name = "Mom",
                        phoneNumber = "+919811111111",
                        starred = true,
                        allNumbers = listOf("+919811111111", "+919811111112"),
                        androidGroups = listOf("VIP"),
                        email = "mom@example.com",
                        company = "Home",
                        notes = "Always ring",
                    ),
                    com.callpilot.phone.ai.mcp.DeviceContactEntry(
                        contactId = 2L,
                        name = "Sharma Sir",
                        phoneNumber = "+919822222222",
                        starred = false,
                        email = "sharma@college.edu",
                        company = "CS Dept",
                    ),
                    com.callpilot.phone.ai.mcp.DeviceContactEntry(
                        contactId = 3L,
                        name = "Arjun",
                        phoneNumber = "+919833333333",
                        starred = false,
                    ),
                )
            }

            // 1. Default fields (name, phone_number) returning all contacts
            val defRes = McpCommandExecutor.execute(app, "list_contacts", JSONObject())
            assertTrue(defRes.ok)
            assertEquals(3, defRes.data.getInt("total_contacts"))
            assertEquals(3, defRes.data.getInt("returned_count"))
            assertFalse(defRes.data.getBoolean("has_more"))
            val firstDef = defRes.data.getJSONArray("contacts").getJSONObject(0)
            assertEquals("Mom", firstDef.getString("name"))
            assertEquals("+919811111111", firstDef.getString("phone_number"))
            assertEquals(2, firstDef.length())

            // 2. Single-field projection ["name"]
            val nameOnlyRes = McpCommandExecutor.execute(
                app,
                "list_contacts",
                JSONObject().put("fields", JSONArray(listOf("name"))),
            )
            val arrName = nameOnlyRes.data.getJSONArray("contacts")
            assertEquals(3, arrName.length())
            assertEquals(1, arrName.getJSONObject(0).length())
            assertEquals("Mom", arrName.getJSONObject(0).getString("name"))
            assertEquals("Arjun", arrName.getJSONObject(1).getString("name"))
            assertEquals("Sharma Sir", arrName.getJSONObject(2).getString("name"))

            // 3. Rich fields + group_id filter
            val richRes = McpCommandExecutor.execute(
                app,
                "list_contacts",
                JSONObject()
                    .put("fields", JSONArray(listOf("name", "all_numbers", "groups", "starred", "alias", "email", "company", "notes")))
                    .put("group_id", "family"),
            )
            assertEquals(1, richRes.data.getInt("total_contacts"))
            val momObj = richRes.data.getJSONArray("contacts").getJSONObject(0)
            assertEquals(8, momObj.length())
            assertEquals(2, momObj.getJSONArray("all_numbers").length())
            assertTrue(momObj.getBoolean("starred"))
            assertEquals("Mamma", momObj.getString("alias"))
            assertEquals("mom@example.com", momObj.getString("email"))
            assertEquals("Home", momObj.getString("company"))
            assertEquals("Always ring", momObj.getString("notes"))
            val momGroups = (0 until momObj.getJSONArray("groups").length()).map { momObj.getJSONArray("groups").getString(it) }
            assertTrue(momGroups.containsAll(listOf("VIP", "Family")))

            // 4. Dynamic group filter + pagination
            val facRes = McpCommandExecutor.execute(
                app,
                "list_contacts",
                JSONObject()
                    .put("fields", JSONArray(listOf("name")))
                    .put("group_id", "faculties"),
            )
            assertEquals(1, facRes.data.getInt("total_contacts"))
            assertEquals("Sharma Sir", facRes.data.getJSONArray("contacts").getJSONObject(0).getString("name"))

            val pageRes = McpCommandExecutor.execute(
                app,
                "list_contacts",
                JSONObject().put("fields", JSONArray(listOf("name"))).put("offset", 1).put("limit", 1),
            )
            assertEquals(3, pageRes.data.getInt("total_contacts"))
            assertEquals(1, pageRes.data.getInt("returned_count"))
            assertTrue(pageRes.data.getBoolean("has_more"))
            assertEquals("Arjun", pageRes.data.getJSONArray("contacts").getJSONObject(0).getString("name"))
        } finally {
            McpCommandExecutor.contactsOverrideProvider = prevOverride
        }
    }

    @Test
    fun mcpWriteCommandsBumpSyncRevisionsAndListActionsAreReadOnly() {
        com.callpilot.phone.ai.mcp.McpSyncEvents.resetForTests()
        val prevMut = McpCommandExecutor.contactMutationOverride
        try {
            assertFalse(McpCommandExecutor.isMutatingToolCall("list_contacts", JSONObject()))
            assertFalse(McpCommandExecutor.isMutatingToolCall("manage_contact_groups", JSONObject().put("action", "list")))
            assertFalse(McpCommandExecutor.isMutatingToolCall("manage_dictionary", JSONObject().put("action", "list")))
            assertFalse(McpCommandExecutor.isMutatingToolCall("manage_speed_dial", JSONObject().put("action", "list")))
            assertFalse(McpCommandExecutor.isMutatingToolCall("manage_scheduled_calls", JSONObject().put("action", "list")))
            assertFalse(McpCommandExecutor.isMutatingToolCall("get_call_history", JSONObject().put("action", "ai_summaries")))
            assertTrue(McpCommandExecutor.isMutatingToolCall("get_call_history", JSONObject().put("action", "dismiss_attention")))
            assertTrue(McpCommandExecutor.isMutatingToolCall("manage_dictionary", JSONObject().put("action", "add")))

            McpCommandExecutor.execute(
                app,
                "configure_call_shields",
                JSONObject().put("silent_ai_calls", true),
            )
            assertEquals(1L, com.callpilot.phone.ai.mcp.McpSyncEvents.shieldsRevision.value)

            McpCommandExecutor.execute(
                app,
                "manage_speed_dial",
                JSONObject().put("action", "set").put("slot", 2).put("name", "Mom").put("phone_number", "+919811111111"),
            )
            assertEquals(1L, com.callpilot.phone.ai.mcp.McpSyncEvents.speedDialRevision.value)

            McpCommandExecutor.execute(
                app,
                "manage_dictionary",
                JSONObject().put("action", "add").put("words", JSONArray(listOf("Kulkarni"))),
            )
            assertEquals(1L, com.callpilot.phone.ai.mcp.McpSyncEvents.dictionaryRevision.value)

            McpCommandExecutor.contactMutationOverride = { _, _ ->
                com.callpilot.phone.ai.mcp.McpExecutionResult(ok = true)
            }
            McpCommandExecutor.execute(
                app,
                "manage_contact",
                JSONObject().put("action", "set_starred").put("phone_number", "+919811111111").put("starred", true),
            )
            assertEquals(1L, com.callpilot.phone.ai.mcp.McpSyncEvents.contactsRevision.value)

            // List action does not bump dictionary revision
            McpCommandExecutor.execute(app, "manage_dictionary", JSONObject().put("action", "list"))
            assertEquals(1L, com.callpilot.phone.ai.mcp.McpSyncEvents.dictionaryRevision.value)
        } finally {
            McpCommandExecutor.contactMutationOverride = prevMut
            com.callpilot.phone.ai.mcp.McpSyncEvents.resetForTests()
        }
    }

    @Test
    fun numberWiseContactPolicyScreensOnlySpecificNumbersAndRingsEveryoneElse() {
        val numberOnlyRule = CallPolicy(
            id = "screen_specific_nums",
            name = "Screen Specific Numbers",
            kind = PolicyKind.CONTACT_RULE,
            enabled = true,
            active = true,
            matcher = PolicyMatcher(
                target = PolicyTargetScope.CONTACTS,
                contactNumbers = listOf("+919877700011", "+919877700022"),
            ),
            routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
        )
        val state = CallPolicyStore.initializeAtomic(
            context = app,
            voiceIdentity = VoiceIdentity(ownerName = "Hafiz"),
            groups = emptyList(),
            policies = listOf(numberOnlyRule),
        )

        assertEquals(
            PolicyRoutingAction.SCREEN_WITH_AI,
            PolicyEvaluator.evaluate(state, "9877700011", "Delivery", false).action,
        )
        assertEquals(
            PolicyRoutingAction.SCREEN_WITH_AI,
            PolicyEvaluator.evaluate(state, "+91 98777 00022", "Agent", true).action,
        )
        assertEquals(
            PolicyRoutingAction.RING_DIRECTLY,
            PolicyEvaluator.evaluate(state, "+919811111111", "Mom", true).action,
        )
    }

    @Test
    fun configureOfflineVoiceCachesBilingualAudioAndDualIndicSttSelectsBestLanguage() {
        val prevSynth = com.callpilot.phone.ai.OfflineVoiceManager.geminiSynthesizerOverride
        try {
            com.callpilot.phone.ai.OfflineVoiceManager.geminiSynthesizerOverride = { _, text, _, _ ->
                // Return deterministic non-empty 0.5s 24 kHz mono PCM for each synthesized segment
                ByteArray(24_000) { i -> ((i + text.length) and 0x7F).toByte() }
            }
            val modePolicy = CallPolicy(
                id = "namaz",
                name = "Namaz",
                kind = PolicyKind.MODE,
                active = true,
                matcher = PolicyMatcher(target = PolicyTargetScope.ANY),
                routing = PolicyRoutingConfig(action = PolicyRoutingAction.SCREEN_WITH_AI),
            )
            CallPolicyStore.initializeAtomic(
                context = app,
                voiceIdentity = VoiceIdentity(ownerName = "Hafiz", defaultVoice = "Charon"),
                groups = emptyList(),
                policies = listOf(modePolicy),
            )

            val res = McpCommandExecutor.execute(
                context = app,
                tool = "configure_offline_voice",
                args = JSONObject()
                    .put("policy_id", "namaz")
                    .put(
                        "offline_voice",
                        JSONObject()
                            .put("enabled", true)
                            .put("hindi_text", "नमस्ते, हाफ़िज़ अभी नमाज़ में व्यस्त हैं।")
                            .put("english_text", "Hello, Hafiz is currently offering Namaz.")
                            .put("prompt_leave_message", true)
                            .put("record_caller_message", true)
                            .put("max_message_sec", 30),
                    ),
                commandId = "cmd_offline_voice_1",
            )
            assertTrue(res.ok)
            assertTrue(res.data.getBoolean("audio_cached"))
            assertTrue(res.data.getDouble("audio_duration_sec") > 1.5)
            // Leave-message prompt automatically appended to both Hindi & English
            assertTrue(res.data.getString("resolved_hindi_text").contains("संदेश"))
            assertTrue(res.data.getString("resolved_english_text").contains("message after the beep"))

            val updatedState = CallPolicyStore.ensureLoaded(app)
            val updatedPolicy = updatedState.policies.first { it.id == "namaz" }
            assertTrue(com.callpilot.phone.ai.OfflineVoiceManager.isCached(app, updatedPolicy, updatedState.voiceIdentity))

            // Dual Hindi + English offline Indic STT selection heuristic
            val (enText, enRoute) = com.callpilot.phone.ai.stt.IndicConformerManager.chooseBilingualTranscript(
                hindiRaw = "क ल",
                englishRaw = "Hello please tell Hafiz to call me back about the meeting",
            )
            assertEquals("Offline Indic-EN", enRoute)
            assertTrue(enText.contains("call me back"))

            val (hiText, hiRoute) = com.callpilot.phone.ai.stt.IndicConformerManager.chooseBilingualTranscript(
                hindiRaw = "नमस्ते कृपया हाफिज को बता देना कि मैं वापस कॉल करूंगा",
                englishRaw = "a k b",
            )
            assertEquals("Offline Indic-HI", hiRoute)
            assertTrue(hiText.contains("नमस्ते"))

            val (mixText, mixRoute) = com.callpilot.phone.ai.stt.IndicConformerManager.chooseBilingualTranscript(
                hindiRaw = "नमस्ते कृपया वापस कॉल करना",
                englishRaw = "Hello please call back urgent",
            )
            assertEquals("Offline Indic HI+EN", mixRoute)
            assertTrue(mixText.contains("नमस्ते") && mixText.contains("call back"))
        } finally {
            com.callpilot.phone.ai.OfflineVoiceManager.geminiSynthesizerOverride = prevSynth
        }
    }
}
