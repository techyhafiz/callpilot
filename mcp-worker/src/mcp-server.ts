import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { CallToolResult } from "@modelcontextprotocol/sdk/types.js";
import { z } from "zod";
import type { BridgeDispatchInput } from "./bridge-do.js";
import {
  CallPolicyInputSchema,
  ContactFieldSchema,
  InitializeCallPilotInputSchema,
  IsoTimestampSchema,
  OfflineVoiceConfigSchema,
  PhoneNumberSchema,
  PolicyContactGroupSchema,
  resolvePolicyTimestamps,
  VoiceIdentitySchema,
} from "./schemas.js";
import { formatIst, type DispatchOutcome, type PendingQueueItem } from "./types.js";

export interface BridgeTransport {
  dispatch(input: BridgeDispatchInput): Promise<DispatchOutcome>;
  listQueue(): Promise<PendingQueueItem[]>;
  discardQueue(queueId: string): Promise<{ discarded: number; remaining: number }>;
  getBridgeInfo(): Promise<{
    paired: boolean;
    has_fcm_token: boolean;
    device_name: string | null;
    last_seen_ist: string | null;
    pending_queue_count: number;
  }>;
}

/**
 * Operating manual delivered during MCP `initialize` handshake.
 * Source: https://modelcontextprotocol.io/specification/2025-11-25/basic/lifecycle
 */
export const CALLPILOT_SERVER_INSTRUCTIONS = `You are connected to CallPilot — the user's personal Android phone dialer and compiled AI Call Policy Engine.

OPERATING RULES (FOLLOW STRICTLY):
1. ZERO HARDCODED MODES OR GROUPS: CallPilot starts completely blank (normal phone dialer). When the user wants a full initial setup (or invokes setup_callpilot), inspect get_status and search_contacts, collaborate with the user on their Voice Identity, global_never_share safety locks, Contact Groups, named Modes/Policies, and Unknown-Caller policy, then call initialize_callpilot ONCE with the complete compiled blueprint. If the user asks directly for a single targeted rule, mode, shield, or dialer action on a blank phone, you can execute it directly with upsert_policy / the specific tool (upsert_policy automatically marks CallPilot initialized).
2. COMPILE STRUCTURED POLICIES — NEVER DUMP VAGUE TEXT: Always use typed CallPolicy objects with exact routing actions (RING_DIRECTLY | SILENCE_RING | REJECT_CALL | SCREEN_WITH_AI), repeat_caller_bypass, handoff lock (NEVER | EMERGENCY_ONLY | TOPICS_ONLY | ALWAYS), max_call_duration_sec (default 300s = 5 min with polite wrap-up), approved_facts, forbidden_topics, required_slots, and IF/THEN dialogue branches. Keep spoken directives short (1-2 natural spoken sentences, no markdown or emojis).
3. DYNAMIC NAME GROUPS: When the user defines a group by contact naming patterns (e.g. "contacts ending with Mam or Sir are faculties", "anyone starting with Dr."), ALWAYS populate name_suffixes / name_prefixes / name_contains on PolicyContactGroup (e.g. name_suffixes: ["mam", "ma'am", "madam", "sir"]) instead of dumping static lists — Kotlin evaluates these dynamically on word boundaries for ALL existing AND future contacts!
4. RESOLVE BEFORE ACTING: Never invent phone numbers. Whenever the user mentions ANY person, contact, nickname, or named caller (including spam contacts like "Spam Loan Agent") for calling, scheduling, blocking/unblocking (configure_call_shields), speed dial, starring, aliasing, or creating a contact rule, ALWAYS call search_contacts first! Use list_contacts with requested fields (e.g. fields: ["name"] or ["name", "phone_number", "groups"]) when reviewing the full address book or organizing groups. If 2+ contacts match, ask the user which one before placing a call, blocking, or creating a contact rule.
5. DETECT CONFLICTS FIRST: Before adding a new mode or timed rule when online, call list_policies to inspect existing rules and resolve overlaps cleanly.
6. USE REAL CLOCK: get_status returns server_now_ist and phone_now_ist — always compute exact ISO-8601 IST timestamps (+05:30).
7. OFFLINE WRITES STILL QUEUE & REPORT DELIVERY HONESTLY: Every phone tool returns delivery_status and a visual timeline. If a read tool (get_status, list_policies, search_contacts) returns FAILED_PHONE_OFFLINE, DO NOT give up on write requests! Still call the write tool(s) (upsert_policy, activate_policy, configure_call_shields, manage_scheduled_calls, etc.) — Cloudflare automatically queues them for 24h (QUEUED_PHONE_OFFLINE + queue_id) to auto-apply on reconnect or during the next incoming call ring. Only live reads and place_call_now require the phone to be online. NEVER tell the user a mode/rule is live if delivery_status is QUEUED_PHONE_OFFLINE or FAILED_*; always show the queue_id and offer discard_pending_queue.
8. NUMBER-WISE / SPECIFIC-CALLER SCREENING: You can screen ONLY specific phone numbers or contacts without turning on a global ANY mode — create a CONTACT_RULE policy with matcher.target="CONTACTS" and matcher.contact_numbers=[...] (or GROUP_RULE for a specific group) and action="SCREEN_WITH_AI". Everyone else will ring normally.
9. OFFLINE BILINGUAL CALLER-TUNE VOICE (ALWAYS SET ON MODES): Whenever creating or updating ANY SCREEN_WITH_AI mode (via upsert_policy or initialize_callpilot) or calling configure_offline_voice, ALWAYS populate offline_voice with natural, warm caller-tune-style hindi_text (Devanagari Hindi) AND english_text (English), both inviting the caller to leave a message after the beep (e.g. hindi_text: "नमस्ते, हाफ़िज़ अभी नमाज़ में व्यस्त हैं और थोड़ी देर में कॉल वापस करेंगे। कृपया बीप के बाद अपना संदेश छोड़ दें।", english_text: "Hello, Hafiz is currently busy with Namaz and will call you back shortly. Please leave your message after the beep."). The phone pre-renders and caches authentic natural Gemini voice audio for Hindi followed by English, plays it automatically if a call arrives while offline, and transcribes the caller's voicemail using on-device Hindi + English IndicConformer STT.`;

