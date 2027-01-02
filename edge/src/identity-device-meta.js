// 0045 `identity_device_meta` 的持续同步。
//
// 字段来源（只收真实值，不编造）：
//   * `rom` / `rom_version` / `rom_build` / `market_name`：客户端 `identity-bind` / `user-login`
//     上报的 DeviceProfile 字段；`market_name` 没带时，按 `model` / `codename` 从 D1 已有的
//     `plans` / `plans_snapshot` 行里查，仍没有就查 `device_names`（0076）映射表
//     （对应 Supabase `private.social_market_name` 的本地口径）。
//   * `ip_region`：只取 Cloudflare 在 Worker 请求上给出的真实地区（`request.cf.region`，没有就
//     退到 `request.cf.country` / `CF-IPCountry` 头）；都没有就空着，不按 IP 猜。
//
// 兼容旧客户端：缺字段 = 这次不知道。upsert 只覆盖本次带来的非空/正数新值，未带的字段保留
// D1 里已有的值，不会清空；没有任何新值时连语句都不发。写入失败（例如 0045 还没应用到某个库）
// 由调用方吞掉，不能影响登录 / 改名主路径。
//
// 隐私：这里只写 0045 表已有的公开可展示字段，token / device_key / 指纹不会经过这个模块。

export const DEVICE_META_MAX = Object.freeze({
  rom: 80,
  romBuild: 60,
  marketName: 80,
  ipRegion: 60,
  model: 80,
  codename: 80,
  brand: 80,
  androidId: 64,
  deviceKeyShort: 16,
});

const UPSERT_DEVICE_META_SQL = `
  INSERT INTO identity_device_meta (user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at)
  VALUES (?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    rom = CASE WHEN excluded.rom <> '' THEN excluded.rom ELSE identity_device_meta.rom END,
    rom_version = CASE WHEN excluded.rom_version > 0 THEN excluded.rom_version ELSE identity_device_meta.rom_version END,
    rom_build = CASE WHEN excluded.rom_build <> '' THEN excluded.rom_build ELSE identity_device_meta.rom_build END,
    ip_region = CASE WHEN excluded.ip_region <> '' THEN excluded.ip_region ELSE identity_device_meta.ip_region END,
    market_name = CASE WHEN excluded.market_name <> '' THEN excluded.market_name ELSE identity_device_meta.market_name END,
    updated_at = excluded.updated_at
  WHERE (excluded.rom <> '' AND excluded.rom <> identity_device_meta.rom)
     OR (excluded.rom_version > 0 AND excluded.rom_version <> identity_device_meta.rom_version)
     OR (excluded.rom_build <> '' AND excluded.rom_build <> identity_device_meta.rom_build)
     OR (excluded.ip_region <> '' AND excluded.ip_region <> identity_device_meta.ip_region)
     OR (excluded.market_name <> '' AND excluded.market_name <> identity_device_meta.market_name)
`;

const UPSERT_PROFILE_SQL = `
  INSERT INTO identity_profile (user_id, model, codename, updated_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    model = CASE WHEN excluded.model <> '' THEN excluded.model ELSE identity_profile.model END,
    codename = CASE WHEN excluded.codename <> '' THEN excluded.codename ELSE identity_profile.codename END,
    updated_at = excluded.updated_at
  WHERE (excluded.model <> '' AND excluded.model <> identity_profile.model)
     OR (excluded.codename <> '' AND excluded.codename <> identity_profile.codename)
`;

const UPSERT_PUBLIC_DEVICE_SQL = `
  INSERT INTO identity_public_device (user_id, android_id, device_key_short, updated_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    android_id = CASE WHEN excluded.android_id <> '' THEN excluded.android_id ELSE identity_public_device.android_id END,
    device_key_short = CASE WHEN excluded.device_key_short <> '' THEN excluded.device_key_short ELSE identity_public_device.device_key_short END,
    updated_at = excluded.updated_at
  WHERE (excluded.android_id <> '' AND excluded.android_id <> identity_public_device.android_id)
     OR (excluded.device_key_short <> '' AND excluded.device_key_short <> identity_public_device.device_key_short)
`;

const MARKET_BY_MODEL_SQL = `
  SELECT market_name FROM (
    SELECT market_name, 0 AS ord FROM plans
     WHERE lower(model) = lower(?) AND trim(market_name) <> ''
    UNION ALL
    SELECT market_name, 1 AS ord FROM plans_snapshot
     WHERE lower(model) = lower(?) AND trim(market_name) <> ''
  )
  ORDER BY ord
  LIMIT 1
`;

const MARKET_BY_CODENAME_SQL = `
  SELECT market_name FROM (
    SELECT market_name, 0 AS ord FROM plans
     WHERE lower(codename) = lower(?) AND trim(market_name) <> ''
    UNION ALL
    SELECT market_name, 1 AS ord FROM plans_snapshot
     WHERE lower(codename) = lower(?) AND trim(market_name) <> ''
  )
  ORDER BY ord
  LIMIT 1
`;

