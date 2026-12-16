// 电池健康上报、历史与排名（D1 表 battery_reports，见 0040 / 0041）。
//
// 客户端把从小米 bugreport 里解析出的字段（与 Ozx-68102/XiaomiLog2Battery 的
// `ANALYSIS_RESULTS_FIELDS` 同名）上传；服务端只认请求头里的身份 token，按 user_id 归属。
//
//   POST /api/v1/battery-reports  正文 = 一条记录（或 { record: {...} }）→ 写入/覆盖，回 { ok, record }
//   GET  /api/v1/battery-reports?limit=100 → 这个身份的记录，按 log_capture_time 从新到旧
//   GET  /api/v1/battery-ranking  这个身份最近一条报告在「同机型 + 相近循环」里的排名、均值与最近 50 份
//
// 同一 (user_id, log_capture_time, nickname) 重复上传覆盖旧值（同一份日志重复解析不会变成多行）。

import { identityConfigured, resolveIdentity } from "./identity.js";

const PATH = "/api/v1/battery-reports";
const RANKING_PATH = "/api/v1/battery-ranking";
const WINDOW_SECONDS = 60;
const QUOTA = 60;
const MAX_BODY_BYTES = 64 * 1024;
const MAX_HISTORY = 200;
const DEFAULT_HISTORY = 100;
const MAX_RANKING_RECENT = 50;
const TEXT_LIMIT = 64;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;

const UPSERT_SQL = `
  INSERT INTO battery_reports (
    user_id, log_capture_time, phone_brand, nickname, system_version,
    estimated_battery_capacity, last_learned_battery_capacity,
    min_learned_battery_capacity, max_learned_battery_capacity,
    design_capacity, hardware_capacity, cycle_count, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(user_id, log_capture_time, nickname) DO UPDATE SET
    phone_brand = excluded.phone_brand,
    system_version = excluded.system_version,
    estimated_battery_capacity = excluded.estimated_battery_capacity,
    last_learned_battery_capacity = excluded.last_learned_battery_capacity,
    min_learned_battery_capacity = excluded.min_learned_battery_capacity,
    max_learned_battery_capacity = excluded.max_learned_battery_capacity,
    design_capacity = excluded.design_capacity,
    hardware_capacity = excluded.hardware_capacity,
    cycle_count = excluded.cycle_count,
    updated_at = excluded.updated_at
`;

const HISTORY_SQL = `
  SELECT id, log_capture_time, phone_brand, nickname, system_version,
         estimated_battery_capacity, last_learned_battery_capacity,
         min_learned_battery_capacity, max_learned_battery_capacity,
         design_capacity, hardware_capacity, cycle_count, created_at, updated_at
    FROM battery_reports
   WHERE user_id = ?
   ORDER BY log_capture_time DESC, id DESC
   LIMIT ?
`;

// 健康度口径与客户端 `BatteryRecord.healthPercent` / 参考项目 visualizer 一致：
// （上次、最小、最大学习容量 + 满充容量）的平均 ÷ 设计容量 × 100。
const HEALTH_SQL = `CASE WHEN design_capacity > 0
  THEN (last_learned_battery_capacity + min_learned_battery_capacity
        + max_learned_battery_capacity + hardware_capacity) * 100.0 / (4.0 * design_capacity)
  ELSE 0 END`;

const LATEST_SQL = `
  SELECT id, log_capture_time, phone_brand, nickname, system_version,
         estimated_battery_capacity, last_learned_battery_capacity,
         min_learned_battery_capacity, max_learned_battery_capacity,
         design_capacity, hardware_capacity, cycle_count, created_at, updated_at
    FROM battery_reports
   WHERE user_id = ?
   ORDER BY log_capture_time DESC, id DESC
   LIMIT 1
`;

// 「同机型」= phone_brand + nickname；「相近循环」= 循环次数在 ±10%（至少 ±100）以内。
const COHORT_WHERE = `nickname = ? AND phone_brand = ? AND cycle_count BETWEEN ? AND ?`;
const COHORT_STATS_SQL = `
  SELECT count(*) AS total, avg(${HEALTH_SQL}) AS average_health
    FROM battery_reports
   WHERE ${COHORT_WHERE}
`;
const BETTER_COUNT_SQL = `
  SELECT count(*) AS better
    FROM battery_reports
   WHERE ${COHORT_WHERE} AND (${HEALTH_SQL}) > ?
`;
const RECENT_SQL = `
  SELECT id, log_capture_time, phone_brand, nickname, system_version,
         estimated_battery_capacity, last_learned_battery_capacity,
         min_learned_battery_capacity, max_learned_battery_capacity,
         design_capacity, hardware_capacity, cycle_count, created_at, updated_at
    FROM battery_reports
   WHERE ${COHORT_WHERE}
   ORDER BY log_capture_time DESC, id DESC
   LIMIT ${MAX_RANKING_RECENT}
`;

