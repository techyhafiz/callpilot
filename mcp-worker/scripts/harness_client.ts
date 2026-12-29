import { readFileSync } from "node:fs";
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { CallPilotBridgeEngine, type BridgeStoreAdapter } from "../src/bridge-do.js";
import type { SendFcmOptions, SendFcmResult } from "../src/fcm.js";
import { createCallPilotMcpServer, type BridgeTransport } from "../src/mcp-server.js";
import type { DeviceReplyPayload, Env, PendingQueueItem } from "../src/types.js";

export const WORKER_PORT = 8788;
export const WORKER_URL = `http://127.0.0.1:${WORKER_PORT}`;
export const PHONE_URL = "http://127.0.0.1:8789";
export const DEVICE_TOKEN = "cpdev_local_harness_token";

export class InMemoryBridgeStore implements BridgeStoreAdapter {
  private readonly meta = new Map<string, string>();
  private readonly queue = new Map<string, PendingQueueItem>();

  clear(): void {
    this.meta.clear();
    this.queue.clear();
  }
  getMeta(key: string): string | null {
    return this.meta.get(key) ?? null;
  }
  setMeta(key: string, value: string): void {
    this.meta.set(key, value);
  }
  deleteMeta(key: string): void {
    this.meta.delete(key);
  }
  insertQueueItem(item: PendingQueueItem): void {
    this.queue.set(item.queue_id, item);
  }
  listQueueItems(nowMs: number): PendingQueueItem[] {
    return [...this.queue.values()]
      .filter((i) => i.expires_at_ms == null || i.expires_at_ms > nowMs)
      .sort((a, b) => a.created_at_ms - b.created_at_ms);
  }
  deleteQueueItem(queueId: string): boolean {
    return this.queue.delete(queueId);
  }
  deleteAllQueueItems(): number {
    const n = this.queue.size;
    this.queue.clear();
    return n;
  }
  pruneExpiredQueueItems(nowMs: number): number {
    let count = 0;
    for (const [k, v] of this.queue.entries()) {
      if (v.expires_at_ms != null && v.expires_at_ms <= nowMs) {
        this.queue.delete(k);
        count++;
      }
    }
    return count;
  }
}

export interface RecordedFcmPush {
  kind: string;
  priority: string;
  ttlSeconds: number;
  collapseKey?: string;
  data: Record<string, string>;
  deliveredToPhone: boolean;
}

export interface ToolCallTrace {
  name: string;
  args: Record<string, unknown>;
  isError: boolean;
  deliveryStatus: string | null;
  progressCount: number;
  text: string;
  structuredContent: Record<string, unknown> | null;
}

export interface LocalMcpEnvironment {
  store: InMemoryBridgeStore;
  engine: CallPilotBridgeEngine;
  fcmLog: RecordedFcmPush[];
  setPhoneOffline(offline: boolean): void;
  setRpcTimeoutMs(ms: number): void;
  resetAll(nowMs?: number): Promise<void>;
  close(): Promise<void>;
}

