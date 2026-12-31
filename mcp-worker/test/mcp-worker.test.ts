import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { describe, expect, it, vi } from "vitest";

vi.mock("@cloudflare/workers-oauth-provider", () => ({
  AuthorizationError: class AuthorizationError extends Error {
    description = "";
  },
  OAuthProvider: class OAuthProvider {
    constructor(_config: unknown) {}
    async fetch() {
      return new Response("OAuthProvider mock", { status: 401 });
    }
  },
}));
import { renderAuthorizePage, renderPairPage } from "../src/auth-ui.js";
import {
  CallPilotBridgeEngine,
  type BridgeStoreAdapter,
} from "../src/bridge-do.js";
import type { SendFcmOptions, SendFcmResult } from "../src/fcm.js";
import { handleDefaultRoute, handleWorkerFetch } from "../src/index.js";
import {
  CALLPILOT_SERVER_INSTRUCTIONS,
  createCallPilotMcpServer,
  type BridgeTransport,
} from "../src/mcp-server.js";
import type { Env, PendingQueueItem } from "../src/types.js";

class InMemoryBridgeStore implements BridgeStoreAdapter {
  private readonly meta = new Map<string, string>();
  private readonly queue = new Map<string, PendingQueueItem>();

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

const TEST_ENV = {
  ADMIN_PASSPHRASE: "secret-pass",
  FIREBASE_PROJECT_ID: "test-proj",
  MCP_RPC_TIMEOUT_MS: "200",
  OFFLINE_QUEUE_TTL_SECONDS: "86400",
} as unknown as Env;

async function mcpPost(
  transport: WebStandardStreamableHTTPServerTransport,
  body: Record<string, unknown>,
): Promise<{ status: number; raw: string; messages: Record<string, unknown>[] }> {
  const req = new Request("https://callpilot.example.workers.dev/mcp", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
    },
    body: JSON.stringify(body),
  });
  const res = await transport.handleRequest(req);
  const raw = await res.text();
  const messages: Record<string, unknown>[] = [];
  if (res.headers.get("content-type")?.includes("text/event-stream")) {
    for (const line of raw.split("\n")) {
      if (line.startsWith("data: ")) {
        messages.push(JSON.parse(line.slice(6)) as Record<string, unknown>);
      }
    }
  } else if (raw.trim()) {
    messages.push(JSON.parse(raw) as Record<string, unknown>);
  }
  return { status: res.status, raw, messages };
}

function wrapEngine(engine: CallPilotBridgeEngine): BridgeTransport {
  return {
    dispatch: (input) => engine.dispatchCommand(input),
    listQueue: async () => engine.listPendingQueue(),
    discardQueue: async (id) => engine.discardPendingQueue(id),
    getBridgeInfo: async () => engine.getBridgeInfo(),
  };
}