type ProgressExtra = {
  _meta?: { progressToken?: string | number };
  sendNotification: (notification: {
    method: "notifications/progress";
    params: {
      progressToken: string | number;
      progress: number;
      total?: number;
      message?: string;
    };
  }) => Promise<void>;
};

async function emitProgress(
  extra: ProgressExtra | undefined,
  progress: number,
  total: number,
  message: string,
): Promise<void> {
  const token = extra?._meta?.progressToken;
  if (token === undefined || !extra) return;
  try {
    await extra.sendNotification({
      method: "notifications/progress",
      params: { progressToken: token, progress, total, message },
    });
  } catch {
    // Ignore client progress delivery failures cleanly
  }
}

function formatOutcomeToolResult(
  actionTitle: string,
  outcome: DispatchOutcome,
): CallToolResult {
  const isHardError =
    outcome.delivery_status === "FAILED_NOT_PAIRED" ||
    outcome.delivery_status === "FAILED_ON_PHONE" ||
    outcome.delivery_status === "FAILED_PHONE_OFFLINE";

  const statusBanner =
    outcome.delivery_status === "CONFIRMED_ON_PHONE"
      ? `CONFIRMED ON PHONE (${outcome.round_trip_ms ?? 0} ms)`
      : outcome.delivery_status === "QUEUED_PHONE_OFFLINE"
        ? `QUEUED — NOT ACTIVE ON PHONE YET (queue_id: ${outcome.queue_id})`
        : `${outcome.delivery_status}: ${outcome.error ?? "Failed"}`;

  const lines = [
    `### ${actionTitle}`,
    `**Status:** ${statusBanner}`,
    `**Sent (IST):** ${outcome.sent_at_ist}`,
  ];
  if (outcome.expires_at_ist) {
    lines.push(`**Valid Until (IST):** ${outcome.expires_at_ist}`);
  }
  lines.push("", "**Delivery Process:**", ...outcome.timeline);
  if (outcome.delivery_status === "QUEUED_PHONE_OFFLINE") {
    lines.push(
      "",
      `> Phone did not answer within ${Math.round((outcome.round_trip_ms ?? 18_000) / 1000)}s. Leave queued to auto-apply when reconnected (or during next incoming call ring), or call \`discard_pending_queue\` with \`queue_id="${outcome.queue_id}"\` to cancel it immediately.`,
    );
  }
  if (outcome.data) {
    lines.push("", "**Phone Result:**", "```json", JSON.stringify(outcome.data, null, 2), "```");
  }

  return {
    isError: isHardError,
    content: [{ type: "text", text: lines.join("\n") }],
    structuredContent: outcome as unknown as Record<string, unknown>,
  };
}

function toolValidationError(message: string): CallToolResult {
  return {
    isError: true,
    content: [{ type: "text", text: `Validation error (phone was NOT woken): ${message}` }],
  };
}