function readNodeBody(req: IncomingMessage): Promise<string> {
  return new Promise((resolve, reject) => {
    const chunks: Uint8Array[] = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

function writeNodeJson(res: ServerResponse, status: number, payload: unknown): void {
  res.statusCode = status;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.end(JSON.stringify(payload));
}

export async function startLocalMcpServer(): Promise<LocalMcpEnvironment> {
  const store = new InMemoryBridgeStore();
  const fcmLog: RecordedFcmPush[] = [];
  let phoneOffline = false;
  let rpcTimeoutMs = 4500;

  const envObj = {
    ADMIN_PASSPHRASE: "local-test-pass",
    FIREBASE_PROJECT_ID: "local-test-project",
    DEVICE_TOKEN,
    MCP_RPC_TIMEOUT_MS: String(rpcTimeoutMs),
    OFFLINE_QUEUE_TTL_SECONDS: "86400",
  } as unknown as Env;

  const sendFcm = async (_env: Env, opts: SendFcmOptions): Promise<SendFcmResult> => {
    const rec: RecordedFcmPush = {
      kind: opts.data.kind ?? "",
      priority: opts.priority,
      ttlSeconds: opts.ttlSeconds,
      collapseKey: opts.collapseKey,
      data: opts.data,
      deliveredToPhone: !phoneOffline,
    };
    fcmLog.push(rec);
    if (phoneOffline) {
      return { ok: true, messageName: "projects/local/messages/offline-buffered" };
    }
    // Deliver asynchronously to Android Robolectric phone server (just like real FCM!)
    void fetch(`${PHONE_URL}/fcm`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ data: opts.data }),
    }).catch(() => {
      // Ignore simulated transport drops
    });
    return { ok: true, messageName: `projects/local/messages/${fcmLog.length}` };
  };

  let engine = new CallPilotBridgeEngine(store, envObj, sendFcm);

  const getBridgeTransport = (): BridgeTransport => ({
    dispatch: (input) =>
      engine.dispatchCommand({
        ...input,
        timeout_ms: input.timeout_ms ?? rpcTimeoutMs,
      }),
    listQueue: async () => engine.listPendingQueue(),
    discardQueue: async (id) => engine.discardPendingQueue(id),
    getBridgeInfo: async () => engine.getBridgeInfo(),
  });

  const server: Server = createServer((req, res) => {
    void (async () => {
      const url = new URL(req.url ?? "/", WORKER_URL);
      const path = url.pathname;
      const method = req.method ?? "GET";

      try {
        if (path === "/mcp") {
          const bodyStr = method === "POST" ? await readNodeBody(req) : undefined;
          const headers = new Headers();
          for (const [k, v] of Object.entries(req.headers)) {
            if (typeof v === "string") headers.set(k, v);
          }
          const webReq = new Request(url.toString(), {
            method,
            headers,
            body: method === "POST" ? bodyStr : undefined,
          });
          const transport = new WebStandardStreamableHTTPServerTransport({
            sessionIdGenerator: undefined,
          });
          const mcpServer = createCallPilotMcpServer(getBridgeTransport());
          await mcpServer.connect(transport);
          const webRes = await transport.handleRequest(webReq);
          const txt = await webRes.text();
          res.writeHead(webRes.status, {
            "Content-Type":
              webRes.headers.get("content-type") ?? "application/json; charset=utf-8",
          });
          if (txt.length > 0) {
            res.write(txt);
          }
          res.end();
          return;
        }

        if (path.startsWith("/api/device/")) {
          const auth = String(req.headers["authorization"] ?? "");
          const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
          const valid = await engine.verifyDeviceBearer(token);
          if (!valid) {
            writeNodeJson(res, 401, { error: "Unauthorized device token" });
            return;
          }
          if (method === "POST" && path === "/api/device/register") {
            const body = JSON.parse(await readNodeBody(req)) as {
              fcm_token: string;
              device_name?: string;
              app_version?: string;
              initialized?: boolean;
            };
            writeNodeJson(res, 200, engine.registerDevice(body));
            return;
          }
          if (method === "POST" && path === "/api/device/reply") {
            const body = JSON.parse(await readNodeBody(req)) as DeviceReplyPayload;
            writeNodeJson(res, 200, engine.submitDeviceReply(body));
            return;
          }
          if (method === "GET" && path.startsWith("/api/device/payload/")) {
            const reqId = decodeURIComponent(path.slice("/api/device/payload/".length));
            const env = engine.fetchTransientPayload(reqId);
            if (!env) {
              writeNodeJson(res, 404, { error: "Not found" });
            } else {
              writeNodeJson(res, 200, env);
            }
            return;
          }
          if (method === "GET" && path === "/api/device/pending") {
            writeNodeJson(res, 200, { items: engine.listPendingQueue() });
            return;
          }
          if (method === "POST" && path === "/api/device/ack") {
            const body = JSON.parse(await readNodeBody(req)) as { queue_ids: string[] };
            writeNodeJson(res, 200, engine.ackPendingQueue(body.queue_ids ?? []));
            return;
          }
        }

        writeNodeJson(res, 404, { error: "Not found" });
      } catch (err) {
        writeNodeJson(res, 500, { error: err instanceof Error ? err.message : String(err) });
      }
    })();
  });

  await new Promise<void>((resolve) => server.listen(WORKER_PORT, "127.0.0.1", resolve));

  return {
    store,
    get engine() {
      return engine;
    },
    fcmLog,
    setPhoneOffline(offline: boolean) {
      phoneOffline = offline;
      rpcTimeoutMs = offline ? 500 : 4500;
    },
    setRpcTimeoutMs(ms: number) {
      rpcTimeoutMs = ms;
    },
    async resetAll(nowMs?: number) {
      phoneOffline = false;
      rpcTimeoutMs = 4500;
      fcmLog.length = 0;
      store.clear();
      engine = new CallPilotBridgeEngine(store, envObj, sendFcm);
      engine.registerDevice({
        fcm_token: "fcm_local_harness_token",
        device_name: "Robolectric-Pixel",
        app_version: "test",
        initialized: false,
      });
      await phonePost("/sim/reset", nowMs != null ? { now_ms: nowMs } : {});
    },
    async close() {
      await new Promise<void>((resolve) => server.close(() => resolve()));
    },
  };
}

