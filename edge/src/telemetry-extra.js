// 遥测补齐写侧（0027）：崩溃现场 / 工具页操作 / 操作失败 / PoW 挑战与事件。
//
// 骨架照 telemetry-write.js（0012）：按 `method + pathname` 分发、`no-store` + `nosniff`、
// 限速共用 0007 的 `write_throttle`、业务拒绝用 200 + `{ok:false,reason}`（客户端只在 2xx 上读正文）。
// 逐条对标 server/supabase/migrations 里的原函数：
//
//   20261128190000_crash_reports.sql    → crash_report(payload text)
//   20261125140000_tweak_reports.sql    → tweak_report(payload text)
//   20261122180000_privilege_route.sql  → operation_failure(payload text)
//   20261116120100_telemetry_rpc.sql    → challenge() / record(payload, challenge, sig, x)
//
// 五条都是**匿名**的。原文自己就是把这句话写进注释的（crash_reports：「No identity: no token,
// no account, no package list」；operation_failures：「no token, no serial, no fingerprint, no
// account」；record 用 PoW 代替身份），所以这里一个凭据都不读：不看 Authorization / apikey /
// X-Identity-Token，也不落 IP —— 限速 key 用 IP 的散列（见 `throttleKey`），表里出现的永远是散列。
//
// `pow_head` / `pow_space` / `pow_target` **没有单独路由**：原文里它们是 `record` 内部用的三个
// immutable 小函数，客户端一行都没调（客户端只调 challenge 与 record），是内部实现而不是端点，
// 所以这里做成本模块内的 `powHead` / `powTarget`。

const CRASH_PATH = "/api/v1/crash-reports";
const TWEAK_PATH = "/api/v1/tweak-reports";
const FAILURE_PATH = "/api/v1/operation-failures";
const CHALLENGE_PATH = "/api/v1/telemetry-challenges";
const EVENTS_PATH = "/api/v1/telemetry-events";

// 原函数的枚举（表上的 CHECK 是第二道）。
const TWEAK_STAGES = new Set(["read", "run", "restore"]);
const TWEAK_OUTCOMES = new Set(["ok", "failed", "unsupported", "blocked"]);
const FAILURE_KINDS = new Set(["uninstall", "reinstall", "disable", "enable"]);
const PRIVILEGES = new Set(["root", "shizuku", "dhizuku", "none"]);
const EVENT_KINDS = new Set(["uninstalled", "survived_reboot", "reinstalled", "voided", "restored"]);
const BATCH_BUCKETS = new Set(["1", "2-10", "11+"]);

// 每条路由一道边缘闸：原文对这三张报表只有「按实体计数」的粗闸（crash 20/小时同签名同机型、
// operation_failure 60/小时同包），tweak_report 原文明确「No throttle by design」，challenge /
// record 靠 PoW 与一次性 challenge。这里统一加 30/分钟一道（同 0012 的定位：原函数之外的**第二道**
// 闸，原文那几道照旧保留）。放在一个常量里，线上太紧就改这一处。
const WINDOW_SECONDS = 60;
const PER_MINUTE = 30;
const BUCKETS = new Map([
  ["crash_report", PER_MINUTE],
  ["tweak_report", PER_MINUTE],
  ["operation_failure", PER_MINUTE],
  ["telemetry_challenge", PER_MINUTE],
  ["telemetry_events", PER_MINUTE],
]);

// 原文的粗闸。
const CRASH_HOURLY_CAP = 20;
const FAILURE_HOURLY_CAP = 60;
const HOUR_MS = 60 * 60 * 1000;
const MINUTE_MS = 60 * 1000;
const CHALLENGE_TTL_MS = 10 * MINUTE_MS;
const CHALLENGE_SWEEP_MS = 60 * MINUTE_MS;

// 原文的载荷文本上限（`length(payload)`）。record 原文不设上限，这里只设 HTTP body 上限。
const MAX_CRASH_PAYLOAD = 24000;
const MAX_TWEAK_PAYLOAD = 20000;
const MAX_FAILURE_PAYLOAD = 20000;
const MAX_BODY_BYTES = 32 * 1024;
const MAX_EVENTS_BODY_BYTES = 128 * 1024;

