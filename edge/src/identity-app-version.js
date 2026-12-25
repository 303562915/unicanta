// 0106 `identity_app_version`：公开登录（identity-bind）时记录每个身份最近一次上报的客户端版本。
//
// 旧客户端不带版本字段：不写、不清空已有版本。字段只在版本变化时更新，避免每次登录都产生一次 D1 写。
// 写失败不能影响登录主路径，调用方负责 catch。

export const APP_VERSION_MAX = 40;

function cleanVersion(value) {
  if (typeof value !== "string") return "";
  const trimmed = value.trim();
  if (trimmed === "" || trimmed.toLowerCase() === "unknown") return "";
  return trimmed.slice(0, APP_VERSION_MAX);
}

export function normalizeAppVersion(payload) {
  if (payload === null || typeof payload !== "object") return "";
  for (const name of ["app_version", "appVersion", "p_app_version"]) {
    const value = cleanVersion(payload[name]);
    if (value !== "") return value;
  }
  return "";
}

function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

const UPSERT_APP_VERSION_SQL = `
  INSERT INTO identity_app_version (user_id, app_version, updated_at)
  VALUES (?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    app_version = excluded.app_version,
    updated_at = excluded.updated_at
  WHERE excluded.app_version <> identity_app_version.app_version
`;

export async function syncIdentityAppVersion(env, userId, payload, now = Date.now()) {
  if (typeof env?.DB?.prepare !== "function") return false;
  const id = String(userId ?? "");
  if (!/^[0-9]{1,20}$/.test(id)) return false;
  const version = normalizeAppVersion(payload);
  if (version === "") return false;
  await env.DB.prepare(UPSERT_APP_VERSION_SQL)
    .bind(id, version, canonicalUtc(now))
    .run();
  return true;
}
