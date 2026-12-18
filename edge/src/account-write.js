// 账号资料写侧：`user_login`（改昵称 / 报机型 / 拿身份号）与 `ban_status`（这台机器被封了吗）。
//
// 背景同 comment-write.js / vote-write.js：Supabase 数据面整体 402（`exceed_egress_quota`），
// 客户端 `PlanRepository.signIn`（`rpc("user_login")`）与 `PlanRepository.banStatus`
// （`rpc("ban_status")`）都调不通。现象就是两件：改昵称点了没反应；封禁识别只能靠本机那份旧档案。
//
// 三条路由（身份只认请求头 token，与其余写侧一致；body 里的 `p_token` / `p_device_key` 允许出现但不采用）：
//   POST /api/v1/user-login    ← `user_login`：回**裸数字**身份号（客户端按 primitive long 读）；
//   POST /api/v1/profile-name  ← `profile_set_name`：回 `{id, name}`。
//       为什么多这一条：`user_login` 原文没有名字参数，而客户端改名实际调的是 `profile_set_name`
//       （`SettingsViewModel.setUserName`），只做 user-login 改名依然没反应。
//   GET  /api/v1/ban-status    ← `ban_status`：回 `{banned, user_id, name, reason, at}`。
//       原文还回 `token` / `device_key`，这里**故意不回**（见 banStatus 的注释）。
//
// 明文 token / device_key 不进 D1、不进日志、不回包：0005 / 0021 的指纹表是凭据唯一的落点，这里复用
// `identity.js` 的 `hmacFingerprint` / `allocateUserId` / `resolveIdentity` / `bannedFingerprint`，一个字节都不改它。

import {
  allocateUserId,
  bannedFingerprint,
  hmacFingerprint,
  identityConfigured,
  resolveIdentity,
  TOKEN_MIN_LENGTH,
} from "./identity.js";
import { syncIdentityDeviceMeta } from "./identity-device-meta.js";

const USER_LOGIN_PATH = "/api/v1/user-login";
const PROFILE_NAME_PATH = "/api/v1/profile-name";
const BAN_STATUS_PATH = "/api/v1/ban-status";

// 限速桶：原函数没有限速（`private.throttle_write` 那九个里没有它们），按任务口径给
// user_login / profile_name 20、ban_status（读口）60，都是每分钟、principal + IP 双 key。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["user_login", 20],
  ["profile_name", 20],
  ["ban_status", 60],
]);

// 长度口径照原函数：名字 `left(btrim(p_name), canta_user_name_max())` = 24；
// 机型 / codename 都是 `left(..., 80)`；token 下限与 identity.js 的 TOKEN_MIN_LENGTH 同一个。
const MAX_NAME_LENGTH = 24;
const MAX_MODEL_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;
const MAX_BODY_BYTES = 8 * 1024;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SELECT_SQL = `SELECT user_id, reason, created_at FROM identity_ban WHERE user_id = ?`;
const PRINCIPAL_SELECT_SQL = `SELECT display_name FROM identity_principal WHERE user_id = ?`;
// 与 identity.js 的 `TOKEN_OWNER_SQL` 同一句：派生号撞号时用它判「同一个号换了另一把 token」。
const TOKEN_OWNER_SQL = `
  SELECT fingerprint FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind = 'token' LIMIT 1
`;
const FINGERPRINT_SELECT_SQL = `
  SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint WHERE fingerprint = ?
`;
const FINGERPRINT_INSERT_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, 'token', ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;
const PRINCIPAL_INSERT_SQL = `
  INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO NOTHING
`;
const PRINCIPAL_NAME_SQL = `UPDATE identity_principal SET display_name = ?, last_seen_at = ? WHERE user_id = ?`;
const PRINCIPAL_TOUCH_SQL = `UPDATE identity_principal SET last_seen_at = ? WHERE user_id = ?`;
// 型号是「有就覆盖、空就不动」：照原函数的 `coalesce(nullif(left(p_model,80),''), model)`。
const PROFILE_UPSERT_SQL = `
  INSERT INTO identity_profile (user_id, model, codename, updated_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    model = CASE WHEN excluded.model <> '' THEN excluded.model ELSE identity_profile.model END,
    codename = CASE WHEN excluded.codename <> '' THEN excluded.codename ELSE identity_profile.codename END,
    updated_at = excluded.updated_at
`;
// 0008 的别名表：已导入的人必须继续用真实 `canta_users.id`，否则一个号会被切成两个。
const ALIAS_SELECT_SQL = `SELECT real_user_id FROM identity_principal_alias WHERE fingerprint = ?`;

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

