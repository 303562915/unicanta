const HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};
export const RESEARCH_CONFIG_KEY = "research_access";

export function validResearchConfig(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value) &&
    typeof value.restricted === "boolean" && Object.keys(value).every(key => key === "restricted");
}

/** A public rollout setting. Qualification and invitation privileges remain account based. */
export async function readResearchEntryConfig(env) {
  const row = await env.DB.prepare(
    "SELECT value_json, published, updated_at FROM admin_system_configs WHERE key = ?",
  ).bind(RESEARCH_CONFIG_KEY).first();
  if (!row || Number(row.published) !== 1) return { restricted: false, updated_at: row?.updated_at ?? null };
  const value = JSON.parse(row.value_json);
  if (!validResearchConfig(value)) throw new Error("invalid_research_config");
  return { restricted: value.restricted, updated_at: row.updated_at };
}

export async function researchEntryConfig(request, env) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response(JSON.stringify({ error: "method_not_allowed" }), { status: 405, headers: { ...HEADERS, Allow: "GET, HEAD" } });
  }
  try {
    const config = await readResearchEntryConfig(env);
    return new Response(request.method === "HEAD" ? null : JSON.stringify(config), { headers: HEADERS });
  } catch {
    // Never replace a last known client setting with a value invented during an outage.
    return new Response(request.method === "HEAD" ? null : JSON.stringify({ error: "config_unavailable" }), { status: 503, headers: HEADERS });
  }
}