// ---------------------------------------------------------------------------
// Phone Harness HTTP helpers (127.0.0.1:8789)
// ---------------------------------------------------------------------------
export async function phoneGet<T = Record<string, unknown>>(path: string): Promise<T> {
  const r = await fetch(`${PHONE_URL}${path}`);
  if (!r.ok) throw new Error(`Phone GET ${path} failed: ${r.status}`);
  return (await r.json()) as T;
}

export async function phonePost<T = Record<string, unknown>>(
  path: string,
  body: Record<string, unknown> = {},
): Promise<T> {
  const r = await fetch(`${PHONE_URL}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  if (!r.ok) throw new Error(`Phone POST ${path} failed: ${r.status}`);
  return (await r.json()) as T;
}

export interface CallEvaluationResponse {
  action: "RING_DIRECTLY" | "SILENCE_RING" | "REJECT_CALL" | "SCREEN_WITH_AI";
  winning_policy_id: string | null;
  winning_policy_name: string | null;
  matched_group_id: string | null;
  repeat_bypass_triggered: boolean;
  reason: string;
  allow_handoff_tool: boolean;
  effective_forbidden_topics: string[];
  effective_voice: string;
  effective_tone: string;
  effective_language: string;
  answer_delay_sec: number;
  silent_speaker: boolean;
  max_call_duration_sec: number;
  polite_wrap_up_at_sec: number;
  compiled_prompt: string;
}

export function evaluateCall(input: {
  caller_number?: string;
  caller_name?: string;
  is_saved_contact?: boolean;
  now_ms?: number;
  recent_ring_timestamps_ms?: number[];
}): Promise<CallEvaluationResponse> {
  return phonePost<CallEvaluationResponse>("/sim/evaluate-call", input);
}

export interface PhoneStateSnapshot {
  policy_state: {
    initialized: boolean;
    global_ai_paused: boolean;
    offline_busy_fallback_active: boolean;
    voice_identity: {
      owner_name: string;
      assistant_name: string;
      default_voice: string;
      default_tone: string;
      default_language: string;
      global_never_share: string[];
    };
    groups: Array<{
      id: string;
      name: string;
      member_numbers: string[];
      member_names: string[];
      name_prefixes: string[];
      name_suffixes: string[];
      name_contains: string[];
    }>;
    policies: Array<{
      id: string;
      name: string;
      kind: string;
      priority: number;
      enabled: boolean;
      active: boolean;
      matcher: {
        target: string;
        group_id: string | null;
        contact_numbers: string[];
        contact_names: string[];
        starts_at_ms: number | null;
        expires_at_ms: number | null;
        recurring_days: number[];
        ist_start_hour: number | null;
        ist_end_hour: number | null;
      };
      routing: {
        action: string;
        answer_delay_sec: number;
        silent_speaker: boolean;
        max_call_duration_sec: number;
        repeat_caller_bypass: { enabled: boolean; min_calls: number; window_minutes: number };
      };
      handoff: { mode: string; allowed_topics: string[] };
      dialogue: {
        opening_line: string;
        approved_facts: Record<string, string>;
        forbidden_topics: string[];
        required_slots: string[];
        branches: Array<{ id: string; if_topics: string[]; say_directive: string; allow_handoff: boolean; end_call_after: boolean }>;
        voice_override: string | null;
        tone_override: string | null;
        language_override: string | null;
      };
    }>;
  };
  scheduled_calls: Array<{
    id: number;
    recipient_name: string;
    phone_number: string;
    objective: string;
    status: string;
    scheduled_at_ms: number;
  }>;
  aliases: Array<{ alias: string; contact_name: string; phone_number: string }>;
  call_records: Array<{ id: number; caller_name: string; needs_attention: boolean; attention_dismissed: boolean }>;
  dictionary_words: string[];
  speed_dial: Array<{ slot: number; name: string; phone_number: string }>;
  contacts: Array<{ name: string; phone_number: string; starred: boolean }>;
  blocked_numbers: string[];
  placed_calls: Array<{ mode: string; recipient_name: string; phone_number: string; objective: string }>;
  fcm_received_count: number;
  shields: {
    silent_ai_calls: boolean;
    auto_answer_unknown_calls: boolean;
    block_140_telemarketers: boolean;
    block_unknown_numbers: boolean;
    block_hidden_numbers: boolean;
  };
}

export function getPhoneState(): Promise<PhoneStateSnapshot> {
  return phoneGet<PhoneStateSnapshot>("/sim/state");
}

// ---------------------------------------------------------------------------
// Real MCP Client over HTTP (127.0.0.1:8788/mcp)
// ---------------------------------------------------------------------------
interface McpRpcResponse {
  messages: Array<Record<string, unknown>>;
}

async function mcpRequest(body: Record<string, unknown>): Promise<McpRpcResponse> {
  const res = await fetch(`${WORKER_URL}/mcp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
    },
    body: JSON.stringify(body),
  });
  const raw = await res.text();
  const messages: Array<Record<string, unknown>> = [];
  if (res.headers.get("content-type")?.includes("text/event-stream")) {
    for (const line of raw.split("\n")) {
      if (line.startsWith("data: ")) {
        messages.push(JSON.parse(line.slice(6)) as Record<string, unknown>);
      }
    }
  } else if (raw.trim()) {
    messages.push(JSON.parse(raw) as Record<string, unknown>);
  }
  return { messages };
}