describe("CallPilotBridgeEngine (Live FCM RPC + Ephemeral Offline Queue)", () => {
  it("rotates device token, verifies Bearer, and completes live FCM RPC online", async () => {
    const store = new InMemoryBridgeStore();
    const sentPushes: SendFcmOptions[] = [];

    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts): Promise<SendFcmResult> => {
      sentPushes.push(opts);
      setTimeout(() => {
        engine.submitDeviceReply({
          req_id: opts.data.req_id,
          command_id: opts.data.command_id,
          ok: true,
          data: { initialized: true, active_policies: ["exam_mode"] },
        });
      }, 15);
      return { ok: true, messageName: "projects/test/messages/1" };
    });

    const { token } = await engine.rotateDeviceToken();
    expect(await engine.verifyDeviceBearer(token)).toBe(true);
    expect(await engine.verifyDeviceBearer("wrong-token")).toBe(false);

    engine.registerDevice({ fcm_token: "fcm_tok_123", device_name: "RMX3870" });

    const out = await engine.dispatchCommand({
      tool: "get_status",
      args: {},
      is_write: false,
      summary: "Check status",
      timeout_ms: 500,
    });

    expect(out.delivery_status).toBe("CONFIRMED_ON_PHONE");
    expect(out.data?.initialized).toBe(true);
    expect(sentPushes).toHaveLength(1);
    expect(sentPushes[0].priority).toBe("high");
    expect(sentPushes[0].ttlSeconds).toBe(30);
    expect(sentPushes[0].data.kind).toBe("rpc");
  });

  it("switches to rpc_fetch when command payload exceeds FCM 4KB limit", async () => {
    const store = new InMemoryBridgeStore();
    const sentPushes: SendFcmOptions[] = [];

    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts): Promise<SendFcmResult> => {
      sentPushes.push(opts);
      const envelope = engine.fetchTransientPayload(opts.data.req_id);
      expect(envelope?.tool).toBe("initialize_callpilot");
      setTimeout(() => {
        engine.submitDeviceReply({
          req_id: opts.data.req_id,
          command_id: opts.data.command_id,
          ok: true,
          data: { initialized: true },
        });
      }, 10);
      return { ok: true };
    });

    engine.registerDevice({ fcm_token: "fcm_tok_big" });
    const hugeList = Array.from({ length: 120 }, (_, i) => `CustomIndianNameNumber_${i}_LongWord`);
    const out = await engine.dispatchCommand({
      tool: "initialize_callpilot",
      args: { dictionary_words: hugeList },
      is_write: true,
      summary: "Initialize large blueprint",
      timeout_ms: 500,
    });

    expect(out.delivery_status).toBe("CONFIRMED_ON_PHONE");
    expect(sentPushes[0].data.kind).toBe("rpc_fetch");
  });

  it("queues timed writes with 24h collapsible FCM wake on offline timeout, and lets user discard", async () => {
    const store = new InMemoryBridgeStore();
    const sentPushes: SendFcmOptions[] = [];
    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts) => {
      sentPushes.push(opts);
      return { ok: true };
    });

    engine.registerDevice({ fcm_token: "fcm_tok_offline" });

    const nowMs = Date.now();
    const out = await engine.dispatchCommand({
      tool: "activate_policy",
      args: { policy_id: "exam", active: true },
      is_write: true,
      sent_at_ms: nowMs,
      expires_at_ms: nowMs + 30 * 60_000,
      summary: "Activate Exam for 30m",
      timeout_ms: 80,
    });

    expect(out.delivery_status).toBe("QUEUED_PHONE_OFFLINE");
    expect(out.queue_id).toMatch(/^q_/);
    expect(sentPushes).toHaveLength(2);
    expect(sentPushes[0].ttlSeconds).toBe(30);
    expect(sentPushes[1].data.kind).toBe("sync_pending");
    expect(sentPushes[1].collapseKey).toBe("callpilot_pending_queue");
    expect(sentPushes[1].ttlSeconds).toBeGreaterThan(1700);
    expect(sentPushes[1].ttlSeconds).toBeLessThanOrEqual(1800);

    expect(engine.listPendingQueue()).toHaveLength(1);
    const disc = engine.discardPendingQueue(out.queue_id!);
    expect(disc).toEqual({ discarded: 1, remaining: 0 });
    expect(engine.listPendingQueue()).toHaveLength(0);
  });

  it("never queues offline reads or immediate calls", async () => {
    const store = new InMemoryBridgeStore();
    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async () => ({ ok: true }));
    engine.registerDevice({ fcm_token: "fcm_tok_offline" });

    const out = await engine.dispatchCommand({
      tool: "place_call_now",
      args: { mode: "ai", recipient_name: "Rahul", phone_number: "+919876543210", objective: "Hi" },
      is_write: false,
      summary: "Call Rahul",
      timeout_ms: 60,
    });

    expect(out.delivery_status).toBe("FAILED_PHONE_OFFLINE");
    expect(engine.listPendingQueue()).toHaveLength(0);
  });
});

