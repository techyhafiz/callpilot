import {
  estimateDataPayloadBytes,
  MAX_FCM_DATA_BYTES,
  sendFcmDataMessage,
  type SendFcmOptions,
  type SendFcmResult,
} from "./fcm.js";
import {
  formatIst,
  type DeviceCommandEnvelope,
  type DeviceReplyPayload,
  type DispatchOutcome,
  type Env,
  type PendingQueueItem,
} from "./types.js";

export interface BridgeStoreAdapter {
  getMeta(key: string): string | null;
  setMeta(key: string, value: string): void;
  deleteMeta(key: string): void;
  insertQueueItem(item: PendingQueueItem): void;
  listQueueItems(nowMs: number): PendingQueueItem[];
  deleteQueueItem(queueId: string): boolean;
  deleteAllQueueItems(): number;
  pruneExpiredQueueItems(nowMs: number): number;
}

export async function sha256Hex(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export function timingSafeEqual(a: string, b: string): boolean {
  const aBytes = new TextEncoder().encode(a);
  const bBytes = new TextEncoder().encode(b);
  if (aBytes.length !== bBytes.length) return false;
  let diff = 0;
  for (let i = 0; i < aBytes.length; i++) {
    diff |= aBytes[i] ^ bBytes[i];
  }
  return diff === 0;
}

export function randomId(prefix: string): string {
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
  return `${prefix}_${hex}`;
}

export interface BridgeDispatchInput {
  tool: string;
  args: Record<string, unknown>;
  is_write: boolean;
  summary: string;
  sent_at_ms?: number;
  expires_at_ms?: number | null;
  timeout_ms?: number;
  retry_after_ms?: number;
}

interface PendingRpcEntry {
  envelope: DeviceCommandEnvelope;
  resolve: (reply: DeviceReplyPayload) => void;
  timer: ReturnType<typeof setTimeout>;
  retryTimer: ReturnType<typeof setTimeout> | null;
  createdAtMs: number;
}

/**
 * Pure core for CallPilot's Live FCM RPC + Ephemeral Offline Write Queue.
 * Zero permanent user data (no call logs, no contacts, no policies) is ever stored here.
 * Only device pairing metadata and short-lived offline writes (auto-deleted on ack/expiry).
 */
export class CallPilotBridgeEngine {
  private readonly pendingRpc = new Map<string, PendingRpcEntry>();
  private readonly transientPayloads = new Map<
    string,
    { envelope: DeviceCommandEnvelope; expiresAtMs: number }
  >();

  constructor(
    private readonly store: BridgeStoreAdapter,
    private readonly env: Env,
    private readonly sendFcm: (
      env: Env,
      options: SendFcmOptions,
    ) => Promise<SendFcmResult> = sendFcmDataMessage,
  ) {}

  async rotateDeviceToken(): Promise<{ token: string; token_hash: string }> {
    const token = randomId("cpdev") + randomId("");
    const hash = await sha256Hex(token);
    this.store.setMeta("device_token_hash", hash);
    this.store.setMeta("paired_at_ms", String(Date.now()));
    return { token, token_hash: hash };
  }

  async verifyDeviceBearer(bearerToken: string): Promise<boolean> {
    const clean = bearerToken.trim();
    if (!clean) return false;
    const storedHash = this.store.getMeta("device_token_hash");
    if (storedHash) {
      const providedHash = await sha256Hex(clean);
      return timingSafeEqual(providedHash, storedHash);
    }
    const envFallback = this.env.DEVICE_TOKEN?.trim();
    if (envFallback) {
      return timingSafeEqual(clean, envFallback);
    }
    return false;
  }

  registerDevice(input: {
    fcm_token: string;
    device_name?: string;
    app_version?: string;
    initialized?: boolean;
  }): { registered: true; last_seen_ms: number; pending_count: number } {
    const nowMs = Date.now();
    this.store.setMeta("fcm_token", input.fcm_token.trim());
    if (input.device_name) this.store.setMeta("device_name", input.device_name.trim());
    if (input.app_version) this.store.setMeta("app_version", input.app_version.trim());
    if (typeof input.initialized === "boolean") {
      this.store.setMeta("initialized", input.initialized ? "true" : "false");
    }
    this.store.setMeta("last_seen_ms", String(nowMs));
    this.store.pruneExpiredQueueItems(nowMs);
    const pendingCount = this.store.listQueueItems(nowMs).length;
    return { registered: true, last_seen_ms: nowMs, pending_count: pendingCount };
  }

  getBridgeInfo(): {
    paired: boolean;
    has_fcm_token: boolean;
    device_name: string | null;
    app_version: string | null;
    last_seen_ms: number | null;
    last_seen_ist: string | null;
    pending_queue_count: number;
  } {
    const nowMs = Date.now();
    this.store.pruneExpiredQueueItems(nowMs);
    const hasHash = Boolean(this.store.getMeta("device_token_hash") || this.env.DEVICE_TOKEN?.trim());
    const fcmToken = this.store.getMeta("fcm_token");
    const lastSeenRaw = this.store.getMeta("last_seen_ms");
    const lastSeenMs = lastSeenRaw ? Number(lastSeenRaw) : null;
    return {
      paired: hasHash,
      has_fcm_token: Boolean(fcmToken && fcmToken.length > 0),
      device_name: this.store.getMeta("device_name"),
      app_version: this.store.getMeta("app_version"),
      last_seen_ms: lastSeenMs,
      last_seen_ist: lastSeenMs ? formatIst(lastSeenMs) : null,
      pending_queue_count: this.store.listQueueItems(nowMs).length,
    };
  }

  listPendingQueue(touchDevice = false): PendingQueueItem[] {
    const nowMs = Date.now();
    if (touchDevice) {
      this.store.setMeta("last_seen_ms", String(nowMs));
    }
    this.store.pruneExpiredQueueItems(nowMs);
    return this.store.listQueueItems(nowMs);
  }

  discardPendingQueue(queueIdOrAll: string): { discarded: number; remaining: number } {
    const nowMs = Date.now();
    this.store.pruneExpiredQueueItems(nowMs);
    if (queueIdOrAll === "all") {
      const discarded = this.store.deleteAllQueueItems();
      return { discarded, remaining: 0 };
    }
    const ok = this.store.deleteQueueItem(queueIdOrAll);
    const remaining = this.store.listQueueItems(nowMs).length;
    return { discarded: ok ? 1 : 0, remaining };
  }

  fetchTransientPayload(reqId: string): DeviceCommandEnvelope | null {
    const nowMs = Date.now();
    for (const [k, v] of this.transientPayloads.entries()) {
      if (v.expiresAtMs <= nowMs) this.transientPayloads.delete(k);
    }
    const entry = this.transientPayloads.get(reqId);
    if (!entry) return null;
    this.transientPayloads.delete(reqId);
    return entry.envelope;
  }

  submitDeviceReply(reply: DeviceReplyPayload): { accepted: boolean } {
    this.store.setMeta("last_seen_ms", String(Date.now()));
    const waiter = this.pendingRpc.get(reply.req_id);
    if (!waiter) {
      return { accepted: false };
    }
    clearTimeout(waiter.timer);
    if (waiter.retryTimer) {
      clearTimeout(waiter.retryTimer);
      waiter.retryTimer = null;
    }
    this.pendingRpc.delete(reply.req_id);
    waiter.resolve(reply);
    return { accepted: true };
  }

  ackPendingQueue(queueIds: string[]): { acked: number; remaining: number } {
    const nowMs = Date.now();
    this.store.setMeta("last_seen_ms", String(nowMs));
    let acked = 0;
    for (const id of queueIds) {
      if (this.store.deleteQueueItem(id)) acked++;
    }
    this.store.pruneExpiredQueueItems(nowMs);
    return { acked, remaining: this.store.listQueueItems(nowMs).length };
  }

  async dispatchCommand(input: BridgeDispatchInput): Promise<DispatchOutcome> {
    const sentAtMs = input.sent_at_ms ?? Date.now();
    const sentAtIst = formatIst(sentAtMs);
    const expiresAtMs = input.expires_at_ms ?? null;
    const expiresAtIst = expiresAtMs ? formatIst(expiresAtMs) : null;
    const commandId = randomId("cmd");
    const reqId = randomId("req");
    const timeoutMs =
      input.timeout_ms ??
      Math.max(2000, Math.min(28_000, Number(this.env.MCP_RPC_TIMEOUT_MS ?? "18000") || 18_000));
    const retryDelayMs =
      input.retry_after_ms ??
      (timeoutMs >= 10_000 ? Math.min(7_000, Math.floor(timeoutMs * 0.45)) : 0);
    const queueTtlSec = Math.max(
      60,
      Number(this.env.OFFLINE_QUEUE_TTL_SECONDS ?? "86400") || 86_400,
    );

    const timeline: string[] = [];
    const fcmToken = this.store.getMeta("fcm_token")?.trim();
    if (!fcmToken) {
      timeline.push("[✗] Phone is not paired with this MCP Worker yet (no FCM token registered).");
      return {
        delivery_status: "FAILED_NOT_PAIRED",
        command_id: commandId,
        sent_at_ms: sentAtMs,
        sent_at_ist: sentAtIst,
        expires_at_ms: expiresAtMs,
        expires_at_ist: expiresAtIst,
        error:
          "CallPilot phone app is not paired yet. Open /pair on this Worker, link the URL + Device Token in CallPilot Settings → Connection & Call Audio, and try again.",
        timeline,
      };
    }

    const envelope: DeviceCommandEnvelope = {
      req_id: reqId,
      command_id: commandId,
      tool: input.tool,
      args: input.args,
      sent_at_ms: sentAtMs,
      expires_at_ms: expiresAtMs,
      summary: input.summary,
      is_write: input.is_write,
    };

    const inlineData: Record<string, string> = {
      kind: "rpc",
      req_id: reqId,
      command_id: commandId,
      tool: input.tool,
      args_json: JSON.stringify(input.args),
      sent_at_ms: String(sentAtMs),
      expires_at_ms: expiresAtMs != null ? String(expiresAtMs) : "",
      summary: input.summary.slice(0, 140),
      is_write: input.is_write ? "true" : "false",
    };

    let fcmData = inlineData;
    if (estimateDataPayloadBytes(inlineData) > MAX_FCM_DATA_BYTES - 200) {
      this.transientPayloads.set(reqId, {
        envelope,
        expiresAtMs: Date.now() + Math.max(timeoutMs + 15_000, 60_000),
      });
      fcmData = {
        kind: "rpc_fetch",
        req_id: reqId,
        command_id: commandId,
        tool: input.tool,
        sent_at_ms: String(sentAtMs),
        expires_at_ms: expiresAtMs != null ? String(expiresAtMs) : "",
        summary: input.summary.slice(0, 140),
        is_write: input.is_write ? "true" : "false",
      };
    }

    const startMs = Date.now();
    const replyPromise = new Promise<DeviceReplyPayload | null>((resolve) => {
      const timer = setTimeout(() => {
        const entry = this.pendingRpc.get(reqId);
        if (entry?.retryTimer) {
          clearTimeout(entry.retryTimer);
          entry.retryTimer = null;
        }
        this.pendingRpc.delete(reqId);
        resolve(null);
      }, timeoutMs);
      this.pendingRpc.set(reqId, {
        envelope,
        resolve,
        timer,
        retryTimer: null,
        createdAtMs: startMs,
      });
    });

    // Live RPC push uses ttlSeconds = 30 (not 0s!) so brief Doze / MCS socket reconnects do not
    // immediately discard the message. Android drops any stale rpc older than 25s.
    // Sources:
    //   https://firebase.google.com/docs/cloud-messaging/concept-options#ttl
    //   https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages#AndroidConfig
    const pushRes = await this.sendFcm(this.env, {
      fcmToken,
      data: fcmData,
      priority: "high",
      ttlSeconds: 30,
    });

    if (!pushRes.ok) {
      const waiter = this.pendingRpc.get(reqId);
      if (waiter) {
        clearTimeout(waiter.timer);
        if (waiter.retryTimer) {
          clearTimeout(waiter.retryTimer);
          waiter.retryTimer = null;
        }
        this.pendingRpc.delete(reqId);
      }
      if (pushRes.unregistered) {
        this.store.deleteMeta("fcm_token");
      }
      timeline.push(`[✗] Firebase FCM push failed: ${pushRes.error ?? "unknown error"}`);
      return {
        delivery_status: pushRes.unregistered ? "FAILED_NOT_PAIRED" : "FAILED_PHONE_OFFLINE",
        command_id: commandId,
        sent_at_ms: sentAtMs,
        sent_at_ist: sentAtIst,
        expires_at_ms: expiresAtMs,
        expires_at_ist: expiresAtIst,
        error: pushRes.error ?? "FCM push failed.",
        timeline,
      };
    }

    timeline.push(`[✓] Push sent to phone via FCM (${Date.now() - startMs} ms)`);
    const activeWaiter = this.pendingRpc.get(reqId);
    if (activeWaiter && retryDelayMs > 0 && retryDelayMs < timeoutMs) {
      activeWaiter.retryTimer = setTimeout(() => {
        const current = this.pendingRpc.get(reqId);
        if (!current) return;
        current.retryTimer = null;
        void (async () => {
          try {
            const retryRes = await this.sendFcm(this.env, {
              fcmToken,
              data: fcmData,
              priority: "high",
              ttlSeconds: 20,
            });
            if (this.pendingRpc.has(reqId)) {
              const sec = Math.max(1, Math.round(retryDelayMs / 1000));
              if (retryRes.ok) {
                timeline.push(`[↻] Retried FCM wake push after ${sec}s (awaiting phone reply)`);
              } else {
                timeline.push(`[!] Retry FCM wake push failed after ${sec}s: ${retryRes.error ?? "error"}`);
              }
            }
          } catch {
            // Best-effort retry; primary wait timer still resolves cleanly.
          }
        })();
      }, retryDelayMs);
    }
    const reply = await replyPromise;
    const roundTripMs = Date.now() - startMs;

    if (reply) {
      if (!reply.ok) {
        timeline.push(`[✗] Phone rejected command (${roundTripMs} ms): ${reply.error ?? "error"}`);
        return {
          delivery_status: "FAILED_ON_PHONE",
          command_id: commandId,
          sent_at_ms: sentAtMs,
          sent_at_ist: sentAtIst,
          expires_at_ms: expiresAtMs,
          expires_at_ist: expiresAtIst,
          round_trip_ms: roundTripMs,
          error: reply.error ?? "Command failed on phone.",
          data: reply.data,
          timeline,
        };
      }
      timeline.push(`[✓] Applied on phone & verified (${roundTripMs} ms)`);
      timeline.push(`[✓] Confirmed live on phone`);
      return {
        delivery_status: "CONFIRMED_ON_PHONE",
        command_id: commandId,
        sent_at_ms: sentAtMs,
        sent_at_ist: sentAtIst,
        expires_at_ms: expiresAtMs,
        expires_at_ist: expiresAtIst,
        round_trip_ms: roundTripMs,
        data: reply.data,
        timeline,
      };
    }

    // Timeout waiting for phone reply
    this.transientPayloads.delete(reqId);
    timeline.push(`[✗] Phone did not reply within ${Math.round(timeoutMs / 1000)}s (offline / unreachable)`);

    if (!input.is_write) {
      return {
        delivery_status: "FAILED_PHONE_OFFLINE",
        command_id: commandId,
        sent_at_ms: sentAtMs,
        sent_at_ist: sentAtIst,
        expires_at_ms: expiresAtMs,
        expires_at_ist: expiresAtIst,
        round_trip_ms: roundTripMs,
        error:
          `Phone did not respond within ${Math.round(timeoutMs / 1000)}s (phone is offline for live reads). ` +
          `IMPORTANT: If the user asked to write/change settings, policies, blocks, groups, or schedules, ` +
          `DO NOT stop — call the write tool now (upsert_policy, activate_policy, configure_call_shields, manage_scheduled_calls, etc.) ` +
          `and Cloudflare will automatically queue it (QUEUED_PHONE_OFFLINE) for up to 24h to auto-apply when the phone reconnects or during the next incoming call ring.`,
        timeline,
      };
    }

    // Ephemeral offline write queue (24h max or absolute command expiry, whichever comes first)
    const queueId = randomId("q");
    const effectiveExpiryMs =
      expiresAtMs != null
        ? Math.min(expiresAtMs, sentAtMs + queueTtlSec * 1000)
        : sentAtMs + queueTtlSec * 1000;

    this.store.insertQueueItem({
      queue_id: queueId,
      command_id: commandId,
      tool: input.tool,
      args: input.args,
      sent_at_ms: sentAtMs,
      expires_at_ms: effectiveExpiryMs,
      summary: input.summary,
      created_at_ms: Date.now(),
    });

    // Send 1 collapsible 24h wake nudge so phone pulls the queue immediately when back online
    const remainingTtlSec = Math.max(60, Math.floor((effectiveExpiryMs - Date.now()) / 1000));
    await this.sendFcm(this.env, {
      fcmToken,
      data: {
        kind: "sync_pending",
        queue_id: queueId,
        sent_at_ms: String(sentAtMs),
        summary: input.summary.slice(0, 140),
      },
      priority: "high",
      ttlSeconds: Math.min(queueTtlSec, remainingTtlSec),
      collapseKey: "callpilot_pending_queue",
    });

    timeline.push(
      `[⏳] Queued as ${queueId} (NOT active on phone yet; valid until ${formatIst(effectiveExpiryMs)}). Phone will auto-apply on reconnect or incoming ring — or discard anytime with discard_pending_queue.`,
    );

    return {
      delivery_status: "QUEUED_PHONE_OFFLINE",
      command_id: commandId,
      queue_id: queueId,
      sent_at_ms: sentAtMs,
      sent_at_ist: sentAtIst,
      expires_at_ms: effectiveExpiryMs,
      expires_at_ist: formatIst(effectiveExpiryMs),
      round_trip_ms: roundTripMs,
      timeline,
    };
  }
}

class SqliteBridgeStore implements BridgeStoreAdapter {
  constructor(private readonly sql: SqlStorage) {
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS device_meta (
        key TEXT PRIMARY KEY,
        value TEXT NOT NULL
      );
      CREATE TABLE IF NOT EXISTS pending_queue (
        queue_id TEXT PRIMARY KEY,
        command_id TEXT UNIQUE NOT NULL,
        tool TEXT NOT NULL,
        args_json TEXT NOT NULL,
        sent_at_ms INTEGER NOT NULL,
        expires_at_ms INTEGER,
        summary TEXT NOT NULL,
        created_at_ms INTEGER NOT NULL
      );
    `);
  }

  getMeta(key: string): string | null {
    const rows = [...this.sql.exec<{ value: string }>("SELECT value FROM device_meta WHERE key = ?", key)];
    return rows.length > 0 ? rows[0].value : null;
  }

  setMeta(key: string, value: string): void {
    this.sql.exec(
      "INSERT INTO device_meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
      key,
      value,
    );
  }

  deleteMeta(key: string): void {
    this.sql.exec("DELETE FROM device_meta WHERE key = ?", key);
  }

  insertQueueItem(item: PendingQueueItem): void {
    this.sql.exec(
      `INSERT INTO pending_queue
        (queue_id, command_id, tool, args_json, sent_at_ms, expires_at_ms, summary, created_at_ms)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
      item.queue_id,
      item.command_id,
      item.tool,
      JSON.stringify(item.args),
      item.sent_at_ms,
      item.expires_at_ms,
      item.summary,
      item.created_at_ms,
    );
  }

  listQueueItems(nowMs: number): PendingQueueItem[] {
    const rows = [
      ...this.sql.exec<{
        queue_id: string;
        command_id: string;
        tool: string;
        args_json: string;
        sent_at_ms: number;
        expires_at_ms: number | null;
        summary: string;
        created_at_ms: number;
      }>(
        "SELECT * FROM pending_queue WHERE expires_at_ms IS NULL OR expires_at_ms > ? ORDER BY created_at_ms ASC",
        nowMs,
      ),
    ];
    return rows.map((r) => ({
      queue_id: r.queue_id,
      command_id: r.command_id,
      tool: r.tool,
      args: JSON.parse(r.args_json) as Record<string, unknown>,
      sent_at_ms: r.sent_at_ms,
      expires_at_ms: r.expires_at_ms,
      summary: r.summary,
      created_at_ms: r.created_at_ms,
    }));
  }

  deleteQueueItem(queueId: string): boolean {
    const existing = [
      ...this.sql.exec<{ queue_id: string }>(
        "SELECT queue_id FROM pending_queue WHERE queue_id = ?",
        queueId,
      ),
    ];
    if (existing.length === 0) return false;
    this.sql.exec("DELETE FROM pending_queue WHERE queue_id = ?", queueId);
    return true;
  }

  deleteAllQueueItems(): number {
    const existing = [...this.sql.exec<{ c: number }>("SELECT COUNT(*) AS c FROM pending_queue")];
    const count = existing[0]?.c ?? 0;
    this.sql.exec("DELETE FROM pending_queue");
    return count;
  }

  pruneExpiredQueueItems(nowMs: number): number {
    const existing = [
      ...this.sql.exec<{ c: number }>(
        "SELECT COUNT(*) AS c FROM pending_queue WHERE expires_at_ms IS NOT NULL AND expires_at_ms <= ?",
        nowMs,
      ),
    ];
    const count = existing[0]?.c ?? 0;
    if (count > 0) {
      this.sql.exec(
        "DELETE FROM pending_queue WHERE expires_at_ms IS NOT NULL AND expires_at_ms <= ?",
        nowMs,
      );
    }
    return count;
  }
}