export interface McpToolDefinition {
  name: string;
  description: string;
  inputSchema: Record<string, unknown>;
}

export async function mcpInitializeAndListTools(): Promise<{
  instructions: string;
  tools: McpToolDefinition[];
}> {
  const initRes = await mcpRequest({
    jsonrpc: "2.0",
    id: 1,
    method: "initialize",
    params: {
      protocolVersion: "2025-11-25",
      capabilities: {},
      clientInfo: { name: "callpilot-50-runner", version: "1.0.0" },
    },
  });
  const instructions =
    ((initRes.messages[0]?.result as { instructions?: string } | undefined)?.instructions) ?? "";

  const listRes = await mcpRequest({
    jsonrpc: "2.0",
    id: 2,
    method: "tools/list",
    params: {},
  });
  const tools =
    ((listRes.messages[0]?.result as { tools?: McpToolDefinition[] } | undefined)?.tools) ?? [];
  return { instructions, tools };
}

let rpcSeq = 100;

export async function mcpCallTool(
  name: string,
  args: Record<string, unknown>,
): Promise<ToolCallTrace> {
  const id = ++rpcSeq;
  const res = await mcpRequest({
    jsonrpc: "2.0",
    id,
    method: "tools/call",
    params: {
      name,
      arguments: args,
      _meta: { progressToken: `prog_${id}` },
    },
  });
  const progressCount = res.messages.filter((m) => m.method === "notifications/progress").length;
  const finalMsg = res.messages.find((m) => m.id === id) ?? res.messages[res.messages.length - 1] ?? {};
  const rpcError = finalMsg.error as { message?: string } | undefined;
  if (rpcError) {
    return {
      name,
      args,
      isError: true,
      deliveryStatus: "RPC_ERROR",
      progressCount,
      text: `JSON-RPC error: ${rpcError.message ?? JSON.stringify(rpcError)}`,
      structuredContent: null,
    };
  }
  const result = (finalMsg.result ?? {}) as {
    isError?: boolean;
    content?: Array<{ type: string; text?: string }>;
    structuredContent?: Record<string, unknown>;
  };
  const text = (result.content ?? []).map((c) => c.text ?? "").join("\n");
  const sc = result.structuredContent ?? null;
  const deliveryStatus =
    sc && typeof sc.delivery_status === "string" ? sc.delivery_status : null;
  return {
    name,
    args,
    isError: Boolean(result.isError),
    deliveryStatus,
    progressCount,
    text,
    structuredContent: sc,
  };
}