const INTEGER_FIELDS = [
  "log_capture_time",
  "estimated_battery_capacity",
  "last_learned_battery_capacity",
  "min_learned_battery_capacity",
  "max_learned_battery_capacity",
  "design_capacity",
  "hardware_capacity",
  "cycle_count",
];

const TEXT_FIELDS = ["phone_brand", "nickname", "system_version"];

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function throttle(env, bucket, keys, now) {
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > QUOTA && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

function intOf(value, min, max) {
  if (typeof value !== "number" || !Number.isFinite(value) || !Number.isInteger(value)) return null;
  if (value < min || value > max) return null;
  return value;
}

function textOf(value) {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  if (trimmed.length === 0 || Array.from(trimmed).length > TEXT_LIMIT) return null;
  return trimmed;
}

/** 入参：11 个字段全部必填，与参考项目 `ANALYSIS_RESULTS_FIELDS` 一一对应。 */
function parseRecordPayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return { field: "body" };
  }
  const candidate = payload.record !== undefined ? payload.record : payload;
  if (candidate === null || typeof candidate !== "object" || Array.isArray(candidate)) {
    return { field: "record" };
  }

  const record = {};
  for (const field of TEXT_FIELDS) {
    const value = textOf(candidate[field]);
    if (value === null) return { field };
    record[field] = value;
  }

  // log_capture_time：参考项目里是秒级 epoch；只接受 2000 年之后、并且不超过现在 7 天。
  const nowSeconds = Math.floor(Date.now() / 1000);
  const time = intOf(candidate.log_capture_time, 946_684_800, nowSeconds + 7 * 24 * 3600);
  if (time === null) return { field: "log_capture_time" };
  record.log_capture_time = time;

  for (const field of INTEGER_FIELDS) {
    if (field === "log_capture_time") continue;
    const min = field === "cycle_count" ? 0 : 1;
    const value = intOf(candidate[field], min, 1_000_000);
    if (value === null) return { field };
    record[field] = value;
  }

  return { value: record };
}

function recordJson(row) {
  return {
    id: Number(row.id ?? 0),
    log_capture_time: Number(row.log_capture_time ?? 0),
    phone_brand: String(row.phone_brand ?? ""),
    nickname: String(row.nickname ?? ""),
    system_version: String(row.system_version ?? ""),
    estimated_battery_capacity: Number(row.estimated_battery_capacity ?? 0),
    last_learned_battery_capacity: Number(row.last_learned_battery_capacity ?? 0),
    min_learned_battery_capacity: Number(row.min_learned_battery_capacity ?? 0),
    max_learned_battery_capacity: Number(row.max_learned_battery_capacity ?? 0),
    design_capacity: Number(row.design_capacity ?? 0),
    hardware_capacity: Number(row.hardware_capacity ?? 0),
    cycle_count: Number(row.cycle_count ?? 0),
    created_at: String(row.created_at ?? ""),
    updated_at: String(row.updated_at ?? ""),
  };
}

function parseLimit(raw) {
  if (raw === null || raw === "") return DEFAULT_HISTORY;
  if (!/^[0-9]{1,4}$/.test(raw)) return null;
  const value = Number(raw);
  if (value < 1 || value > MAX_HISTORY) return null;
  return value;
}

async function history(env, identity, url) {
  const limit = parseLimit(url.searchParams.get("limit"));
  if (limit === null) return reply({ error: "invalid_query", field: "limit" }, 400);
  const result = await env.DB.prepare(HISTORY_SQL).bind(identity.userId, limit).all();
  const rows = result?.results ?? [];
  return reply({ records: rows.map(recordJson) }, 200);
}

function round2(value) {
  return Math.round(Number(value ?? 0) * 100) / 100;
}