// 截断长度逐个照原函数的 `left()`；原文不截的列（platform / brand / rom）这里也不截。
const MAX_OS_LENGTH = 120;
const MAX_CRASHED_AT_LENGTH = 40;
const MAX_SIGNATURE_LENGTH = 200;
const MAX_STACK_LENGTH = 8000;
const MAX_CANTA_VERSION_LENGTH = 40;
const MAX_MODEL_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;
const MAX_TWEAK_LENGTH = 60;
const MAX_CODE_LENGTH = 80;
const MAX_LEVEL_LENGTH = 40;
const MAX_CONFIG_PATH_LENGTH = 200;
const MAX_DIAGNOSTICS_LENGTH = 8000;
const MAX_OUTPUT_LENGTH = 4000;
const MAX_COUNT = 10000;
const MAX_MESSAGE_LENGTH = 400;
const MAX_REASON_LENGTH = 400;
const MAX_ADVICE_LENGTH = 400;
const MAX_APP_VERSION_LENGTH = 80;

const INT_MIN = -2147483648;
const INT_MAX = 2147483647;

// 客户端自己的上限（`TelemetryConfig.MAX_EVENTS` = 250，原函数同值）。
const MAX_EVENTS = 250;

// PoW：`pow_space()` = 2^64，`pow_target(n)` = floor(2^64 / (10000 * n))，`pow_head()` = 摘要前 8 字节。
const POW_SPACE = 1n << 64n;
const POW_K = 10000n;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

// 原函数那两句 `select count(*) … where received_at > now() - interval '1 hour'`。
// received_at 是定长 UTC 字符串，字典序就是时间序。
const CRASH_RECENT_SQL = `
  SELECT count(*) AS recent FROM crash_reports
   WHERE signature = ? AND model = ? AND received_at > ?
`;
const FAILURE_RECENT_SQL = `
  SELECT count(*) AS recent FROM operation_failures
   WHERE pkg = ? AND received_at > ?
`;

const CRASH_INSERT_SQL = `
  INSERT INTO crash_reports (
    received_at, platform, canta_version, os, crashed_at, signature, stack,
    brand, rom, rom_version, sdk, model, codename
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`;

const TWEAK_INSERT_SQL = `
  INSERT INTO tweak_reports (
    received_at, platform, tweak, stage, outcome, code, level, config_path,
    entries, installed, diagnostics, output, canta_version,
    brand, rom, rom_version, sdk, model, codename
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`;

const FAILURE_INSERT_SQL = `
  INSERT INTO operation_failures (
    received_at, platform, privilege, kind, pkg, status, message, reason, advice, system_app,
    batch_index, batch_size, android_user, app_version, canta_version,
    brand, rom, rom_version, sdk, model, codename
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`;

