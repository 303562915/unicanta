// Cloudflare Pages Function: `/api/v1/hyperos-catalog` — read the D1-synced public catalog.
function parseStringArray(value) {
  if (Array.isArray(value)) return value.filter((item) => typeof item === "string");
  try { const parsed = JSON.parse(String(value || "[]")); return Array.isArray(parsed) ? parsed.filter((item) => typeof item === "string") : []; }
  catch { return []; }
}
function json(body, status) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff" },
  });
}

export async function onRequest({ request, env }) {
  if (!new Set(["GET", "HEAD"]).has(request.method)) {
    return new Response(JSON.stringify({ error: "method_not_allowed" }), {
      status: 405,
      headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD" },
    });
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  try {
    const meta = await env.DB.prepare("SELECT loaded_at, release_count, device_count FROM hyperos_catalog_metadata WHERE source = 'miuier.com'").first();
    if (!meta || Number(meta.release_count) <= 0 || Number(meta.device_count) <= 0) return json({ error: "not_ready" }, 503);
    const [releases, devices, relationRows] = await Promise.all([
      env.DB.prepare("SELECT id,release_type AS releaseType,week,title,update_version AS updateVersion,release_date AS releaseDate,region,branch_name AS branchName,android,recovery,fastboot,source_url AS sourceUrl FROM hyperos_releases ORDER BY release_date DESC,week DESC,id DESC LIMIT 100").all(),
      env.DB.prepare("SELECT codename,device_name AS deviceName,brand,series,supports,android,regions,source_url AS sourceUrl FROM hyperos_devices ORDER BY brand,device_name").all(),
      env.DB.prepare("SELECT release_id,codename,device_name AS deviceName,android,recovery,fastboot FROM hyperos_release_devices").all(),
    ]);
    if (!(releases.results || []).length || !(devices.results || []).length) return json({ error: "not_ready" }, 503);
    const byRelease = new Map();
    for (const device of relationRows.results || []) {
      const items = byRelease.get(device.release_id) || [];
      items.push({ codename: device.codename, deviceName: device.deviceName, android: device.android, recovery: device.recovery, fastboot: device.fastboot });
      byRelease.set(device.release_id, items);
    }
    const url = new URL(request.url);
    const type = url.searchParams.get("type") || "releases";
    const query = url.searchParams.get("q")?.trim().toLowerCase() || "";
    if (!["releases", "devices"].includes(type) || [...url.searchParams.keys()].some((key) => !["q", "type"].includes(key))) {
      return json({ error: "invalid_query" }, 400);
    }
    const allReleases = releases.results.map((release) => ({ ...release, devices: byRelease.get(release.id) || [] }));
    const allDevices = devices.results.map((device) => ({ ...device, series: parseStringArray(device.series), supports: parseStringArray(device.supports), android: parseStringArray(device.android), regions: parseStringArray(device.regions) }));
    const source = type === "devices" ? allDevices : allReleases;
    const items = query ? source.filter((row) => JSON.stringify(row).toLowerCase().includes(query)) : source;
    const headers = { "Cache-Control": "public, max-age=30, s-maxage=120, stale-while-revalidate=600", "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff", "X-Catalog-Loaded-At": meta.loaded_at };
    return new Response(request.method === "HEAD" ? null : JSON.stringify({ loadedAt: meta.loaded_at, items }), { status: 200, headers });
  } catch {
    return json({ error: "not_ready" }, 503);
  }
}
