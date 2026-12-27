// 0106 / 0120 / 0121 `identity_app_version`：公开登录（identity-bind）时记录每个身份最近一次上报的
// 客户端版本、通道（stable / beta / dev）与开发版构建号（dev 2466）。
//
// 旧客户端不带版本、通道或构建号字段：不写、不清空已有值。字段只在变化时更新，避免每次登录都产生一次 D1 写。
// 写失败不能影响登录主路径，调用方负责 catch。

export const APP_VERSION_MAX = 40;

const APP_CHANNELS = new Map([
  ["stable", "stable"],
  ["beta", "beta"],
  ["dev", "dev"],
  ["development", "dev"],
]);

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

export function normalizeAppChannel(payload) {
  if (payload === null || typeof payload !== "object") return "";
  for (const name of ["app_channel", "appChannel", "p_app_channel"]) {
    const value = payload[name];
    if (typeof value !== "string") continue;
    const channel = APP_CHANNELS.get(value.trim().toLowerCase());
    if (channel) return channel;
  }
  return "";
}

export function normalizeAppBuild(payload) {
  if (payload === null || typeof payload !== "object") return "";
  for (const name of ["app_build", "appBuild", "p_app_build"]) {
    const raw = payload[name];
    if (raw === undefined || raw === null || raw === "") continue;
    if (typeof raw !== "number" && typeof raw !== "string") continue;
    const text = String(raw).trim();
    if (!/^[0-9]{1,20}$/.test(text)) continue;
    return text.replace(/^0+(?=\d)/, "");
  }
  return "";
}

function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

const UPSERT_APP_VERSION_SQL = `
  INSERT INTO identity_app_version (user_id, app_version, app_channel, app_build, updated_at)
  VALUES (?, ?, ?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    app_version = excluded.app_version,
    app_channel = CASE
      WHEN excluded.app_channel = '' THEN identity_app_version.app_channel
      ELSE excluded.app_channel
    END,
    app_build = CASE
      WHEN excluded.app_build = '' THEN identity_app_version.app_build
      ELSE excluded.app_build
    END,
    updated_at = excluded.updated_at
  WHERE excluded.app_version <> identity_app_version.app_version
     OR (excluded.app_channel <> '' AND excluded.app_channel <> identity_app_version.app_channel)
     OR (excluded.app_build <> '' AND excluded.app_build <> identity_app_version.app_build)
`;

export async function syncIdentityAppVersion(env, userId, payload, now = Date.now()) {
  if (typeof env?.DB?.prepare !== "function") return false;
  const id = String(userId ?? "");
  if (!/^[0-9]{1,20}$/.test(id)) return false;
  const version = normalizeAppVersion(payload);
  if (version === "") return false;
  const channel = normalizeAppChannel(payload);
  const build = normalizeAppBuild(payload);
  await env.DB.prepare(UPSERT_APP_VERSION_SQL)
    .bind(id, version, channel, build, canonicalUtc(now))
    .run();
  return true;
}
