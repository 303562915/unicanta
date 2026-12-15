// 卸载记录同步（`deletion_sync` / `deletion_get`）的 D1 版。
//
// 原文：server/supabase/migrations/20261202130000_deletion_record_device.sql
//   public.deletion_sync(p_owner, p_token, p_uninstall, p_frozen, p_is_public,
//                        p_brand, p_rom, p_rom_version, p_model, p_codename) -> boolean
//   public.deletion_get(p_owner, p_token default '') -> table(...) limit 1
// 建表那份 DDL 不在本地迁移里（`deletion_records` 只有 alter + insert，原表是手工建的），
// 所以列与会话口径是从这两条函数原文逐条读出来的：
//
//   * 一人一行，冲突键就是 `owner`（原文 `on conflict (owner) do update`）；
//   * **整份名单全量覆盖**，不是增量：每次上报都是这台手机此刻的卸载名单 + 冻结名单；
//   * uninstall / frozen 是 text[]，本侧没有数组类型，存 JSON 数组文本（`*_json`），
//     读的时候原样还原成数组 —— 客户端拿到的还是 `["com.foo", …]`；
//   * 没有任何跨人合并 / 计数：`deletion_get` 就是 `where owner = … limit 1`，
//     「同一个包被多人卸过」这种聚合原文里不存在，这里也不造；
//   * 可见性：`is_public or owner = private.identity_of(p_token)`。所以本人读得到自己那份私密的，
//     别人只能读到公开的；认不出身份就是匿名（原文 `grant … to anon`），不 401。
//
// 身份只认请求头 token（`Authorization: Bearer` / `X-Canta-Token`），body 里的 `p_owner` /
// `p_token` 一律不当凭据用：`p_owner` 只在「和请求头认出的身份对不上」时按原文回 `false`。
// 明文 token / device_key 不进这张表、不进日志、也不进测试夹具。
//
// 「批量」在这个域里不是多条包行，是**一次请求带整个名单**。所以它天然就是一条语句：
// 单条 `INSERT … ON CONFLICT(owner) DO UPDATE` 在 D1 里原子成败，没有「一半写进去」的中间态
// （D1 没有跨语句事务，所以这里刻意不用 batch，也不拆成先删后插）。

import { identityConfigured, resolveIdentity } from "./identity.js";

const DELETION_SYNC_PATH = "/api/v1/deletion-sync";
const DELETION_GET_PATH = "/api/v1/deletion-get";

// 名单条数上限 2000：Supabase 原文那两列是 `text[]`，**没有条数上限**；200 会让「装过 200 个
// 以上应用」的正常用户点同步就 400（0030 之前的回归）。2000 够宽，又不至于让单行 JSON 无限膨胀；
// 表级 CHECK 同一口径（`0030_deletion_list_limit.sql`）。注意这一格已经与方案域的
// `MAX_PLAN_PACKAGES`（200）分开了：那边是「一份方案里要卸哪些」，这边是「这台手机装过多少」，
// 本来就不是同一个数量级。
// 单个包名长度照 0014 的 200 字符（Android 包名远短于此，200 是防垃圾）。
const MAX_PACKAGES = 2000;
const MAX_PACKAGE_NAME_LENGTH = 200;

// 设备信息的长度照 0014 的同一组常量：brand 60 / rom 60 / model 80 / codename 80。
const MAX_BRAND_LENGTH = 60;
const MAX_ROM_LENGTH = 60;
const MAX_MODEL_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;
const MAX_ROM_VERSION = 100000;
const MAX_OWNER_LENGTH = 20;

// 一份名单常见在几 KB（几百个包名）；8 KB（其它写侧的值）不够用，所以放到 64 KB。
// 2000 条 × 常用的二三十字符约 30–60 KB，宽名单接近这个上限时先撞 413 而不是 400 —— 见档案里的风险段。
const MAX_BODY_BYTES = 64 * 1024;

// 原文这条函数**没有**限速（它不在 20261122120000_write_throttle 那九个里）。按任务书取 20/min，
// principal + 来源 IP 双 key：按身份算防连点，按 IP 算防换 token 绕。
const WINDOW_SECONDS = 60;
const WRITE_QUOTA = 20;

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

