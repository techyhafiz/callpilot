import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { renderPairPage } from "./auth-ui.js";
import {
  CallPilotBridgeDO,
  getBridgeStub,
  timingSafeEqual,
  type BridgeDispatchInput,
} from "./bridge-do.js";
import { createCallPilotMcpServer, type BridgeTransport } from "./mcp-server.js";
import type { DispatchOutcome, Env, PendingQueueItem } from "./types.js";

export { CallPilotBridgeDO };

const MCP_CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers":
    "Content-Type, Accept, Authorization, X-API-Key, Mcp-Session-Id, Mcp-Protocol-Version",
};

/**
 * Extracts API key strictly from HTTP headers (NEVER URL query strings).
 * MCP Streamable HTTP Transport spec (2025-11-25):
 * https://modelcontextprotocol.io/specification/2025-11-25/basic/transports
 * https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization
 */
export function extractMcpApiKey(request: Request): string | null {
  const auth = request.headers.get("Authorization")?.trim() ?? "";
  if (auth) {
    const bearer = auth.match(/^Bearer\s+(.+)$/i);
    if (bearer) {
      const token = bearer[1].trim();
      return token.length > 0 ? token : null;
    }
    if (!/\s/.test(auth)) {
      return auth;
    }
    return null;
  }
  const xApiKey = request.headers.get("X-API-Key")?.trim() ?? "";
  return xApiKey.length > 0 ? xApiKey : null;
}

export function requireMcpApiKey(request: Request, env: Env): boolean {
  const provided = extractMcpApiKey(request);
  if (!provided) return false;
  const expectedPass = env.ADMIN_PASSPHRASE?.trim() ?? "";
  if (expectedPass && timingSafeEqual(provided, expectedPass)) {
    return true;
  }
  const secondaryToken = env.MCP_BEARER_TOKEN?.trim() ?? "";
  if (secondaryToken && timingSafeEqual(provided, secondaryToken)) {
    return true;
  }
  return false;
}

function withMcpHeaders(response: Response): Response {
  const headers = new Headers(response.headers);
  headers.set("Cache-Control", "no-store");
  for (const [k, v] of Object.entries(MCP_CORS_HEADERS)) {
    headers.set(k, v);
  }
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}

function createDurableBridgeTransport(env: Env): BridgeTransport {
  const stub = getBridgeStub(env);
  return {
    async dispatch(input: BridgeDispatchInput): Promise<DispatchOutcome> {
      const res = await stub.fetch("https://bridge.internal/internal/dispatch", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(input),
      });
      return (await res.json()) as DispatchOutcome;
    },
    async listQueue(): Promise<PendingQueueItem[]> {
      const res = await stub.fetch("https://bridge.internal/internal/queue");
      const json = (await res.json()) as { items?: PendingQueueItem[] };
      return json.items ?? [];
    },
    async discardQueue(queueId: string): Promise<{ discarded: number; remaining: number }> {
      const res = await stub.fetch("https://bridge.internal/internal/queue/discard", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ queue_id: queueId }),
      });
      return (await res.json()) as { discarded: number; remaining: number };
    },
    async getBridgeInfo() {
      const res = await stub.fetch("https://bridge.internal/internal/info");
      return (await res.json()) as {
        paired: boolean;
        has_fcm_token: boolean;
        device_name: string | null;
        last_seen_ist: string | null;
        pending_queue_count: number;
      };
    },
  };
}

async function handleMcpRequest(request: Request, env: Env): Promise<Response> {
  const transport = new WebStandardStreamableHTTPServerTransport({
    sessionIdGenerator: undefined,
  });
  const server = createCallPilotMcpServer(createDurableBridgeTransport(env));
  await server.connect(transport);
  const res = await transport.handleRequest(request);
  return withMcpHeaders(res);
}

async function requireDeviceAuth(request: Request, env: Env): Promise<boolean> {
  const auth = request.headers.get("Authorization") ?? "";
  const match = auth.match(/^Bearer\s+(.+)$/i);
  if (!match) return false;
  const stub = getBridgeStub(env);
  const res = await stub.fetch("https://bridge.internal/internal/device/verify", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token: match[1].trim() }),
  });
  const json = (await res.json()) as { valid?: boolean };
  return json.valid === true;
}

async function handleDeviceApi(request: Request, env: Env, url: URL): Promise<Response> {
  const authorized = await requireDeviceAuth(request, env);
  if (!authorized) {
    return Response.json({ error: "Unauthorized device token" }, { status: 401 });
  }
  const stub = getBridgeStub(env);
  const path = url.pathname;

  if (request.method === "POST" && path === "/api/device/register") {
    return stub.fetch("https://bridge.internal/internal/device/register", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: request.body,
    });
  }
  if (request.method === "POST" && path === "/api/device/reply") {
    return stub.fetch("https://bridge.internal/internal/device/reply", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: request.body,
    });
  }
  if (request.method === "GET" && path.startsWith("/api/device/payload/")) {
    const reqId = path.slice("/api/device/payload/".length);
    return stub.fetch(`https://bridge.internal/internal/device/payload/${reqId}`);
  }
  if (request.method === "GET" && path === "/api/device/pending") {
    return stub.fetch("https://bridge.internal/internal/device/pending");
  }
  if (request.method === "POST" && path === "/api/device/ack") {
    return stub.fetch("https://bridge.internal/internal/device/ack", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: request.body,
    });
  }
  if (request.method === "GET" && path === "/api/device/ping") {
    return stub.fetch("https://bridge.internal/internal/info");
  }

  return Response.json({ error: "Unknown device API route" }, { status: 404 });
}