export class CallPilotBridgeDO implements DurableObject {
  private readonly engine: CallPilotBridgeEngine;

  constructor(
    private readonly state: DurableObjectState,
    env: Env,
  ) {
    const store = new SqliteBridgeStore(state.storage.sql);
    this.engine = new CallPilotBridgeEngine(store, env);
  }

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    try {
      if (request.method === "POST" && path === "/internal/dispatch") {
        const body = (await request.json()) as BridgeDispatchInput;
        const result = await this.engine.dispatchCommand(body);
        return Response.json(result);
      }

      if (request.method === "GET" && path === "/internal/info") {
        return Response.json(this.engine.getBridgeInfo());
      }

      if (request.method === "GET" && path === "/internal/queue") {
        return Response.json({ items: this.engine.listPendingQueue() });
      }

      if (request.method === "POST" && path === "/internal/queue/discard") {
        const body = (await request.json()) as { queue_id: string };
        return Response.json(this.engine.discardPendingQueue(body.queue_id));
      }

      if (request.method === "POST" && path === "/internal/pair/rotate") {
        const rotated = await this.engine.rotateDeviceToken();
        return Response.json(rotated);
      }

      if (request.method === "POST" && path === "/internal/device/verify") {
        const body = (await request.json()) as { token: string };
        const valid = await this.engine.verifyDeviceBearer(body.token);
        return Response.json({ valid });
      }

      if (request.method === "POST" && path === "/internal/device/register") {
        const body = (await request.json()) as {
          fcm_token: string;
          device_name?: string;
          app_version?: string;
          initialized?: boolean;
        };
        return Response.json(this.engine.registerDevice(body));
      }

      if (request.method === "POST" && path === "/internal/device/reply") {
        const body = (await request.json()) as DeviceReplyPayload;
        return Response.json(this.engine.submitDeviceReply(body));
      }

      if (request.method === "GET" && path.startsWith("/internal/device/payload/")) {
        const reqId = decodeURIComponent(path.slice("/internal/device/payload/".length));
        const envelope = this.engine.fetchTransientPayload(reqId);
        if (!envelope) return Response.json({ error: "Payload expired or not found" }, { status: 404 });
        return Response.json(envelope);
      }

      if (request.method === "GET" && path === "/internal/device/pending") {
        return Response.json({ items: this.engine.listPendingQueue(true) });
      }

      if (request.method === "POST" && path === "/internal/device/ack") {
        const body = (await request.json()) as { queue_ids: string[] };
        return Response.json(this.engine.ackPendingQueue(body.queue_ids ?? []));
      }

      return Response.json({ error: "Not found" }, { status: 404 });
    } catch (err) {
      return Response.json(
        { error: err instanceof Error ? err.message : String(err) },
        { status: 500 },
      );
    }
  }
}

export function getBridgeStub(env: Env): DurableObjectStub {
  const id = env.CALLPILOT_BRIDGE.idFromName("owner-primary-device");
  return env.CALLPILOT_BRIDGE.get(id);
}
