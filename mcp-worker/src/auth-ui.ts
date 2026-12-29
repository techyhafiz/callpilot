/**
 * Light-theme HTML pages for OAuth 2.1 consent (/authorize) and private phone pairing (/pair).
 * Every dynamic string is HTML-escaped to prevent XSS.
 */

export function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

const BASE_STYLES = `
  * { box-sizing: border-box; font-family: system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif; }
  body {
    margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
    background: #f8fafc; color: #0f172a; padding: 20px;
  }
  .card {
    width: 100%; max-width: 440px; background: #ffffff; border: 1px solid #e2e8f0;
    border-radius: 20px; padding: 28px; box-shadow: 0 10px 30px rgba(15, 23, 42, 0.06);
  }
  .badge {
    display: inline-block; font-size: 12px; font-weight: 600; color: #0f766e;
    background: #ccfbf1; padding: 4px 10px; border-radius: 999px; margin-bottom: 12px;
  }
  h1 { margin: 0 0 8px; font-size: 22px; color: #0f172a; }
  p { margin: 0 0 16px; font-size: 14px; line-height: 1.5; color: #475569; }
  .box {
    background: #f1f5f9; border: 1px solid #e2e8f0; border-radius: 12px;
    padding: 12px 14px; font-size: 13px; color: #1e293b; margin-bottom: 16px;
    word-break: break-all;
  }
  label { display: block; font-size: 13px; font-weight: 600; color: #334155; margin-bottom: 6px; }
  input[type="password"], input[type="text"] {
    width: 100%; padding: 12px 14px; border: 1px solid #cbd5e1; border-radius: 12px;
    font-size: 15px; background: #ffffff; color: #0f172a; margin-bottom: 16px;
  }
  input:focus { outline: 2px solid #0d9488; border-color: #0d9488; }
  .row { display: flex; gap: 10px; }
  button {
    flex: 1; width: 100%; padding: 12px 16px; border-radius: 12px; font-size: 15px; font-weight: 600;
    border: none; cursor: pointer;
  }
  .primary { background: #0f766e; color: #ffffff; }
  .primary:hover { background: #115e59; }
  .secondary { background: #f1f5f9; color: #334155; border: 1px solid #cbd5e1; }
  .err {
    background: #fef2f2; border: 1px solid #fecaca; color: #b91c1c;
    padding: 10px 12px; border-radius: 10px; font-size: 13px; margin-bottom: 14px;
  }
  .ok {
    background: #ecfdf5; border: 1px solid #a7f3d0; color: #065f46;
    padding: 10px 12px; border-radius: 10px; font-size: 13px; margin-bottom: 14px;
  }
  code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
`;

export function renderAuthorizePage(opts: {
  handle: string;
  clientName: string;
  redirectHost: string;
  scopes: string[];
  error?: string;
}): string {
  const scopeList = opts.scopes.length > 0 ? opts.scopes.join(", ") : "mcp:read, mcp:write";
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <meta name="robots" content="noindex,nofollow" />
  <title>Authorize CallPilot MCP</title>
  <style>${BASE_STYLES}</style>
</head>
<body>
  <main class="card">
    <span class="badge">CallPilot Remote MCP</span>
    <h1>Approve AI Connection</h1>
    <p><strong>${escapeHtml(opts.clientName)}</strong> wants to connect to your personal CallPilot phone controller.</p>
    <div class="box">
      <div><strong>Redirect host:</strong> ${escapeHtml(opts.redirectHost)}</div>
      <div><strong>Scopes:</strong> ${escapeHtml(scopeList)}</div>
    </div>
    ${opts.error ? `<div class="err">${escapeHtml(opts.error)}</div>` : ""}
    <form method="POST" action="/authorize">
      <input type="hidden" name="handle" value="${escapeHtml(opts.handle)}" />
      <label for="passphrase">Admin Passphrase</label>
      <input id="passphrase" name="passphrase" type="password" autocomplete="current-password" required autofocus placeholder="Enter your private passphrase" />
      <div class="row">
        <button type="submit" name="decision" value="deny" class="secondary" formnovalidate>Deny</button>
        <button type="submit" name="decision" value="approve" class="primary">Approve</button>
      </div>
    </form>
  </main>
</body>
</html>`;
}

export function renderPairPage(opts: {
  workerOrigin: string;
  authenticated: boolean;
  paired?: boolean;
  hasFcmToken?: boolean;
  deviceName?: string | null;
  lastSeenIst?: string | null;
  pendingCount?: number;
  newToken?: string;
  error?: string;
}): string {
  const pairUri = opts.authenticated && opts.newToken
    ? `callpilot-mcp://pair?url=${encodeURIComponent(opts.workerOrigin)}&token=${encodeURIComponent(opts.newToken)}`
    : null;
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <meta name="robots" content="noindex,nofollow" />
  <title>CallPilot Private Pairing</title>
  <style>${BASE_STYLES}</style>
</head>
<body>
  <main class="card">
    <span class="badge">Private Endpoint</span>
    <h1>Owner Verification</h1>
    <p>Sign in with your Admin Passphrase to pair a device. No device details are exposed before authentication.</p>
    ${opts.error ? `<div class="err">${escapeHtml(opts.error)}</div>` : ""}
    ${
      opts.authenticated
        ? `<div class="box">
            <div><strong>MCP Endpoint:</strong><br/><code>${escapeHtml(opts.workerOrigin)}/mcp</code></div>
            <div style="margin-top:6px"><strong>ChatGPT Web/Mobile:</strong> OAuth (enter your Admin Passphrase once)</div>
            <div style="margin-top:6px"><strong>API-Key Clients:</strong> <code>Authorization: Bearer &lt;Admin Passphrase&gt;</code> or <code>X-API-Key</code></div>
            <hr style="border:none;border-top:1px solid #e2e8f0;margin:10px 0" />
            <div><strong>Phone Paired:</strong> ${opts.paired ? "Yes" : "Not yet"}</div>
            <div><strong>FCM Push Ready:</strong> ${opts.hasFcmToken ? "Yes" : "Waiting for phone registration"}</div>
            ${opts.deviceName ? `<div><strong>Device:</strong> ${escapeHtml(opts.deviceName)}</div>` : ""}
            ${opts.lastSeenIst ? `<div><strong>Last Seen (IST):</strong> ${escapeHtml(opts.lastSeenIst)}</div>` : ""}
            <div><strong>Pending Offline Queue:</strong> ${opts.pendingCount ?? 0}</div>
          </div>`
        : ""
    }
    ${
      opts.authenticated && opts.newToken
        ? `<div class="ok">
            <strong>New Device Token (shown once):</strong><br/>
            <code>${escapeHtml(opts.newToken)}</code><br/><br/>
            <a href="${escapeHtml(pairUri ?? "")}" style="color:#0f766e;font-weight:600">Open in CallPilot</a>
          </div>`
        : ""
    }
    <form method="POST" action="/pair">
      <label for="passphrase">Admin Passphrase</label>
      <input id="passphrase" name="passphrase" type="password" autocomplete="current-password" required autofocus placeholder="Enter your private passphrase" />
      <button type="submit" class="primary">Verify &amp; Pair Device</button>
    </form>
  </main>
</body>
</html>`;
}