async function runPhoneRpc(
  bridge: BridgeTransport,
  extra: ProgressExtra | undefined,
  actionTitle: string,
  input: BridgeDispatchInput,
): Promise<CallToolResult> {
  await emitProgress(extra, 1, 3, `Validated ${input.tool} — waking CallPilot on phone via FCM...`);

  let midpointTimer: ReturnType<typeof setTimeout> | undefined;
  if (extra?._meta?.progressToken !== undefined) {
    midpointTimer = setTimeout(() => {
      void emitProgress(
        extra,
        2,
        3,
        `Waiting for CallPilot on phone to apply & confirm ${actionTitle}...`,
      );
    }, 2800);
  }

  try {
    const outcome = await bridge.dispatch(input);
    const finalMsg =
      outcome.delivery_status === "CONFIRMED_ON_PHONE"
        ? `Confirmed on phone (${outcome.round_trip_ms ?? 0} ms)`
        : outcome.delivery_status === "QUEUED_PHONE_OFFLINE"
          ? `Phone offline — queued as ${outcome.queue_id} (NOT active yet)`
          : `Failed: ${outcome.error ?? outcome.delivery_status}`;
    await emitProgress(extra, 3, 3, finalMsg);
    return formatOutcomeToolResult(actionTitle, outcome);
  } finally {
    if (midpointTimer) clearTimeout(midpointTimer);
  }
}