// 0076：方案行里都没有名字时，按零售编号查共享映射表（model 存小写）。
const MARKET_BY_DEVICE_NAME_SQL = `SELECT market_name FROM device_names WHERE model = ? LIMIT 1`;

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 客户端在缺属性时会报字面量 `unknown`；它和空串一样表示「这次没拿到」。 */
function cleanText(value, max) {
  if (typeof value !== "string") return "";
  const trimmed = value.trim();
  if (trimmed === "" || trimmed.toLowerCase() === "unknown") return "";
  return trimmed.slice(0, max);
}

function pickText(payload, names, max) {
  if (payload === null || typeof payload !== "object") return "";
  for (const name of names) {
    const cleaned = cleanText(payload[name], max);
    if (cleaned !== "") return cleaned;
  }
  return "";
}

function pickVersion(payload) {
  if (payload === null || typeof payload !== "object") return 0;
  for (const name of ["rom_version", "romVersion", "p_rom_version"]) {
    const raw = payload[name];
    if (raw === undefined || raw === null || raw === "") continue;
    const value = typeof raw === "number" ? raw : typeof raw === "string" ? Number(raw.trim()) : NaN;
    if (Number.isSafeInteger(value) && value > 0) return value;
  }
  return 0;
}

/**
 * 把 `identity-bind` / `user-login` 的 body 折成 0045 需要的字段。
 * 缺省或 `unknown` 一律返回空串 / 0，由 upsert 保留已有值（不清空）。
 */
export function normalizeDeviceMeta(payload) {
  return {
    model: pickText(payload, ["model", "p_model"], DEVICE_META_MAX.model),
    codename: pickText(payload, ["codename", "p_codename", "device"], DEVICE_META_MAX.codename),
    brand: pickText(payload, ["brand", "p_brand"], DEVICE_META_MAX.brand),
    rom: pickText(payload, ["rom", "p_rom"], DEVICE_META_MAX.rom),
    romVersion: pickVersion(payload),
    romBuild: pickText(payload, ["rom_build", "romBuild", "p_rom_build"], DEVICE_META_MAX.romBuild),
    marketName: pickText(payload, ["market_name", "marketName", "p_market_name"], DEVICE_META_MAX.marketName),
    androidId: pickText(payload, ["android_id", "androidId", "p_android_id"], DEVICE_META_MAX.androidId),
    // 旧 user_profile 公开的就是设备键哈希的前 16 位；完整 device_key 仍只用于指纹。
    deviceKeyShort: pickText(payload, ["deviceKey", "device_key", "p_device_key"], 128)
      .slice(0, DEVICE_META_MAX.deviceKeyShort),
  };
}

/**
 * Cloudflare 请求上的真实属地（省/州优先，没有就国家）。都没有返回空串：
 * 宁可让页面显示「未知」，也不拿 IP 去猜一个地区写进公开资料。
 */
export function regionOf(request) {
  const cf = request && typeof request === "object" ? request.cf : undefined;
  const candidates = [cf?.region, cf?.country];
  for (const candidate of candidates) {
    const region = cleanText(candidate, DEVICE_META_MAX.ipRegion);
    if (region !== "" && region.toLowerCase() !== "xx") return region;
  }
  const header = request?.headers?.get?.("CF-IPCountry");
  const fromHeader = cleanText(header, DEVICE_META_MAX.ipRegion);
  if (fromHeader !== "" && fromHeader.toLowerCase() !== "xx") return fromHeader;
  return "";
}

/** 从 D1 已有方案行解析市场名；查不到就空串，绝不拿 model 充当 market_name。 */
export async function resolveMarketName(env, model, codename) {
  if (!hasD1(env)) return "";
  try {
    if (model !== "") {
      const row = await env.DB.prepare(MARKET_BY_MODEL_SQL).bind(model, model).first();
      const found = cleanText(row?.market_name, DEVICE_META_MAX.marketName);
      if (found !== "") return found;
      const named = await env.DB.prepare(MARKET_BY_DEVICE_NAME_SQL).bind(model.trim().toLowerCase()).first();
      const fromTable = cleanText(named?.market_name, DEVICE_META_MAX.marketName);
      if (fromTable !== "") return fromTable;
    }
    if (codename !== "") {
      const row = await env.DB.prepare(MARKET_BY_CODENAME_SQL).bind(codename, codename).first();
      const found = cleanText(row?.market_name, DEVICE_META_MAX.marketName);
      if (found !== "") return found;
    }
  } catch {
    // plans / plans_snapshot 在极老的库上读不出来时只当「解析不到」。
  }
  return "";
}

