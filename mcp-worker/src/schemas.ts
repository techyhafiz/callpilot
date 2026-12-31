import { z } from "zod";

export const VoiceIdSchema = z.enum([
  "Charon",
  "Puck",
  "Aoede",
  "Kore",
  "Fenrir",
  "Leda",
  "Orus",
  "Zephyr",
]);

export const LanguagePrefSchema = z.enum(["HINDI", "ENGLISH", "ADAPTIVE"]);
export const DisclosureModeSchema = z.enum(["ADAPTIVE", "ALWAYS_UPFRONT", "SUBTLE_ASSISTANT"]);
export const ReplyLengthSchema = z.enum(["ULTRA_BRIEF", "BALANCED", "CONVERSATIONAL"]);
export const TargetScopeSchema = z.enum(["ANY", "UNKNOWN", "SAVED_CONTACTS", "GROUP", "CONTACTS"]);
export const RoutingActionSchema = z.enum([
  "RING_DIRECTLY",
  "SILENCE_RING",
  "REJECT_CALL",
  "SCREEN_WITH_AI",
]);
export const HandoffModeSchema = z.enum(["NEVER", "EMERGENCY_ONLY", "TOPICS_ONLY", "ALWAYS"]);
export const UnknownQuestionActionSchema = z.enum([
  "TAKE_MESSAGE_AND_FLAG",
  "TAKE_MESSAGE_ONLY",
]);
export const UrgencyLevelSchema = z.enum(["LOW", "NORMAL", "HIGH"]);
export const PolicyKindSchema = z.enum([
  "MODE",
  "TIMED_EVENT",
  "CONTACT_RULE",
  "GROUP_RULE",
  "UNKNOWN_CALLERS",
  "DEFAULT",
]);

export const PhoneNumberSchema = z
  .string()
  .trim()
  .refine((val) => {
    const digits = val.replace(/\D/g, "");
    return digits.length >= 6 && digits.length <= 16 && /^[+\d\s\-()]+$/.test(val);
  }, "Must be a valid phone number containing 6-16 digits (resolve names via search_contacts first).");

export const ContactFieldSchema = z.enum([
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
]);

export const IsoTimestampSchema = z
  .string()
  .trim()
  .refine((val) => !Number.isNaN(Date.parse(val)), "Must be a valid ISO-8601 timestamp with offset (e.g. 2026-12-29T17:00:00+05:30).");

export const OfflineVoiceConfigSchema = z.object({
  enabled: z.boolean().default(true),
  hindi_text: z.string().trim().max(400).default(""),
  english_text: z.string().trim().max(400).default(""),
  prompt_leave_message: z.boolean().default(true),
  record_caller_message: z.boolean().default(true),
  max_message_sec: z.number().int().min(10).max(90).default(30),
  voice_override: VoiceIdSchema.nullable().optional(),
});

export const VoiceIdentitySchema = z.object({
  owner_name: z.string().trim().min(1).max(60),
  assistant_name: z.string().trim().min(1).max(40).default("Jarvis"),
  default_voice: VoiceIdSchema.default("Charon"),
  default_tone: z.string().trim().min(1).max(60).default("friendly"),
  default_language: LanguagePrefSchema.default("HINDI"),
  reply_length: ReplyLengthSchema.default("BALANCED"),
  disclosure_mode: DisclosureModeSchema.default("ADAPTIVE"),
  global_never_share: z
    .array(z.string().trim().min(1).max(120))
    .max(30)
    .default(["OTPs", "passwords", "banking details"]),
  base_style_notes: z.string().trim().max(400).optional(),
  default_offline_voice: OfflineVoiceConfigSchema.optional(),
});

export const PolicyContactGroupSchema = z.object({
  id: z.string().trim().min(1).max(64).regex(/^[a-zA-Z0-9_\-]+$/, "Group ID must be alphanumeric with _ or -"),
  name: z.string().trim().min(1).max(60),
  member_numbers: z.array(PhoneNumberSchema).max(200).default([]),
  member_names: z.array(z.string().trim().min(1).max(80)).max(200).default([]),
  name_prefixes: z.array(z.string().trim().min(1).max(40)).max(30).default([]),
  name_suffixes: z.array(z.string().trim().min(1).max(40)).max(30).default([]),
  name_contains: z.array(z.string().trim().min(1).max(40)).max(30).default([]),
  notes: z.string().trim().max(240).optional(),
});

export const RepeatCallerBypassSchema = z.object({
  enabled: z.boolean().default(false),
  min_calls: z.number().int().min(2).max(5).default(2),
  window_minutes: z.number().int().min(1).max(60).default(5),
});

export const PolicyMatcherSchema = z
  .object({
    target: TargetScopeSchema,
    group_id: z.string().trim().min(1).max(64).optional(),
    contact_numbers: z.array(PhoneNumberSchema).max(50).optional(),
    contact_names: z.array(z.string().trim().min(1).max(80)).max(50).optional(),
    starts_at_iso: IsoTimestampSchema.optional(),
    expires_at_iso: IsoTimestampSchema.optional(),
    duration_minutes: z.number().int().min(1).max(43_200).optional(),
    recurring_days: z.array(z.number().int().min(1).max(7)).max(7).optional(),
    ist_start_hour: z.number().int().min(0).max(23).optional(),
    ist_end_hour: z.number().int().min(1).max(24).optional(),
  })
  .superRefine((m, ctx) => {
    if (m.target === "GROUP" && !m.group_id) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message: "matcher.group_id is required when matcher.target is GROUP",
      });
    }
    if (m.target === "CONTACTS" && (!m.contact_numbers || m.contact_numbers.length === 0)) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message: "matcher.contact_numbers must contain at least one resolved phone number when target is CONTACTS",
      });
    }
  });