const CHALLENGE_SWEEP_SQL = `
  DELETE FROM telemetry_challenges WHERE created_at < ?
`;
const CHALLENGE_INSERT_SQL = `
  INSERT INTO telemetry_challenges (challenge, sig, created_at) VALUES (?, ?, ?)
`;
// 原文先认 challenge（未知名 / sig 不符 / 用过 / 超过 10 分钟一律拒），再校验载荷、再算 PoW。
// 所以这里只**查**不占：认领放在 PoW 之后，证明算错不该把 challenge 烧掉。
const CHALLENGE_LOOKUP_SQL = `
  SELECT challenge FROM telemetry_challenges
   WHERE challenge = ? AND sig = ? AND used_at IS NULL AND created_at > ?
`;
// 一次性：一条 UPDATE 就是认领，D1 没有交互式事务，靠它代替原文的 `for update`。
const CHALLENGE_CLAIM_SQL = `
  UPDATE telemetry_challenges SET used_at = ?
   WHERE challenge = ? AND sig = ? AND used_at IS NULL AND created_at > ?
  RETURNING challenge
`;
const EVENT_INSERT_SQL = `
  INSERT INTO telemetry_events (
    received_at, platform, pkg, kind, cohort_week, batch_bucket, brand, rom, rom_version, sdk
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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

/** 业务拒绝：200 + `{ok:false,reason}`，与原文的 `raise … errcode 22023/28000` 同一个位置。 */
function refusal(reason) {
  return reply({ ok: false, reason }, 200);
}

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-write.js / telemetry-write.js 同一个格式：UTC 六位微秒定长。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

async function readJson(request, maxBytes) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > maxBytes) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 按**字符**计数/截断，与 PostgreSQL 的 `length()` / `left()` 一致（`slice` 会把代理对劈开）。 */
function charLength(value) {
  return Array.from(String(value ?? "")).length;
}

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

async function sha256Hex(value) {
  const bytes = typeof value === "string" ? new TextEncoder().encode(value) : value;
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * 限速 key：IP 的散列，而不是 IP 本身。
 *
 * 为什么：这几张表全是匿名的，`write_throttle` 又是所有写域共用的一张表 —— 往里塞明文出口地址
 * 等于给「匿名上报」配了一张来源清单。散列**不是**匿名化（IPv4 空间小，能穷举反查），它的作用
 * 只是「不把明文地址落进库里 / 落进任何一份 dump 里」，能分得开同一分钟内是谁就够了。
 */
async function throttleKey(request) {
  return `iph:${(await sha256Hex(clientIp(request))).slice(0, 32)}`;
}

/** 数值字段：接受 JSON 数字与数字字符串（原文走 `(body->>'x')::int`，字符串一样能过）。 */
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

/** 原文的 `(body->>'system')::boolean`：真值表照 PostgreSQL 那套收。 */
function toBoolean(value, fallback) {
  if (value === undefined || value === null) return fallback;
  if (typeof value === "boolean") return value;
  if (typeof value === "number") return value === 0 ? false : value === 1 ? true : null;
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    if (["t", "true", "y", "yes", "on", "1"].includes(text)) return true;
    if (["f", "false", "n", "no", "off", "0"].includes(text)) return false;
  }
  return null;
}

/** 文本列：缺省算空串；出现非字符串返回 null（调用方转 400）。 */
function optionalText(value) {
  if (value === undefined || value === null) return "";
  return typeof value === "string" ? value : null;
}

/**
 * 一层层剥到真正的那份载荷：外层是 `{payload: "<json 文本>"}` 就解开，否则外层自己就是载荷。
 * 返回 `{report}`、`{field}`（400）或 `{refusal}`（200 + `{ok:false}`）。
 */
function unwrap(outer, maxPayloadChars) {
  let report = outer;
  let fromPayload = false;

  if (Object.prototype.hasOwnProperty.call(outer, "payload")) {
    if (typeof outer.payload !== "string") return { field: "payload" };
    const text = outer.payload;
    if (text.trim() === "") return { field: "payload" };
    if (charLength(text) > maxPayloadChars) return { refusal: "payload_too_large" };
    try {
      report = JSON.parse(text);
    } catch {
      return { field: "payload" };
    }
    fromPayload = true;
  }

  if (report === null || typeof report !== "object" || Array.isArray(report)) {
    return { field: fromPayload ? "payload" : "body" };
  }
  return { report };
}

/** 两条 key 各记一份：principal（这里永远没有）与来源 IP 的散列。任一超限即拒。 */
async function throttle(env, bucket, keys, now) {
  const max = BUCKETS.get(bucket) ?? 0;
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

// ---------------------------------------------------------------------------------------------
// crash_report
// ---------------------------------------------------------------------------------------------

function parseCrash(outer) {
  const unwrapped = unwrap(outer, MAX_CRASH_PAYLOAD);
  if (unwrapped.field || unwrapped.refusal) return unwrapped;
  const { report } = unwrapped;

  if (toNumber(report.v) !== 1) return { refusal: "unsupported_payload_version" };

  for (const key of ["platform", "cantaVersion", "os", "crashedAt", "signature", "stack"]) {
    if (optionalText(report[key]) === null) return { field: key };
  }

  // 原文：`left(trim(signature), 200)`，空的直接拒 —— 没有签名这一行就没法分组，而分组是这张表的意义。
  const signature = leftChars(String(report.signature ?? "").trim(), MAX_SIGNATURE_LENGTH);
  if (signature === "") return { refusal: "missing_signature" };

  const device = report.device === undefined || report.device === null ? {} : report.device;
  if (typeof device !== "object" || Array.isArray(device)) return { field: "device" };
  for (const key of ["brand", "rom", "model", "codename"]) {
    if (optionalText(device[key]) === null) return { field: `device.${key}` };
  }
  const romVersion = toInt(device.romVersion, 0);
  if (romVersion === null) return { field: "device.romVersion" };
  const sdk = toInt(device.sdk, 0);
  if (sdk === null) return { field: "device.sdk" };

  return {
    report: {
      platform: orUnknown(report.platform),
      cantaVersion: leftChars(report.cantaVersion ?? "", MAX_CANTA_VERSION_LENGTH),
      os: leftChars(report.os ?? "", MAX_OS_LENGTH),
      crashedAt: leftChars(report.crashedAt ?? "", MAX_CRASHED_AT_LENGTH),
      signature,
      stack: leftChars(report.stack ?? "", MAX_STACK_LENGTH),
      brand: orUnknown(device.brand),
      rom: orUnknown(device.rom),
      romVersion,
      sdk,
      model: leftChars(device.model ?? "", MAX_MODEL_LENGTH),
      codename: leftChars(device.codename ?? "", MAX_CODENAME_LENGTH),
    },
  };
}

async function storeCrash(env, report, now) {
  const since = canonicalUtc(now - HOUR_MS);
  try {
    const recent = await env.DB.prepare(CRASH_RECENT_SQL).bind(report.signature, report.model, since).first();
    if (Number(recent?.recent ?? 0) >= CRASH_HOURLY_CAP) return refusal("too_many_reports");
    await env.DB.prepare(CRASH_INSERT_SQL).bind(
      canonicalUtc(now),
      report.platform,
      report.cantaVersion,
      report.os,
      report.crashedAt,
      report.signature,
      report.stack,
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

// ---------------------------------------------------------------------------------------------
// tweak_report
// ---------------------------------------------------------------------------------------------

function parseTweak(outer) {
  const unwrapped = unwrap(outer, MAX_TWEAK_PAYLOAD);
  if (unwrapped.field || unwrapped.refusal) return unwrapped;
  const { report } = unwrapped;

  if (toNumber(report.v) !== 1) return { refusal: "unsupported_payload_version" };

  const stage = report.stage;
  if (typeof stage !== "string" || !TWEAK_STAGES.has(stage)) return { field: "stage" };
  const outcome = report.outcome;
  if (typeof outcome !== "string" || !TWEAK_OUTCOMES.has(outcome)) return { field: "outcome" };
  if (typeof report.tweak !== "string" || report.tweak === "") return { field: "tweak" };

  for (const key of ["platform", "code", "level", "configPath", "diagnostics", "output", "cantaVersion"]) {
    if (optionalText(report[key]) === null) return { field: key };
  }
  const entries = toInt(report.entries, 0);
  if (entries === null) return { field: "entries" };
  const installed = toInt(report.installed, 0);
  if (installed === null) return { field: "installed" };

  const device = report.device === undefined || report.device === null ? {} : report.device;
  if (typeof device !== "object" || Array.isArray(device)) return { field: "device" };
  for (const key of ["brand", "rom", "model", "codename"]) {
    if (optionalText(device[key]) === null) return { field: `device.${key}` };
  }
  const romVersion = toInt(device.romVersion, 0);
  if (romVersion === null) return { field: "device.romVersion" };
  const sdk = toInt(device.sdk, 0);
  if (sdk === null) return { field: "device.sdk" };

  // 原文：`least(greatest(coalesce(…, 0), 0), 10000)`。
  const clamp = (value) => Math.min(Math.max(value, 0), MAX_COUNT);

  return {
    report: {
      platform: orUnknown(report.platform),
      tweak: leftChars(report.tweak, MAX_TWEAK_LENGTH),
      stage,
      outcome,
      code: leftChars(report.code ?? "", MAX_CODE_LENGTH),
      level: leftChars(report.level ?? "", MAX_LEVEL_LENGTH),
      configPath: leftChars(report.configPath ?? "", MAX_CONFIG_PATH_LENGTH),
      entries: clamp(entries),
      installed: clamp(installed),
      diagnostics: leftChars(report.diagnostics ?? "", MAX_DIAGNOSTICS_LENGTH),
      output: leftChars(report.output ?? "", MAX_OUTPUT_LENGTH),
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

async function storeTweak(env, report, now) {
  try {
    await env.DB.prepare(TWEAK_INSERT_SQL).bind(
      canonicalUtc(now),
      report.platform,
      report.tweak,
      report.stage,
      report.outcome,
      report.code,
      report.level,
      report.configPath,
      report.entries,
      report.installed,
      report.diagnostics,
      report.output,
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

// ---------------------------------------------------------------------------------------------
// operation_failure
// ---------------------------------------------------------------------------------------------

function parseFailure(outer) {
  const unwrapped = unwrap(outer, MAX_FAILURE_PAYLOAD);
  if (unwrapped.field || unwrapped.refusal) return unwrapped;
  const { report } = unwrapped;

  if (toNumber(report.v) !== 1) return { refusal: "unsupported_payload_version" };

  const kind = report.kind;
  if (typeof kind !== "string" || !FAILURE_KINDS.has(kind)) return { field: "kind" };
  // 原文：`report_pkg is null or length = 0 or length > 200` 即拒。
  if (typeof report.pkg !== "string" || report.pkg === "" || charLength(report.pkg) > 200) return { field: "pkg" };

  for (const key of ["platform", "message", "reason", "advice", "appVersion", "cantaVersion", "privilege"]) {
    if (optionalText(report[key]) === null) return { field: key };
  }

  const status = toInt(report.status, 0);
  if (status === null) return { field: "status" };
  const batchIndex = toInt(report.batchIndex, 0);
  if (batchIndex === null) return { field: "batchIndex" };
  const batchSize = toInt(report.batchSize, 0);
  if (batchSize === null) return { field: "batchSize" };
  const androidUser = toInt(report.user, 0);
  if (androidUser === null) return { field: "user" };
  const system = toBoolean(report.system, false);
  if (system === null) return { field: "system" };

  const device = report.device === undefined || report.device === null ? {} : report.device;
  if (typeof device !== "object" || Array.isArray(device)) return { field: "device" };
  for (const key of ["brand", "rom", "model", "codename"]) {
    if (optionalText(device[key]) === null) return { field: `device.${key}` };
  }
  const romVersion = toInt(device.romVersion, 0);
  if (romVersion === null) return { field: "device.romVersion" };
  const sdk = toInt(device.sdk, 0);
  if (sdk === null) return { field: "device.sdk" };

  // 原文：`case when privilege in (…) then … else '' end`（旧客户端没有这个字段）。
  const privilege = PRIVILEGES.has(report.privilege) ? report.privilege : "";

  return {
    report: {
      platform: orUnknown(report.platform),
      privilege,
      kind,
      pkg: report.pkg,
      status,
      message: leftChars(report.message ?? "", MAX_MESSAGE_LENGTH),
      reason: leftChars(report.reason ?? "", MAX_REASON_LENGTH),
      advice: leftChars(report.advice ?? "", MAX_ADVICE_LENGTH),
      system,
      batchIndex,
      batchSize,
      androidUser,
      appVersion: leftChars(report.appVersion ?? "", MAX_APP_VERSION_LENGTH),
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

async function storeFailure(env, report, now) {
  const since = canonicalUtc(now - HOUR_MS);
  try {
    const recent = await env.DB.prepare(FAILURE_RECENT_SQL).bind(report.pkg, since).first();
    if (Number(recent?.recent ?? 0) >= FAILURE_HOURLY_CAP) return refusal("too_many_reports");
    await env.DB.prepare(FAILURE_INSERT_SQL).bind(
      canonicalUtc(now),
      report.platform,
      report.privilege,
      report.kind,
      report.pkg,
      report.status,
      report.message,
      report.reason,
      report.advice,
      report.system ? 1 : 0,
      report.batchIndex,
      report.batchSize,
      report.androidUser,
      report.appVersion,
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

// ---------------------------------------------------------------------------------------------
// challenge / record（PoW）
// ---------------------------------------------------------------------------------------------

/** `pow_head()`：摘要前 8 字节按无符号大端读成一个整数。 */
function powHead(digest) {
  let head = 0n;
  for (let index = 0; index < 8; index += 1) head = (head << 8n) | BigInt(digest[index] ?? 0);
  return head;
}

/** `pow_target(n_events)`：`floor(2^64 / (10000 * n))`；n < 1 时原文返回 null（调用方先挡）。 */
function powTarget(nEvents) {
  return POW_SPACE / (POW_K * BigInt(nEvents));
}

function randomHex(byteLength) {
  const bytes = new Uint8Array(byteLength);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * 发一张一次性 challenge：原文是
 * `token = hex(sha256(uuid||clock))`、`sig = left(hex(sha256(token||'canta')), 32)`，
 * 所以这里也照这个口径算 sig —— 客户端只是把两个字段带回来，不比对自己算的值。
 */
async function issueChallenge(env, now) {
  await env.DB.prepare(CHALLENGE_SWEEP_SQL).bind(canonicalUtc(now - CHALLENGE_SWEEP_MS)).run();
  const challenge = randomHex(32);
  const sig = (await sha256Hex(`${challenge}canta`)).slice(0, 32);
  await env.DB.prepare(CHALLENGE_INSERT_SQL).bind(challenge, sig, canonicalUtc(now)).run();
  return { challenge, sig };
}

/** 单值文本化：原文 `e->>'p'` 对 JSON 标量一律转文本，对象/数组是非法输入。 */
function scalarText(value) {
  if (typeof value === "string") return value;
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  return null;
}

const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;

/**
 * `record` 的载荷：`{v, platform, device:{brand,rom,romVersion,sdk}, events:[{e,p,w,b}]}`。
 * 原文先校验 v 与事件条数、算完 PoW 才写；这里同一个顺序，所以形状错/条数错都**不烧** challenge。
 */
function parseEvents(report) {
  const events = Array.isArray(report.events) ? report.events : [];
  if (events.length < 1 || events.length > MAX_EVENTS) return { refusal: "bad_event_count" };

  const device = report.device === undefined || report.device === null ? {} : report.device;
  if (typeof device !== "object" || Array.isArray(device)) return { field: "device" };
  for (const key of ["brand", "rom"]) {
    if (optionalText(device[key]) === null) return { field: `device.${key}` };
  }
  const romVersion = toInt(device.romVersion, 0);
  if (romVersion === null) return { field: "device.romVersion" };
  const sdk = toInt(device.sdk, 0);
  if (sdk === null) return { field: "device.sdk" };

  const platform = orUnknown(optionalText(report.platform) ?? "");
  const rows = [];
  for (const event of events) {
    if (event === null || typeof event !== "object" || Array.isArray(event)) return { refusal: "invalid_event_value" };
    // 原文的 `where e ? 'p' and e ? 'e' and e ? 'w' and e ? 'b'`：四键不全的行直接丢。
    if (!("p" in event) || !("e" in event) || !("w" in event) || !("b" in event)) continue;
    const pkg = scalarText(event.p);
    const kind = scalarText(event.e);
    const week = scalarText(event.w);
    const bucket = scalarText(event.b);
    if (pkg === null || kind === null || week === null || bucket === null) return { refusal: "invalid_event_value" };
    if (!EVENT_KINDS.has(kind) || !BATCH_BUCKETS.has(bucket) || !DATE_PATTERN.test(week)) {
      return { refusal: "invalid_event_value" };
    }
    rows.push({
      pkg,
      kind,
      cohortWeek: week,
      batchBucket: bucket,
      platform,
      brand: orUnknown(device.brand),
      rom: orUnknown(device.rom),
      romVersion,
      sdk,
    });
  }
  if (rows.length === 0) return { refusal: "no_usable_events" };
  return { rows };
}

/** 真引擎的 CHECK 是最后一道；这里先把可能的失败面在 JS 里挡掉，免得一条坏值把整批变成 503。 */
async function storeEvents(env, rows, now) {
  const receivedAt = canonicalUtc(now);
  const statements = rows.map((row) => env.DB.prepare(EVENT_INSERT_SQL).bind(
    receivedAt,
    row.platform,
    row.pkg,
    row.kind,
    row.cohortWeek,
    row.batchBucket,
    row.brand,
    row.rom,
    row.romVersion,
    row.sdk,
  ));
  // D1 单条语句的参数上限是 100，一次 batch 也别塞几百条：50 条一批（500 个参数）刚好一半。
  for (let index = 0; index < statements.length; index += 50) {
    await env.DB.batch(statements.slice(index, index + 50));
  }
  return rows.length;
}

// ---------------------------------------------------------------------------------------------
// 路由
// ---------------------------------------------------------------------------------------------

/** 三条报表共用的前半段：POST + D1 + JSON body。返回 `{response}` 表示已经答了，`{body}` 继续。 */
async function readReportBody(request, env, maxBytes) {
  if (request.method !== "POST") {
    return { response: reply({ error: "method_not_allowed" }, 405, { Allow: "POST" }) };
  }
  if (!hasD1(env)) return { response: reply({ error: "service_unavailable" }, 503) };
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return { response: reply({ error: "unsupported_media_type" }, 415) };
  }
  const body = await readJson(request, maxBytes);
  if (body.tooLarge) return { response: reply({ error: "payload_too_large" }, 413) };
  if (body.invalid) return { response: reply({ error: "invalid_json" }, 400) };
  if (body.value === null || typeof body.value !== "object" || Array.isArray(body.value)) {
    return { response: invalid("body") };
  }
  return { body: body.value };
}

async function handleCrash(request, env, now) {
  const read = await readReportBody(request, env, MAX_BODY_BYTES);
  if (read.response) return read.response;

  const parsed = parseCrash(read.body);
  if (parsed.field) return invalid(parsed.field);
  if (parsed.refusal) return refusal(parsed.refusal);

  const retryAfter = await throttle(env, "crash_report", [await throttleKey(request)], now);
  if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  return storeCrash(env, parsed.report, now);
}

async function handleTweak(request, env, now) {
  const read = await readReportBody(request, env, MAX_BODY_BYTES);
  if (read.response) return read.response;

  const parsed = parseTweak(read.body);
  if (parsed.field) return invalid(parsed.field);
  if (parsed.refusal) return refusal(parsed.refusal);

  const retryAfter = await throttle(env, "tweak_report", [await throttleKey(request)], now);
  if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  return storeTweak(env, parsed.report, now);
}

async function handleFailure(request, env, now) {
  const read = await readReportBody(request, env, MAX_BODY_BYTES);
  if (read.response) return read.response;

  const parsed = parseFailure(read.body);
  if (parsed.field) return invalid(parsed.field);
  if (parsed.refusal) return refusal(parsed.refusal);

  const retryAfter = await throttle(env, "operation_failure", [await throttleKey(request)], now);
  if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  return storeFailure(env, parsed.report, now);
}

/** 发一张挑战。客户端发 `{}`，正文不看；GET/HEAD 返回 null（没有读侧）。 */
async function handleChallenge(request, env, now) {
  if (request.method !== "POST") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  try {
    const retryAfter = await throttle(env, "telemetry_challenge", [await throttleKey(request)], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
    const issued = await issueChallenge(env, now);
    return reply({ challenge: issued.challenge, sig: issued.sig }, 200);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }
}

async function handleRecord(request, env, now) {
  const read = await readReportBody(request, env, MAX_EVENTS_BODY_BYTES);
  if (read.response) return read.response;
  const outer = read.body;

  // 原文：`payload / challenge / sig / x` 任一为空 → 22023 'missing argument'。
  if (typeof outer.payload !== "string" || outer.payload.trim() === "") return invalid("payload");
  if (typeof outer.challenge !== "string" || outer.challenge === "") return invalid("challenge");
  if (typeof outer.sig !== "string" || outer.sig === "") return invalid("sig");
  // x 是原文的 bigint；JS 只有安全整数这一档能精确表示，超出就报 400 而不是算一个错的前缀。
  const xValue = toNumber(outer.x);
  if (xValue === null || !Number.isSafeInteger(xValue) || xValue < 0) return invalid("x");

  const retryAfter = await throttle(env, "telemetry_events", [await throttleKey(request)], now);
  if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);

  // 原文先认 challenge（未知名 / sig 不符 / 用过 / 超过 10 分钟都拒），再校验载荷、再算 PoW。
  try {
    const known = await env.DB.prepare(CHALLENGE_LOOKUP_SQL)
      .bind(outer.challenge, outer.sig, canonicalUtc(now - CHALLENGE_TTL_MS))
      .first();
    if (!known) return refusal("invalid_challenge");
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  let report = null;
  try {
    report = JSON.parse(outer.payload);
  } catch {
    return invalid("payload");
  }
  if (report === null || typeof report !== "object" || Array.isArray(report)) return invalid("payload");
  if (toNumber(report.v) !== 1) return refusal("unsupported_payload_version");

  const parsed = parseEvents(report);
  if (parsed.field) return invalid(parsed.field);
  if (parsed.refusal) return refusal(parsed.refusal);

  // PoW：`sha256(challenge + ':' + hex(sha256(payload)) + ':' + x)` 的前 8 字节要大端小于 target。
  const payloadHash = await sha256Hex(outer.payload);
  const prefix = `${outer.challenge}:${payloadHash}:${xValue}`;
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(prefix)));
  if (powHead(digest) >= powTarget(parsed.rows.length)) return refusal("proof_of_work_failed");

  try {
    // 认领：同一个 challenge 并发提交时只有一条 UPDATE 会拿到行，另一条按「用过」拒。
    const claimed = await env.DB.prepare(CHALLENGE_CLAIM_SQL)
      .bind(canonicalUtc(now), outer.challenge, outer.sig, canonicalUtc(now - CHALLENGE_TTL_MS))
      .first();
    if (!claimed) return refusal("invalid_challenge");
    const accepted = await storeEvents(env, parsed.rows, now);
    return reply({ ok: true, accepted }, 200);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}

/**
 * 遥测补齐的入口。
 *
 * 返回 null 表示「这条请求不归我」：不属于这五条路径，或这五条上的 GET/HEAD —— 这些表照原文只写
 * 不读（`*_summary` 视图是运维直接查的），让 index.js 照旧落到 501。
 */
export async function telemetryExtraWrite(request, env) {
  const { pathname } = new URL(request.url);

  const route = pathname === CRASH_PATH ? handleCrash
    : pathname === TWEAK_PATH ? handleTweak
      : pathname === FAILURE_PATH ? handleFailure
        : pathname === CHALLENGE_PATH ? handleChallenge
          : pathname === EVENTS_PATH ? handleRecord
            : null;
  if (route === null) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;

  try {
    return await route(request, env, Date.now());
  } catch {
    // 限速/写库之外的地方出错（比如 D1 连不上）：照 0012 的写法，让客户端当这次没发出去。
    return reply({ error: "service_unavailable" }, 503);
  }
}