function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/**
 * 幂等 upsert 一行 0045 元数据。字段缺省 / 为 0 时保留旧值，不覆盖、不清空；
 * 没有任何可写新值时返回 `false` 且不发 SQL。
 */
export async function upsertDeviceMeta(env, userId, meta, now = Date.now()) {
  if (!hasD1(env)) return false;
  const id = String(userId ?? "");
  if (!/^[0-9]{1,20}$/.test(id)) return false;
  const rom = cleanText(meta?.rom, DEVICE_META_MAX.rom);
  const romVersionRaw = Number(meta?.romVersion ?? 0);
  const romVersion = Number.isSafeInteger(romVersionRaw) && romVersionRaw > 0 ? romVersionRaw : 0;
  const romBuild = cleanText(meta?.romBuild, DEVICE_META_MAX.romBuild);
  const ipRegion = cleanText(meta?.ipRegion, DEVICE_META_MAX.ipRegion);
  const marketName = cleanText(meta?.marketName, DEVICE_META_MAX.marketName);
  if (rom === "" && romVersion === 0 && romBuild === "" && ipRegion === "" && marketName === "") return false;

  await env.DB.prepare(UPSERT_DEVICE_META_SQL)
    .bind(id, rom, romVersion, romBuild, ipRegion, marketName, canonicalUtc(now))
    .run();
  return true;
}

/**
 * 身份档案（0017）：`identity_profile.model` / `codename` 才是管理后台「设备」列读的字段。
 * `identity-bind` 是客户端每次启动都会走的登录路径，所以模型不能再只靠打开社区页的 `user-login` 来写。
 * 字段缺省时保留旧值，不覆盖、不清空；没有任何可写值时返回 `false` 且不发 SQL。
 */
export async function upsertIdentityProfile(env, userId, meta, now = Date.now()) {
  if (!hasD1(env)) return false;
  const id = String(userId ?? "");
  if (!/^[0-9]{1,20}$/.test(id)) return false;
  const model = cleanText(meta?.model, DEVICE_META_MAX.model);
  const codename = cleanText(meta?.codename, DEVICE_META_MAX.codename);
  if (model === "" && codename === "") return false;

  await env.DB.prepare(UPSERT_PROFILE_SQL)
    .bind(id, model, codename, canonicalUtc(now))
    .run();
  return true;
}

/**
 * 公开设备投影（0059）：只写主页显示用的 ANDROID_ID 与设备键前 16 位。
 * 字段缺省时保留旧值；没有任何可写值或表还没迁移时返回 false，不影响登录主路径。
 */
export async function upsertPublicDevice(env, userId, meta, now = Date.now()) {
  if (!hasD1(env)) return false;
  const id = String(userId ?? "");
  if (!/^[0-9]{1,20}$/.test(id)) return false;
  const androidId = cleanText(meta?.androidId, DEVICE_META_MAX.androidId);
  const deviceKeyShort = cleanText(meta?.deviceKeyShort, DEVICE_META_MAX.deviceKeyShort);
  if (androidId === "" && deviceKeyShort === "") return false;
  try {
    await env.DB.prepare(UPSERT_PUBLIC_DEVICE_SQL)
      .bind(id, androidId, deviceKeyShort, canonicalUtc(now))
      .run();
    return true;
  } catch {
    // 0059 未应用 / 表不可用：主页这两格退回空值，不拖垮设备元数据与身份写。
    return false;
  }
}

/**
 * 写入口共用的同步函数：客户端字段 + Cloudflare 属地 + 可解析的市场名 → identity_device_meta，
 * 同时把 `model` / `codename` 写入 `identity_profile`（管理后台「设备」列读的就是这里），
 * 把主页公开的 android_id / 设备键前 16 位写入 identity_public_device（0059）。
 * 返回 `{ written, values }`，方便调用方只做 best-effort 处理。
 */
export async function syncIdentityDeviceMeta(env, userId, payload, request, now = Date.now()) {
  const meta = normalizeDeviceMeta(payload);
  const ipRegion = regionOf(request);
  const marketName = meta.marketName !== ""
    ? meta.marketName
    : await resolveMarketName(env, meta.model, meta.codename);
  const values = {
    model: meta.model,
    codename: meta.codename,
    rom: meta.rom,
    romVersion: meta.romVersion,
    romBuild: meta.romBuild,
    ipRegion,
    marketName,
    androidId: meta.androidId,
    deviceKeyShort: meta.deviceKeyShort,
  };
  const metaWritten = await upsertDeviceMeta(env, userId, values, now);
  const profileWritten = await upsertIdentityProfile(env, userId, values, now);
  const publicWritten = await upsertPublicDevice(env, userId, values, now);
  return { written: metaWritten || profileWritten || publicWritten, values };
}
