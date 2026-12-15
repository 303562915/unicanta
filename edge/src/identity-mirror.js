// CF 建号后顺手把同一个 token 报到 Supabase 一次（best-effort）。
//
// 为什么需要：新用户现在只在 D1 建号，Supabase 的 `public.canta_users` 自 402 起不再有新行。
// 哪天 Supabase 恢复，这些人在 `canta_users` 里根本不存在，聊天界面对不上号。所以建号成功后
// 用同一份 `identity_bind` 口径在对面也落一行 —— 两边都有这个人，将来才有得对账。
//
// 三条硬约束：
//   * 明文 token 只在这个请求的内存里过一遍：不写 D1、不进日志、不出现在返回值里。
//   * 绝不抛异常：它在身份热路径上，一次报表失败不能让人拿不到号。
//   * 超时极短（2 秒）：镜像只是顺手的，不值得让用户等。

// 循环导入是有意为之：只用到函数声明（提升过），调用时才取，不会在求值期解引用。
import { hmacFingerprint } from "./identity.js";

/** 报表预算。Supabase 数据面现在是 402，正常也会几百毫秒内就答，2 秒已经是上限。 */
export const MIRROR_TIMEOUT_MS = 2_000;
/** 与 `import-identity.mjs` 的 `legacy_import` 区分开：这张映射是登录时现学的。 */
export const MIRROR_ALIAS_SOURCE = "supabase_login";

// 这个指纹行指向的是 D1 里那个 principal。查不到就没法比对，也就没有 alias 可写。
const LOCAL_USER_SQL = `
  SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind = 'token'
`;
// 不覆盖已有 alias：先到的映射（import-identity.mjs 的 legacy_import）更权威。
const ALIAS_INSERT_SQL = `
  INSERT INTO identity_principal_alias (fingerprint, real_user_id, source, at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;

/**
 * 从 `identity_bind` 的返回里抠出用户 id。
 *
 * 线上那一版回的是 `jsonb_build_object('token',…,'id',…,'name',…)`，但 PostgREST 对
 * `returns bigint` 之类会直接回裸数字，所以两种都认。
 */
function userIdOf(value) {
  if (typeof value === "number") return Number.isSafeInteger(value) && value > 0 ? String(value) : "";
  if (typeof value === "string") return /^[1-9][0-9]{0,19}$/.test(value.trim()) ? value.trim() : "";
  if (Array.isArray(value)) return value.length > 0 ? userIdOf(value[0]) : "";
  if (value && typeof value === "object") return userIdOf(value.id);
  return "";
}

/**
 * Supabase 回来的 id 和本地 principal 不同时，记一行映射。
 *
 * 两边分叉是真实会发生的（同一 device_key 在 Supabase 已属于另一个 token）。记下来以后对账才有
 * 依据；`identity_principal.user_id` 本身不动 —— 动主键等于把评论、方案、封禁一起改指向。
 */
async function rememberAlias(env, token, supabaseUserId) {
  if (!/^[1-9][0-9]{0,19}$/.test(supabaseUserId)) return false;
  const realUserId = Number(supabaseUserId);
  if (!Number.isSafeInteger(realUserId)) return false;
  if (typeof env?.DB?.prepare !== "function") return false;

  let fingerprint;
  try {
    fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  } catch {
    return false;
  }

  try {
    const row = await env.DB.prepare(LOCAL_USER_SQL).bind(fingerprint).first();
    const localUserId = row?.user_id;
    if (localUserId === undefined || localUserId === null) return false;
    // 一致就不用记：alias 只在两边说的不是同一个号时才有信息量。
    if (String(localUserId) === supabaseUserId) return false;
    await env.DB.prepare(ALIAS_INSERT_SQL).bind(fingerprint, realUserId, MIRROR_ALIAS_SOURCE, Date.now()).run();
    return true;
  } catch {
    // 0008 没应用（没有 identity_principal_alias）就当这一步不存在，号已经回过了。
    return false;
  }
}

/**
 * 把一次成功的 CF 建号报到 Supabase：`POST ${SUPABASE_RPC_URL}identity_bind`。
 *
 * 参数名与 `server/supabase/migrations/20261208190000_identity_android_id.sql` 里那一版
 * `public.identity_bind(p_token, p_device_key, p_model, p_codename, p_privilege, p_rom,
 * p_rom_version, p_rom_build, p_android_id)` 对齐；除 token / device_key 之外都有默认值，
 * 这里没有机型可报，就只带这两个。
 *
 * 返回 `{ skipped: "not_configured" }` / `{ ok: true, supabaseUserId }` / `{ ok: false, reason }`。
 * 任何分支都不会抛。
 */
export async function mirrorIdentityToSupabase(env, token, deviceKey, options = {}) {
  try {
    const rpcUrl = env?.SUPABASE_RPC_URL;
    const serviceKey = env?.SUPABASE_SERVICE_KEY;
    if (typeof rpcUrl !== "string" || rpcUrl === "" || typeof serviceKey !== "string" || serviceKey === "") {
      return { skipped: "not_configured" };
    }
    if (typeof token !== "string" || token.length === 0) return { ok: false, reason: "no_token" };

    const fetchImpl = options.fetchImpl ?? globalThis.fetch;
    if (typeof fetchImpl !== "function") return { ok: false, reason: "fetch_unavailable" };
    const timeoutMs = Number.isFinite(options.timeoutMs) && options.timeoutMs > 0 ? options.timeoutMs : MIRROR_TIMEOUT_MS;

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    let supabaseUserId;
    try {
      const response = await fetchImpl(`${rpcUrl}identity_bind`, {
        method: "POST",
        // 与 comment-sync.js 同一套取址/取 key：服务端 key 只走 apikey 头。
        headers: { "Content-Type": "application/json", apikey: serviceKey },
        body: JSON.stringify({ p_token: token, p_device_key: typeof deviceKey === "string" ? deviceKey : "" }),
        signal: controller.signal,
      });
      if (!response || response.ok !== true) {
        return { ok: false, reason: `http_${Number(response?.status ?? 0)}` };
      }
      let payload;
      try {
        payload = await response.json();
      } catch {
        // 读 body 时才断流也会落到这里：超时与「不是 JSON」分开报，排查时省一轮猜测。
        return { ok: false, reason: controller.signal.aborted ? "timeout" : "malformed" };
      }
      supabaseUserId = userIdOf(payload);
    } catch {
      return { ok: false, reason: controller.signal.aborted ? "timeout" : "unreachable" };
    } finally {
      clearTimeout(timer);
    }

    if (supabaseUserId === "") return { ok: false, reason: "malformed" };
    // alias 只是记账，写不进去不影响「已经报到过」这个事实。
    await rememberAlias(env, token, supabaseUserId);
    return { ok: true, supabaseUserId };
  } catch {
    return { ok: false, reason: "unexpected" };
  }
}
