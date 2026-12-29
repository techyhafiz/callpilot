import type { Env } from "./types.js";

/**
 * Pure Web Crypto Firebase Cloud Messaging HTTP v1 sender for Cloudflare Workers.
 * Source: https://firebase.google.com/docs/cloud-messaging/send/v1-api
 *   - OAuth2 scope: https://www.googleapis.com/auth/firebase.messaging
 *   - Endpoint: https://fcm.googleapis.com/v1/projects/{project_id}/messages:send
 *   - Data map values must all be strings; max combined payload size is 4096 bytes.
 *   - android.priority: "high" | "normal", android.ttl: "<seconds>s" ("0s" drops if offline).
 */

interface CachedGoogleToken {
  accessToken: string;
  expiresAtMs: number;
  clientEmail: string;
}

let cachedToken: CachedGoogleToken | null = null;

function base64UrlEncode(input: Uint8Array | string): string {
  const bytes = typeof input === "string" ? new TextEncoder().encode(input) : input;
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const normalized = pem
    .replace(/\\n/g, "\n")
    .replace(/-----BEGIN [A-Z ]+-----/g, "")
    .replace(/-----END [A-Z ]+-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(normalized);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

async function createSignedServiceAccountJwt(
  clientEmail: string,
  privateKeyPem: string,
  nowSec: number,
): Promise<string> {
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = base64UrlEncode(
    JSON.stringify({
      iss: clientEmail,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: "https://oauth2.googleapis.com/token",
      iat: nowSec,
      exp: nowSec + 3600,
    }),
  );
  const signingInput = `${header}.${payload}`;
  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(privateKeyPem),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signatureBuf = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(signingInput),
  );
  const signature = base64UrlEncode(new Uint8Array(signatureBuf));
  return `${signingInput}.${signature}`;
}

export async function getFcmAccessToken(
  env: Env,
  fetchFn: typeof fetch = fetch,
): Promise<string> {
  const clientEmail = env.FIREBASE_CLIENT_EMAIL?.trim();
  const privateKey = env.FIREBASE_PRIVATE_KEY?.trim();
  if (!clientEmail || !privateKey) {
    throw new Error("Missing FIREBASE_CLIENT_EMAIL or FIREBASE_PRIVATE_KEY secret on Worker.");
  }
  const nowMs = Date.now();
  if (
    cachedToken &&
    cachedToken.clientEmail === clientEmail &&
    cachedToken.expiresAtMs - 120_000 > nowMs
  ) {
    return cachedToken.accessToken;
  }

  const assertion = await createSignedServiceAccountJwt(
    clientEmail,
    privateKey,
    Math.floor(nowMs / 1000),
  );
  const res = await fetchFn("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!res.ok) {
    const text = await res.text().catch(() => "");
    throw new Error(`Google OAuth2 token exchange failed (${res.status}): ${text.slice(0, 200)}`);
  }
  const json = (await res.json()) as { access_token?: string; expires_in?: number };
  if (!json.access_token) {
    throw new Error("Google OAuth2 response missing access_token.");
  }
  cachedToken = {
    accessToken: json.access_token,
    expiresAtMs: nowMs + (json.expires_in ?? 3600) * 1000,
    clientEmail,
  };
  return json.access_token;
}

export interface SendFcmOptions {
  fcmToken: string;
  data: Record<string, string>;
  priority: "high" | "normal";
  ttlSeconds: number;
  collapseKey?: string;
}

export interface SendFcmResult {
  ok: boolean;
  messageName?: string;
  status?: number;
  error?: string;
  unregistered?: boolean;
}

export const MAX_FCM_DATA_BYTES = 3900; // Leave headroom under Firebase's 4096-byte HTTP v1 cap

export function estimateDataPayloadBytes(data: Record<string, string>): number {
  return new TextEncoder().encode(JSON.stringify(data)).byteLength;
}

export async function sendFcmDataMessage(
  env: Env,
  options: SendFcmOptions,
  fetchFn: typeof fetch = fetch,
): Promise<SendFcmResult> {
  const projectId = env.FIREBASE_PROJECT_ID?.trim();
  if (!projectId) {
    return { ok: false, error: "FIREBASE_PROJECT_ID secret is not configured on Worker." };
  }
  if (!options.fcmToken.trim()) {
    return { ok: false, error: "No FCM token registered from phone yet." };
  }
  const sizeBytes = estimateDataPayloadBytes(options.data);
  if (sizeBytes > MAX_FCM_DATA_BYTES) {
    return {
      ok: false,
      error: `FCM data payload too large (${sizeBytes} bytes > ${MAX_FCM_DATA_BYTES}).`,
    };
  }

  try {
    const accessToken = await getFcmAccessToken(env, fetchFn);
    const androidConfig: Record<string, unknown> = {
      priority: options.priority,
      ttl: `${Math.max(0, Math.min(2_419_200, Math.floor(options.ttlSeconds)))}s`,
    };
    if (options.collapseKey) {
      androidConfig.collapse_key = options.collapseKey;
    }

    const res = await fetchFn(
      `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          message: {
            token: options.fcmToken,
            data: options.data,
            android: androidConfig,
          },
        }),
      },
    );

    const bodyText = await res.text().catch(() => "");
    if (!res.ok) {
      const unregistered =
        res.status === 404 ||
        bodyText.includes("UNREGISTERED") ||
        bodyText.includes("INVALID_ARGUMENT");
      return {
        ok: false,
        status: res.status,
        error: `FCM send failed (${res.status}): ${bodyText.slice(0, 240)}`,
        unregistered,
      };
    }

    const parsed = JSON.parse(bodyText || "{}") as { name?: string };
    return { ok: true, messageName: parsed.name, status: res.status };
  } catch (err) {
    return {
      ok: false,
      error: err instanceof Error ? err.message : String(err),
    };
  }
}

export function resetFcmTokenCacheForTests(): void {
  cachedToken = null;
}
