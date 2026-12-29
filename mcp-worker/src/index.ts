import {
  AuthorizationError,
  OAuthProvider,
  type OAuthHelpers,
} from "@cloudflare/workers-oauth-provider";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { renderAuthorizePage, renderPairPage } from "./auth-ui.js";
import {
  CallPilotBridgeDO,
  getBridgeStub,
  timingSafeEqual,
  type BridgeDispatchInput,
} from "./bridge-do.js";
import { createCallPilotMcpServer, type BridgeTransport } from "./mcp-server.js";
import type { DispatchOutcome, Env, PendingQueueItem } from "./types.js";

export { CallPilotBridgeDO };

type EnvWithOAuth = Env & { OAUTH_PROVIDER: OAuthHelpers };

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

export async function handleDefaultRoute(request: Request, env: EnvWithOAuth): Promise<Response> {
  const url = new URL(request.url);
  const origin = `${url.protocol}//${url.host}`;

  if (url.pathname === "/health") {
    return Response.json({ ok: true }, { headers: { "Cache-Control": "no-store" } });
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

  // OAuth 2.1 Authorization UI (/authorize) for ChatGPT Web/Mobile connectors
  if (url.pathname === "/authorize") {
    const authHeaders = {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Robots-Tag": "noindex, nofollow",
    };

    if (request.method === "GET") {
      try {
        const authRequest = await env.OAUTH_PROVIDER.parseAuthRequest(request);
        const [desc, consent] = await Promise.all([
          env.OAUTH_PROVIDER.describeConsent(authRequest),
          env.OAUTH_PROVIDER.beginConsent(authRequest),
        ]);
        const html = renderAuthorizePage({
          handle: consent.handle,
          clientName: desc.clientName ?? authRequest.clientId,
          redirectHost: desc.redirectHost ?? new URL(authRequest.redirectUri).host,
          scopes: authRequest.scope,
        });
        const headers = new Headers(consent.headers);
        headers.set("Content-Type", "text/html; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Robots-Tag", "noindex, nofollow");
        return new Response(html, { status: 200, headers });
      } catch (err) {
        const msg = err instanceof AuthorizationError ? err.description : String(err);
        return new Response(msg, { status: 400, headers: { "Cache-Control": "no-store" } });
      }
    }

    if (request.method === "POST") {
      const form = await request.formData();
      const handle = String(form.get("handle") ?? "").trim();
      const decision = String(form.get("decision") ?? "deny");
      const passphrase = String(form.get("passphrase") ?? "");

      if (decision !== "approve") {
        const denied = await env.OAUTH_PROVIDER.denyConsent(request, handle, {
          description: "Owner denied access to CallPilot MCP.",
        });
        return new Response(null, { status: 302, headers: denied.headers });
      }

      const expected = env.ADMIN_PASSPHRASE?.trim() ?? "";
      if (!expected || !timingSafeEqual(passphrase, expected)) {
        return new Response(
          renderAuthorizePage({
            handle,
            clientName: "MCP Client",
            redirectHost: "OAuth Client",
            scopes: ["mcp:read", "mcp:write"],
            error: "Invalid admin passphrase. Try again.",
          }),
          { status: 401, headers: authHeaders },
        );
      }

      const approved = await env.OAUTH_PROVIDER.approveConsent(request, handle, {
        scope: ["mcp:read", "mcp:write", "offline_access"],
      });
      const completed = await env.OAUTH_PROVIDER.completeAuthorization({
        request: approved.request,
        userId: "callpilot-owner",
        metadata: { label: "CallPilot Owner" },
        scope: approved.request.scope,
        props: { role: "owner" },
      });
      const headers = new Headers(approved.headers);
      headers.set("Location", completed.redirectTo);
      return new Response(null, { status: 302, headers });
    }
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

// Single-worker OAuthProvider pattern verified against @cloudflare/workers-oauth-provider@1.5.0
function buildOAuthProvider(resourceUrl: string): OAuthProvider<EnvWithOAuth> {
  return new OAuthProvider<EnvWithOAuth>({
    apiRoute: "/mcp",
    apiHandler: {
      async fetch(request: Request, env: EnvWithOAuth): Promise<Response> {
        return handleMcpRequest(request, env);
      },
    },
    defaultHandler: {
      async fetch(request: Request, env: EnvWithOAuth): Promise<Response> {
        return handleDefaultRoute(request, env);
      },
    },
    authorizeEndpoint: "/authorize",
    tokenEndpoint: "/oauth/token",
    clientRegistrationEndpoint: "/oauth/register",
    scopesSupported: ["mcp:read", "mcp:write", "offline_access"],
    requiredScopes: ["mcp:read", "mcp:write"],
    clientIdMetadataDocumentEnabled: true,
    resourceMetadata: {
      resource: resourceUrl,
      resource_name: "CallPilot Personal Phone MCP",
    },
    resolveExternalToken: async ({ token, env }) => {
      const adminPass = env.ADMIN_PASSPHRASE?.trim();
      if (adminPass && timingSafeEqual(token, adminPass)) {
        return {
          props: { role: "owner", auth: "api_key" },
          audience: resourceUrl,
        };
      }
      const staticToken = env.MCP_BEARER_TOKEN?.trim();
      if (staticToken && timingSafeEqual(token, staticToken)) {
        return {
          props: { role: "owner", auth: "api_key" },
          audience: resourceUrl,
        };
      }
      return null;
    },
  });
}

let cachedProvider: { resource: string; provider: OAuthProvider<EnvWithOAuth> } | null = null;

function getProvider(request: Request, env: Env): OAuthProvider<EnvWithOAuth> {
  const reqUrl = new URL(request.url);
  const configured = env.MCP_RESOURCE_URL?.trim();
  const resource = (configured || `https://${reqUrl.host}/mcp`).replace(/\/$/, "");
  if (!cachedProvider || cachedProvider.resource !== resource) {
    cachedProvider = { resource, provider: buildOAuthProvider(resource) };
  }
  return cachedProvider.provider;
}

export interface WorkerFetchOptions {
  mcpHandler?: (request: Request, env: Env) => Promise<Response>;
  oauthFallback?: (request: Request, env: Env, ctx: ExecutionContext) => Promise<Response>;
}

/**
 * Dual-auth entrypoint:
 * - API-key fast path for /mcp (Authorization: Bearer <ADMIN_PASSPHRASE>, X-API-Key, or raw Authorization)
 * - OAuth 2.1 fallback via @cloudflare/workers-oauth-provider for ChatGPT Web/Mobile connectors
 */
export async function handleWorkerFetch(
  request: Request,
  env: Env,
  ctx: ExecutionContext,
  options?: WorkerFetchOptions,
): Promise<Response> {
  const mcpHandler = options?.mcpHandler ?? handleMcpRequest;
  const oauthFallback =
    options?.oauthFallback ??
    ((req: Request, e: Env, c: ExecutionContext) =>
      getProvider(req, e).fetch(req, e as EnvWithOAuth, c));

  const url = new URL(request.url);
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
    if (requireMcpApiKey(request, env)) {
      if (request.method !== "POST" && request.method !== "GET" && request.method !== "DELETE") {
        return withMcpHeaders(Response.json({ error: "Method not allowed" }, { status: 405 }));
      }
      return mcpHandler(request, env);
    }
  }

  return oauthFallback(request, env, ctx);
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    return handleWorkerFetch(request, env, ctx);
  },
};