describe("CallPilot MCP Server (Streamable HTTP JSON-RPC)", () => {
  it("exposes initialize instructions, all tools, rejects invalid input without waking phone, and streams progress", async () => {
    const store = new InMemoryBridgeStore();
    let fcmCount = 0;
    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts) => {
      fcmCount++;
      setTimeout(() => {
        engine.submitDeviceReply({
          req_id: opts.data.req_id,
          command_id: opts.data.command_id,
          ok: true,
          data: { initialized: true, policies_saved: 1 },
        });
      }, 15);
      return { ok: true };
    });
    engine.registerDevice({ fcm_token: "fcm_mcp_test" });

    // 1. Initialize handshake
    {
      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(wrapEngine(engine));
      await server.connect(transport);
      const initRes = await mcpPost(transport, {
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: {
          protocolVersion: "2025-11-25",
          capabilities: {},
          clientInfo: { name: "vitest-client", version: "1.0.0" },
        },
      });
      expect(initRes.status).toBe(200);
      const result = (initRes.messages[0] as { result: { instructions: string } }).result;
      expect(result.instructions).toBe(CALLPILOT_SERVER_INSTRUCTIONS);
    }

    // 2. Tools list
    {
      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(wrapEngine(engine));
      await server.connect(transport);
      const listRes = await mcpPost(transport, { jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
      const tools = (listRes.messages[0] as { result: { tools: Array<{ name: string }> } }).result.tools;
      const names = tools.map((t) => t.name);
      expect(names).toContain("initialize_callpilot");
      expect(names).toContain("upsert_policy");
      expect(names).toContain("list_pending_queue");
      expect(names).toContain("discard_pending_queue");
      expect(names).toContain("search_contacts");
      expect(names).toContain("list_contacts");
      expect(names).toContain("configure_offline_voice");
      expect(names).toContain("place_call_now");
      expect(names.length).toBe(20);
    }

    // 3. Invalid phone number / past expiry rejected BEFORE waking phone
    {
      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(wrapEngine(engine));
      await server.connect(transport);
      const badRes = await mcpPost(transport, {
        jsonrpc: "2.0",
        id: 3,
        method: "tools/call",
        params: {
          name: "upsert_policy",
          arguments: {
            policy: {
              id: "bad_past",
              name: "Past Event",
              kind: "TIMED_EVENT",
              matcher: {
                target: "ANY",
                expires_at_iso: "2020-01-01T10:00:00+05:30",
              },
              routing: { action: "SCREEN_WITH_AI" },
            },
          },
        },
      });
      const callResult = (badRes.messages[0] as { result: { isError: boolean } }).result;
      expect(callResult.isError).toBe(true);
      expect(fcmCount).toBe(0);
    }

    // 4. Valid initialize_callpilot streams progress notifications + returns CONFIRMED_ON_PHONE
    {
      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(wrapEngine(engine));
      await server.connect(transport);
      const okRes = await mcpPost(transport, {
        jsonrpc: "2.0",
        id: 4,
        method: "tools/call",
        params: {
          name: "initialize_callpilot",
          arguments: {
            voice_identity: {
              owner_name: "Hafiz",
              assistant_name: "Jarvis",
              default_voice: "Charon",
              default_tone: "friendly",
              default_language: "HINDI",
              global_never_share: ["OTP", "Flat 402"],
            },
            groups: [
              {
                id: "family",
                name: "Family",
                member_numbers: ["+919876543210"],
                member_names: ["Mom"],
              },
            ],
            policies: [
              {
                id: "mode_exam",
                name: "Exam",
                kind: "MODE",
                priority: 200,
                enabled: true,
                active: false,
                matcher: { target: "ANY" },
                routing: {
                  action: "SCREEN_WITH_AI",
                  answer_delay_sec: 3,
                  silent_speaker: true,
                  max_call_duration_sec: 300,
                  repeat_caller_bypass: { enabled: false, min_calls: 2, window_minutes: 5 },
                },
                handoff: { mode: "NEVER", allowed_topics: [] },
                dialogue: {
                  approved_facts: { status: "in an exam" },
                  forbidden_topics: [],
                  required_slots: ["caller_name", "reason"],
                  branches: [],
                  on_unknown_question: "TAKE_MESSAGE_AND_FLAG",
                },
              },
            ],
          },
          _meta: { progressToken: "prog-init-1" },
        },
      });
      const progressMsgs = okRes.messages.filter((m) => m.method === "notifications/progress");
      expect(progressMsgs.length).toBeGreaterThanOrEqual(2);
      const finalMsg = okRes.messages.find((m) => m.id === 4) as {
        result: { isError?: boolean; structuredContent: { delivery_status: string } };
      };
      expect(finalMsg.result.isError).toBe(false);
      expect(finalMsg.result.structuredContent.delivery_status).toBe("CONFIRMED_ON_PHONE");
      expect(fcmCount).toBe(1);
    }

    // 5. Zero-arg get_status also streams progress notifications (regression test for _args, extra signature)
    {
      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(wrapEngine(engine));
      await server.connect(transport);
      const statusRes = await mcpPost(transport, {
        jsonrpc: "2.0",
        id: 5,
        method: "tools/call",
        params: {
          name: "get_status",
          arguments: {},
          _meta: { progressToken: "prog-status-1" },
        },
      });
      const progressMsgs = statusRes.messages.filter((m) => m.method === "notifications/progress");
      expect(progressMsgs.length).toBeGreaterThanOrEqual(2);
    }

    // 6. list_contacts passes fields/filters/pagination with is_write=false and rejects invalid fields
    {
      const captured: Array<{ tool: string; args: Record<string, unknown>; is_write: boolean }> = [];
      const mockBridge: BridgeTransport = {
        dispatch: async (input) => {
          captured.push({ tool: input.tool, args: input.args, is_write: input.is_write });
          return {
            delivery_status: "CONFIRMED_ON_PHONE",
            command_id: "cmd_lc_1",
            sent_at_ms: Date.now(),
            sent_at_ist: "2026-12-30T00:35:00+05:30",
            round_trip_ms: 42,
            data: { total_contacts: 1, returned_count: 1, offset: 0, has_more: false, fields: ["name"], contacts: [{ name: "Mom" }] },
            timeline: ["[✓] Confirmed"],
          };
        },
        listQueue: async () => [],
        discardQueue: async () => ({ discarded: 0, remaining: 0 }),
        getBridgeInfo: async () => ({ paired: true, has_fcm_token: true, device_name: "RMX3870", last_seen_ist: null, pending_queue_count: 0 }),
      };

      const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const server = createCallPilotMcpServer(mockBridge);
      await server.connect(transport);
      const okList = await mcpPost(transport, {
        jsonrpc: "2.0",
        id: 6,
        method: "tools/call",
        params: {
          name: "list_contacts",
          arguments: { fields: ["name", "groups"], starred_only: true, group_id: "family", offset: 1, limit: 10 },
        },
      });
      expect((okList.messages[0] as { result: { isError?: boolean } }).result.isError).toBe(false);
      expect(captured).toHaveLength(1);
      expect(captured[0]).toEqual({
        tool: "list_contacts",
        args: { fields: ["name", "groups"], starred_only: true, group_id: "family", offset: 1, limit: 10 },
        is_write: false,
      });

      const badTransport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const badServer = createCallPilotMcpServer(mockBridge);
      await badServer.connect(badTransport);
      const badList = await mcpPost(badTransport, {
        jsonrpc: "2.0",
        id: 7,
        method: "tools/call",
        params: {
          name: "list_contacts",
          arguments: { fields: ["invalid_secret_field"] },
        },
      });
      expect((badList.messages[0] as { result: { isError?: boolean } }).result.isError).toBe(true);
      expect(captured).toHaveLength(1);

      // 7. configure_offline_voice validates and dispatches bilingual Hindi + English offline message
      const ovTransport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
      const ovServer = createCallPilotMcpServer(mockBridge);
      await ovServer.connect(ovTransport);
      const ovRes = await mcpPost(ovTransport, {
        jsonrpc: "2.0",
        id: 8,
        method: "tools/call",
        params: {
          name: "configure_offline_voice",
          arguments: {
            policy_id: "namaz",
            offline_voice: {
              enabled: true,
              hindi_text: "नमस्ते, हाफ़िज़ अभी नमाज़ पढ़ रहे हैं। कृपया बीप के बाद अपना संदेश छोड़ दें।",
              english_text: "Hello, Hafiz is currently offering Namaz. Please leave your message after the beep.",
              prompt_leave_message: true,
              record_caller_message: true,
              max_message_sec: 30,
            },
          },
        },
      });
      expect((ovRes.messages[0] as { result: { isError?: boolean } }).result.isError).toBe(false);
      expect(captured).toHaveLength(2);
      expect(captured[1].tool).toBe("configure_offline_voice");
      expect(captured[1].is_write).toBe(true);
    }
  });

  it("reports QUEUED_PHONE_OFFLINE on offline write and supports list_pending_queue + discard_pending_queue over MCP", async () => {
    const store = new InMemoryBridgeStore();
    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async () => ({ ok: true }));
    engine.registerDevice({ fcm_token: "fcm_offline_mcp" });

    // 1. Offline activate_policy -> QUEUED_PHONE_OFFLINE
    const t1 = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
    const s1 = createCallPilotMcpServer(wrapEngine(engine));
    await s1.connect(t1);
    const actRes = await mcpPost(t1, {
      jsonrpc: "2.0",
      id: 10,
      method: "tools/call",
      params: {
        name: "activate_policy",
        arguments: { policy_id: "mode_exam", active: true, duration_minutes: 45 },
      },
    });
    const actResult = (actRes.messages[0] as {
      result: { structuredContent: { delivery_status: string; queue_id: string } };
    }).result;
    expect(actResult.structuredContent.delivery_status).toBe("QUEUED_PHONE_OFFLINE");
    const qid = actResult.structuredContent.queue_id;
    expect(qid).toMatch(/^q_/);

    // 2. list_pending_queue shows the queued write immediately
    const t2 = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
    const s2 = createCallPilotMcpServer(wrapEngine(engine));
    await s2.connect(t2);
    const listRes = await mcpPost(t2, {
      jsonrpc: "2.0",
      id: 11,
      method: "tools/call",
      params: { name: "list_pending_queue", arguments: {} },
    });
    const listSc = (listRes.messages[0] as {
      result: { structuredContent: { count: number; items: Array<{ queue_id: string }> } };
    }).result.structuredContent;
    expect(listSc.count).toBe(1);
    expect(listSc.items[0].queue_id).toBe(qid);

    // 3. discard_pending_queue removes it before phone reconnects
    const t3 = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined });
    const s3 = createCallPilotMcpServer(wrapEngine(engine));
    await s3.connect(t3);
    const discRes = await mcpPost(t3, {
      jsonrpc: "2.0",
      id: 12,
      method: "tools/call",
      params: { name: "discard_pending_queue", arguments: { queue_id: qid } },
    });
    const discSc = (discRes.messages[0] as {
      result: { structuredContent: { discarded: number; remaining: number } };
    }).result.structuredContent;
    expect(discSc).toEqual({ delivery_status: "EXECUTED_ON_CLOUD", discarded: 1, remaining: 0 });
  });

  it("never exposes device info or tokens on unauthenticated /pair page", () => {
    const publicHtml = renderPairPage({
      workerOrigin: "https://callpilot.example.workers.dev",
      authenticated: false,
      paired: true,
      hasFcmToken: true,
      deviceName: "realme RMX3870",
      lastSeenIst: "2026-12-29T20:52:01+05:30",
      pendingCount: 3,
      newToken: "cpdev_secret_should_not_appear",
    });
    expect(publicHtml).not.toContain("RMX3870");
    expect(publicHtml).not.toContain("Phone Paired");
    expect(publicHtml).not.toContain("FCM Push Ready");
    expect(publicHtml).not.toContain("cpdev_secret_should_not_appear");
    expect(publicHtml).not.toContain("callpilot.example.workers.dev/mcp");
  });

  it("retries live RPC FCM push once before timing out and cancels retry when reply arrives early", async () => {
    const store = new InMemoryBridgeStore();
    const sentPushes: SendFcmOptions[] = [];
    const engine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts): Promise<SendFcmResult> => {
      sentPushes.push(opts);
      if (sentPushes.length === 2) {
        setTimeout(() => {
          engine.submitDeviceReply({
            req_id: opts.data.req_id,
            command_id: opts.data.command_id,
            ok: true,
            data: { recovered_on_retry: true },
          });
        }, 10);
      }
      return { ok: true };
    });
    engine.registerDevice({ fcm_token: "fcm_retry_tok" });

    const out = await engine.dispatchCommand({
      tool: "get_status",
      args: {},
      is_write: false,
      summary: "Retry test",
      timeout_ms: 200,
      retry_after_ms: 40,
    });
    expect(out.delivery_status).toBe("CONFIRMED_ON_PHONE");
    expect(out.data?.recovered_on_retry).toBe(true);
    expect(sentPushes).toHaveLength(2);
    expect(sentPushes[0].ttlSeconds).toBe(30);
    expect(sentPushes[1].ttlSeconds).toBe(20);
    expect(out.timeline.some((line) => line.includes("Retried FCM wake push"))).toBe(true);

    // Early reply cancels retry timer cleanly
    sentPushes.length = 0;
    const earlyEngine = new CallPilotBridgeEngine(store, TEST_ENV, async (_env, opts): Promise<SendFcmResult> => {
      sentPushes.push(opts);
      setTimeout(() => {
        earlyEngine.submitDeviceReply({
          req_id: opts.data.req_id,
          command_id: opts.data.command_id,
          ok: true,
          data: { fast: true },
        });
      }, 5);
      return { ok: true };
    });
    const fastOut = await earlyEngine.dispatchCommand({
      tool: "get_status",
      args: {},
      is_write: false,
      summary: "Fast test",
      timeout_ms: 250,
      retry_after_ms: 60,
    });
    expect(fastOut.delivery_status).toBe("CONFIRMED_ON_PHONE");
    await new Promise((r) => setTimeout(r, 90));
    expect(sentPushes).toHaveLength(1);
  });
});

