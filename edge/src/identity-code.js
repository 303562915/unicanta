// 恢复码（0026）：`identity_code_set` / `identity_code_recover` 的 D1 版。
//
//   POST /api/v1/identity-code          ← public.identity_code_set     （设 / 换口令）
//   POST /api/v1/identity-code/recover  ← public.identity_code_recover （用口令认回身份）
//
// 原文：server/supabase/migrations/20261207120000_identity_recovery.sql。Supabase 数据面整体 402
// 之后这两条也是 0 写入 —— 现象是「换机 / 重装 / 清数据之后把身份找回来」这条路整个断掉，
// 而客户端 `SettingsViewModel.setRecoveryCode` / `restoreWithRecoveryCode` 还在调它们。
//
// 口径逐条照原文，差别都写在旁边：
//   * 口令长度：原文 `length(code) < 8` —— set 报错、recover 当「认不出」。这里两边都回 400
//     `code_too_short`（太短的输入不消耗一次失败计数，也不写库）。
//   * 口令已被别人占用：原文 `raise exception 'code taken'` → 409 `code_taken`，绝不抢过来。
//   * 一次性还是可重复用：原文 `identity_code_recover` 只 `set last_used_at = now()`，不删、不设
//     有效期 → **可重复用、无过期**，这里一致（`use_count` 只记账）。
//   * 认回后把设备键指过去：原文 `on conflict (device_key) do update set token = ...` → 这里把
//     device_key 的指纹行改指到被认回的 principal —— 这是「那台手机下次启动直接是本人」的来源。
//   * 认回后把新 token 挂到老 principal 上：原文返回的是**老 token**（客户端存它）；边缘一个凭据
//     都不回包，所以改成**把这次请求的 token 收养到老 principal 上**，复用 `identity.js` 的
//     `adoptToken`（不另写一套）。
//
// ---------------------------------------------------------------- 隐私红线（这一轮的重点）
//
//   * 明文口令只在这一个请求的内存里过一遍：算完指纹就丢，不落库、不写日志、不回包；
//   * 回包不含口令 / token / device_key / 任何指纹；日志只可能有固定的错误名（不带值）；
//   * D1 里能查到的只有 64 位十六进制指纹 + 时间 + 次数（见 migrations/0026）。
//
// 身份来源：**请求头 token 优先**（`Authorization: Bearer` → `X-Canta-Token`）。body 里的
// `p_token` / `token` 只在请求头没有时兜底 —— 它同样是「持有即身份」的凭据（不是自报字段），
// 而原文的签名就是 `p_token` 参数，客户端 `PlanRepository.setRecoveryCode` 正是这么发的。
// 认回那一条**不要求** token：原文 `identity_code_recover(p_code, p_device_key)` 本来就不带 token，
// 口令就是那把钥匙；带了 token 就顺手收养进来，没带也能认回（设备键那条路让下次启动自动回本人）。

import {
  adoptToken,
  aliasPresent,
  bannedFingerprint,
  bannedUserId,
  DEVICE_KEY_STORED_LENGTH,
  displayNameOf,
  hmacFingerprint,
  identityConfigured,
  RECOVERY_CODE_STORED_LENGTH,
  resolveIdentity,
  TOKEN_MIN_LENGTH,
} from "./identity.js";
// 纯 JS bcrypt（bcryptjs 3.0.2，已去掉 Node `crypto` 回退），只用于校验 0051 导入的历史
// `$2a$` 记录；Workers / Pages 无需 nodejs_compat 即可打包。
import { compareSync } from "./vendor/bcryptjs.js";
// 旧码表冻结上限：迁移 0070 的触发器、导入脚本与本文件的扫描上限共用同一个数字。
import {
  LEGACY_BCRYPT_MAX_COST,
  LEGACY_BCRYPT_MIN_COST,
  LEGACY_RECOVERY_MAX_ROWS,
} from "./legacy-recovery-import.js";

const SET_PATH = "/api/v1/identity-code";
const RECOVER_PATH = "/api/v1/identity-code/recover";

const MAX_BODY_BYTES = 8 * 1024;
/** 原文 `if length(code) < 8`：更短的口令一步之差就是别人的身份。 */
const CODE_MIN_LENGTH = 8;
/** 连错几次就锁。原文没有这道闸（只有 IP 限速），这里补上：口令可以猜，猜中就是接管。 */
const MAX_FAILURES = 5;
const LOCK_SECONDS = 15 * 60;
/** 失败计数键取 token 指纹的前 16 位（不可逆，且短到能当主键）。 */
const SUBJECT_HEX_LENGTH = 16;

const WINDOW_SECONDS = 60;
/** 原文 `throttle_write('identity_code_set', 10, 60)` / `('identity_code_recover', 20, 60)`。 */
const QUOTA = new Map([
  ["identity_code_set", 10],
  ["identity_code_recover", 20],
]);

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