// ---------------------------------------------------------------------------
// Gemini Interactions API Agent (v1, reads key in memory ONLY)
// ---------------------------------------------------------------------------
export function readGeminiApiKeyFromLocalProperties(): string {
  const lpPath = process.env.CALLPILOT_LOCAL_PROPERTIES ?? "../local.properties";
  const raw = readFileSync(lpPath, "utf8");
  const m = raw.match(/^GEMINI_API_KEY=(.+)$/m);
  if (!m) throw new Error(`GEMINI_API_KEY not found in ${lpPath}`);
  return m[1].trim();
}

function sanitizeJsonSchema(node: unknown): unknown {
  if (Array.isArray(node)) {
    return node.map(sanitizeJsonSchema);
  }
  if (!node || typeof node !== "object") {
    return node;
  }
  const src = node as Record<string, unknown>;
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(src)) {
    if (
      k === "$schema" ||
      k === "propertyNames" ||
      k === "additionalProperties" ||
      k === "exclusiveMinimum" ||
      k === "exclusiveMaximum" ||
      k === "patternProperties"
    ) {
      continue;
    }
    if (k === "anyOf" && Array.isArray(v)) {
      // Collapse nullable ["string", "null"] union into clean base schema + nullable: true
      const nonNull = v.filter(
        (opt) => !(opt && typeof opt === "object" && (opt as Record<string, unknown>).type === "null"),
      );
      if (nonNull.length === 1 && typeof nonNull[0] === "object") {
        Object.assign(out, sanitizeJsonSchema(nonNull[0]) as Record<string, unknown>);
        continue;
      }
    }
    out[k] = sanitizeJsonSchema(v);
  }
  if (out.type === "object" && !out.properties && !("additionalProperties" in src)) {
    out.properties = {};
  }
  return out;
}

export function buildGeminiToolDeclarations(tools: McpToolDefinition[]): Array<Record<string, unknown>> {
  return tools.map((t) => ({
    type: "function",
    name: t.name,
    description: t.description,
    parameters: sanitizeJsonSchema(t.inputSchema),
  }));
}

interface InteractionStep {
  type: string;
  id?: string;
  name?: string;
  arguments?: Record<string, unknown>;
  content?: Array<{ type: string; text?: string }>;
}

interface InteractionResponse {
  id: string;
  status: string;
  steps?: InteractionStep[];
  error?: { message?: string };
}

export class GeminiMcpAgent {
  private previousInteractionId: string | undefined;
  private readonly models: string[];

  constructor(
    private readonly apiKey: string,
    private readonly systemInstruction: string,
    private readonly geminiTools: Array<Record<string, unknown>>,
    primaryModel = "gemini-3.5-flash-lite",
  ) {
    this.models = [primaryModel, "gemini-helium", "gemini-4-hydrogen"].filter(
      (v, idx, arr) => arr.indexOf(v) === idx,
    );
  }