// 整个名单一条语句写进去：这是「不会一半成功」的全部理由。
const UPSERT_SQL = `
  INSERT INTO deletion_records (
    owner, uninstall_json, frozen_json, is_public, updated_at,
    brand, rom, rom_version, model, codename
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(owner) DO UPDATE SET
    uninstall_json = excluded.uninstall_json,
    frozen_json    = excluded.frozen_json,
    is_public      = excluded.is_public,
    updated_at     = excluded.updated_at,
    brand          = excluded.brand,
    rom            = excluded.rom,
    rom_version    = excluded.rom_version,
    model          = excluded.model,
    codename       = excluded.codename
`;
// 原文 `and (d.is_public or d.owner = coalesce(private.identity_of(p_token), ''))`。
// 第二个 `?` 是「这次读的人是谁」（认不出就是空串，空串匹配不到任何 owner）。
const READ_SQL = `
  SELECT owner, uninstall_json, frozen_json, is_public, updated_at,
         brand, rom, rom_version, model, codename
    FROM deletion_records
   WHERE owner = ? AND (is_public = 1 OR owner = ?)
   LIMIT 1
`;

/** 客户端现在发的是 Supabase 的函数式参数名；短名只在长名缺席时才看，混发不打架。 */
const PARAM_ALIASES = {
  owner: ["p_owner"],
  uninstall: ["p_uninstall"],
  frozen: ["p_frozen"],
  isPublic: ["p_is_public"],
  brand: ["p_brand"],
  rom: ["p_rom"],
  romVersion: ["p_rom_version"],
  model: ["p_model"],
  codename: ["p_codename"],
};