export const RoutingConfigSchema = z.object({
  action: RoutingActionSchema,
  answer_delay_sec: z.number().int().min(0).max(25).default(3),
  silent_speaker: z.boolean().default(true),
  max_call_duration_sec: z.number().int().min(20).max(600).default(300),
  repeat_caller_bypass: RepeatCallerBypassSchema.default({
    enabled: false,
    min_calls: 2,
    window_minutes: 5,
  }),
});

export const HandoffConfigSchema = z
  .object({
    mode: HandoffModeSchema.default("EMERGENCY_ONLY"),
    allowed_topics: z.array(z.string().trim().min(1).max(60)).max(20).default([]),
  })
  .superRefine((h, ctx) => {
    if (h.mode === "TOPICS_ONLY" && h.allowed_topics.length === 0) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message: "handoff.allowed_topics must be non-empty when handoff.mode is TOPICS_ONLY",
      });
    }
  });

export const DialogueBranchSchema = z.object({
  id: z.string().trim().min(1).max(48),
  if_topics: z.array(z.string().trim().min(1).max(40)).min(1).max(15),
  say_directive: z.string().trim().min(1).max(280),
  save_urgency: UrgencyLevelSchema.default("NORMAL"),
  allow_handoff: z.boolean().default(false),
  end_call_after: z.boolean().default(false),
});

export const DialoguePlanSchema = z.object({
  opening_line: z.string().trim().max(220).optional(),
  approved_facts: z.record(z.string().trim().min(1).max(40), z.string().trim().min(1).max(240)).default({}),
  forbidden_topics: z.array(z.string().trim().min(1).max(80)).max(20).default([]),
  required_slots: z.array(z.string().trim().min(1).max(40)).max(10).default(["caller_name", "reason"]),
  branches: z.array(DialogueBranchSchema).max(12).default([]),
  on_unknown_question: UnknownQuestionActionSchema.default("TAKE_MESSAGE_AND_FLAG"),
  voice_override: VoiceIdSchema.nullable().optional(),
  tone_override: z.string().trim().max(60).nullable().optional(),
  language_override: LanguagePrefSchema.nullable().optional(),
});

export const CallPolicyInputSchema = z.object({
  id: z.string().trim().min(1).max(64).regex(/^[a-zA-Z0-9_\-]+$/, "Policy ID must be alphanumeric with _ or -"),
  name: z.string().trim().min(1).max(80),
  kind: PolicyKindSchema,
  priority: z.number().int().min(1).max(1000).default(100),
  enabled: z.boolean().default(true),
  active: z.boolean().default(true),
  matcher: PolicyMatcherSchema,
  routing: RoutingConfigSchema,
  handoff: HandoffConfigSchema.default({ mode: "EMERGENCY_ONLY", allowed_topics: [] }),
  dialogue: DialoguePlanSchema.default({
    approved_facts: {},
    forbidden_topics: [],
    required_slots: ["caller_name", "reason"],
    branches: [],
    on_unknown_question: "TAKE_MESSAGE_AND_FLAG",
  }),
  offline_voice: OfflineVoiceConfigSchema.optional(),
});

export const InitializeCallPilotInputSchema = z.object({
  voice_identity: VoiceIdentitySchema,
  groups: z.array(PolicyContactGroupSchema).max(30).default([]),
  policies: z.array(CallPolicyInputSchema).max(50).default([]),
  dictionary_words: z.array(z.string().trim().min(1).max(60)).max(200).default([]),
  replace_existing: z.boolean().default(true),
});

export function resolvePolicyTimestamps(
  policy: z.infer<typeof CallPolicyInputSchema>,
  nowMs: number,
): { compiled: Record<string, unknown>; expiresAtMs: number | null; error?: string } {
  const m = policy.matcher;
  let startsAtMs: number | null = null;
  let expiresAtMs: number | null = null;

  if (m.starts_at_iso) {
    startsAtMs = Date.parse(m.starts_at_iso);
  }
  if (m.expires_at_iso) {
    expiresAtMs = Date.parse(m.expires_at_iso);
  } else if (m.duration_minutes != null) {
    const base = startsAtMs ?? nowMs;
    expiresAtMs = base + m.duration_minutes * 60_000;
  }

  if (expiresAtMs != null && expiresAtMs <= nowMs) {
    return {
      compiled: {},
      expiresAtMs,
      error: "Policy expiry time is already in the past. Provide a future expires_at_iso or positive duration_minutes.",
    };
  }
  if (startsAtMs != null && expiresAtMs != null && expiresAtMs <= startsAtMs) {
    return {
      compiled: {},
      expiresAtMs,
      error: "Policy expires_at_iso must be after starts_at_iso.",
    };
  }

  const compiled = {
    id: policy.id,
    name: policy.name,
    kind: policy.kind,
    priority: policy.priority,
    enabled: policy.enabled,
    active: policy.active,
    matcher: {
      target: m.target,
      group_id: m.group_id ?? null,
      contact_numbers: m.contact_numbers ?? [],
      contact_names: m.contact_names ?? [],
      starts_at_ms: startsAtMs,
      expires_at_ms: expiresAtMs,
      recurring_days: m.recurring_days ?? [],
      ist_start_hour: m.ist_start_hour ?? null,
      ist_end_hour: m.ist_end_hour ?? null,
    },
    routing: policy.routing,
    handoff: policy.handoff,
    dialogue: policy.dialogue,
    offline_voice: policy.offline_voice ?? null,
  };
  return { compiled, expiresAtMs };
}
