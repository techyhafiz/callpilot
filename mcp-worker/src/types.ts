export interface Env {
  OAUTH_KV?: KVNamespace;
  CALLPILOT_BRIDGE: DurableObjectNamespace;
  ADMIN_PASSPHRASE: string;
  FIREBASE_PROJECT_ID?: string;
  FIREBASE_CLIENT_EMAIL?: string;
  FIREBASE_PRIVATE_KEY?: string;
  DEVICE_TOKEN?: string;
  MCP_BEARER_TOKEN?: string;
  MCP_RESOURCE_URL?: string;
  MCP_RPC_TIMEOUT_MS?: string;
  OFFLINE_QUEUE_TTL_SECONDS?: string;
}

export type VoiceId =
  | "Charon"
  | "Puck"
  | "Aoede"
  | "Kore"
  | "Fenrir"
  | "Leda"
  | "Orus"
  | "Zephyr";

export type LanguagePref = "HINDI" | "ENGLISH" | "ADAPTIVE";
export type DisclosureMode = "ADAPTIVE" | "ALWAYS_UPFRONT" | "SUBTLE_ASSISTANT";
export type ReplyLengthPref = "ULTRA_BRIEF" | "BALANCED" | "CONVERSATIONAL";
export type TargetScope = "ANY" | "UNKNOWN" | "SAVED_CONTACTS" | "GROUP" | "CONTACTS";
export type RoutingAction = "RING_DIRECTLY" | "SILENCE_RING" | "REJECT_CALL" | "SCREEN_WITH_AI";
export type HandoffMode = "NEVER" | "EMERGENCY_ONLY" | "TOPICS_ONLY" | "ALWAYS";
export type UnknownQuestionAction = "TAKE_MESSAGE_AND_FLAG" | "TAKE_MESSAGE_ONLY";
export type UrgencyLevel = "LOW" | "NORMAL" | "HIGH";

export interface VoiceIdentity {
  owner_name: string;
  assistant_name: string;
  default_voice: VoiceId;
  default_tone: string;
  default_language: LanguagePref;
  reply_length: ReplyLengthPref;
  disclosure_mode: DisclosureMode;
  global_never_share: string[];
  base_style_notes?: string;
}

export interface PolicyContactGroup {
  id: string;
  name: string;
  member_numbers: string[];
  member_names: string[];
  name_prefixes?: string[];
  name_suffixes?: string[];
  name_contains?: string[];
  notes?: string;
}

export interface RepeatCallerBypass {
  enabled: boolean;
  min_calls: number;
  window_minutes: number;
}

export interface PolicyMatcher {
  target: TargetScope;
  group_id?: string;
  contact_numbers?: string[];
  contact_names?: string[];
  starts_at_ms?: number | null;
  expires_at_ms?: number | null;
  recurring_days?: number[]; // 1=Mon .. 7=Sun
  ist_start_hour?: number | null; // 0..23
  ist_end_hour?: number | null; // 0..24
}

export interface RoutingConfig {
  action: RoutingAction;
  answer_delay_sec: number;
  silent_speaker: boolean;
  max_call_duration_sec: number; // default 300 (5 min), polite wrap-up 15s before end
  repeat_caller_bypass: RepeatCallerBypass;
}

export interface HandoffConfig {
  mode: HandoffMode;
  allowed_topics: string[];
}

export interface DialogueBranch {
  id: string;
  if_topics: string[];
  say_directive: string;
  save_urgency: UrgencyLevel;
  allow_handoff: boolean;
  end_call_after: boolean;
}

export interface DialoguePlan {
  opening_line?: string;
  approved_facts: Record<string, string>;
  forbidden_topics: string[];
  required_slots: string[];
  branches: DialogueBranch[];
  on_unknown_question: UnknownQuestionAction;
  voice_override?: VoiceId | null;
  tone_override?: string | null;
  language_override?: LanguagePref | null;
}

export interface CallPolicy {
  id: string;
  name: string;
  kind: "MODE" | "TIMED_EVENT" | "CONTACT_RULE" | "GROUP_RULE" | "UNKNOWN_CALLERS" | "DEFAULT";
  priority: number; // higher wins within same specificity tier
  enabled: boolean;
  active: boolean; // for MODE policies: whether currently toggled active
  matcher: PolicyMatcher;
  routing: RoutingConfig;
  handoff: HandoffConfig;
  dialogue: DialoguePlan;
  created_at_ms?: number;
  updated_at_ms?: number;
}

export interface DeviceCommandEnvelope {
  req_id: string;
  command_id: string;
  tool: string;
  args: Record<string, unknown>;
  sent_at_ms: number;
  expires_at_ms: number | null;
  summary: string;
  is_write: boolean;
}

export interface DeviceReplyPayload {
  req_id: string;
  command_id: string;
  ok: boolean;
  data?: Record<string, unknown>;
  error?: string;
  skipped_expired?: boolean;
  phone_now_ms?: number;
}

export interface PendingQueueItem {
  queue_id: string;
  command_id: string;
  tool: string;
  args: Record<string, unknown>;
  sent_at_ms: number;
  expires_at_ms: number | null;
  summary: string;
  created_at_ms: number;
}

export type DeliveryStatus =
  | "CONFIRMED_ON_PHONE"
  | "QUEUED_PHONE_OFFLINE"
  | "FAILED_PHONE_OFFLINE"
  | "FAILED_NOT_PAIRED"
  | "FAILED_ON_PHONE"
  | "EXECUTED_ON_CLOUD";

export interface DispatchOutcome {
  delivery_status: DeliveryStatus;
  command_id: string;
  sent_at_ms: number;
  sent_at_ist: string;
  expires_at_ms?: number | null;
  expires_at_ist?: string | null;
  round_trip_ms?: number;
  queue_id?: string;
  data?: Record<string, unknown>;
  error?: string;
  timeline: string[];
}

export function formatIst(epochMs: number): string {
  const istMs = epochMs + 330 * 60_000;
  const d = new Date(istMs);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}T${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}:${pad(d.getUTCSeconds())}+05:30`;
}
