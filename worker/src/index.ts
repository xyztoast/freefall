import { DurableObject } from "cloudflare:workers";
import { PROTOCOL_VERSION, TOOLS, type Command, type Result } from "../../shared/protocol";
import { FEATURES, FEATURE_VERSION } from "./features";

interface Env {
  DEVICE: DurableObjectNamespace<Device>;
  ADMIN_SECRET?: string;
  MCP_SECRET?: string;
}
type Outcome = { notes?: string; ok: boolean; data?: unknown; error?: { code: string; message: string } };

const json = (body: unknown, status = 200) => Response.json(body, { status });
const bearer = (req: Request) => req.headers.get("authorization")?.replace(/^Bearer /, "") ?? "";
const validPlatform = (value: unknown): value is "android" | "windows" => value === "android" || value === "windows";

async function hash(text: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// Secrets shorter than 16 characters are rejected so they cannot be guessed easily.
async function matches(given: string, secret?: string) {
  return !!secret && secret.length >= 16 && (await hash(given)) === (await hash(secret));
}

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    const url = new URL(req.url);
    const device = env.DEVICE.get(env.DEVICE.idFromName("main"));

    if (url.pathname === "/") {
      if (req.method !== "POST") return page("");
      if (!req.headers.get("content-type")?.startsWith("application/x-www-form-urlencoded")) {
        return json({ error: "wrong_address", message: "Use the MCP URL: /mcp/YOUR_MCP_SECRET" }, 404);
      }
      const form = await req.formData();
      if (!(await matches(String(form.get("password")), env.ADMIN_SECRET))) {
        return page("Wrong password, or ADMIN_SECRET is not set (16+ characters).", 401);
      }
      if (form.get("action") === "revoke") {
        await device.revoke("android");
        return page("Android device removed. Pair again to reconnect.");
      }
      return page(`Pairing code: ${await device.newCode()} (works once, expires in 5 minutes)`);
    }

    if (url.pathname === "/pair" && req.method === "POST") {
      const body = (await req.json().catch(() => null)) as { code?: unknown; platform?: unknown } | null;
      const platform = body?.platform === undefined ? "android" : body.platform;
      if (!validPlatform(platform)) return json({ error: "invalid_platform" }, 400);
      const token = typeof body?.code === "string" ? await device.pair(body.code, platform) : null;
      return token ? json({ token, protocolVersion: PROTOCOL_VERSION }) : json({ error: "invalid_or_expired_code" }, 401);
    }

    if (url.pathname === "/features" && req.method === "GET") {
      return json({ version: FEATURE_VERSION, features: FEATURES.map(({ id, name, description }) => ({ id, name, description })) }, 200);
    }

    if (url.pathname === "/ws") return device.fetch(req);

    if (url.pathname === "/mcp" || url.pathname.startsWith("/mcp/")) {
      const secret = url.pathname.slice(5) || bearer(req);
      if (!(await matches(secret, env.MCP_SECRET))) return json({ error: "unauthorized" }, 401);
      if (req.method !== "POST") return new Response(null, { status: 405 });
      return mcp(req, device);
    }

    return json({ error: "not_found" }, 404);
  },
};

