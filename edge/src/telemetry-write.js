// 更新诊断上报写侧：D1 是权威写入点（0012）。
//
// 背景与 comment-write.js / post-write.js 一样：Supabase 数据面整体 402（`exceed_egress_quota`），
// `public.update_report(payload text)` 从 2026-12-10 起一行都写不进去 —— 用户「检查更新 / 下载 /
// 安装」失败在哪一步再也没有证据，群里报「装不上」时只能让人描述屏幕。所以照那两份的骨架来：
// 按 `method + pathname` 分发、`Cache-Control: no-store` + `nosniff` 的响应头、限速走 0007 的
// `write_throttle`。
//
// 唯一的差别是**没有身份**：遥测是匿名的（`UpdateReport.kt` 里没有 token、没有账号、没有包列表），
// 所以这里一个字都不读 token。限速只能按来源 IP（`CF-Connecting-IP`），这是原函数之外的**第二道**
// 闸 —— 原函数自己的那道「同 (stage, code, model) 每小时 120 条」照旧留着。
//
// 一条路由：
//   POST /api/v1/update-reports   ← `update_report(payload text)`
//
// body 两种形状都收：
//   {"payload": "<json 字符串>"}    客户端现在的 PostgREST 形状（`Telemetry.sendUpdateReport`）
//   {"v":1,"stage":"install",...}  直接发对象（客户端将来可能改成这个，少一层转义）
//
// 回包照原函数：`jsonb_build_object('ok', true)` → `{"ok":true}`。校验/截断也照原函数逐条对齐
// （stage/outcome 白名单、reason 400 / detail 2000 …，见 20261124140000_update_reports.sql）。
// 业务拒绝用 200 + `{"ok":false,"reason":...}`（客户端只在 2xx 上读正文）；字段类型或白名单错才 400。

const REPORTS_PATH = "/api/v1/update-reports";

// 与 `update_report` 同一个阶段/结果枚举。表上的 CHECK 是第二道，这里是第一道。
const STAGES = new Set(["check", "download", "install", "handoff"]);
const OUTCOMES = new Set(["ok", "failed", "cancelled"]);

// 原函数没有按 IP 的闸（PostgREST 那边另有 `throttle_write`），边缘这道自己定：同一出口 IP 每分钟
// 30 条。一次安装最多几个阶段，30 条够一整个房间的手机共用一条宽带。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([["update_report", 30]]);

// 原函数自己的闸：同一 (stage, code, model) 一小时内超过 120 条就是客户端在重试循环，不是新信息。
const HOURLY_CAP = 120;
const HOURLY_WINDOW_MS = 60 * 60 * 1000;

// 原函数：payload 文本上限 20000 字符；整个 HTTP body 再留一点余量给外层 JSON 与转义。
const MAX_PAYLOAD_LENGTH = 20000;
const MAX_BODY_BYTES = 32 * 1024;

// 截断长度逐个照原函数的 left()。platform / brand / rom 原函数不截，这里也不截。
const MAX_CHANNEL_LENGTH = 20;
const MAX_VERSION_LENGTH = 80;
const MAX_CODE_LENGTH = 80;
const MAX_REASON_LENGTH = 400;
const MAX_DETAIL_LENGTH = 2000;
const MAX_CANTA_VERSION_LENGTH = 40;
const MAX_MODEL_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;

const INT_MIN = -2147483648;
const INT_MAX = 2147483647;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

// 与原函数那段 `select count(*) … where received_at > now() - interval '1 hour'` 同一个口径。
// received_at 是定长 UTC 字符串，直接按字典序比大小就是按时间比。
const RECENT_SQL = `
  SELECT count(*) AS recent FROM update_reports
   WHERE stage = ? AND code = ? AND model = ? AND received_at > ?
`;

const INSERT_SQL = `
  INSERT INTO update_reports (
    received_at, platform, stage, outcome, channel, version, code, reason, detail,
    progress, bytes, elapsed_ms, canta_version, brand, rom, rom_version, sdk, model, codename
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`;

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

/** 业务拒绝：200 + `{ok:false,reason}`，与原函数一样（客户端只在 2xx 时读正文）。 */
function refusal(reason) {
  return reply({ ok: false, reason }, 200);
}

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-write.js / vote-write.js / post-write.js 同一个格式：UTC 六位微秒定长。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 按**字符**截断，与 PostgreSQL 的 left() 一致（`slice` 会把代理对劈开）。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
}

