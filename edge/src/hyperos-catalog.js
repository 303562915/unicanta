const HUB_API = "https://api.miuier.com/api/v3";
const INDEX_URL = `${HUB_API}/index.json`;
const DEV_INDEX_URL = `${HUB_API}/dev/index.json`;
const ROMS_INDEX_URL = `${HUB_API}/roms/index.json`;
const RELEASE_INDEX_URL = `${HUB_API}/releases/index.json`;
const USER_AGENT = "Mozilla/5.0 (compatible; UniCantaHyperOSCatalog/1.0; +https://github.com/303562915/unicanta)";
const REQUEST_TIMEOUT_MS = 12_000;
const MAX_WEEKS_TO_FETCH = 10;
const MAX_ROM_ROWS = 80;
const MIN_REFRESH_INTERVAL_MS = 60 * 60 * 1000;

function jsonHeaders() {
  return { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff" };
}

async function fetchText(url, fetchImpl) {
  const response = await fetchImpl(url, {
    headers: { "User-Agent": USER_AGENT, Accept: "application/json,text/html;q=0.9,*/*;q=0.8" },
    redirect: "follow",
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
  });
  if (!response.ok) throw new Error(`source_http_${response.status}`);
  return response.text();
}

async function fetchJson(url, fetchImpl) {
  const raw = await fetchText(url, fetchImpl);
  try { return JSON.parse(raw); } catch { throw new Error("source_invalid_json"); }
}

function stringArray(value) {
  return Array.isArray(value) ? value.map((item) => String(item ?? "").trim()).filter(Boolean) : [];
}

function normalizeSeries(value) {
  if (!Array.isArray(value)) return stringArray(value);
  return value.flatMap((item) => {
    if (typeof item === "string") return stringArray([item]);
    if (!item || typeof item !== "object") return [];
    return stringArray([item.zh, item.en, item.brand]);
  });
}

function parseStringArray(value) {
  if (Array.isArray(value)) return stringArray(value);
  try { return stringArray(JSON.parse(String(value || "[]"))); } catch { return []; }
}

function deviceRows(devices) {
  const unique = new Map();
  for (const device of Array.isArray(devices) ? devices : []) {
    if (!device || typeof device !== "object") continue;
    // `device` is the unique Hub JSON slug. `codename` may intentionally be shared by retail aliases
    // (notably `warsaw` / `warsaw_k100`), so key D1 rows by the slug to keep both models visible.
    const codename = String(device.device || device.codename || "").trim();
    if (!codename) continue;
    const brand = Array.isArray(device.brand) ? device.brand.join("/") : String(device.brand || "");
    unique.set(codename.slice(0, 100), { codename: codename.slice(0, 100),
      deviceName: device.name?.zh || device.name?.en || codename, brand,
      series: normalizeSeries(device.series),
      supports: stringArray(device.supports),
      android: stringArray(device.android),
      regions: stringArray(device.regions),
      sourceUrl: `${HUB_API}/devices/${encodeURIComponent(codename)}.json` });
  }
  return [...unique.values()];
}

function isMainlandRelease(row) {
  return String(row.region || "").trim().toLowerCase() === "cn" || /CNXM$/i.test(String(row.updateVersion || "").trim());
}

function releaseRows(index, devicesByCodename, detailByWeek) {
  const rows = [];
  const weeks = Array.isArray(index?.weeks) ? index.weeks : [];
  for (const week of weeks.slice(0, 60)) {
    if (!week || typeof week !== "object") continue;
    const weekId = String(week.week ?? "");
    const detail = detailByWeek.get(weekId) || {};
    const versions = [...new Set((Array.isArray(detail.roms) ? detail.roms.map((rom) => rom?.version || "") : []).concat(String(detail.versions || week.versions || "").split(/[,，]/)).map((item) => String(item).trim()).filter(Boolean))];
    const devices = Array.isArray(detail.roms) ? detail.roms.map((rom) => ({
      codename: String(rom.device || ""),
      deviceName: rom.name?.zh || rom.name?.en || rom.device || "",
      android: rom.android || "", recovery: rom.recovery || "", fastboot: rom.fastboot || "",
    })).filter((device) => device.codename) : [];
    rows.push({
      id: `dev:${week.region || "cn"}:${weekId}`.slice(0, 180), releaseType: "dev", week: weekId,
      title: detail.title?.zh || week.title?.zh || week.title?.en || `HyperOS ${weekId}`,
      updateVersion: versions[0] || "", releaseDate: detail.release || week.release || week.date || "",
      region: detail.region || week.region || "cn", branchName: "开发版",
      android: devices[0]?.android || "", recovery: devices[0]?.recovery || "", fastboot: devices[0]?.fastboot || "",
      description: (Array.isArray(detail.description) ? detail.description[0]?.zh : detail.description?.zh) || "",
      details: { region: detail.region || week.region || "cn", zone: detail.zone || week.zone || "", versions },
      devices: devices.length ? devices : (Array.isArray(week.devices) ? week.devices.map((code) => {
        const codename = String(code);
        const found = devicesByCodename.get(codename);
        return { codename, deviceName: found?.deviceName || codename, android: "", recovery: "", fastboot: "" };
      }) : []),
      sourceUrl: `${HUB_API}/dev/${detail.region || week.region || "cn"}/${weekId}.json`,
    });
  }
  return rows;
}

async function readCached(env) {
  const meta = await env.DB.prepare("SELECT loaded_at, release_count, device_count, last_error FROM hyperos_catalog_metadata WHERE source = 'miuier.com'").first();
  if (!meta || Number(meta.release_count) <= 0 || Number(meta.device_count) <= 0) return null;
  const [releases, devices] = await Promise.all([
    env.DB.prepare("SELECT id, release_type AS releaseType, week, title, update_version AS updateVersion, release_date AS releaseDate, region, branch_name AS branchName, android, recovery, fastboot, source_url AS sourceUrl FROM hyperos_releases ORDER BY release_date DESC, week DESC, id DESC LIMIT 100").all(),
    env.DB.prepare("SELECT codename, device_name AS deviceName, brand, series, supports, android, regions, source_url AS sourceUrl FROM hyperos_devices ORDER BY brand, device_name").all(),
  ]);
  if (!(releases?.results || []).length || !(devices?.results || []).length) return null;
  const releaseDevices = await env.DB.prepare("SELECT release_id, codename, device_name AS deviceName, android, recovery, fastboot FROM hyperos_release_devices").all();
  const byRelease = new Map();
  for (const device of releaseDevices?.results || []) {
    const group = byRelease.get(device.release_id) || [];
    group.push({ codename: device.codename, deviceName: device.deviceName, android: device.android, recovery: device.recovery, fastboot: device.fastboot });
    byRelease.set(device.release_id, group);
  }
  return { loadedAt: meta.loaded_at, releases: (releases?.results || []).map((row) => ({ ...row, devices: byRelease.get(row.id) || [] })), devices: (devices?.results || []).map((row) => ({ ...row, series: parseStringArray(row.series), supports: parseStringArray(row.supports), android: parseStringArray(row.android), regions: parseStringArray(row.regions) })) };
}

export async function refreshHyperosCatalog(env = {}, options = {}) {
  const db = env.DB;
  if (!db?.prepare || !db?.batch) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const fetchImpl = options.fetchImpl ?? fetch;
  try {
    const previous = await db.prepare("SELECT loaded_at, last_error FROM hyperos_catalog_metadata WHERE source = 'miuier.com'").first();
    const loadedAt = Date.parse(previous?.loaded_at || "");
    if (Number.isFinite(loadedAt) && !String(previous?.last_error || "").startsWith("failed:") && Date.now() - loadedAt < MIN_REFRESH_INTERVAL_MS) {
      return { ok: true, skipped: true, reason: "interval_guard", loadedAt: previous.loaded_at };
    }
    const [deviceIndex, devIndex, romIndex, releaseIndex] = await Promise.all([
      fetchJson(INDEX_URL, fetchImpl),
      fetchJson(DEV_INDEX_URL, fetchImpl),
      fetchJson(ROMS_INDEX_URL, fetchImpl),
      fetchJson(RELEASE_INDEX_URL, fetchImpl),
    ]);
    if (!Array.isArray(deviceIndex) || deviceIndex.length === 0 || !Array.isArray(devIndex?.weeks)
      || !Array.isArray(romIndex) || !Array.isArray(releaseIndex?.years)) {
      throw new Error("source_payload_empty_or_unrecognized");
    }
    const devices = deviceRows(deviceIndex);
    const devicesByCodename = new Map(devices.map((device) => [device.codename, device]));
    const weeks = Array.isArray(devIndex?.weeks) ? devIndex.weeks.slice(0, MAX_WEEKS_TO_FETCH) : [];
    if (weeks.length === 0) throw new Error("source_payload_empty_or_unrecognized");
    const latestWeek = String(devIndex?.latest ?? weeks[0]?.week ?? "");
    const osCatalogs = await Promise.all((romIndex.filter((item) => /^OS/.test(item?.os || "")).slice(0, 2)).map(async (item) => {
      const entries = await fetchJson(`${HUB_API}/roms/${encodeURIComponent(item.os)}.json`, fetchImpl);
      if (!Array.isArray(entries)) throw new Error(`source_payload_invalid:${item.os}`);
      return [item.os, entries];
    }));
    const stableRows = osCatalogs.flatMap(([os, entries]) => entries.map((entry) => ({

      id: `stable:${entry.region || ""}:${entry.device || ""}:${entry.version || ""}`.slice(0, 180),
      releaseType: "stable", week: "", title: entry.name?.zh || entry.name?.en || entry.device,
      updateVersion: entry.version || "", releaseDate: entry.release || "", region: entry.region || "",
      branchName: entry.branchName?.zh || entry.branchName?.en || "", android: entry.android || "",
      recovery: entry.recovery || "", fastboot: entry.fastboot || "",
      sourceUrl: `${HUB_API}/roms/${encodeURIComponent(os)}.json`,
      devices: [{ codename: entry.device || "", deviceName: entry.name?.zh || entry.name?.en || entry.device || "",
        android: entry.android || "", recovery: entry.recovery || "", fastboot: entry.fastboot || "" }],
    })).sort((a, b) => Number(isMainlandRelease(b)) - Number(isMainlandRelease(a)) || b.releaseDate.localeCompare(a.releaseDate)).slice(0, MAX_ROM_ROWS));
    const details = await Promise.all(weeks.map(async (week) => {
      const id = String(week?.week ?? "");
      const region = String(week?.region || "cn");
      if (!id) throw new Error("source_payload_missing_week");
      const detail = await fetchJson(`${HUB_API}/dev/${encodeURIComponent(region)}/${encodeURIComponent(id)}.json`, fetchImpl);
      if (!detail || typeof detail !== "object") throw new Error(`source_payload_invalid_week:${id}`);
      return [id, detail];
    }));
    const detailByWeek = new Map(details);
    const releaseList = [...stableRows, ...releaseRows(devIndex, devicesByCodename, detailByWeek)];
    // 最新周详情失败时只保留最近已抓取的公告，避免用不完整结果清空 D1。
    if (!detailByWeek.has(latestWeek)) throw new Error("latest_release_detail_unavailable");
    const now = new Date().toISOString();
    const deduplicatedReleases = [...new Map(releaseList.filter((row) => row.updateVersion).map((row) => [row.id, row])).values()];
    const latestDevRow = deduplicatedReleases.find((row) => row.releaseType === "dev" && row.week === latestWeek);
    const boundedCatalog = deduplicatedReleases.filter((row) => !(row.releaseType === "dev" && row.week === latestWeek))
      .slice(0, MAX_ROM_ROWS + MAX_WEEKS_TO_FETCH - 1);
    const releaseRowsToWrite = latestDevRow ? [...boundedCatalog, latestDevRow] : boundedCatalog;
    if (!releaseRowsToWrite.length || !devices.length) throw new Error("source_payload_empty_or_unrecognized");
    const latestWeekRow = releaseRows(devIndex, devicesByCodename, detailByWeek).find((row) => row.week === latestWeek);
    const hasLatestDevRelease = Boolean(latestWeekRow?.updateVersion)
      && releaseRowsToWrite.some((row) => row.releaseType === "dev" && row.week === latestWeek);
    // A large daily stable ROM catalogue may occupy the bounded D1 write budget. Keep stable rows first,
    // then append the newest developer notice so the latest week survives the cap.
    if (!hasLatestDevRelease) throw new Error("latest_release_missing");
    if (releaseIndex.totalRoms > 0 && stableRows.length === 0) throw new Error("stable_release_catalog_unavailable");
    if (!releaseRowsToWrite.some((row) => row.releaseType === "stable")) throw new Error("stable_release_catalog_empty");

    const relationRows = releaseRowsToWrite.flatMap((row) => (row.devices || []).map((device) => ({
      release_id: row.id, codename: device.codename, device_name: device.deviceName,
      android: device.android || "", recovery: device.recovery || "", fastboot: device.fastboot || "",
    })));
    const totalStatements = releaseRowsToWrite.length + relationRows.length + devices.length + 4;
    if (totalStatements > 900) throw new Error("catalog_batch_limit_exceeded");
    const releaseJson = JSON.stringify(releaseRowsToWrite.map((row) => ({
      id: row.id, release_type: row.releaseType, week: row.week || "", title: row.title,
      update_version: row.updateVersion, release_date: row.releaseDate || "", region: row.region || "",
      branch_name: row.branchName || "", android: row.android || "", recovery: row.recovery || "",
      fastboot: row.fastboot || "", source_url: row.sourceUrl, updated_at: now,
    })));
    const relationJson = JSON.stringify(relationRows);
    const deviceJson = JSON.stringify(devices.map((row) => ({
      codename: row.codename, device_name: row.deviceName, brand: row.brand,
      series: JSON.stringify(row.series), supports: JSON.stringify(row.supports),
      android: JSON.stringify(row.android), regions: JSON.stringify(row.regions),
      source_url: row.sourceUrl, updated_at: now,
    })));
    const statements = [
      db.prepare("DELETE FROM hyperos_release_devices"),
      db.prepare("DELETE FROM hyperos_releases"),
      db.prepare("DELETE FROM hyperos_devices"),
      db.prepare(`INSERT INTO hyperos_releases (id,release_type,week,title,update_version,release_date,region,branch_name,android,recovery,fastboot,source_url,updated_at)
        SELECT json_extract(value,'$.id'),json_extract(value,'$.release_type'),json_extract(value,'$.week'),json_extract(value,'$.title'),json_extract(value,'$.update_version'),json_extract(value,'$.release_date'),json_extract(value,'$.region'),json_extract(value,'$.branch_name'),json_extract(value,'$.android'),json_extract(value,'$.recovery'),json_extract(value,'$.fastboot'),json_extract(value,'$.source_url'),json_extract(value,'$.updated_at') FROM json_each(?)`).bind(releaseJson),
      db.prepare(`INSERT INTO hyperos_release_devices (release_id,codename,device_name,android,recovery,fastboot)
        SELECT json_extract(value,'$.release_id'),json_extract(value,'$.codename'),json_extract(value,'$.device_name'),json_extract(value,'$.android'),json_extract(value,'$.recovery'),json_extract(value,'$.fastboot') FROM json_each(?)`).bind(relationJson),
      db.prepare(`INSERT INTO hyperos_devices (codename,device_name,brand,series,supports,android,regions,source_url,updated_at)
        SELECT json_extract(value,'$.codename'),json_extract(value,'$.device_name'),json_extract(value,'$.brand'),json_extract(value,'$.series'),json_extract(value,'$.supports'),json_extract(value,'$.android'),json_extract(value,'$.regions'),json_extract(value,'$.source_url'),json_extract(value,'$.updated_at') FROM json_each(?)`).bind(deviceJson),
      db.prepare(`INSERT INTO hyperos_catalog_metadata (source,loaded_at,release_count,device_count,last_error) VALUES ('miuier.com',?,?,?,'') ON CONFLICT(source) DO UPDATE SET loaded_at=excluded.loaded_at,release_count=excluded.release_count,device_count=excluded.device_count,last_error=''`)
        .bind(now, releaseRowsToWrite.length, devices.length),
    ];
    if (statements.length > 100) throw new Error("catalog_batch_limit_exceeded");
    // D1 batch commits deletes, FK parent/child inserts and metadata atomically.
    await db.batch(statements);
    return { ok: true, loadedAt: now, releaseCount: releaseRowsToWrite.length, deviceCount: devices.length };
  } catch (error) {
    const message = String(error?.message || error).slice(0, 240);
    console.warn(JSON.stringify({ task: "hyperos_catalog_refresh", ok: false, error: message }));
    if (db?.prepare && db?.batch) {
      const previous = await db.prepare("SELECT loaded_at, release_count, device_count FROM hyperos_catalog_metadata WHERE source = 'miuier.com'").first().catch(() => null);
      const loadedAt = previous?.loaded_at || new Date().toISOString();
      const releaseCount = Math.max(0, Number(previous?.release_count) || 0);
      const deviceCount = Math.max(0, Number(previous?.device_count) || 0);
      await db.batch([db.prepare("INSERT INTO hyperos_catalog_metadata (source,loaded_at,release_count,device_count,last_error) VALUES ('miuier.com',?,?,?,?) ON CONFLICT(source) DO UPDATE SET last_error=excluded.last_error").bind(loadedAt, releaseCount, deviceCount, `failed: ${message}`)]).catch(() => {});
    }
    return { ok: false, error: message };
  }
}

export async function readHyperosCatalog(request, env = {}) {
  if (!new Set(["GET", "HEAD"]).has(request.method)) return new Response(JSON.stringify({ error: "method_not_allowed" }), { status: 405, headers: { ...jsonHeaders(), Allow: "GET, HEAD" } });
  if (!env.DB?.prepare) return new Response(JSON.stringify({ error: "not_ready" }), { status: 503, headers: jsonHeaders() });
  try {
    const cached = await readCached(env);
    if (!cached) return new Response(JSON.stringify({ error: "not_ready" }), { status: 503, headers: jsonHeaders() });
    const url = new URL(request.url);
    const query = url.searchParams.get("q")?.trim().toLowerCase() || "";
    const type = url.searchParams.get("type") || "releases";
    if (!["releases", "devices"].includes(type) || [...url.searchParams.keys()].some((key) => !["q", "type"].includes(key))) {
      return new Response(JSON.stringify({ error: "invalid_query" }), { status: 400, headers: jsonHeaders() });
    }
    const source = type === "devices" ? cached.devices : cached.releases;
    const items = query ? source.filter((row) => JSON.stringify(row).toLowerCase().includes(query)) : source;
    return new Response(request.method === "HEAD" ? null : JSON.stringify({ loadedAt: cached.loadedAt, items }), {
      status: 200,
      headers: { ...jsonHeaders(), "Cache-Control": "public, max-age=30, s-maxage=120, stale-while-revalidate=600", "X-Catalog-Loaded-At": cached.loadedAt },
    });
  } catch {
    return new Response(JSON.stringify({ error: "not_ready" }), { status: 503, headers: jsonHeaders() });
  }
}