/** `user_login` 的回包是**裸数字**（客户端 `jsonPrimitive.longOrNull`），包成对象就读不出来了。 */
function numberReply(value, status = 200) {
  return new Response(value, {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 0005 的时间列是 24 位 ISO（`Date.now() -> toISOString()`），principal 只认这个。 */
function utcMillis(now = Date.now()) {
  return new Date(now).toISOString();
}

/** 0007 那套 27 位微秒形式；新写的 `identity_profile` 用它。 */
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

/** 身份只认请求头：`Authorization: Bearer`，退回 `X-Canta-Token`（与 identity.js 同一个顺序）。 */
function tokenFromRequest(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  const header = request.headers.get("X-Canta-Token");
  return typeof header === "string" ? header.trim() : "";
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

/**
 * 两条 key 各记一份（principal + IP）：任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 两条都记 —— 否则换身份继续刷时 IP 那一格永远不累加。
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

// 客户端发的是 Supabase 的函数式参数名，这里再认一遍短名/驼峰，端点就能直接顶替那几个 RPC。
const PARAM_ALIASES = {
  name: ["p_name", "displayName", "display_name", "p_display_name"],
  model: ["p_model"],
  codename: ["p_codename", "device"],
};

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

/**
 * 身份号：已绑定的直接用；没绑定就按 `identity.js` 里 bind 的「无 deviceKey」那条路算出来
 * （0008 的别名优先，否则短号分配；分配表未应用时回退派生号）。原函数是「首见建号」，所以这里也算而不是直接拒 ——
 * 新装机第一次打开社区页走的就是 `signIn`，拒了它这台机器就永远拿不到号。
 * 返回 `{ userId, fingerprint, derived }`，`userId` 为空串表示撞号等无法继续的情况。
 */
async function candidateIdentity(request, env) {
  const resolved = await resolveIdentity(request, env);
  if (resolved) return { userId: String(resolved.userId), fingerprint: null, derived: false };

  const token = tokenFromRequest(request);
  const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  let realUserId = null;
  try {
    const alias = await env.DB.prepare(ALIAS_SELECT_SQL).bind(fingerprint).first();
    realUserId = alias?.real_user_id ?? null;
  } catch {
    // 0008 还没应用：等价于「没有别名」，走短号分配（分配表也缺失时回退派生号）。
    realUserId = null;
  }
  const derived = realUserId === null;
  return {
    userId: derived ? await allocateUserId(env, fingerprint) : String(realUserId),
    fingerprint,
    derived,
  };
}

/**
 * 首见建号：一条 batch 里写 principal + token 指纹（与 bind 的写法逐字相同），然后回读指纹行 ——
 * `ON CONFLICT DO NOTHING` 不告诉你谁赢了，只有回读才知道这个 token 现在属于谁。
 */
async function createIdentity(env, { userId, fingerprint, now }) {
  const owner = await env.DB.prepare(TOKEN_OWNER_SQL).bind(userId).first();
  if (owner && owner.fingerprint !== fingerprint) return { conflict: true };

  await env.DB.batch([
    env.DB.prepare(PRINCIPAL_INSERT_SQL).bind(userId, "", now, now),
    env.DB.prepare(FINGERPRINT_INSERT_SQL).bind(fingerprint, userId, now, now),
  ]);
  const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  if (!written) return { failed: true };
  return { userId: String(written.user_id) };
}

/**
 * `user_login` + `profile_set_name` 共用的写体：认人（必要时建号）→ 封禁 → 限速 → 写名字 / 机型。
 *
 * 参数解析在这里做完，两个端点只差「名字是可选还是必填」与回包形状。
 */
async function accountWriteCore(request, env, { bucket, nameRequired }) {
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  const token = tokenFromRequest(request);
  if (token === "") return reply({ error: "identity_required" }, 401);
  // 原函数对短 token 是 `raise exception 'bad token'`（22023 → HTTP 400），不是「查无此人」。
  if (token.length < TOKEN_MIN_LENGTH) return reply({ error: "invalid_body", field: "token" }, 400);

  if (payload.name !== undefined && payload.name !== null && typeof payload.name !== "string") {
    return reply({ error: "invalid_body", field: "name" }, 400);
  }
  if (nameRequired && (payload.name === undefined || payload.name === null)) {
    return reply({ error: "invalid_body", field: "name" }, 400);
  }
  if (payload.model !== undefined && payload.model !== null && typeof payload.model !== "string") {
    return reply({ error: "invalid_body", field: "model" }, 400);
  }
  if (payload.codename !== undefined && payload.codename !== null && typeof payload.codename !== "string") {
    return reply({ error: "invalid_body", field: "codename" }, 400);
  }

  // 名字：`left(btrim(p_name), 24)`。空串是「清掉名字」（原函数就这么定义，客户端随后显示装机码）。
  const name = payload.name === undefined || payload.name === null
    ? null
    : payload.name.trim().slice(0, MAX_NAME_LENGTH);
  // 机型 / ROM：空 = 没报，不覆盖已有的。原函数不 trim，这里 trim 后为空按「没报」处理。
  const model = (payload.model ?? "").trim().slice(0, MAX_MODEL_LENGTH);
  const codename = (payload.codename ?? "").trim().slice(0, MAX_CODENAME_LENGTH);

  const now = Date.now();
  const iso = utcMillis(now);
  const stamp = canonicalUtc(now);

  let candidate;
  try {
    candidate = await candidateIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!candidate.userId) return reply({ error: "service_unavailable" }, 503);

  // 封禁先于一切写入（原函数没有这一步，但 edge 的写侧统一这样：被封的机器不该还能改名字）。
  try {
    if (await env.DB.prepare(BAN_SELECT_SQL).bind(candidate.userId).first()) {
      return reply({ error: "banned" }, 403);
    }
  } catch {
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而整页改不了名字。
  }

  try {
    const retryAfter = await throttle(env, bucket, [
      `principal:${candidate.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  let userId = candidate.userId;
  try {
    if (candidate.fingerprint) {
      const created = await createIdentity(env, { userId, fingerprint: candidate.fingerprint, now: iso });
      if (created.conflict) return reply({ error: "identity_conflict" }, 409);
      if (!created.userId) return reply({ error: "write_failed" }, 503);
      userId = created.userId;
    }

    const statements = [];
    statements.push(name === null
      ? env.DB.prepare(PRINCIPAL_TOUCH_SQL).bind(iso, userId)
      : env.DB.prepare(PRINCIPAL_NAME_SQL).bind(name, iso, userId));
    if (model !== "" || codename !== "") {
      statements.push(env.DB.prepare(PROFILE_UPSERT_SQL).bind(userId, model, codename, stamp));
    }
    await env.DB.batch(statements);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }

  // 0045 设备 / 属地元数据的持续同步（best-effort）：账号写成功之后单独跑；表缺失或失败
  // 不回头把登录 / 改名判成 503，下次请求再补。
  try {
    await syncIdentityDeviceMeta(env, userId, payload, request, now);
  } catch {
    // 元数据是附属投影，主写已经成功。
  }

  return { userId, name };
}

/** `POST /api/v1/user-login` —— 原文回 `bigint`，这里回裸数字身份号。 */
async function userLogin(request, env) {
  const result = await accountWriteCore(request, env, { bucket: "user_login", nameRequired: false });
  if (result instanceof Response) return result;
  return numberReply(result.userId);
}

/**
 * `POST /api/v1/profile-name` —— `profile_set_name` 的边缘版：`{id, name}` 是客户端
 * `parseProfile` 唯一认的形状（改名后界面显示的就是这里回的名字）。
 */
async function profileName(request, env) {
  const result = await accountWriteCore(request, env, { bucket: "profile_name", nameRequired: true });
  if (result instanceof Response) return result;
  // `id` 必须是 JSON 数字：客户端读 `jsonPrimitive.longOrNull`，字符串读不出来。
  return reply({ id: Number(result.userId), name: result.name ?? "" }, 200);
}

/**
 * `GET /api/v1/ban-status` —— 只认请求头 token。
 *
 * 与原文的差异只有一处，而且是刻意的：**不回 `token` / `device_key`**。原文回它们是为了让客户端
 * 把命中的那条封禁连同凭据一起记到本机；而客户端 `CantaApp` 已经是
 * `status.token.ifEmpty { token }` / `status.deviceKey.ifEmpty { deviceKeyNow }` —— 缺这两个键
 * 它就用自己手上的那对，离线档案照样生效。所以本机将不再因为一次读请求而回显任何凭据。
 * `identity_ban` 里也本来就没有 token / device_key（0005 的隐私边界）：命中按 user_id 判。
 * 只填了 token / device_key 的那些封禁（Supabase `canta_bans` 允许）判的是 0021 的指纹表，
 * 那里同样只有指纹，回包依旧不带任何凭据。
 */
async function banStatus(request, env) {
  // 客户端现在调这条是 `POST` + body `{"p_token":…,"p_device_key":…}`（`PlanRepository.banStatus` 走
  // `rpc` 的形状）。这里两种都收：GET/HEAD 认头，POST 认 body 里的 token —— 把它搬到头上的那一刻起，
  // 下面的逻辑、限速、隐私口径全都复用同一条路。
  //
  // 今后把客户端改成 `GET + 头` 更好（token 不进 body），但只要它还是 POST，这里就不能 405。
  // 指纹封禁要两个凭据：POST 带 `p_device_key`，GET/HEAD 只有头里的 token（原文的 p_device_key 默认为空）。
  let deviceKey = "";
  if (request.method === "POST") {
    const parsed = await readJson(request);
    if (parsed.tooLarge) return reply({ error: "payload_too_large" }, 413);
    if (parsed.invalid) return reply({ error: "invalid_json" }, 400);
    const payload = parsed.value;
    if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
      return reply({ error: "invalid_body", field: "body" }, 400);
    }
    const bodyToken = [payload.p_token, payload.token].find((value) => typeof value === "string" && value.trim().length > 0);
    const bodyDeviceKey = [payload.p_device_key, payload.deviceKey].find(
      (value) => typeof value === "string" && value.trim().length > 0,
    );
    deviceKey = bodyDeviceKey === undefined ? "" : bodyDeviceKey.trim();
    const headers = new Headers(request.headers);
    if (headers.get("Authorization") === null && headers.get("X-Canta-Token") === null && bodyToken) {
      headers.set("Authorization", `Bearer ${String(bodyToken).trim()}`);
    }
    request = new Request(request.url, { method: "GET", headers });
  } else if (request.method !== "GET" && request.method !== "HEAD") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
  }
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  const token = tokenFromRequest(request);
  if (token === "") return reply({ error: "identity_required" }, 401);
  if (token.length < TOKEN_MIN_LENGTH) return reply({ error: "invalid_body", field: "token" }, 400);

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }

  const now = Date.now();
  try {
    const keys = identity ? [`principal:${identity.userId}`, `ip:${clientIp(request)}`] : [`ip:${clientIp(request)}`];
    const retryAfter = await throttle(env, "ban_status", keys, now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
  } catch {
    // 限速表挂了不挡住这个读口：答案本身只是一句「封没封」，比缺一个封禁答案安全得多。
  }

  // 按凭据指纹记的封禁（0021）：Supabase 的 `canta_bans` 可以只填 token 或 device_key，那种行
  // `identity_ban` 永远命中不了。原文 `ban_status` 不看身份，所以这一步必须在「认不出身份就答 false」
  // 之前 —— 只封了设备的人换了新 token 也要在这里看到 banned。
  try {
    const fingerprints = [
      await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token),
      deviceKey === "" ? null : await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "device_key", deviceKey),
    ];
    const fingerprintBan = await bannedFingerprint(env, fingerprints);
    if (fingerprintBan) {
      const principal = identity ? await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(identity.userId).first() : null;
      // 回包照旧不带 token / device_key / 指纹：客户端用自己的那一对补（`BanRecord.matches`）。
      // user_id 允许是空串 —— 一行封禁可能不属于任何已解析的号，原文也允许。
      return reply({
        banned: true,
        user_id: identity ? String(identity.userId) : "",
        name: String(principal?.display_name ?? ""),
        reason: String(fingerprintBan.reason ?? ""),
        at: String(fingerprintBan.created_at ?? ""),
      }, 200);
    }
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }

  // 认不出的 token 不可能被封：`identity_ban` 是按身份号记的，没有号就没有可命中的行。
  if (!identity) return reply({ banned: false }, 200);

  try {
    const ban = await env.DB.prepare(BAN_SELECT_SQL).bind(identity.userId).first();
    if (!ban) return reply({ banned: false }, 200);
    const principal = await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(identity.userId).first();
    return reply({
      banned: true,
      user_id: String(identity.userId),
      // 原文的 `b.name` 是封号时记下的名字；0005 的 identity_ban 没有 name 列，取当前显示名。
      name: String(principal?.display_name ?? ""),
      reason: String(ban.reason ?? ""),
      at: String(ban.created_at ?? ""),
    }, 200);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }
}

/**
 * 三条路由的入口。
 *
 * 返回 null = 「这条请求不归我」：未知路径、以及这两条写路由上的 GET/HEAD（不接管，留给 index.js
 * 后面那张路由表）。ban-status 只做 GET/HEAD，别的 method 明确 405。
 */
export async function accountWrite(request, env) {
  const { pathname } = new URL(request.url);

  if (pathname === USER_LOGIN_PATH) {
    if (request.method === "GET" || request.method === "HEAD") return null;
    if (request.method !== "POST") return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
    return userLogin(request, env);
  }

  if (pathname === PROFILE_NAME_PATH) {
    if (request.method === "GET" || request.method === "HEAD") return null;
    if (request.method !== "POST") return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
    return profileName(request, env);
  }

  if (pathname === BAN_STATUS_PATH) return banStatus(request, env);

  return null;
}