// 设 / 换口令。user_id 是主键：一个身份同时只有一个活口令，换口令顺手把计数与锁定清干净。
export const CODE_UPSERT_SQL = `
  INSERT INTO identity_recovery_code (user_id, code_fingerprint, created_at, updated_at, last_used_at, use_count)
  VALUES (?, ?, ?, ?, NULL, 0)
  ON CONFLICT(user_id) DO UPDATE SET
    code_fingerprint = excluded.code_fingerprint,
    updated_at = excluded.updated_at,
    last_used_at = NULL,
    use_count = 0
`;
// 认回：只按指纹等值查 —— 表上唯一的读路径。
const CODE_OWNER_SQL = `
  SELECT user_id FROM identity_recovery_code WHERE code_fingerprint = ?
`;
export const CODE_TOUCH_SQL = `
  UPDATE identity_recovery_code SET last_used_at = ?, use_count = use_count + 1
   WHERE user_id = ? AND code_fingerprint = ?
`;

/**
 * 0051：历史 bcrypt 恢复码扫描上限（= 旧码表冻结上限，migrations/0070 的触发器与导入脚本同数）。
 *
 * 2026-12-17 只读核对：D1 86 行 / 81 个身份，Supabase 源表 90 行（全部 `$2a$06$`，源表写路径
 * 已随数据面 402 停摆）。96 给源表补全留 6 行余量；表本身由 0070 触发器 + 导入脚本钉死不再增长。
 * 单次请求最多比较 96 行，真遇到超限（数据损坏 / 触发器被绕过）仍显式 503，不把 CPU 拖成无界。
 * 一个身份有多条旧码时也受同一上限约束。
 */
const MAX_LEGACY_SCAN_ROWS = LEGACY_RECOVERY_MAX_ROWS;
/** 单次旧码扫描的墙钟预算：真实 86–96 行在 Node 实测约 1.5–2s（cost 06，随机器负载波动），留 5s 上限兜底。 */
const LEGACY_SCAN_BUDGET_MS = 5000;
/**
 * 旧码扫描的额外配额（只影响「新指纹查不到、需要跑 bcrypt」的那一段）。
 * 原有 `identity_code_recover` 20 次/分/IP 与 5 次失败/15 分钟锁定不变；这里再加一层更紧的
 * IP 预算（8 次/分）与 token 身份预算（10 次/分），新码命中不会走到这里。
 */
const LEGACY_IP_QUOTA = 8;
const LEGACY_IDENTITY_QUOTA = 10;
/** 旧恢复码输入上限：兼容 Supabase 无长度上限的历史码；新码设置仍受 200 上限约束。 */
const MAX_RECOVER_CODE_LENGTH = 4096;

// 0051：旧 bcrypt 记录（来自 Supabase private.identity_codes）。只在 0026 指纹查不到时读；
// 逐行 bcrypt 校验（盐不同，没有可等值索引的等价键）。表里只有哈希 + user_id + 时间，没有明文 / token。
const LEGACY_ROWS_SQL = `
  SELECT code_hash, user_id, created_at FROM identity_recovery_code_legacy
   ORDER BY created_at DESC LIMIT ?
`;
const LEGACY_ROWS_FOR_USER_SQL = `
  SELECT code_hash, user_id, created_at FROM identity_recovery_code_legacy
   WHERE user_id = ? ORDER BY created_at DESC LIMIT ?
`;
const TOKEN_USER_SQL = `
  SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind = 'token'
`;
const DEVICE_USER_SQL = `
  SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind = 'device_key'
`;
// 旧码校验成功 → 事务里删掉这个身份的全部旧 bcrypt 行，再 upsert 0026 的新指纹行。
// `WHERE code_fingerprint = excluded.code_fingerprint` 是并发保护：如果同时有新码设置写入了
// 另一把新指纹，旧码**不许**把它覆盖回去（DO UPDATE 直接不生效）；同指纹的再次升级只刷新
// updated_at。旧行一旦删除，同一条 bcrypt 记录不可能再被消费第二次。
export const LEGACY_CODE_UPGRADE_SQL = `
  INSERT INTO identity_recovery_code (user_id, code_fingerprint, created_at, updated_at, last_used_at, use_count)
  VALUES (?, ?, ?, ?, NULL, 0)
  ON CONFLICT(user_id) DO UPDATE SET
    updated_at = excluded.updated_at
  WHERE identity_recovery_code.code_fingerprint = excluded.code_fingerprint
`;
export const LEGACY_DELETE_USER_SQL = `DELETE FROM identity_recovery_code_legacy WHERE user_id = ?`;

const ATTEMPT_SELECT_SQL = `
  SELECT failures, locked_until FROM identity_recovery_attempt WHERE subject = ?
`;
const ATTEMPT_FAIL_SQL = `
  INSERT INTO identity_recovery_attempt (subject, failures, first_at, last_at, locked_until)
  VALUES (?, 1, ?, ?, NULL)
  ON CONFLICT(subject) DO UPDATE SET
    failures = identity_recovery_attempt.failures + 1,
    last_at = excluded.last_at
`;
const ATTEMPT_LOCK_SQL = `
  UPDATE identity_recovery_attempt SET locked_until = ? WHERE subject = ?
`;
const ATTEMPT_RESET_SQL = `DELETE FROM identity_recovery_attempt WHERE subject = ?`;