describe("Dual-Auth MCP Worker Routing (OAuth 2.1 + API Key)", () => {
  const okMcp = async () =>
    Response.json({ jsonrpc: "2.0", id: 1, result: { via: "api_key" } });
  const stubCtx = {} as ExecutionContext;

  it("handles API-key fast path for Bearer, X-API-Key, raw Authorization, and CORS OPTIONS", async () => {
    let oauthCalls = 0;
    const oauthFallback = async () => {
      oauthCalls++;
      return Response.json({ via: "oauth" }, { status: 401 });
    };

    const resOpt = await handleWorkerFetch(
      new Request("https://callpilot.example.workers.dev/mcp", { method: "OPTIONS" }),
      TEST_ENV,
      stubCtx,
      { mcpHandler: okMcp, oauthFallback },
    );
    expect(resOpt.status).toBe(204);
    expect(resOpt.headers.get("Access-Control-Allow-Headers")).toContain("X-API-Key");

    const validHeaderSets: Array<Record<string, string>> = [
      { Authorization: "Bearer secret-pass" },
      { "X-API-Key": "secret-pass" },
      { Authorization: "secret-pass" },
    ];
    for (const headers of validHeaderSets) {
      const res = await handleWorkerFetch(
        new Request("https://callpilot.example.workers.dev/mcp", { method: "POST", headers }),
        TEST_ENV,
        stubCtx,
        { mcpHandler: okMcp, oauthFallback },
      );
      expect(res.status).toBe(200);
      expect(((await res.json()) as { result: { via: string } }).result.via).toBe("api_key");
    }
    expect(oauthCalls).toBe(0);
  });

  it("delegates missing headers, query-string keys, wrong keys, and OAuth tokens to OAuthProvider", async () => {
    let oauthCalls = 0;
    const oauthFallback = async () => {
      oauthCalls++;
      return new Response(JSON.stringify({ error: "invalid_token" }), {
        status: 401,
        headers: { "WWW-Authenticate": 'Bearer resource_metadata="https://callpilot.example.workers.dev/.well-known/oauth-protected-resource/mcp"' },
      });
    };

    for (const req of [
      new Request("https://callpilot.example.workers.dev/mcp", { method: "POST" }),
      new Request("https://callpilot.example.workers.dev/mcp?api_key=secret-pass", { method: "POST" }),
      new Request("https://callpilot.example.workers.dev/mcp", {
        method: "POST",
        headers: { Authorization: "Bearer oauth_tok_xyz" },
      }),
      new Request("https://callpilot.example.workers.dev/mcp", {
        method: "POST",
        headers: { Authorization: "Bearer wrong-key" },
      }),
    ]) {
      const res = await handleWorkerFetch(req, TEST_ENV, stubCtx, {
        mcpHandler: okMcp,
        oauthFallback,
      });
      expect(res.status).toBe(401);
      expect(res.headers.get("WWW-Authenticate")).toContain("resource_metadata");
    }
    expect(oauthCalls).toBe(4);
  });

  it("returns 404 for /, renders escaped /authorize consent page", async () => {
    const resRoot = await handleDefaultRoute(
      new Request("https://callpilot.example.workers.dev/"),
      TEST_ENV as never,
    );
    expect(resRoot.status).toBe(404);

    const html = renderAuthorizePage({
      handle: "h_123",
      clientName: "<script>alert(1)</script>ChatGPT",
      redirectHost: "chatgpt.com",
      scopes: ["mcp:read", "mcp:write"],
    });
    expect(html).not.toContain("<script>");
    expect(html).toContain("&lt;script&gt;alert(1)&lt;/script&gt;ChatGPT");
    expect(html).toContain("Admin Passphrase");
  });
});