/** 原文的 `coalesce(nullif(x, ''), 'unknown')`。 */
function orUnknown(value) {
  return value === undefined || value === null || value === "" ? "unknown" : value;
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

/** 数值字段：接受 JSON 数字与数字字符串（原函数走 `(body->>'x')::int`，字符串一样能过）；读不懂返回 null。 */
function toNumber(value) {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value.trim());
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

/** int4 列：缺省给 fallback，越界或不是整数返回 null（调用方转 400）。 */
function toInt(value, fallback) {
  if (value === undefined || value === null) return fallback;
  const parsed = toNumber(value);
  if (parsed === null || !Number.isInteger(parsed) || parsed < INT_MIN || parsed > INT_MAX) return null;
  return parsed;
}

/** bigint 列：JSON 数字只有 safe integer 这一档能精确表示，超出就报 400 而不是写个错的整数。 */
function toBigInt(value, fallback) {
  if (value === undefined || value === null) return fallback;
  const parsed = toNumber(value);
  if (parsed === null || !Number.isSafeInteger(parsed)) return null;
  return parsed;
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 遥测没有 principal，调用方只传 IP 一条。
 */
async function throttle(env, bucket, keys, now) {
  const max = QUOTA.get(bucket) ?? 0;
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > max && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

/**
 * 一层层剥到真正的那份载荷：外层是 `{payload: "<json 文本>"}` 就解开，否则外层自己就是载荷。
 * 返回 `{report}`、`{field}`（400）或 `{refusal}`（200 + `{ok:false}`）。
 */
function parseReport(outer) {
  let report = outer;
  let fromPayload = false;

  if (Object.prototype.hasOwnProperty.call(outer, "payload")) {
    if (typeof outer.payload !== "string") return { field: "payload" };
    const text = outer.payload.trim();
    if (text === "") return { field: "payload" };
    if (text.length > MAX_PAYLOAD_LENGTH) return { refusal: "payload_too_large" };
    try {
      report = JSON.parse(text);
    } catch {
      return { field: "payload" };
    }
    fromPayload = true;
  }

  // 解出来的不是对象（`"[]"` / `"42"` / `"null"`）：报哪个字段，取决于它是谁给的。
  if (report === null || typeof report !== "object" || Array.isArray(report)) {
    return { field: fromPayload ? "payload" : "body" };
  }

  // 原函数：`coalesce((body->>'v')::int, 0) <> 1` 即拒。版本号不是 1 就是「这份载荷我不认识」。
  if (toNumber(report.v) !== 1) return { refusal: "unsupported_payload_version" };

  const stage = report.stage;
  if (typeof stage !== "string" || !STAGES.has(stage)) return { field: "stage" };
  const outcome = report.outcome;
  if (typeof outcome !== "string" || !OUTCOMES.has(outcome)) return { field: "outcome" };

  for (const key of ["platform", "channel", "version", "code", "reason", "detail", "cantaVersion"]) {
    if (report[key] !== undefined && report[key] !== null && typeof report[key] !== "string") {
      return { field: key };
    }
  }

  const device = report.device === undefined || report.device === null ? {} : report.device;
  if (typeof device !== "object" || Array.isArray(device)) return { field: "device" };
  for (const key of ["brand", "rom", "model", "codename"]) {
    if (device[key] !== undefined && device[key] !== null && typeof device[key] !== "string") {
      return { field: `device.${key}` };
    }
  }

  const progress = toInt(report.progress, -1);
  if (progress === null) return { field: "progress" };
  const bytes = toBigInt(report.bytes, 0);
  if (bytes === null) return { field: "bytes" };
  const elapsedMs = toBigInt(report.elapsedMs, 0);
  if (elapsedMs === null) return { field: "elapsedMs" };
  const romVersion = toInt(device.romVersion, 0);
  if (romVersion === null) return { field: "device.romVersion" };
  const sdk = toInt(device.sdk, 0);
  if (sdk === null) return { field: "device.sdk" };

  return {
    report: {
      platform: orUnknown(report.platform),
      stage,
      outcome,
      channel: leftChars(report.channel ?? "", MAX_CHANNEL_LENGTH),
      version: leftChars(report.version ?? "", MAX_VERSION_LENGTH),
      code: leftChars(report.code ?? "", MAX_CODE_LENGTH),
      reason: leftChars(report.reason ?? "", MAX_REASON_LENGTH),
      detail: leftChars(report.detail ?? "", MAX_DETAIL_LENGTH),
      progress,
      bytes,
      elapsedMs,
      cantaVersion: leftChars(report.cantaVersion ?? "", MAX_CANTA_VERSION_LENGTH),
      brand: orUnknown(device.brand),
      rom: orUnknown(device.rom),
      romVersion,
      sdk,
      model: leftChars(device.model ?? "", MAX_MODEL_LENGTH),
      codename: leftChars(device.codename ?? "", MAX_CODENAME_LENGTH),
    },
  };
}

/** 落一行：`{ok:true}` / `too_many_reports`（业务拒绝）/ 503（D1 真的写不进去）。 */
async function storeReport(env, report, now) {
  const since = canonicalUtc(now - HOURLY_WINDOW_MS);
  try {
    const recent = await env.DB.prepare(RECENT_SQL)
      .bind(report.stage, report.code, report.model, since)
      .first();
    if (Number(recent?.recent ?? 0) >= HOURLY_CAP) return refusal("too_many_reports");

    await env.DB.prepare(INSERT_SQL).bind(
      canonicalUtc(now),
      report.platform,
      report.stage,
      report.outcome,
      report.channel,
      report.version,
      report.code,
      report.reason,
      report.detail,
      report.progress,
      report.bytes,
      report.elapsedMs,
      report.cantaVersion,
      report.brand,
      report.rom,
      report.romVersion,
      report.sdk,
      report.model,
      report.codename,
    ).run();
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
  return reply({ ok: true }, 200);
}

/**
 * 上报路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这个路径上的 GET/HEAD —— 这张表没有读侧（`update_failures`
 * 是运维直接查的），让 index.js 照旧落到 501，别在这里假装有内容。
 */
export async function telemetryWrite(request, env) {
  const { pathname } = new URL(request.url);
  if (pathname !== REPORTS_PATH) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  if (request.method !== "POST") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const body = await readJson(request);
  if (body.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (body.invalid) return reply({ error: "invalid_json" }, 400);
  if (body.value === null || typeof body.value !== "object" || Array.isArray(body.value)) {
    return invalid("body");
  }

  const parsed = parseReport(body.value);
  if (parsed.field) return invalid(parsed.field);
  if (parsed.refusal) return refusal(parsed.refusal);

  const now = Date.now();
  // 只有 IP 一条 key：遥测没有身份，能分得开的只有出口地址。
  try {
    const retryAfter = await throttle(env, "update_report", [`ip:${clientIp(request)}`], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  return storeReport(env, parsed.report, now);
}