// 设备键改指（原文 `identity_code_recover` 的 `on conflict (device_key) do update set token = ...`）。
// `WHERE kind = 'device_key'`：这条语句永远不该把一条 token 行当成设备键挪走。
const DEVICE_REBIND_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, 'device_key', ?, ?)
  ON CONFLICT(fingerprint) DO UPDATE SET
    user_id = excluded.user_id,
    last_seen_at = excluded.last_seen_at
   WHERE identity_credential_fingerprint.kind = 'device_key'
`;
// 设口令时顺手绑设备键：原文这里是 `on conflict (device_key) do nothing` —— **不抢**别的身份的
// 设备（设口令不是「证明这台机器是我的」的动作，认回才是）。
const DEVICE_BIND_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, 'device_key', ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 0026 与 0007 / 0024 同一口径：27 位微秒定长。 */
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

/**
 * 没带 token 的找回请求按**来源 IP** 记失败次数。
 *
 * 存的是 SHA-256 前 16 位十六进制，不是明文 IP —— 与限速表（`write_throttle` 的 `ip:` 键）同一口径：
 * 这张表会被运维读到，没有任何理由在里面留明文地址。
 */
async function ipSubject(request) {
  const bytes = new TextEncoder().encode(clientIp(request));
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("").slice(0, SUBJECT_HEX_LENGTH);
}
function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

/** 与 identity.js 同一顺序：`Authorization: Bearer`，退回 `X-Canta-Token`。 */
function headerToken(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  const header = request.headers.get("X-Canta-Token");
  return typeof header === "string" ? header.trim() : "";
}

/** 客户端发的是 Supabase 的参数名，这里再认一遍短名。 */
function paramOf(payload, names) {
  for (const name of names) {
    const value = payload?.[name];
    if (value !== undefined && value !== null) return value;
  }
  return undefined;
}

/**
 * 口令规范化：`btrim`。返回 `{ value }` / `{ tooShort }` / `{ tooLong }` / `{ invalid }`。
 *
 * 上限 200 是 `identity.js` 的 `RECOVERY_CODE_STORED_LENGTH`（`KIND_LENGTHS` 里 recovery 那一格）
 * —— `hmacFingerprint` 会按它截断，所以超长的口令必须先拒，否则「前 200 位相同的两个口令」会
 * 撞成同一个指纹。原文没有上限，这一条是本侧多出来的，只影响病态输入。
 */
function normalizeCode(value) {
  if (typeof value !== "string") return { invalid: true };
  const trimmed = value.trim();
  if (trimmed.length < CODE_MIN_LENGTH) return { tooShort: true };
  if (trimmed.length > RECOVERY_CODE_STORED_LENGTH) return { tooLong: true };
  return { value: trimmed };
}

/**
 * bcrypt（Blowfish key schedule 只吃前 72 字节）的有效前缀。两个候选前缀相同就只会算出同一个
 * 结果：超长口令尾部空白那种 `trimmed` / `raw` 只比一次，省一半 CPU。
 */
function sameBcryptPrefix(left, right) {
  if (left === right) return true;
  const a = new TextEncoder().encode(left).slice(0, 72);
  const b = new TextEncoder().encode(right).slice(0, 72);
  if (a.length !== b.length) return false;
  for (let index = 0; index < a.length; index += 1) {
    if (a[index] !== b[index]) return false;
  }
  return true;
}

/**
 * 历史码的输入规范化（recover 专用）：
 *   * 最小 8 位与新码一致；
 *   * 上限放宽到 MAX_RECOVER_CODE_LENGTH：旧 Supabase 函数只 `btrim`、没有长度上限，而 bcrypt
 *     只使用前 72 字节；新码设置仍走严格的 8..200 上限，不放宽新码语义；
 *   * 除了 trim 后的值，再保留一份原始输入作为 legacy 校验候选 —— Supabase 的 `btrim` 只去
 *     空格，tab/换行等边缘空白可能属于旧码本身；新指纹查询只用 trim 后的值；
 *   * 两个候选的 bcrypt 有效前缀相同时只比一次。
 */
function normalizeRecoverCode(value) {
  if (typeof value !== "string") return { invalid: true };
  const trimmed = value.trim();
  if (trimmed.length < CODE_MIN_LENGTH) return { tooShort: true };
  if (trimmed.length > MAX_RECOVER_CODE_LENGTH) return { tooLong: true };
  const candidates = [trimmed];
  if (
    value !== trimmed &&
    value.length >= CODE_MIN_LENGTH &&
    value.length <= MAX_RECOVER_CODE_LENGTH &&
    !sameBcryptPrefix(value, trimmed)
  ) {
    candidates.push(value);
  }
  return { value: trimmed, candidates };
}

/** 旧码表只接受导入时的合法 cost；超范围的行不做 bcrypt（也不计入扫描上限）。 */
function isAffordableLegacyHash(codeHash) {
  if (typeof codeHash !== "string" || codeHash.length !== 60) return false;
  if (!/^\$2[aby]\$/.test(codeHash)) return false;
  const cost = Number(codeHash.slice(4, 6));
  return Number.isInteger(cost) && cost >= LEGACY_BCRYPT_MIN_COST && cost <= LEGACY_BCRYPT_MAX_COST;
}

/**
 * 历史 bcrypt 恢复码校验（0051），有界扫描。
 *
 * 返回：
 *   * `{ status: "match", owner }` —— 命中；
 *   * `{ status: "miss" }` —— 没命中；
 *   * `{ status: "unavailable" }` —— 0051 表不存在 / 查询失败（按没命中处理，不拖垮 0026）；
 *   * `{ status: "overflow" }` —— 表（或该用户的旧行）超过 MAX_LEGACY_SCAN_ROWS、或超出墙钟预算，
 *     拒绝旧码路径（不记失败、不消费任何行）。
 *
 * 收窄顺序：
 *   1. 请求带 token 时，按 token 当前绑定的 user_id 查旧行；
 *   2. 请求带 device_key 时，按设备键指纹绑定的 user_id 再查一次 —— 换机 / 新 token 绑在派生影子号
 *      上、但设备键仍指向旧身份时，这里就能命中，不必做全局扫描；
 *   3. 前两步都没命中才全局扫描。全局按 created_at 倒序 `LIMIT MAX+1`，一次请求最多比较 MAX 行，
 *      表再大也不会无界消耗 CPU。明文只在这个请求的内存里交给 bcrypt，不落库 / 日志 / 回包。
 */
async function scanLegacy(env, candidates, { tokenFingerprint = null, deviceFingerprint = null } = {}) {
  const checked = new Set();
  let checks = 0;
  const deadline = Date.now() + LEGACY_SCAN_BUDGET_MS;

  const tryRows = (rows) => {
    for (const row of rows) {
      if (typeof row?.code_hash !== "string" || typeof row?.user_id !== "string") continue;
      if (checked.has(row.code_hash)) continue;
      if (!isAffordableLegacyHash(row.code_hash)) continue;
      if (checks >= MAX_LEGACY_SCAN_ROWS) return {};
      if (Date.now() > deadline) return { timedOut: true };
      checked.add(row.code_hash);
      checks += 1;
      for (const candidate of candidates) {
        let matches = false;
        try {
          matches = compareSync(candidate, row.code_hash);
        } catch {
          matches = false;
        }
        if (matches) return { row };
      }
    }
    return {};
  };

  // 1) token / 设备键各自当前归属；同一个 user 只查一次。
  const correlatedUsers = [];
  const hints = [
    [tokenFingerprint, TOKEN_USER_SQL],
    [deviceFingerprint, DEVICE_USER_SQL],
  ];
  for (const [fingerprint, sql] of hints) {
    if (!fingerprint) continue;
    try {
      const row = await env.DB.prepare(sql).bind(fingerprint).first();
      const userId = row?.user_id;
      if (userId !== undefined && userId !== null && !correlatedUsers.includes(String(userId))) {
        correlatedUsers.push(String(userId));
      }
    } catch {
      // 提示查不到不拖垮旧码路径；下面仍会走全局有界扫描。
    }
  }
  for (const userId of correlatedUsers) {
    let rows;
    try {
      const result = await env.DB.prepare(LEGACY_ROWS_FOR_USER_SQL)
        .bind(userId, MAX_LEGACY_SCAN_ROWS + 1)
        .all();
      rows = result?.results ?? [];
    } catch {
      return { status: "unavailable" };
    }
    if (rows.length > MAX_LEGACY_SCAN_ROWS) return { status: "overflow" };
    const hit = tryRows(rows);
    if (hit.timedOut) return { status: "overflow" };
    if (hit.row) return { status: "match", owner: hit.row };
  }

  // 2) 全局有界扫描。表超过上限 → 拒绝旧码路径（不记失败、不消费任何行）。
  let rows;
  try {
    const result = await env.DB.prepare(LEGACY_ROWS_SQL)
      .bind(MAX_LEGACY_SCAN_ROWS + 1)
      .all();
    rows = result?.results ?? [];
  } catch {
    return { status: "unavailable" };
  }
  if (rows.length > MAX_LEGACY_SCAN_ROWS) return { status: "overflow" };
  const hit = tryRows(rows);
  if (hit.timedOut) return { status: "overflow" };
  if (hit.row) return { status: "match", owner: hit.row };
  return { status: "miss" };
}

/**
 * 这个 body 只认这几个键（客户端 `PlanRepository` 发的 `p_code` / `p_token` / `p_device_key`）。
 * 多给一个键就是调用方拿错了字段，直接 400 —— 与 `identity.js` 的 bind 同一个口径。
 */
const ALLOWED_KEYS = new Set(["p_code", "code", "p_token", "token", "p_device_key", "deviceKey"]);

/** 公共的前半段：method / 限速 / D1 / secret / Content-Type / body / 键白名单。 */
async function parseRequest(request, env, bucket) {
  if (request.method !== "POST") {
    return { response: reply({ error: "method_not_allowed" }, 405, { Allow: "POST" }) };
  }
  // 先限速再看凭据：这条口没有共享 secret，IP 预算是唯一拦在口令猜测前面的东西。
  if (hasD1(env)) {
    const retryAfter = await throttle(env, bucket, request);
    if (retryAfter > 0) {
      return { response: reply({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) }) };
    }
  }
  if (!hasD1(env)) return { response: reply({ error: "service_unavailable" }, 503) };
  if (!identityConfigured(env)) return { response: reply({ error: "identity_not_configured" }, 503) };

  if (!(request.headers.get("Content-Type") ?? "").toLowerCase().startsWith("application/json")) {
    return { response: reply({ error: "unsupported_media_type" }, 415) };
  }
  const body = await readJson(request);
  if (body.tooLarge) return { response: reply({ error: "payload_too_large" }, 413) };
  if (body.invalid) return { response: reply({ error: "invalid_json" }, 400) };
  const payload = body.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return { response: reply({ error: "invalid_body", field: "body" }, 400) };
  }
  for (const key of Object.keys(payload)) {
    if (!ALLOWED_KEYS.has(key)) return { response: reply({ error: "invalid_body", field: key }, 400) };
  }
  return { payload };
}

async function bumpThrottle(env, bucket, key, max) {
  const windowStart = Math.floor(Date.now() / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  try {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    const count = Number(row?.count ?? 0);
    if (count <= max) return 0;
    return Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(Date.now() / 1000));
  } catch {
    return 0;
  }
}

/**
 * IP 预算。表坏了 / 缺席一律放行：这条口是「换机能找回身份」的唯一路径，一次漏跑的迁移不该变成
 * 全员认不回（与 `identity.js` 的 `publicThrottle` 同一个取舍）。
 */
async function throttle(env, bucket, request) {
  return bumpThrottle(env, bucket, `ip:${clientIp(request)}`, QUOTA.get(bucket) ?? 0);
}

/**
 * 旧码扫描的额外限速：只在「新指纹查不到、接下来真要跑 bcrypt」时调用。
 * 新码命中在调用前就返回，所以新码恢复不消耗这里的预算，也不受 legacy 表大小影响。
 * 表坏了同样放行（不让限速故障变成认不回身份）。
 */
async function legacyThrottle(env, request, tokenFingerprint) {
  const byIp = await bumpThrottle(env, "identity_code_legacy_ip", `ip:${clientIp(request)}`, LEGACY_IP_QUOTA);
  if (byIp > 0) return byIp;
  if (tokenFingerprint) {
    return bumpThrottle(
      env,
      "identity_code_legacy_identity",
      tokenFingerprint.slice(0, SUBJECT_HEX_LENGTH),
      LEGACY_IDENTITY_QUOTA,
    );
  }
  return 0;
}

/** 请求头优先、body 兜底。返回明文 token（只在这个请求的内存里）。 */
function tokenOf(request, payload) {
  const fromHeader = headerToken(request);
  if (fromHeader !== "") return fromHeader;
  const fromBody = paramOf(payload, ["p_token", "token"]);
  return typeof fromBody === "string" ? fromBody.trim() : "";
}

/**
 * 成功回包。`id` 是给客户端 `parseProfile` 的（它只认 JSON 数字的 `id`），`userId` 是身份域口径。
 * 两者都不含任何凭据：口令、token、device_key、指纹一个都不出现。
 */
async function answer(env, { userId, via }) {
  if (await bannedUserId(env, userId)) return reply({ error: "banned" }, 403);
  const name = await displayNameOf(env, userId);
  const derived = !(await aliasPresent(env, userId));
  const body = {
    userId,
    displayName: name,
    source: "cloudflare",
    via,
    derived,
    name,
    has_password: true,
  };
  // 20 位身份号超出 JS 安全整数；超出就不给 `id`，让客户端按 null 处理（宁可不画，也别画错号）。
  const numeric = Number(userId);
  if (Number.isSafeInteger(numeric) && numeric > 0) body.id = numeric;
  return reply(body, 200);
}

// ---------------------------------------------------------------------------------------------
// POST /api/v1/identity-code —— `identity_code_set`
// ---------------------------------------------------------------------------------------------

/**
 * 把当前身份绑到这个口令上。
 *
 * 原文三条分支：没设过 → 插入；设过且是同一个人 → 只更新 `last_used_at`；设过且是别人 →
 * `raise exception 'code taken'`。这里一个 `UPSERT` 覆盖前两条（换口令 = 覆盖，见迁移注释），
 * 第三条靠「先按指纹查owner」+ UNIQUE 约束的报错兜底（并发下也只会有一个赢家）。
 *
 * 回包：`{userId, displayName, source, via:"code", derived, id, name, has_password:true}`。
 */
async function codeSet(request, env) {
  const parsed = await parseRequest(request, env, "identity_code_set");
  if (parsed.response) return parsed.response;
  const { payload } = parsed;

  const token = tokenOf(request, payload);
  if (token === "") return reply({ error: "identity_required" }, 401);
  if (token.length < TOKEN_MIN_LENGTH) return reply({ error: "token_too_short" }, 400);

  const code = normalizeCode(paramOf(payload, ["p_code", "code"]));
  if (code.invalid) return reply({ error: "invalid_body", field: "p_code" }, 400);
  if (code.tooShort) return reply({ error: "code_too_short" }, 400);
  if (code.tooLong) return reply({ error: "code_too_long" }, 400);

  const deviceKey = String(paramOf(payload, ["p_device_key", "deviceKey"]) ?? "")
    .trim()
    .slice(0, DEVICE_KEY_STORED_LENGTH);

  const secret = env.IDENTITY_HMAC_SECRET;
  const tokenFingerprint = await hmacFingerprint(secret, "token", token);
  const deviceFingerprint = deviceKey === "" ? null : await hmacFingerprint(secret, "device_key", deviceKey);
  const now = Date.now();
  // 两种时间格式必须分清：0026 两张新表是 27 位微秒（`canonicalUtc`），而 0005 的
  // `identity_credential_fingerprint` CHECK 的是 24 位（`toISOString()`）—— 混用会被 CHECK 拒。
  const stamp = canonicalUtc(now);
  const fingerprintStamp = new Date(now).toISOString();

  try {
    // 封禁先判：被封的凭据不许再挂一把新钥匙（与 bind 同一个顺序）。
    if (await bannedFingerprint(env, [tokenFingerprint, deviceFingerprint])) {
      return reply({ error: "banned" }, 403);
    }

    // 原文 `select id, name from canta_users where token = p_token` → 认不出就是 'unknown identity'。
    const identity = await resolveIdentity(tokenRequest(token), env);
    if (!identity) return reply({ error: "unknown_identity" }, 400);
    const userId = String(identity.userId);

    // 这个口令是不是已经属于别人。原文明写「绝不能抢过来」，所以先查再写。
    const codeFingerprint = await hmacFingerprint(secret, "recovery", code.value);
    const owner = await env.DB.prepare(CODE_OWNER_SQL).bind(codeFingerprint).first();
    if (owner && String(owner.user_id) !== userId) return reply({ error: "code_taken" }, 409);

    // 新码也不能撞上别人历史 bcrypt 码的明文（旧表对新指纹表不可见，只查新表会漏）。
    // 与旧码同一个身份时允许（这是本人把旧码重新设一遍）；命中别人就与 code_taken 同一答案，
    // 不透露对方是谁。旧表太大 / 旧码路径不可用时宁可不设，也不留下可被预测的碰撞窗口。
    const legacy = await scanLegacy(env, [code.value]);
    if (legacy.status === "overflow") return reply({ error: "write_failed" }, 503);
    if (legacy.status === "match" && String(legacy.owner.user_id) !== userId) {
      return reply({ error: "code_taken" }, 409);
    }

    // 设码与清旧行必须是一个事务：否则并发中的旧码恢复可能在两者之间把新指纹覆盖回去。
    // 0051 未应用（unavailable）时退回只写新表，保持既有设码路径可用。
    if (legacy.status === "unavailable") {
      await env.DB.prepare(CODE_UPSERT_SQL).bind(userId, codeFingerprint, stamp, stamp).run();
    } else {
      await env.DB.batch([
        env.DB.prepare(CODE_UPSERT_SQL).bind(userId, codeFingerprint, stamp, stamp),
        env.DB.prepare(LEGACY_DELETE_USER_SQL).bind(userId),
      ]);
    }

    // 原文顺手把设备键也绑上：设了口令之后，同一台手机即使锚点丢了，device_key 还在就能认回。
    // 0005 那张表的 created_at / last_seen_at 是 24 位，用 `fingerprintStamp` 而不是上面的 27 位。
    if (deviceFingerprint) {
      await env.DB.prepare(DEVICE_BIND_SQL)
        .bind(deviceFingerprint, userId, fingerprintStamp, fingerprintStamp)
        .run();
    }

    return await answer(env, { userId, via: "code" });
  } catch {
    // 并发下 UNIQUE(code_fingerprint) 可能在这里炸：那时这个口令已经属于**别人**，答案与上面一致。
    // 注意要再比一次 user_id —— 刚写进去的就是自己那一行，那种失败不是「被别人占了」，
    // 而是别的语句出了错，落到下面的 write_failed。
    try {
      const codeFingerprint = await hmacFingerprint(secret, "recovery", code.value);
      const owner = await env.DB.prepare(CODE_OWNER_SQL).bind(codeFingerprint).first();
      if (owner) {
        const identity = await resolveIdentity(tokenRequest(token), env);
        if (identity && String(owner.user_id) !== String(identity.userId)) {
          return reply({ error: "code_taken" }, 409);
        }
      }
    } catch {
      // 连查都查不动：落到下面那句。
    }
    // 不把 D1 异常回包：它可能带上 SQL 与绑定值。
    return reply({ error: "write_failed" }, 503);
  }
}

// ---------------------------------------------------------------------------------------------
// POST /api/v1/identity-code/recover —— `identity_code_recover`
// ---------------------------------------------------------------------------------------------

/**
 * 用口令认回身份。
 *
 * 顺序：锁定 → 指纹 → 查行 → 没收养 / 改指设备 → 记账。
 * 认不出来一律 404 `code_not_found`（原文 `return null`），并且**计入一次失败**；连错 5 次锁 15 分钟，
 * 锁着的时候直接 429（不比对口令、也不改计数）。
 *
 * 认出来之后做三件事（都是原文有的）：
 *   1. 这次请求的 token 挂到被认回的 principal 上（`adoptToken(..., move: true)`）；
 *   2. 请求里的 device_key 改指到这个 principal → 那台手机下次启动直接是本人；
 *   3. `last_used_at` / `use_count` 记账，失败计数清掉。
 */
async function codeRecover(request, env) {
  const parsed = await parseRequest(request, env, "identity_code_recover");
  if (parsed.response) return parsed.response;
  const { payload } = parsed;

  const code = normalizeRecoverCode(paramOf(payload, ["p_code", "code"]));
  if (code.invalid) return reply({ error: "invalid_body", field: "p_code" }, 400);
  if (code.tooShort) return reply({ error: "code_too_short" }, 400);
  if (code.tooLong) return reply({ error: "code_too_long" }, 400);

  const token = tokenOf(request, payload);
  if (token !== "" && token.length < TOKEN_MIN_LENGTH) return reply({ error: "token_too_short" }, 400);

  const deviceKey = String(paramOf(payload, ["p_device_key", "deviceKey"]) ?? "")
    .trim()
    .slice(0, DEVICE_KEY_STORED_LENGTH);

  const secret = env.IDENTITY_HMAC_SECRET;
  const now = Date.now();
  // 与 codeSet 同一个理由：0026 的表是 27 位，0005 的指纹表是 24 位。
  const stamp = canonicalUtc(now);
  const fingerprintStamp = new Date(now).toISOString();

  try {
    const tokenFingerprint = token === "" ? null : await hmacFingerprint(secret, "token", token);
    const deviceFingerprint = deviceKey === "" ? null : await hmacFingerprint(secret, "device_key", deviceKey);
    const codeFingerprint = await hmacFingerprint(secret, "recovery", code.value);

    if (await bannedFingerprint(env, [tokenFingerprint, deviceFingerprint])) {
      return reply({ error: "banned" }, 403);
    }

    // 锁定先判：锁着的时候连比对都不做（省一次查表，也让暴力破解拿不到任何时间差信号）。
    //
    // **键必须描述「谁在猜」，绝不能包含「猜的是什么」** —— 早先没带 token 时退化成口令指纹的前 16 位，
    // 那就是每次换一个口令都开一个新桶、`failures` 永远停在 1，5 次锁定**形同不存在**。
    // 而找回口令这条路恰恰绝大多数请求都不带 token（口令就是钥匙）。现在：
    //   带了 token → 按那根 token 记；没带 → 按来源 IP 的 SHA-256 记（不存明文 IP，与限速表同一口径）。
    // 前缀仍然是 `req:` —— 0026 那条 CHECK 写死了 `length(subject) = 20 AND substr(subject,1,4) = 'req:'`，
    // 换成别的前缀会被真引擎当场拒（FakeD1 不跑 CHECK，所以只有真 SQLite 那层能抓到）。
    const subject = `req:${tokenFingerprint
      ? tokenFingerprint.slice(0, SUBJECT_HEX_LENGTH)
      : await ipSubject(request)}`;
    const attempt = await env.DB.prepare(ATTEMPT_SELECT_SQL).bind(subject).first();
    if (attempt?.locked_until) {
      const until = Date.parse(String(attempt.locked_until));
      if (Number.isFinite(until) && until > now) {
        const retryAfter = Math.max(1, Math.ceil((until - now) / 1000));
        return reply({ error: "too_many_attempts", retryAfter }, 429, { "Retry-After": String(retryAfter) });
      }
      // 锁过期：整行清掉，重新从 0 开始数。
      await env.DB.prepare(ATTEMPT_RESET_SQL).bind(subject).run();
    }

    let owner = await env.DB.prepare(CODE_OWNER_SQL).bind(codeFingerprint).first();
    if (!owner) {
      // 新指纹查不到 → 再认历史 bcrypt（0051）。只有旧用户会走到这里，新码路径零变化。
      // 旧码扫描另加更紧的 IP / token 身份预算（新码命中已在上面返回，不消耗这份预算）。
      const legacyRetry = await legacyThrottle(env, request, tokenFingerprint);
      if (legacyRetry > 0) {
        return reply(
          { error: "rate_limited", retryAfter: legacyRetry },
          429,
          { "Retry-After": String(legacyRetry) },
        );
      }
      // 扫描有上限（MAX_LEGACY_SCAN_ROWS）：表太大时直接拒绝旧码路径，不记失败、不消费任何行。
      // 带 token / device_key 时先按它们指向的 user_id 收窄，再到全局有界扫描。
      const legacy = await scanLegacy(env, code.candidates, { tokenFingerprint, deviceFingerprint });
      if (legacy.status === "overflow") return reply({ error: "recovery_unavailable" }, 503);
      if (legacy.status === "match") {
        const legacyUserId = String(legacy.owner.user_id);
        // 这个旧码的 HMAC 指纹已经属于别的身份（别人在 D1 设了同一把新码）：绝不抢过来。
        const fingerprintOwner = await env.DB.prepare(CODE_OWNER_SQL).bind(codeFingerprint).first();
        if (fingerprintOwner && String(fingerprintOwner.user_id) !== legacyUserId) {
          return reply({ error: "code_taken" }, 409);
        }
        // 原子消费 + 升级：同一个事务里删掉该身份的所有旧 bcrypt 行，并在没有新行（或新行就是
        // 这把旧码升级出来的同指纹行）时写入 0026 的新指纹。并发中新码先落库时，守卫 WHERE 让
        // 这次旧码升级变成 no-op，新指纹不会被旧码覆盖回去；旧行照样被消费。
        // 旧行没有 created_at 时退回本次时间（迁移 CHECK 保证导入行一定有合法时间）。
        await env.DB.batch([
          env.DB.prepare(LEGACY_DELETE_USER_SQL).bind(legacyUserId),
          env.DB.prepare(LEGACY_CODE_UPGRADE_SQL).bind(
            legacyUserId,
            codeFingerprint,
            String(legacy.owner.created_at ?? "") || stamp,
            stamp,
          ),
        ]);
        owner = { user_id: legacyUserId };
      }
    }
    if (!owner) {
      await env.DB.prepare(ATTEMPT_FAIL_SQL).bind(subject, stamp, stamp).run();
      const after = await env.DB.prepare(ATTEMPT_SELECT_SQL).bind(subject).first();
      const failures = Number(after?.failures ?? 1);
      if (failures >= MAX_FAILURES) {
        await env.DB.prepare(ATTEMPT_LOCK_SQL).bind(canonicalUtc(now + LOCK_SECONDS * 1000), subject).run();
      }
      // 口令错和口令还没设过是同一个答案（原文都 return null）：多一种答案就等于多一次探测。
      return reply({ error: "code_not_found", attemptsLeft: Math.max(0, MAX_FAILURES - failures) }, 404);
    }

    const userId = String(owner.user_id);

    // ① 这次请求的 token 挂到老 principal 上。已经绑在**这个**号上时 `adoptToken` 直接回 true；
    //    绑在派生影子号上时才靠 move 改指（那条路只有这里能走）。
    if (tokenFingerprint !== null) {
      await adoptToken(env, { fingerprint: tokenFingerprint, userId, now: new Date(now).toISOString(), move: true });
    }
    // ② 设备键改指：原文 `on conflict (device_key) do update set token = excluded.token`。
    if (deviceFingerprint) {
      await env.DB.prepare(DEVICE_REBIND_SQL)
        .bind(deviceFingerprint, userId, fingerprintStamp, fingerprintStamp)
        .run();
    }
    // ③ 记账并把失败计数清干净。只给真正被使用的那把指纹计数：旧码恢复撞上并发写入的新码时，
    //    升级语句按守卫不覆盖新指纹，这里也因指纹不匹配而 0 行更新（不把旧码使用记到新码头上）。
    await env.DB.prepare(CODE_TOUCH_SQL).bind(stamp, userId, codeFingerprint).run();
    await env.DB.prepare(ATTEMPT_RESET_SQL).bind(subject).run();

    return await answer(env, { userId, via: "recovery" });
  } catch {
    return reply({ error: "recover_failed" }, 503);
  }
}

/** 只带一个 Authorization 头的最小 Request：让 `resolveIdentity` 认 body 里那根 token。 */
function tokenRequest(token) {
  return new Request("https://edge.internal/api/v1/identity-resolve", {
    method: "POST",
    headers: { Authorization: `Bearer ${token}` },
  });
}

// ---------------------------------------------------------------------------------------------
// 入口
// ---------------------------------------------------------------------------------------------

/** `POST /api/v1/identity-code`。返回 null = 这条路径不归我（别的 method 由这里回 405）。 */
export async function identityCodeSet(request, env) {
  const { pathname } = new URL(request.url);
  if (pathname !== SET_PATH) return null;
  return codeSet(request, env);
}

/** `POST /api/v1/identity-code/recover`。 */
export async function identityCodeRecover(request, env) {
  const { pathname } = new URL(request.url);
  if (pathname !== RECOVER_PATH) return null;
  return codeRecover(request, env);
}

/**
 * 两条路由一个入口：接线只需 `const written = await identityCodeWrite(request, env); if (written) return written;`
 * 未知路径回 null，把请求让给后面的路由表。
 */
export async function identityCodeWrite(request, env) {
  const { pathname } = new URL(request.url);
  if (pathname === SET_PATH) return codeSet(request, env);
  if (pathname === RECOVER_PATH) return codeRecover(request, env);
  return null;
}