function jsonResponse(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      // 读侧答案随身份变化（本人能看到自己那份私密），写侧更不能被缓存。
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/** 原文这两条函数回的就是裸布尔：`true` / `false`，客户端按 `jsonPrimitive.booleanOrNull` 读。 */
function literalReply(literal, status = 200) {
  return new Response(literal, {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function";
}

/** 与写侧其它模块同一个格式：UTC 六位微秒定长（`2026-12-16T00:00:00.000000Z`），文本序即时间序。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

function credentialPresent(request) {
  const authorization = (request.headers.get("Authorization") ?? "").trim();
  if (/^Bearer\s+[^\s]+$/i.test(authorization)) return true;
  return (request.headers.get("X-Canta-Token") ?? "").trim().length > 0;
}

/** 按**字符**截断（与 PostgreSQL 的 `left()` 一致；`slice` 会劈开代理对）。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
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

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  return normalized;
}

/** 三态布尔：`true` / `false` 之外还认 1 / 0 与 "true"/"false"。读不懂当 false（原文 `coalesce(..., false)`）。 */
function parseBool(value) {
  if (value === true || value === 1) return true;
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    return text === "true" || text === "1" || text === "yes";
  }
  return false;
}

/**
 * 名单规范化：只收字符串、去空白、丢空串、按首次出现去重、上限 2000 条、单条上限 200 字符。
 *
 * 原文把数组原样存下去，没有去重；这里去重是因为**同一份名单回读时不该出现重名**（客户端界面
 * 按包名列，重名就是重复行），而客户端本来送的就是去重后的已安装列表，两种口径在真实输入上一致。
 * 超过上限 / 单条超长不吞掉，交给调用来回 400 —— 静默截断会让人以为「同步了 500 个」。
 */
function normalizeList(value) {
  if (value === undefined || value === null) return { names: [] };
  if (!Array.isArray(value)) return { field: true };
  const seen = new Set();
  const names = [];
  for (const entry of value) {
    if (typeof entry !== "string") return { field: true };
    const name = entry.trim();
    if (name === "") continue;
    if (Array.from(name).length > MAX_PACKAGE_NAME_LENGTH) return { tooLong: true };
    if (seen.has(name)) continue;
    seen.add(name);
    names.push(name);
    if (names.length > MAX_PACKAGES) return { tooMany: true };
  }
  return { names };
}

function parseRomVersion(value) {
  if (value === undefined || value === null || value === "") return { value: null };
  const parsed = typeof value === "number" ? value : Number(String(value).trim());
  if (!Number.isFinite(parsed) || !Number.isInteger(parsed) || parsed < 0 || parsed > MAX_ROM_VERSION) {
    return { field: true };
  }
  return { value: parsed };
}

function parseWritePayload(payload) {
  for (const field of ["owner", "brand", "rom", "model", "codename"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  const uninstall = normalizeList(payload.uninstall);
  if (uninstall.field || uninstall.tooLong) return { field: "uninstall" };
  // 超量时把上限一起带出去：客户端要能显示「超过 2000 条」，只回 field 它说不出数字。
  if (uninstall.tooMany) return { field: "uninstall", max: MAX_PACKAGES };
  const frozen = normalizeList(payload.frozen);
  if (frozen.field || frozen.tooLong) return { field: "frozen" };
  if (frozen.tooMany) return { field: "frozen", max: MAX_PACKAGES };
  const romVersion = parseRomVersion(payload.romVersion);
  if (romVersion.field) return { field: "romVersion" };
  return {
    value: {
      owner: leftChars((payload.owner ?? "").trim(), MAX_OWNER_LENGTH),
      uninstall: uninstall.names,
      frozen: frozen.names,
      isPublic: parseBool(payload.isPublic),
      brand: leftChars((payload.brand ?? "").trim(), MAX_BRAND_LENGTH),
      rom: leftChars((payload.rom ?? "").trim(), MAX_ROM_LENGTH),
      romVersion: romVersion.value,
      model: leftChars((payload.model ?? "").trim(), MAX_MODEL_LENGTH),
      codename: leftChars((payload.codename ?? "").trim(), MAX_CODENAME_LENGTH),
    },
  };
}

/**
 * 两条 key 各记一份，任一超限即拒。两条都记（而不是超了就提前返回），否则换身份继续刷时
 * IP 计数永远不涨 —— 与 post-write.js / comment-write.js 同一个做法。
 */
async function throttle(env, bucket, keys, now) {
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > WRITE_QUOTA && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

function parseJsonList(text) {
  try {
    const parsed = JSON.parse(String(text ?? ""));
    return Array.isArray(parsed) ? parsed.filter((entry) => typeof entry === "string") : [];
  } catch {
    // 列被手改坏 / 老行是空串：当作空名单，别把整页拖成 500。
    return [];
  }
}

// ---------------------------------------------------------------------------------------------
// 写：`deletion_sync` -> POST /api/v1/deletion-sync
// ---------------------------------------------------------------------------------------------

async function writeDeletion(request, env) {
  if (!hasD1(env)) return jsonResponse({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return jsonResponse({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return jsonResponse({ error: "unsupported_media_type" }, 415);
  }

  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return jsonResponse({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return jsonResponse({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return jsonResponse({ error: "invalid_body", field: "body" }, 400);
  }

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return jsonResponse({ error: "identity_not_configured" }, 503);
  }
  // 原文没有匿名写入口（`p_owner` + `p_token` 必须对得上一个 `canta_users`）。
  if (!identity) return jsonResponse({ error: "identity_required" }, 401);

  const parsed = parseWritePayload(payload);
  if (parsed.field) {
    // `max` 只在「条数超限」时出现（其它 400 没有上限可报），字段名与形状不动。
    const body = parsed.max === undefined
      ? { error: "invalid_body", field: parsed.field }
      : { error: "invalid_body", field: parsed.field, max: parsed.max };
    return jsonResponse(body, 400);
  }

  try {
    if (await isBanned(env, identity.userId)) return jsonResponse({ error: "banned" }, 403);
  } catch {
    // 封禁表读不出来就当没封：一张附表不该让整片同步写不进去。
  }

  // 原文 `if not exists (… where u.id::text = p_owner and u.token = p_token) then return false`：
  // 身份对不上是**业务拒绝**（200 + `false`），不是 HTTP 错误 —— 客户端只在 2xx 时读正文。
  if (parsed.value.owner !== "" && parsed.value.owner !== identity.userId) {
    return literalReply("false");
  }

  const now = Date.now();
  try {
    const retryAfter = await throttle(env, "deletion_sync", [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return jsonResponse({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return jsonResponse({ error: "service_unavailable" }, 503);
  }

  try {
    await env.DB.prepare(UPSERT_SQL).bind(
      identity.userId,
      JSON.stringify(parsed.value.uninstall),
      JSON.stringify(parsed.value.frozen),
      parsed.value.isPublic ? 1 : 0,
      canonicalUtc(now),
      parsed.value.brand,
      parsed.value.rom,
      parsed.value.romVersion,
      parsed.value.model,
      parsed.value.codename,
    ).run();
  } catch {
    return jsonResponse({ error: "write_failed" }, 503);
  }
  return literalReply("true");
}

// ---------------------------------------------------------------------------------------------
// 读：`deletion_get` -> GET/HEAD/POST /api/v1/deletion-get
// ---------------------------------------------------------------------------------------------

/** 查询串/正文里的 owner。只认这一个参数；重复或未知参数 400（与 comment-read / title-read 同规矩）。 */
function ownerFromQuery(url) {
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (key !== "owner" || values.has(key)) return { invalid: true };
    values.set(key, value);
  }
  return { owner: leftChars((values.get("owner") ?? "").trim(), MAX_OWNER_LENGTH) };
}

async function readDeletion(request, env) {
  if (!hasD1(env)) return jsonResponse({ error: "service_unavailable" }, 503);

  const url = new URL(request.url);
  let owner = "";
  if (request.method === "POST") {
    if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
      return jsonResponse({ error: "unsupported_media_type" }, 415);
    }
    const parsedBody = await readJson(request);
    if (parsedBody.tooLarge) return jsonResponse({ error: "payload_too_large" }, 413);
    if (parsedBody.invalid) return jsonResponse({ error: "invalid_json" }, 400);
    const payload = normalizePayload(parsedBody.value);
    if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
      return jsonResponse({ error: "invalid_body", field: "body" }, 400);
    }
    // body 里的 `p_token` 不读：凭据只从请求头来。
    owner = leftChars(String(payload.owner ?? "").trim(), MAX_OWNER_LENGTH);
  } else {
    const query = ownerFromQuery(url);
    if (query.invalid) return jsonResponse({ error: "invalid_query" }, 400);
    owner = query.owner;
  }

  // 认不出身份就是匿名（原文 anon 能调，只看到公开的那份）。认得出才有资格看自己那份私密的。
  let viewer = "";
  if (credentialPresent(request)) {
    try {
      viewer = (await resolveIdentity(request, env))?.userId ?? "";
    } catch {
      viewer = "";
    }
  }

  // 空 owner：原文那条 `where owner = ''` 匹配不到任何行。客户端在 owner 为空时本来也不发请求。
  if (owner === "") return jsonResponse(request.method === "HEAD" ? null : [], 200);

  let row;
  try {
    row = await env.DB.prepare(READ_SQL).bind(owner, viewer).first();
  } catch {
    return jsonResponse({ error: "read_failed" }, 503);
  }
  if (!row) return jsonResponse(request.method === "HEAD" ? null : [], 200);

  // 原文是 `returns table(...)`，PostgREST 把一行包成数组；客户端按 `jsonArray` 解析。
  const body = [{
    owner: String(row.owner ?? ""),
    uninstall: parseJsonList(row.uninstall_json),
    frozen: parseJsonList(row.frozen_json),
    is_public: Number(row.is_public ?? 0) === 1,
    updated_at: String(row.updated_at ?? ""),
    brand: String(row.brand ?? ""),
    rom: String(row.rom ?? ""),
    rom_version: row.rom_version === null || row.rom_version === undefined ? null : Number(row.rom_version),
    model: String(row.model ?? ""),
    codename: String(row.codename ?? ""),
  }];
  return jsonResponse(request.method === "HEAD" ? null : body, 200);
}

/**
 * 卸载记录域入口：`/api/v1/deletion-sync`（写）+ `/api/v1/deletion-get`（读）。
 *
 * 返回 null = 这条路径不归我（index.js 照旧往下走）。
 */
export async function deletionSyncWrite(request, env) {
  const { pathname } = new URL(request.url);

  if (pathname === DELETION_SYNC_PATH) {
    if (request.method !== "POST") {
      return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "POST" });
    }
    return writeDeletion(request, env);
  }

  if (pathname === DELETION_GET_PATH) {
    if (request.method !== "GET" && request.method !== "HEAD" && request.method !== "POST") {
      return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
    }
    return readDeletion(request, env);
  }

  return null;
}