export function createCallPilotMcpServer(bridge: BridgeTransport): McpServer {
  const server = new McpServer(
    { name: "callpilot-mcp", version: "1.0.0" },
    { instructions: CALLPILOT_SERVER_INSTRUCTIONS },
  );

  // ---------------------------------------------------------------------------
  // 1. STATUS & QUEUE
  // ---------------------------------------------------------------------------
  server.registerTool(
    "get_status",
    {
      title: "Get CallPilot Live Status",
      description:
        "Reads live phone state: whether CallPilot is initialized, global AI pause state, active policies/modes with IST expiry, Call Bridge health, default dialer status, unread urgent calls, pending schedules, current IST clock, and any pending offline queue items.",
      inputSchema: {},
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (_args, extra) => {
      const [bridgeInfo, pendingQueue] = await Promise.all([
        bridge.getBridgeInfo(),
        bridge.listQueue(),
      ]);
      const nowMs = Date.now();
      if (!bridgeInfo.has_fcm_token) {
        return formatOutcomeToolResult("CallPilot Status", {
          delivery_status: "FAILED_NOT_PAIRED",
          command_id: "status_check",
          sent_at_ms: nowMs,
          sent_at_ist: formatIst(nowMs),
          error:
            "Phone not paired yet. Visit /pair on this Worker and link it in CallPilot Settings → Connection & Call Audio.",
          data: { server_now_ist: formatIst(nowMs), bridge: bridgeInfo, pending_queue: pendingQueue },
          timeline: ["[✗] No paired CallPilot phone registered yet."],
        });
      }
      const res = await runPhoneRpc(bridge, extra as ProgressExtra, "CallPilot Live Status", {
        tool: "get_status",
        args: { server_now_ms: nowMs },
        is_write: false,
        summary: "Read CallPilot status",
      });
      if (res.structuredContent && typeof res.structuredContent === "object") {
        const sc = res.structuredContent as Record<string, unknown>;
        sc.server_now_ist = formatIst(nowMs);
        sc.pending_queue = pendingQueue;
        sc.bridge = bridgeInfo;
      }
      return res;
    },
  );

  server.registerTool(
    "list_pending_queue",
    {
      title: "List Pending Offline Queue",
      description:
        "Lists write commands waiting in the temporary 24h queue because the phone was offline (runs directly on Cloudflare without waking the phone).",
      inputSchema: {},
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async () => {
      const items = await bridge.listQueue();
      const nowMs = Date.now();
      const formatted = items.map((i) => ({
        queue_id: i.queue_id,
        tool: i.tool,
        summary: i.summary,
        sent_at_ist: formatIst(i.sent_at_ms),
        expires_at_ist: i.expires_at_ms ? formatIst(i.expires_at_ms) : null,
      }));
      return {
        content: [
          {
            type: "text",
            text:
              formatted.length === 0
                ? "Pending offline queue is empty — all commands have been delivered or discarded."
                : `### Pending Offline Queue (${formatted.length})\n\`\`\`json\n${JSON.stringify(formatted, null, 2)}\n\`\`\``,
          },
        ],
        structuredContent: {
          delivery_status: "EXECUTED_ON_CLOUD",
          server_now_ist: formatIst(nowMs),
          count: formatted.length,
          items: formatted,
        },
      };
    },
  );

  server.registerTool(
    "discard_pending_queue",
    {
      title: "Discard Queued Offline Command(s)",
      description:
        "Immediately cancels one queued command by queue_id or 'all' before the offline phone reconnects (runs directly on Cloudflare).",
      inputSchema: {
        queue_id: z
          .string()
          .trim()
          .min(1)
          .describe("Specific queue_id (e.g. q_abc123) or 'all' to discard every pending queued command."),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: true,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async ({ queue_id }) => {
      const res = await bridge.discardQueue(queue_id);
      return {
        content: [
          {
            type: "text",
            text: `[✓] Discarded ${res.discarded} queued command(s) directly on Cloudflare. Remaining in queue: ${res.remaining}.`,
          },
        ],
        structuredContent: {
          delivery_status: "EXECUTED_ON_CLOUD",
          ...res,
        },
      };
    },
  );

  // ---------------------------------------------------------------------------
  // 2. INITIALIZE & COMPILED POLICY ENGINE
  // ---------------------------------------------------------------------------
  server.registerTool(
    "initialize_callpilot",
    {
      title: "Initialize CallPilot (Full User-Defined Setup)",
      description:
        "Atomically initializes CallPilot with the user's complete compiled configuration decided in chat: VoiceIdentity, global_never_share safety locks, Contact Groups, custom Modes/Policies (including Unknown-Caller behavior), and optional pronunciation dictionary. Marks CallPilot initialized=true.",
      inputSchema: InitializeCallPilotInputSchema,
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      const nowMs = Date.now();
      const compiledPolicies: Record<string, unknown>[] = [];
      for (const p of args.policies) {
        const resolved = resolvePolicyTimestamps(p, nowMs);
        if (resolved.error) {
          return toolValidationError(`Policy '${p.id}': ${resolved.error}`);
        }
        compiledPolicies.push(resolved.compiled);
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, "Initialize CallPilot", {
        tool: "initialize_callpilot",
        args: {
          voice_identity: args.voice_identity,
          groups: args.groups,
          policies: compiledPolicies,
          dictionary_words: args.dictionary_words,
          replace_existing: args.replace_existing,
        },
        is_write: true,
        sent_at_ms: nowMs,
        summary: `Initialize CallPilot (${args.groups.length} groups, ${compiledPolicies.length} policies)`,
      });
    },
  );

  server.registerTool(
    "list_policies",
    {
      title: "List Compiled Policies, Groups & Voice Identity",
      description:
        "Fetches the complete compiled Policy Engine state from the phone (voice_identity, global_never_share, groups, all policies, dictionary) so you can inspect overlaps and resolve conflicts before modifying anything.",
      inputSchema: {},
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (_args, extra) =>
      runPhoneRpc(bridge, extra as ProgressExtra, "List Compiled Policies", {
        tool: "list_policies",
        args: {},
        is_write: false,
        summary: "Read compiled CallPilot policies",
      }),
  );

  server.registerTool(
    "upsert_policy",
    {
      title: "Create or Update Compiled CallPolicy",
      description:
        "Creates or updates a single typed, deterministic CallPolicy on the phone (MODE, TIMED_EVENT, CONTACT_RULE, GROUP_RULE, UNKNOWN_CALLERS, or DEFAULT). Set active=true directly on policy to activate it immediately in a single call (no separate activate_policy call needed). Global safety locks are automatically preserved.",
      inputSchema: {
        policy: CallPolicyInputSchema,
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async ({ policy }, extra) => {
      const nowMs = Date.now();
      const resolved = resolvePolicyTimestamps(policy, nowMs);
      if (resolved.error) {
        return toolValidationError(resolved.error);
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Save Policy '${policy.name}'`, {
        tool: "upsert_policy",
        args: { policy: resolved.compiled },
        is_write: true,
        sent_at_ms: nowMs,
        expires_at_ms: resolved.expiresAtMs,
        summary: `Save policy '${policy.name}' (${policy.routing.action})`,
      });
    },
  );

  server.registerTool(
    "activate_policy",
    {
      title: "Activate / Deactivate Policy or Pause All AI",
      description:
        "Activates or deactivates a user-defined MODE/policy by policy_id (optionally for duration_minutes or until expires_at_iso, converting to an exact absolute timestamp), OR toggles global_ai_paused to turn all AI screening off/on.",
      inputSchema: {
        policy_id: z.string().trim().min(1).max(64).optional().describe("Policy ID to activate or deactivate."),
        active: z.boolean().optional().describe("True to activate, false to deactivate the policy."),
        duration_minutes: z.number().int().min(1).max(43_200).optional().describe("Optional duration in minutes from now."),
        expires_at_iso: IsoTimestampSchema.optional().describe("Optional explicit ISO-8601 expiry timestamp."),
        deactivate_other_modes: z.boolean().default(true).describe("When activating a MODE policy, deactivate other MODE policies."),
        global_ai_paused: z.boolean().optional().describe("Set true to pause ALL AI call screening immediately, false to resume."),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      const nowMs = Date.now();
      if (!args.policy_id && args.global_ai_paused === undefined) {
        return toolValidationError("Provide either policy_id or global_ai_paused.");
      }
      let expiresAtMs: number | null = null;
      if (args.expires_at_iso) {
        expiresAtMs = Date.parse(args.expires_at_iso);
      } else if (args.duration_minutes != null) {
        expiresAtMs = nowMs + args.duration_minutes * 60_000;
      }
      if (expiresAtMs != null && expiresAtMs <= nowMs) {
        return toolValidationError("expires_at_iso must be in the future.");
      }
      const label =
        args.global_ai_paused !== undefined
          ? args.global_ai_paused
            ? "Pause all AI screening"
            : "Resume AI screening"
          : `${args.active === false ? "Deactivate" : "Activate"} policy '${args.policy_id}'`;
      return runPhoneRpc(bridge, extra as ProgressExtra, label, {
        tool: "activate_policy",
        args: {
          policy_id: args.policy_id ?? null,
          active: args.active ?? true,
          expires_at_ms: expiresAtMs,
          deactivate_other_modes: args.deactivate_other_modes,
          global_ai_paused: args.global_ai_paused ?? null,
        },
        is_write: true,
        sent_at_ms: nowMs,
        expires_at_ms: expiresAtMs,
        summary: label,
      });
    },
  );

  server.registerTool(
    "delete_policy",
    {
      title: "Delete CallPolicy",
      description: "Deletes a compiled CallPolicy by ID from the phone.",
      inputSchema: {
        policy_id: z.string().trim().min(1).max(64),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: true,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async ({ policy_id }, extra) =>
      runPhoneRpc(bridge, extra as ProgressExtra, `Delete Policy '${policy_id}'`, {
        tool: "delete_policy",
        args: { policy_id },
        is_write: true,
        summary: `Delete policy '${policy_id}'`,
      }),
  );

  server.registerTool(
    "manage_contact_groups",
    {
      title: "Manage User-Defined Contact Groups",
      description:
        "Lists, creates/updates, or deletes user-defined contact groups used by CallPolicy matchers. Supports both explicit members (member_numbers/member_names) AND dynamic word-boundary name rules (name_prefixes, name_suffixes like ['mam','sir'], name_contains) that automatically match existing and future contacts.",
      inputSchema: {
        action: z.enum(["list", "upsert", "delete"]),
        group: PolicyContactGroupSchema.optional(),
        group_id: z.string().trim().min(1).max(64).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if (args.action === "upsert" && !args.group) {
        return toolValidationError("group object is required when action is 'upsert'.");
      }
      if (args.action === "delete" && !args.group_id) {
        return toolValidationError("group_id is required when action is 'delete'.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Contact Groups (${args.action})`, {
        tool: "manage_contact_groups",
        args,
        is_write: args.action !== "list",
        summary: `Contact groups: ${args.action}`,
      });
    },
  );

  server.registerTool(
    "configure_voice_identity",
    {
      title: "Configure Voice Identity & Global Safety Locks",
      description:
        "Updates owner name, assistant name, default voice/tone/language, disclosure mode, reply length, global_never_share safety locks, and optional default_offline_voice.",
      inputSchema: {
        voice_identity: VoiceIdentitySchema,
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async ({ voice_identity }, extra) =>
      runPhoneRpc(bridge, extra as ProgressExtra, "Update Voice Identity", {
        tool: "configure_voice_identity",
        args: { voice_identity },
        is_write: true,
        summary: `Update voice identity (${voice_identity.assistant_name} / ${voice_identity.default_voice})`,
      }),
  );

  server.registerTool(
    "configure_offline_voice",
    {
      title: "Configure Offline Bilingual Caller-Tune Voice",
      description:
        "Configures the natural offline bilingual (Hindi followed by English) voicemail greeting played automatically when the phone is offline (or Gemini Live is unreachable), and immediately pre-renders & caches natural voice audio on the phone. Set policy_id to configure a specific mode/policy, or omit policy_id to set the global default offline voice.",
      inputSchema: {
        policy_id: z
          .string()
          .trim()
          .min(1)
          .max(64)
          .optional()
          .describe("Optional policy/mode ID (e.g. 'namaz', 'exam'). Omit to set the global default offline voice."),
        offline_voice: OfflineVoiceConfigSchema,
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if (args.offline_voice.enabled && !args.offline_voice.hindi_text && !args.offline_voice.english_text) {
        return toolValidationError("Provide hindi_text and/or english_text when offline_voice.enabled is true.");
      }
      const targetLabel = args.policy_id ? `policy '${args.policy_id}'` : "global default";
      return runPhoneRpc(bridge, extra as ProgressExtra, `Configure Offline Voice (${targetLabel})`, {
        tool: "configure_offline_voice",
        args: {
          policy_id: args.policy_id ?? null,
          offline_voice: args.offline_voice,
        },
        is_write: true,
        summary: `Configure offline voice for ${targetLabel}`,
      });
    },
  );

  server.registerTool(
    "manage_dictionary",
    {
      title: "Manage Pronunciation & Name Dictionary",
      description: "Lists, adds, or removes Indian names/surnames/words to boost live call transcription accuracy.",
      inputSchema: {
        action: z.enum(["list", "add", "remove"]),
        words: z.array(z.string().trim().min(1).max(60)).max(100).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if (args.action !== "list" && (!args.words || args.words.length === 0)) {
        return toolValidationError("Provide at least one word for add/remove.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Dictionary (${args.action})`, {
        tool: "manage_dictionary",
        args,
        is_write: args.action !== "list",
        summary: `Dictionary ${args.action}`,
      });
    },
  );

  // ---------------------------------------------------------------------------
  // 3. CONTACTS, SPEED DIAL, SHIELDS & BLOCKING
  // ---------------------------------------------------------------------------
  server.registerTool(
    "search_contacts",
    {
      title: "Search Phone Contacts (Live)",
      description:
        "Searches contacts and saved nicknames/aliases live on the phone (never stored in cloud). Always call this before dialing or creating a contact-specific policy.",
      inputSchema: {
        query: z.string().trim().max(80).default("").describe("Name, nickname, or phone digits. Empty string returns top frequent/starred contacts."),
        limit: z.number().int().min(1).max(50).default(15),
      },
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) =>
      runPhoneRpc(bridge, extra as ProgressExtra, `Search Contacts '${args.query}'`, {
        tool: "search_contacts",
        args,
        is_write: false,
        summary: `Search contacts '${args.query || "frequent"}'`,
      }),
  );

  server.registerTool(
    "list_contacts",
    {
      title: "List All Phone Contacts (Field-Filtered)",
      description:
        "Lists all contacts live from the phone (never stored in cloud), returning ONLY the fields requested in 'fields' to stay fast and token-efficient. Supports optional filtering by starred_only or group_id, and optional offset/limit pagination (omit limit to return all contacts).",
      inputSchema: {
        fields: z
          .array(ContactFieldSchema)
          .min(1)
          .max(10)
          .default(["name", "phone_number"])
          .describe("Contact fields to include for each contact (e.g. ['name'], ['name', 'phone_number', 'groups'])."),
        starred_only: z
          .boolean()
          .default(false)
          .describe("If true, return only starred/favourite contacts."),
        group_id: z
          .string()
          .trim()
          .min(1)
          .max(64)
          .optional()
          .describe("Optional MCP group ID or name to filter contacts by."),
        offset: z
          .number()
          .int()
          .min(0)
          .default(0)
          .describe("Optional zero-based offset for pagination."),
        limit: z
          .number()
          .int()
          .min(1)
          .max(5000)
          .optional()
          .describe("Optional max contacts to return; omit to return all contacts."),
      },
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) =>
      runPhoneRpc(bridge, extra as ProgressExtra, "List Contacts", {
        tool: "list_contacts",
        args,
        is_write: false,
        summary: `List contacts (${args.fields.join(",")})`,
      }),
  );

  server.registerTool(
    "manage_contact",
    {
      title: "Create/Update Contact, Star or Set Alias",
      description:
        "Creates/updates a phone contact, stars/unstars an existing contact, or binds a personal nickname/alias (e.g. 'Papa' -> contact).",
      inputSchema: {
        action: z.enum(["create_or_update", "set_starred", "set_alias", "delete_alias"]),
        name: z.string().trim().min(1).max(80).optional(),
        phone_number: PhoneNumberSchema.optional(),
        starred: z.boolean().optional(),
        alias: z.string().trim().min(1).max(40).optional(),
        notes: z.string().trim().max(160).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if (args.action === "create_or_update" && (!args.name || !args.phone_number)) {
        return toolValidationError("name and phone_number are required for create_or_update.");
      }
      if (args.action === "set_starred" && (!args.phone_number || args.starred === undefined)) {
        return toolValidationError("phone_number and starred boolean are required for set_starred.");
      }
      if (args.action === "set_alias" && (!args.alias || !args.phone_number)) {
        return toolValidationError("alias and resolved phone_number are required for set_alias.");
      }
      if (args.action === "delete_alias" && !args.alias) {
        return toolValidationError("alias is required for delete_alias.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Contact (${args.action})`, {
        tool: "manage_contact",
        args,
        is_write: true,
        summary: `Contact ${args.action}: ${args.name ?? args.alias ?? args.phone_number ?? ""}`,
      });
    },
  );

  server.registerTool(
    "manage_speed_dial",
    {
      title: "Manage Speed Dial Slots (2-9)",
      description: "Lists, sets, or clears speed-dial keys 2 through 9 on the dialer keypad.",
      inputSchema: {
        action: z.enum(["list", "set", "clear"]),
        slot: z.number().int().min(2).max(9).optional(),
        name: z.string().trim().min(1).max(80).optional(),
        phone_number: PhoneNumberSchema.optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if (args.action === "set" && (!args.slot || !args.phone_number)) {
        return toolValidationError("slot (2-9) and phone_number are required to set speed dial.");
      }
      if (args.action === "clear" && !args.slot) {
        return toolValidationError("slot (2-9) is required to clear speed dial.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Speed Dial (${args.action})`, {
        tool: "manage_speed_dial",
        args,
        is_write: args.action !== "list",
        summary: `Speed dial ${args.action}`,
      });
    },
  );

  server.registerTool(
    "configure_call_shields",
    {
      title: "Configure Call Shields & Blocked Numbers",
      description:
        "Controls device-level call shields (silent_ai_calls, block_140_telemarketers, block_unknown_numbers, block_hidden_numbers, auto_answer_unknown_calls) and lists, blocks, or unblocks specific phone numbers. IMPORTANT: If the user asks to block or unblock a named caller/contact (e.g. 'Block Spam Loan Agent'), ALWAYS call search_contacts first to resolve their exact phone number before calling this tool.",
      inputSchema: {
        silent_ai_calls: z.boolean().optional(),
        auto_answer_unknown_calls: z.boolean().optional(),
        block_140_telemarketers: z.boolean().optional(),
        block_unknown_numbers: z.boolean().optional(),
        block_hidden_numbers: z.boolean().optional(),
        block_action: z.enum(["none", "list", "block", "unblock"]).default("none"),
        phone_number: PhoneNumberSchema.optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: true,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if ((args.block_action === "block" || args.block_action === "unblock") && !args.phone_number) {
        return toolValidationError("phone_number is required when block_action is block or unblock.");
      }
      const isReadOnly =
        args.block_action === "list" &&
        args.silent_ai_calls === undefined &&
        args.auto_answer_unknown_calls === undefined &&
        args.block_140_telemarketers === undefined &&
        args.block_unknown_numbers === undefined &&
        args.block_hidden_numbers === undefined;
      return runPhoneRpc(bridge, extra as ProgressExtra, "Call Shields & Blocking", {
        tool: "configure_call_shields",
        args,
        is_write: !isReadOnly,
        summary: `Configure call shields (${args.block_action})`,
      });
    },
  );

  // ---------------------------------------------------------------------------
  // 4. CALL HISTORY, AI SUMMARIES, TRANSCRIPTS & OUTBOUND DIALING
  // ---------------------------------------------------------------------------
  server.registerTool(
    "get_call_history",
    {
      title: "Read Call Log, AI Summaries & Transcripts",
      description:
        "Reads AI-handled call summaries (including structured collected_slots & matched_branch), full AI call transcript by ai_call_id, regular Android call log (missed/received/dialed), or dismisses follow-up attention flags. Call action='ai_summaries' first to obtain the exact numeric ai_call_id before calling ai_transcript or dismiss_attention.",
      inputSchema: {
        action: z.enum(["ai_summaries", "ai_transcript", "device_call_log", "dismiss_attention"]),
        limit: z.number().int().min(1).max(40).default(10),
        only_needs_attention: z.boolean().default(false),
        ai_call_id: z.number().int().positive().optional(),
        call_type: z.enum(["all", "missed", "incoming", "outgoing"]).default("all"),
        query: z.string().trim().max(80).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      if ((args.action === "ai_transcript" || args.action === "dismiss_attention") && !args.ai_call_id) {
        return toolValidationError("ai_call_id is required for ai_transcript or dismiss_attention.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Call History (${args.action})`, {
        tool: "get_call_history",
        args,
        is_write: args.action === "dismiss_attention",
        summary: `Call history: ${args.action}`,
      });
    },
  );

  server.registerTool(
    "manage_scheduled_calls",
    {
      title: "Schedule, List, Cancel or Trigger Outbound AI Calls",
      description:
        "Schedules a future outbound AI call with an exact absolute timestamp (or delay_minutes converted at send time), lists upcoming calls, cancels one, or triggers it immediately. Call action='list' first to obtain the exact numeric schedule_id before calling cancel or trigger_now.",
      inputSchema: {
        action: z.enum(["list", "schedule", "cancel", "trigger_now"]),
        schedule_id: z.number().int().positive().optional(),
        recipient_name: z.string().trim().min(1).max(80).optional(),
        phone_number: PhoneNumberSchema.optional(),
        objective: z.string().trim().min(3).max(400).optional(),
        scheduled_at_iso: IsoTimestampSchema.optional(),
        delay_minutes: z.number().int().min(1).max(10_080).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: true,
        idempotentHint: false,
        openWorldHint: true,
      },
    },
    async (args, extra) => {
      const nowMs = Date.now();
      let scheduledAtMs: number | null = null;
      if (args.action === "schedule") {
        if (!args.phone_number || !args.objective) {
          return toolValidationError("phone_number and objective are required to schedule an AI call.");
        }
        if (args.scheduled_at_iso) {
          scheduledAtMs = Date.parse(args.scheduled_at_iso);
        } else if (args.delay_minutes != null) {
          scheduledAtMs = nowMs + args.delay_minutes * 60_000;
        } else {
          return toolValidationError("Provide scheduled_at_iso or delay_minutes.");
        }
        if (scheduledAtMs <= nowMs) {
          return toolValidationError("Scheduled call time must be in the future.");
        }
      }
      if ((args.action === "cancel" || args.action === "trigger_now") && !args.schedule_id) {
        return toolValidationError("schedule_id is required for cancel or trigger_now.");
      }
      return runPhoneRpc(bridge, extra as ProgressExtra, `Scheduled Calls (${args.action})`, {
        tool: "manage_scheduled_calls",
        args: {
          ...args,
          scheduled_at_ms: scheduledAtMs,
        },
        is_write: args.action !== "list",
        sent_at_ms: nowMs,
        expires_at_ms: scheduledAtMs,
        summary:
          args.action === "schedule"
            ? `Schedule AI call to ${args.recipient_name ?? args.phone_number}`
            : `Scheduled calls: ${args.action}`,
      });
    },
  );

  server.registerTool(
    "place_call_now",
    {
      title: "Place Immediate Phone Call (AI or Direct)",
      description:
        "Immediately dials a resolved phone number via Android TelecomManager.placeCall(). Use mode='ai' with a clear spoken objective for Jarvis to make the call, or mode='direct' for a normal voice call. Never queues offline (always live only).",
      inputSchema: {
        mode: z.enum(["ai", "direct"]),
        recipient_name: z.string().trim().min(1).max(80),
        phone_number: PhoneNumberSchema,
        objective: z.string().trim().max(400).optional(),
      },
      annotations: {
        readOnlyHint: false,
        destructiveHint: true,
        idempotentHint: false,
        openWorldHint: true,
      },
    },
    async (args, extra) => {
      if (args.mode === "ai" && (!args.objective || args.objective.trim().length < 3)) {
        return toolValidationError("objective is required when placing an immediate AI call.");
      }
      // Immediate calls are NEVER queued offline (is_write=false so a 10s offline timeout fails cleanly instead of randomly dialing hours later!)
      return runPhoneRpc(
        bridge,
        extra as ProgressExtra,
        `Place ${args.mode === "ai" ? "AI" : "Direct"} Call to ${args.recipient_name}`,
        {
          tool: "place_call_now",
          args,
          is_write: false,
          summary: `Call ${args.recipient_name} (${args.mode})`,
        },
      );
    },
  );

  // ---------------------------------------------------------------------------
  // 5. REUSABLE MCP PROMPTS
  // ---------------------------------------------------------------------------
  server.registerPrompt(
    "setup_callpilot",
    {
      title: "Initialize CallPilot From Scratch",
      description:
        "Guided setup workflow where you collaborate with the user to design their Voice Identity, global safety locks, contact groups, custom modes, and call policies, then push atomically via initialize_callpilot.",
    },
    async () => ({
      messages: [
        {
          role: "user",
          content: {
            type: "text",
            text:
              "Let's set up CallPilot from scratch. First call get_status and search_contacts (empty query) to inspect my phone state and top contacts. Then ask me brief, clear questions to define my voice/tone/language, global never-share safety locks, contact groups, custom modes/policies, and unknown-caller handling. Once I confirm, compile everything cleanly and call initialize_callpilot.",
          },
        },
      ],
    }),
  );

  server.registerPrompt(
    "daily_call_briefing",
    {
      title: "Daily CallPilot Briefing",
      description: "Summarizes active policies, unread AI calls, callbacks, missed calls, and pending schedules.",
    },
    async () => ({
      messages: [
        {
          role: "user",
          content: {
            type: "text",
            text:
              "Give me a concise CallPilot briefing: call get_status, get_call_history (ai_summaries, only_needs_attention=true), and get_call_history (device_call_log, call_type=missed, limit=10). Highlight anything urgent or needing a callback.",
          },
        },
      ],
    }),
  );

  return server;
}
