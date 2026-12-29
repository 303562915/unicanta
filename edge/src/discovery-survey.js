const PATH = "/api/v1/discovery-survey";
const MAX_BODY_BYTES = 2048;
const SOURCES = new Set(["douyin", "coolapk", "friend", "other", "skipped"]);
const HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: HEADERS });
}

function validLink(value) {
  if (value === "") return true;
  if (typeof value !== "string" || value.length > 500) return false;
  try {
    const url = new URL(value);
    return (url.protocol === "http:" || url.protocol === "https:") && Boolean(url.hostname);
  } catch {
    return false;
  }
}

/** Anonymous survey write. The opaque client id is used only for idempotent retries. */
export async function discoverySurvey(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== PATH) return null;
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  if (typeof env?.DB?.prepare !== "function") return json({ error: "service_unavailable" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return json({ error: "unsupported_media_type" }, 415);
  }

  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength === 0) return json({ error: "invalid_json" }, 400);
  if (bytes.byteLength > MAX_BODY_BYTES) return json({ error: "payload_too_large" }, 413);
  let payload;
  try {
    payload = JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) return json({ error: "invalid_body" }, 400);

  const id = typeof payload.id === "string" ? payload.id : "";
  const source = typeof payload.source === "string" ? payload.source : "";
  const link = typeof payload.link === "string" ? payload.link.trim() : "";
  if (!/^[0-9a-f]{32}$/.test(id)) return json({ error: "invalid_id" }, 400);
  if (!SOURCES.has(source)) return json({ error: "invalid_source" }, 400);
  if (source !== "douyin" && source !== "other" && link !== "") return json({ error: "link_not_supported" }, 400);
  if (!validLink(link)) return json({ error: "invalid_link" }, 400);

  try {
    await env.DB.prepare(
      `INSERT OR IGNORE INTO discovery_source_surveys (id, source, source_link)
       VALUES (?, ?, ?)`,
    ).bind(id, source, link).run();
  } catch {
    return json({ error: "write_failed" }, 503);
  }
  return json({ ok: true }, 200);
}