export async function handleWorkerFetch(
  request: Request,
  env: Env,
  mcpHandler: (request: Request, env: Env) => Promise<Response> = handleMcpRequest,
): Promise<Response> {
  const url = new URL(request.url);
  const origin = `${url.protocol}//${url.host}`;

  if (url.pathname === "/health") {
    return Response.json({ ok: true }, { headers: { "Cache-Control": "no-store" } });
  }

  // API-key authenticated MCP Streamable HTTP endpoint (no OAuth flow).
  if (url.pathname === "/mcp") {
    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          ...MCP_CORS_HEADERS,
          "Cache-Control": "no-store",
        },
      });
    }
    if (!requireMcpApiKey(request, env)) {
      return Response.json(
        {
          error:
            "Unauthorized: invalid or missing API key. Send Authorization: Bearer <ADMIN_PASSPHRASE> or X-API-Key header.",
        },
        {
          status: 401,
          headers: {
            ...MCP_CORS_HEADERS,
            "Cache-Control": "no-store",
          },
        },
      );
    }
    if (request.method !== "POST" && request.method !== "GET" && request.method !== "DELETE") {
      return withMcpHeaders(Response.json({ error: "Method not allowed" }, { status: 405 }));
    }
    return mcpHandler(request, env);
  }

  if (url.pathname === "/api/pair/auto" && request.method === "POST") {
    const body = (await request.json().catch(() => ({}))) as { passphrase?: string };
    const passphrase = String(body.passphrase ?? "");
    const expected = env.ADMIN_PASSPHRASE?.trim() ?? "";
    if (!expected || !timingSafeEqual(passphrase, expected)) {
      return Response.json(
        { ok: false, error: "Invalid admin passphrase." },
        { status: 401, headers: { "Cache-Control": "no-store" } },
      );
    }
    const stub = getBridgeStub(env);
    const rotRes = await stub.fetch("https://bridge.internal/internal/pair/rotate", {
      method: "POST",
    });
    const { token } = (await rotRes.json()) as { token: string };
    return Response.json(
      {
        ok: true,
        worker_url: origin,
        mcp_url: `${origin}/mcp`,
        device_token: token,
      },
      { status: 200, headers: { "Cache-Control": "no-store" } },
    );
  }

  if (url.pathname.startsWith("/api/device/")) {
    return handleDeviceApi(request, env, url);
  }

  // Private Phone Pairing UI (/pair) — ZERO device info exposed before passphrase verification
  if (url.pathname === "/pair") {
    const privateHeaders = {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Robots-Tag": "noindex, nofollow",
    };

    if (request.method === "GET") {
      return new Response(
        renderPairPage({
          workerOrigin: origin,
          authenticated: false,
        }),
        { status: 200, headers: privateHeaders },
      );
    }

    if (request.method === "POST") {
      const form = await request.formData();
      const passphrase = String(form.get("passphrase") ?? "");
      const expected = env.ADMIN_PASSPHRASE?.trim() ?? "";
      if (!expected || !timingSafeEqual(passphrase, expected)) {
        return new Response(
          renderPairPage({
            workerOrigin: origin,
            authenticated: false,
            error: "Invalid admin passphrase.",
          }),
          { status: 401, headers: privateHeaders },
        );
      }
      const stub = getBridgeStub(env);
      const [infoRes, rotRes] = await Promise.all([
        stub.fetch("https://bridge.internal/internal/info"),
        stub.fetch("https://bridge.internal/internal/pair/rotate", { method: "POST" }),
      ]);
      const info = (await infoRes.json()) as {
        paired: boolean;
        has_fcm_token: boolean;
        device_name: string | null;
        last_seen_ist: string | null;
        pending_queue_count: number;
      };
      const { token } = (await rotRes.json()) as { token: string };
      return new Response(
        renderPairPage({
          workerOrigin: origin,
          authenticated: true,
          paired: true,
          hasFcmToken: info.has_fcm_token,
          deviceName: info.device_name,
          lastSeenIst: info.last_seen_ist,
          pendingCount: info.pending_queue_count,
          newToken: token,
        }),
        { status: 200, headers: privateHeaders },
      );
    }
  }

  return new Response("Not Found", {
    status: 404,
    headers: {
      "Content-Type": "text/plain; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Robots-Tag": "noindex, nofollow",
    },
  });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    return handleWorkerFetch(request, env);
  },
};