  private async callInteractionsApi(
    input: string | Array<Record<string, unknown>>,
  ): Promise<InteractionResponse> {
    let lastError = "Unknown error";
    for (const model of this.models) {
      for (let attempt = 0; attempt < 3; attempt++) {
        const payload: Record<string, unknown> = {
          model,
          system_instruction: this.systemInstruction,
          input,
          tools: this.geminiTools,
          generation_config: {
            temperature: 0.1,
          },
        };
        if (this.previousInteractionId) {
          payload.previous_interaction_id = this.previousInteractionId;
        }
        try {
          const res = await fetch("https://generativelanguage.googleapis.com/v1/interactions", {
            method: "POST",
            headers: {
              "Content-Type": "application/json",
              "x-goog-api-key": this.apiKey,
            },
            body: JSON.stringify(payload),
            signal: AbortSignal.timeout(45_000),
          });
          const txt = await res.text();
          if (res.status === 429 || res.status >= 500) {
            lastError = `${model} HTTP ${res.status}: ${txt.slice(0, 220)}`;
            await new Promise((r) => setTimeout(r, 1500 * (attempt + 1)));
            continue;
          }
          if (!res.ok) {
            // If previous_interaction_id caused a model-mismatch error, try next attempt cleanly
            lastError = `${model} HTTP ${res.status}: ${txt.slice(0, 350)}`;
            if (txt.includes("thinking_level")) {
              delete (payload.generation_config as Record<string, unknown>).thinking_level;
              continue;
            }
            break;
          }
          const json = JSON.parse(txt) as InteractionResponse;
          const steps = json.steps ?? [];
          const hasAnyActionOrText = steps.some(
            (s) =>
              (s.type === "function_call" && s.name && s.id) ||
              (s.type === "model_output" && (s.content ?? []).some((c) => c.type === "text" && (c.text ?? "").trim().length > 0)),
          );
          if (!hasAnyActionOrText && attempt < 2) {
            lastError = `${model} empty response (status=${json.status})`;
            await new Promise((r) => setTimeout(r, 1000));
            continue;
          }
          if (json.id) {
            this.previousInteractionId = json.id;
          }
          return json;
        } catch (err) {
          lastError = `${model} network/timeout: ${err instanceof Error ? err.message : String(err)}`;
          await new Promise((r) => setTimeout(r, 1000 * (attempt + 1)));
        }
      }
    }
    throw new Error(`Gemini Interactions API failed across all fallbacks: ${lastError}`);
  }

  async sendUserTurn(
    userMessage: string,
    maxToolRounds = 12,
  ): Promise<{ replyText: string; toolCalls: ToolCallTrace[] }> {
    const toolCalls: ToolCallTrace[] = [];
    let interaction = await this.callInteractionsApi(userMessage);

    for (let round = 0; round < maxToolRounds; round++) {
      const steps = interaction.steps ?? [];
      const calls = steps.filter((s) => s.type === "function_call" && s.name && s.id);
      if (calls.length === 0) {
        const textParts: string[] = [];
        for (const step of steps) {
          if (step.type === "model_output" && step.content) {
            for (const c of step.content) {
              if (c.type === "text" && c.text) textParts.push(c.text);
            }
          }
        }
        const replyText = textParts.join("\n").trim();
        if (!replyText && round === 0) {
          console.log(`        [DEBUG EMPTY INTERACTION] status=${interaction.status} steps=${JSON.stringify(steps).slice(0, 350)}`);
        } else if (!replyText) {
          console.log(`        [DEBUG EMPTY INTERACTION round=${round}] status=${interaction.status} steps=${JSON.stringify(steps).slice(0, 350)}`);
        }
        return { replyText, toolCalls };
      }

      const results: Array<Record<string, unknown>> = [];
      for (const call of calls) {
        const trace = await mcpCallTool(call.name!, call.arguments ?? {});
        toolCalls.push(trace);
        results.push({
          type: "function_result",
          call_id: call.id,
          name: call.name,
          result: [{ type: "text", text: trace.text }],
        });
      }
      interaction = await this.callInteractionsApi(results);
    }

    return {
      replyText: "[MAX_TOOL_ROUNDS_EXCEEDED]",
      toolCalls,
    };
  }
}