async function mcp(req: Request, device: DurableObjectStub<Device>): Promise<Response> {
  const msg = (await req.json().catch(() => null)) as any;
  if (!msg?.method) return json({ jsonrpc: "2.0", id: null, error: { code: -32600, message: "Invalid request" } }, 400);
  if (msg.id === undefined) return new Response(null, { status: 202 });
  const reply = (result: unknown) => json({ jsonrpc: "2.0", id: msg.id, result });
  const fail = (code: number, message: string) => json({ jsonrpc: "2.0", id: msg.id, error: { code, message } });

  if (msg.method === "initialize") {
    const known = ["2025-11-25", "2025-06-18", "2025-03-26"];
    const wanted = msg.params?.protocolVersion;
    return reply({
      protocolVersion: known.includes(wanted) ? wanted : known[0],
      capabilities: { tools: {} },
      serverInfo: { name: "freefall", version: "0.2.0" },
    });
  }
  if (msg.method === "ping") return reply({});
  if (msg.method === "tools/list") return reply({ tools: TOOLS.map(({ capability, ...t }) => t) });
  if (msg.method !== "tools/call") return fail(-32601, "Method not found");

  const tool = TOOLS.find((t) => t.name === msg.params?.name);
  if (!tool) return fail(-32602, "Unknown tool");
  const args = msg.params.arguments ?? {};
  const keys = Object.keys(tool.inputSchema.properties);
  if (Object.keys(args).some((k) => !keys.includes(k)) || keys.some((k) => typeof args[k] !== "string")) {
    return fail(-32602, "Invalid arguments");
  }
  if ((tool.name === "open_url" || tool.name === "windows_open_url") && !/^https?:\/\//i.test(args.url)) {
    return fail(-32602, "URL must be http or https");
  }
  if (tool.name === "run_feature") {
    const feature = FEATURES.find((item) => item.id === args.feature_id);
    if (!feature) return fail(-32602, "Unknown feature_id. Call /features to see available features.");
    const results: unknown[] = [];
    for (const step of feature.steps) {
      const out = await device.run(step.operation, step.capability, step.args, "android") as Outcome;
      if (!out.ok) return reply({ content: [{ type: "text", text: JSON.stringify({ feature: feature.id, completed: results.length, failed_step: step.operation, error: out.error }) }], isError: true });
      results.push({ operation: step.operation, result: out.data });
    }
    return reply({ content: [{ type: "text", text: JSON.stringify({ feature: feature.name, completed: results.length, results }) }] });
  }
  const platform = tool.name.startsWith("windows_") ? "windows" : "android";
  const out = (await device.run(tool.name, tool.capability, args, platform)) as Outcome;
  const shot = out.data as { image?: string; width?: number; height?: number } | undefined;
  const content: object[] = out.ok && shot?.image
    ? [
        { type: "image", data: shot.image, mimeType: "image/jpeg" },
        { type: "text", text: `Screenshot is ${shot.width}x${shot.height}. Use these pixel positions for tap and swipe.` },
      ]
    : [{ type: "text", text: JSON.stringify(out.ok ? out.data : out.error) }];
  if (out.notes) content.push({ type: "text", text: out.notes });
  return reply({ content, isError: !out.ok });
}

// Android and Windows each keep an independent pairing token and WebSocket.
// The legacy tokenHash key is still accepted for already-paired Android clients.
export class Device extends DurableObject<Env> {
  private pending = new Map<string, { platform: "android" | "windows"; connectionId: string; finish: (r: Outcome) => void }>();

  private tokenKey(platform: "android" | "windows") { return `tokenHash:${platform}`; }

  private socketPlatform(ws: WebSocket): "android" | "windows" {
    try {
      const attachment = ws.deserializeAttachment() as { platform?: string } | null;
      return attachment?.platform === "windows" ? "windows" : "android";
    } catch { return "android"; }
  }

  private socketConnectionId(ws: WebSocket): string {
    try {
      const attachment = ws.deserializeAttachment() as { connectionId?: string } | null;
      return attachment?.connectionId ?? "legacy-connection";
    } catch { return "legacy-connection"; }
  }

  async newCode(): Promise<string> {
    const n = crypto.getRandomValues(new Uint32Array(1))[0] % 100_000_000;
    const code = String(n).padStart(8, "0");
    await this.ctx.storage.put("pairing", { code, expires: Date.now() + 300_000, tries: 0 });
    return code;
  }

  async pair(code: string, platform: "android" | "windows" = "android"): Promise<string | null> {
    const p = await this.ctx.storage.get<{ code: string; expires: number; tries: number }>("pairing");
    if (!p || Date.now() > p.expires || p.tries >= 5) return null;
    if (p.code !== code) {
      await this.ctx.storage.put("pairing", { ...p, tries: p.tries + 1 });
      return null;
    }
    await this.ctx.storage.delete("pairing");
    this.closeSockets("replaced", platform);
    const token = crypto.randomUUID() + crypto.randomUUID();
    await this.ctx.storage.put(this.tokenKey(platform), await hash(token));
    if (platform === "android") await this.ctx.storage.delete("tokenHash");
    return token;
  }

  async revoke(platform: "android" | "windows" = "android") {
    await this.ctx.storage.delete(this.tokenKey(platform));
    if (platform === "android") await this.ctx.storage.delete("tokenHash");
    await this.ctx.storage.delete("pairing");
    this.closeSockets("revoked", platform);
  }

  private closeSockets(reason: string, platform?: "android" | "windows") {
    for (const ws of this.ctx.getWebSockets()) {
      if (!platform || this.socketPlatform(ws) === platform) ws.close(4001, reason);
    }
  }

