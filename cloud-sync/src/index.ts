interface Env {
  FIT_KV: KVNamespace;
  SYNC_TOKEN: string;
}

const MAX_BODY_BYTES = 2 * 1024 * 1024; // 2 MB

async function verifyToken(provided: string, expected: string): Promise<boolean> {
  if (!provided || !expected) return false;
  const encoder = new TextEncoder();
  const [providedHash, expectedHash] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(provided)),
    crypto.subtle.digest("SHA-256", encoder.encode(expected)),
  ]);
  return crypto.subtle.timingSafeEqual(providedHash, expectedHash);
}

function extractToken(request: Request): string {
  const auth = request.headers.get("Authorization") ?? "";
  if (auth.startsWith("Bearer ")) {
    return auth.slice(7).trim();
  }
  return (request.headers.get("X-Sync-Token") ?? "").trim();
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    try {
      if (request.method === "GET" && path === "/health") {
        return Response.json({
          ok: true,
          service: "opengym-health-sync",
          time: new Date().toISOString(),
        });
      }

      const provided = extractToken(request);
      const authorized = await verifyToken(provided, env.SYNC_TOKEN);
      if (!authorized) {
        console.log(JSON.stringify({ level: "warn", message: "unauthorized", path, method: request.method }));
        return Response.json({ error: "Unauthorized" }, { status: 401 });
      }

      if (request.method === "POST" && path === "/sync") {
        const contentLength = Number(request.headers.get("Content-Length") ?? "0");
        if (contentLength > MAX_BODY_BYTES) {
          return Response.json({ error: "Payload too large (max 2MB)" }, { status: 413 });
        }
        const raw = await request.text();
        const bytes = new TextEncoder().encode(raw).byteLength;
        if (bytes > MAX_BODY_BYTES) {
          return Response.json({ error: "Payload too large (max 2MB)" }, { status: 413 });
        }

        const payload = JSON.parse(raw) as Record<string, unknown>;
        const syncedAtIso = new Date().toISOString();
        const dateKey = syncedAtIso.slice(0, 10);

        const promptText = typeof payload.promptMarkdown === "string" ? payload.promptMarkdown : "";
        const diagnosticText = typeof payload.diagnosticDump === "string" ? payload.diagnosticDump : "";

        const meta = {
          syncedAtIso,
          appVersion: payload.appVersion ?? "unknown",
          rangeDays: payload.rangeDays ?? 14,
          totalWorkouts: payload.totalWorkouts ?? 0,
          totalWorkingSets: payload.totalWorkingSets ?? 0,
          hasDiagnostic: diagnosticText.length > 0,
          bytes,
        };

        await Promise.all([
          env.FIT_KV.put("latest:snapshot", raw),
          env.FIT_KV.put("latest:meta", JSON.stringify(meta)),
          env.FIT_KV.put(`history:${dateKey}`, raw),
          ...(promptText ? [env.FIT_KV.put("latest:prompt", promptText)] : []),
          ...(diagnosticText ? [env.FIT_KV.put("latest:diagnostic", diagnosticText)] : []),
        ]);

        console.log(JSON.stringify({ message: "sync stored", syncedAtIso, bytes, hasDiagnostic: meta.hasDiagnostic }));
        return Response.json({ ok: true, syncedAtIso, bytes });
      }

      if (request.method === "GET" && path === "/latest") {
        const data = await env.FIT_KV.get("latest:snapshot");
        if (!data) return Response.json({ error: "No synced data yet" }, { status: 404 });
        return new Response(data, { headers: { "Content-Type": "application/json; charset=utf-8" } });
      }

      if (request.method === "GET" && path === "/latest/meta") {
        const meta = await env.FIT_KV.get("latest:meta");
        if (!meta) return Response.json({ error: "No synced data yet" }, { status: 404 });
        return new Response(meta, { headers: { "Content-Type": "application/json; charset=utf-8" } });
      }

      if (request.method === "GET" && path === "/latest/prompt") {
        const text = await env.FIT_KV.get("latest:prompt");
        if (!text) return Response.json({ error: "No synced prompt yet" }, { status: 404 });
        return new Response(text, { headers: { "Content-Type": "text/markdown; charset=utf-8" } });
      }

      if (request.method === "GET" && path === "/latest/diagnostic") {
        const text = await env.FIT_KV.get("latest:diagnostic");
        if (!text) return Response.json({ error: "No diagnostic dump yet" }, { status: 404 });
        return new Response(text, { headers: { "Content-Type": "text/plain; charset=utf-8" } });
      }

      if (request.method === "GET" && path === "/history") {
        const list = await env.FIT_KV.list({ prefix: "history:" });
        return Response.json({ keys: list.keys.map((k) => k.name).sort().reverse() });
      }

      return Response.json({ error: "Not found" }, { status: 404 });
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      console.error(JSON.stringify({ message: "unhandled error", error: message, path }));
      return Response.json({ error: "Internal server error" }, { status: 500 });
    }
  },
} satisfies ExportedHandler<Env>;
