const PATH = "/internal/v1/ai-deletion-context";
const MAX_BODY_BYTES = 8192;
const MAX_OWNERS = 9;
const MAX_PACKAGES_PER_LIST = 2000;

function response(value, status) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff" },
  });
}

function constantTimeEqual(left, right) {
  if (typeof left !== "string" || typeof right !== "string" || left.length !== right.length) return false;
  let diff = 0;
  for (let i = 0; i < left.length; i += 1) diff |= left.charCodeAt(i) ^ right.charCodeAt(i);
  return diff === 0;
}

function validOwner(value) {
  return typeof value === "string" && /^[0-9]{1,20}$/.test(value);
}

function boundedList(value) {
  if (!Array.isArray(value)) return [];
  return value.slice(0, MAX_PACKAGES_PER_LIST).filter((item) => typeof item === "string").map((item) => item.slice(0, 200));
}

function parseList(value) {
  const parsed = JSON.parse(value ?? "[]");
  if (!Array.isArray(parsed) || parsed.some((item) => typeof item !== "string")) {
    throw new TypeError("invalid deletion list");
  }
  return boundedList(parsed);
}

/** Private, service-authenticated projection for the group-chat AI only. */
export async function readAiDeletionContext(request, env) {
  if (new URL(request.url).pathname !== PATH) return null;
  if (request.method !== "POST") return response({ error: "method_not_allowed" }, 405);
  const configured = env?.AI_CONTEXT_TOKEN;
  const supplied = request.headers.get("X-AI-Context-Token");
  if (typeof configured !== "string" || configured.length < 32 || !constantTimeEqual(configured, supplied)) {
    return response({ error: "unauthorized" }, 401);
  }
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return response({ error: "unsupported_media_type" }, 415);
  }
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return response({ error: "payload_too_large" }, 413);
  let body;
  try { body = JSON.parse(new TextDecoder().decode(bytes)); } catch { return response({ error: "invalid_json" }, 400); }
  if (!body || typeof body !== "object" || Array.isArray(body)
      || Object.keys(body).some((key) => !["requester", "sharedOwners"].includes(key))
      || !validOwner(body.requester)
      || !Array.isArray(body.sharedOwners)
      || body.sharedOwners.length > MAX_OWNERS - 1
      || body.sharedOwners.some((owner) => !validOwner(owner))) {
    return response({ error: "invalid_body" }, 400);
  }
  if (!env?.DB || typeof env.DB.prepare !== "function") return response({ error: "service_unavailable" }, 503);

  const owners = [...new Set([body.requester, ...body.sharedOwners])];
  try {
    const rows = await env.DB.prepare(`
      SELECT owner, uninstall_json, frozen_json, is_public, brand, rom, rom_version, model, codename
        FROM deletion_records
       WHERE owner IN (${owners.map(() => "?").join(",")})
    `).bind(...owners).all();
    const byOwner = new Map((rows.results ?? []).map((row) => [String(row.owner), row]));
    const result = owners.flatMap((owner) => {
      const row = byOwner.get(owner);
      // The private service token is trusted only by the server-side AI. Its allowlisted owner list
      // is built from deletion cards in this group, so sharing a card explicitly grants AI access.
      if (!row) return [];
      return [{
        owner,
        uninstall: parseList(row.uninstall_json),
        frozen: parseList(row.frozen_json),
        brand: String(row.brand ?? ""),
        rom: String(row.rom ?? ""),
        rom_version: row.rom_version == null ? null : Number(row.rom_version),
        model: String(row.model ?? ""),
        codename: String(row.codename ?? ""),
      }];
    });
    return response({ records: result }, 200);
  } catch {
    return response({ error: "read_failed" }, 503);
  }
}