/** 一条记录的健康度；与 HEALTH_SQL、客户端 healthPercent 同一公式（同一运算顺序）。 */
function healthPercentOf(row) {
  const design = Number(row.design_capacity ?? 0);
  if (!(design > 0)) return 0;
  const sum = Number(row.last_learned_battery_capacity ?? 0)
    + Number(row.min_learned_battery_capacity ?? 0)
    + Number(row.max_learned_battery_capacity ?? 0)
    + Number(row.hardware_capacity ?? 0);
  // 与 SQL 的 `sum * 100.0 / (4.0 * design)` 同一运算顺序，避免 1 ulp 差把「自己」判成更高。
  return Math.max(0, sum * 100.0 / (4.0 * design));
}

function cycleWindow(cycles) {
  const value = Math.max(0, Number(cycles ?? 0));
  const span = Math.max(100, Math.round(value * 0.1));
  return [Math.max(0, value - span), value + span];
}

/**
 * 「我的排名」：拿这个身份最近一条报告，在 `phone_brand + nickname` 相同、循环次数 ±10%（至少 ±100）
 * 的报告里算：总数、平均健康度、我的名次（健康度比我高的条数 + 1）、等于或超过的百分比，以及最近 50 份。
 */
async function ranking(env, identity) {
  const mine = await env.DB.prepare(LATEST_SQL).bind(identity.userId).first();
  if (!mine) return reply({ error: "no_report" }, 404);

  const brand = String(mine.phone_brand ?? "");
  const nickname = String(mine.nickname ?? "");
  const [minCycles, maxCycles] = cycleWindow(mine.cycle_count);
  const myHealth = healthPercentOf(mine);

  const stats = await env.DB.prepare(COHORT_STATS_SQL)
    .bind(nickname, brand, minCycles, maxCycles).first();
  const total = Number(stats?.total ?? 0);
  const betterRow = await env.DB.prepare(BETTER_COUNT_SQL)
    .bind(nickname, brand, minCycles, maxCycles, myHealth).first();
  const better = Number(betterRow?.better ?? 0);
  const rank = total > 0 ? better + 1 : 0;
  const beatPercent = total > 0 ? Math.max(0, (total - better) * 100 / total) : 0;

  const recentResult = await env.DB.prepare(RECENT_SQL)
    .bind(nickname, brand, minCycles, maxCycles).all();
  const recent = recentResult?.results ?? [];

  return reply({
    model: nickname,
    phone_brand: brand,
    cycle_count: Number(mine.cycle_count ?? 0),
    cycle_min: minCycles,
    cycle_max: maxCycles,
    my_health: round2(myHealth),
    total,
    average_health: round2(stats?.average_health),
    rank,
    beat_percent: round2(beatPercent),
    recent: recent.map(recordJson),
  }, 200);
}

async function upload(request, env, identity) {
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength === 0) return reply({ error: "invalid_json" }, 400);
  if (bytes.byteLength > MAX_BODY_BYTES) return reply({ error: "payload_too_large" }, 413);

  let payload;
  try {
    payload = JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    return reply({ error: "invalid_json" }, 400);
  }

  const parsed = parseRecordPayload(payload);
  if (parsed.field) return reply({ error: "invalid_body", field: parsed.field }, 400);

  const now = Date.now();
  const retryAfter = await throttle(
    env,
    "battery_reports",
    [`principal:${identity.userId}`, `ip:${clientIp(request)}`],
    now,
  );
  if (retryAfter > 0) {
    return reply({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
  }

  const banned = await env.DB.prepare(BAN_SQL).bind(identity.userId).first();
  if (banned) return reply({ error: "banned" }, 403);

  const record = parsed.value;
  const stamp = new Date(now).toISOString();
  await env.DB.prepare(UPSERT_SQL).bind(
    identity.userId,
    record.log_capture_time,
    record.phone_brand,
    record.nickname,
    record.system_version,
    record.estimated_battery_capacity,
    record.last_learned_battery_capacity,
    record.min_learned_battery_capacity,
    record.max_learned_battery_capacity,
    record.design_capacity,
    record.hardware_capacity,
    record.cycle_count,
    stamp,
    stamp,
  ).run();

  return reply({ ok: true, record }, 200);
}

export async function batteryHealth(request, env) {
  const url = new URL(request.url);
  const isRanking = url.pathname === RANKING_PATH;
  if (url.pathname !== PATH && !isRanking) return null;

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  if (isRanking) {
    if (request.method === "GET" || request.method === "HEAD") return ranking(env, identity);
    return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD" });
  }

  if (request.method === "GET" || request.method === "HEAD") return history(env, identity, url);
  if (request.method !== "POST") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
  }
  return upload(request, env, identity);
}