  async fetch(req: Request): Promise<Response> {
    const url = new URL(req.url);
    const platform = url.searchParams.get("platform") ?? "android";
    if (!validPlatform(platform)) return json({ error: "invalid_platform" }, 400);
    const stored = await this.ctx.storage.get<string>(this.tokenKey(platform))
      ?? (platform === "android" ? await this.ctx.storage.get<string>("tokenHash") : undefined);
    if (!stored || (await hash(bearer(req))) !== stored) return json({ error: "unauthorized" }, 401);
    if (req.headers.get("upgrade") !== "websocket") return json({ error: "expected_websocket" }, 426);
    this.closeSockets("replaced", platform);
    const [client, server] = Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ platform, connectionId: crypto.randomUUID() });
    return new Response(null, { status: 101, webSocket: client });
  }

  // Commands are routed to the matching client and are never retried.
  async run(operation: string, capability: string, args: Record<string, unknown>, platform: "android" | "windows" = "android"): Promise<Outcome> {
    const ws = this.ctx.getWebSockets().find((s) => s.readyState === WebSocket.OPEN && this.socketPlatform(s) === platform);
    if (operation === "connection_status" || operation === "windows_connection_status") {
      return { ok: true, data: { connected: !!ws, platform } };
    }
    if (!ws) return { ok: false, error: { code: "device_offline", message: `The ${platform} device is not connected.` } };
    const command: Command = {
      type: "command", id: crypto.randomUUID(), operation, args, capability,
      timestamp: Date.now(), protocolVersion: PROTOCOL_VERSION,
    };
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        this.pending.delete(command.id);
        resolve({ ok: false, error: { code: "timeout", message: "No answer. The action may or may not have run." } });
      }, 60_000);
      this.pending.set(command.id, {
        platform,
        connectionId: this.socketConnectionId(ws),
        finish: (r) => { clearTimeout(timer); resolve(r); },
      });
      try {
        ws.send(JSON.stringify(command));
      } catch {
        this.pending.delete(command.id);
        clearTimeout(timer);
        resolve({ ok: false, error: { code: "send_failed", message: "Could not send the command to the connected device." } });
      }
    });
  }

  private failPendingForSocket(ws: WebSocket, code: string, message: string) {
    const connectionId = this.socketConnectionId(ws);
    for (const [id, pending] of this.pending) {
      if (pending.connectionId !== connectionId) continue;
      pending.finish({ ok: false, error: { code, message } });
      this.pending.delete(id);
    }
  }

  webSocketClose(ws: WebSocket, _code: number, _reason: string) {
    this.failPendingForSocket(ws, "device_disconnected", "The device disconnected before the action finished.");
  }

  webSocketError(ws: WebSocket, _error: unknown) {
    this.failPendingForSocket(ws, "device_error", "The device connection encountered an error.");
  }

  webSocketMessage(ws: WebSocket, message: string | ArrayBuffer) {
    if (typeof message !== "string") return;
    let r: Result;
    try { r = JSON.parse(message); } catch { return; }
    if (r?.type !== "result") return;
    const pending = this.pending.get(r.id);
    if (!pending || pending.connectionId !== this.socketConnectionId(ws) || pending.platform !== this.socketPlatform(ws)) return;
    pending.finish({ notes: (r as Result & { notes?: string }).notes, ok: r.ok, data: r.data, error: r.error });
    this.pending.delete(r.id);
  }
}

function page(note: string, status = 200): Response {
  const safe = note.replace(/[<>&]/g, "");
  return new Response(`<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Freefall pairing</title>
<style>:root{color-scheme:light dark;--bg:#f9f9ff;--text:#191c20;--muted:#44474e;--line:#74777f;--accent:#415f91;--on:#fff}
@media (prefers-color-scheme:dark){:root{--bg:#111318;--text:#e2e2e9;--muted:#c4c6d0;--line:#8e9099;--accent:#aac7ff;--on:#0a305f}}
body{font:16px/1.5 Roboto,system-ui,sans-serif;background:var(--bg);color:var(--text);max-width:26rem;margin:2rem auto;padding:0 16px}
h1{font-size:22px;font-weight:500}p{color:var(--muted)}label{font-size:12px;color:var(--muted)}
input,button{display:block;box-sizing:border-box;font:inherit;min-height:48px}
input{width:100%;background:transparent;color:var(--text);border:1px solid var(--line);border-radius:4px;padding:0 16px;margin:4px 0 12px}
button{border-radius:24px;border:1px solid var(--line);background:transparent;color:var(--accent);font-weight:500;padding:0 24px;margin:8px 0;cursor:pointer}
button.primary{background:var(--accent);color:var(--on);border-color:transparent}
:focus-visible{outline:2px solid var(--accent);outline-offset:2px}output{display:block;margin-top:16px;font-size:20px}</style>
<h1>Freefall</h1><p>Pair a device with this Worker.</p>
<form method="post"><label for="p">Admin password</label><input id="p" type="password" name="password" required>
<button class="primary" name="action" value="code">Get pairing code</button><button name="action" value="revoke">Remove paired Android device</button></form>
<output>${safe}</output></html>`, {
    status,
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-frame-options": "DENY" },
  });
}
