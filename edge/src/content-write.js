// 用户产内容的三条写侧：包新增上报 / 印章票 / 上传方案。D1 是权威写入点。
//
// 背景与 comment-write.js / vote-write.js / post-write.js / levelfix-write.js 完全一样：Supabase
// 数据面整体 402（`exceed_egress_quota`），`package_addition_add` / `stamp_vote` / `plan_submit`
// 全写不进去。结构与那四份一致：按 `method + pathname` 分发，身份只认请求头 token
// （`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的
// `write_throttle`（principal + IP 双 key 各记一次）。identity.js 只 import，不改。
//
// 四条路由（都是 POST；GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/package-additions  ← `package_addition_add`（与快照读同路径，POST 归这里）
//   POST /api/v1/stamps             ← `stamp_vote`（新路径，没有读侧）
//   POST /api/v1/plan-submits       ← `plan_submit`（新路径：`/api/v1/plans` 是快照读）
//   POST /api/v1/upload-challenge   ← `upload_challenge`（上面那条的前置，签发一次性挑战）
//
// 关于「工作量证明」：原函数里**没有** PoW。`plan_submit` 的防刷是挑战 nonce ——
// `upload_challenge(p_kind)` 签一个绑来源 IP、5 分钟过期、用一次即作废的字符串，提交时带
// `p_nonce`，服务端把它标成 used；没带就记 `self-reported` 照收（老客户端）。客户端里的
// `POW_K = 10000` 与 `solvePow()` 是**遥测**那一路（`Telemetry.kt`，nEvents 决定目标值）的，
// 与上传无关。所以这里没有哈希要复刻，只有一张 nonce 表。

import { identityConfigured, resolveIdentity } from "./identity.js";

const ADDITION_PATH = "/api/v1/package-additions";
const STAMP_PATH = "/api/v1/stamps";
const PLAN_PATH = "/api/v1/plan-submits";
const CHALLENGE_PATH = "/api/v1/upload-challenge";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
const ROUTES = new Map([
  [ADDITION_PATH, { action: "addition", bucket: "package_addition_add" }],
  [STAMP_PATH, { action: "stamp", bucket: "stamp_vote" }],
  [PLAN_PATH, { action: "plan", bucket: "plan_submit" }],
  [CHALLENGE_PATH, { action: "challenge", bucket: "upload_challenge" }],
]);

// 额度照原函数：package_addition_add 5、stamp_vote 20、plan_submit 5、upload_challenge 30，每分钟。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["package_addition_add", 5],
  ["stamp_vote", 20],
  ["plan_submit", 5],
  ["upload_challenge", 30],
]);

// ---------------------------------------------------------------- 包新增上报
// 档位白名单：与 `package_additions_removal_check` 逐字一致。
const REMOVALS = new Set(["Recommended", "Advanced", "Expert", "Unsafe", "System"]);
// 与 `package_additions_pkg_check` 同一条正则（客户端 `PackageAddition.looksLikePackage` 也用它）。
const PACKAGE_PATTERN = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;
const MAX_PKG_LENGTH = 200;
const MAX_NAME_LENGTH = 80;
const MAX_NOTES_LENGTH = 400;
const NOTES_MIN_LENGTH = 4;
const MAX_DEVICE_LENGTH = 120;
const MAX_AUTHOR_LENGTH = 60;
const MAX_AUTHOR_ID_LENGTH = 60;
const MAX_ID_LENGTH = 20;

// 门槛照 `private.package_addition_needed()`（20261129235500 起 = 1）与 60% 认同率。
const ADDITION_NEEDED = 1;
const ADDITION_SHARE_NUMERATOR = 3;
const ADDITION_SHARE_DENOMINATOR = 5;
const ADDITION_SHARE_VALUE = 0.6;

// ---------------------------------------------------------------- 印章
// 六个两字章：与客户端 `Stamps.TITLES`、`.github/sql/package_stamps.sql` 的 CHECK 三处一致。
const STAMP_TITLES = ["毒瘤", "病毒", "远控", "木马", "广告", "弹窗"];
const STAMP_TITLE_SET = new Set(STAMP_TITLES);
// 门槛照 `private.stamp_settle`：12 票 + 占全部章票 55%。55% = 11/20，用整数比，不用浮点。
const STAMP_NEEDED = 12;
const STAMP_SHARE_NUMERATOR = 11;
const STAMP_SHARE_DENOMINATOR = 20;
const STAMP_SHARE_VALUE = 0.55;
const MAX_VOTER_NAME_LENGTH = 40;

// ---------------------------------------------------------------- 方案
const MAX_PLAN_TITLE_LENGTH = 120;
const MAX_PLAN_NOTE_LENGTH = 2000;
const MAX_PLAN_PACKAGES = 200;
const MAX_PACKAGE_NAME_LENGTH = 200;
const MAX_BRAND_LENGTH = 60;
const MAX_MODEL_LENGTH = 80;
const MAX_MARKET_NAME_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;
const MAX_ROM_LENGTH = 60;
const MAX_ROM_BUILD_LENGTH = 60;
const MAX_REPORTER_LENGTH = 120;
const MAX_IP_LENGTH = 60;
// 原函数的时钟窗口：不能晚于「现在 + 2 分钟」，不能早于「30 天前」。
const REBOOT_FUTURE_MS = 2 * 60 * 1000;
const REBOOT_MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000;
// 挑战：5 分钟可用（原函数的 `issued_at > now() - interval '5 minutes'`），30 分钟前的行顺手清掉。
const CHALLENGE_TTL_SECONDS = 300;
const CHALLENGE_PURGE_SECONDS = 30 * 60;
const NONCE_HEX_LENGTH = 64;

const MAX_BODY_BYTES = 16 * 1024;
const ID_ATTEMPTS = 3;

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

// 上游档案在 0006 的投影里；投影里有的不归我们改（含已 published 的）。
const ADDITION_SNAPSHOT_SQL = `
  SELECT id, pkg, name, removal, notes, author, applied, published, agrees, disagrees
    FROM package_additions_snapshot WHERE pkg = ?
`;
const ADDITION_LOCAL_SQL = `
  SELECT id, pkg, name, removal, notes, device, author, author_id, applied, published
    FROM package_additions WHERE pkg = ?
`;
const ADDITION_LOCAL_BY_ID_SQL = `
  SELECT id, pkg, name, removal, notes, device, author, author_id, applied, published
    FROM package_additions WHERE id = ?
`;
const ADDITION_INSERT_SQL = `
  INSERT INTO package_additions (
    id, pkg, name, removal, notes, device, author, author_id, applied, published, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?)
`;
// 与 `package_addition_add` 的 UPDATE 同一个语义：署名与身份只在新值非空时覆盖。
const ADDITION_UPDATE_SQL = `
  UPDATE package_additions SET
    name = ?, removal = ?, notes = ?, device = ?,
    author = CASE WHEN ? <> '' THEN ? ELSE author END,
    author_id = CASE WHEN ? <> '' THEN ? ELSE author_id END,
    updated_at = ?
   WHERE id = ?
`;
const ADDITION_SETTLE_SQL = `
  UPDATE package_additions
     SET applied = 1, applied_at = coalesce(applied_at, ?), updated_at = ?
   WHERE pkg = ? AND applied = 0
`;
// 提交人顺手一票认同（原函数的 `insert ... on conflict do update set agree = true`）。
const ADDITION_SELF_VOTE_SQL = `
  INSERT INTO package_addition_votes (addition_id, voter, agree, created_at)
  VALUES (?, ?, 1, ?)
  ON CONFLICT(addition_id, voter) DO UPDATE SET agree = 1
`;
const ADDITION_VOTE_COUNTS_SQL = `
  SELECT sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END) AS agrees,
         sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END) AS disagrees
    FROM package_addition_votes WHERE addition_id = ?
`;
const ADDITION_MINE_SQL = `SELECT agree FROM package_addition_votes WHERE addition_id = ? AND voter = ?`;

// 印章：主键 (pkg, voter) 就是幂等点，改票是覆盖那一行（原函数连 created_at 一起刷）。
const STAMP_UPSERT_SQL = `
  INSERT INTO package_stamp_votes (pkg, title, voter, voter_name, created_at, updated_at)
  VALUES (?, ?, ?, ?, ?, ?)
  ON CONFLICT(pkg, voter) DO UPDATE SET
    title = excluded.title,
    voter_name = excluded.voter_name,
    created_at = excluded.created_at,
    updated_at = excluded.updated_at
`;
const STAMP_COUNTS_SQL = `
  SELECT title, count(*) AS votes FROM package_stamp_votes WHERE pkg = ? GROUP BY title
`;
const STAMP_MINE_SQL = `SELECT title FROM package_stamp_votes WHERE pkg = ? AND voter = ?`;
const STAMP_APPLIED_SQL = `SELECT title, votes FROM package_stamps WHERE pkg = ?`;
const STAMP_SETTLE_SQL = `
  INSERT INTO package_stamps (pkg, title, votes, applied_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(pkg) DO UPDATE SET
    title = excluded.title, votes = excluded.votes, applied_at = excluded.applied_at
`;

// 上传挑战（`private.upload_nonce`）。
const NONCE_PURGE_SQL = `DELETE FROM upload_nonce WHERE issued_at < ?`;
const NONCE_INSERT_SQL = `
  INSERT INTO upload_nonce (nonce, kind, ip, issued_at) VALUES (?, 'plan_submit', ?, ?)
`;
// 「本 IP 签发、5 分钟内、还没用过」——四个条件缺一条就 changes = 0，等价于原函数的 `not found`。
const NONCE_CONSUME_SQL = `
  UPDATE upload_nonce SET used_at = ?
   WHERE nonce = ? AND kind = 'plan_submit' AND used_at IS NULL AND issued_at > ? AND ip = ?
`;

const PLAN_OWNER_SQL = `SELECT owner FROM plans WHERE id = ?`;
const PLAN_INSERT_SQL = `
  INSERT INTO plans (
    id, brand, model, market_name, codename, rom, rom_version, rom_build, sdk, title, note,
    packages_json, reboot_verified, rebooted_at, reporter, owner, is_test, proof_level, submit_ip,
    created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?)
`;
// 更新自己已有的方案：null 表示这次没带这一格，保留旧值（原函数的 coalesce）。
const PLAN_UPDATE_SQL = `
  UPDATE plans SET
    brand = coalesce(?, brand),
    model = coalesce(?, model),
    market_name = coalesce(?, market_name),
    codename = coalesce(?, codename),
    rom = coalesce(?, rom),
    rom_version = coalesce(?, rom_version),
    rom_build = coalesce(?, rom_build),
    sdk = coalesce(?, sdk),
    title = coalesce(?, title),
    note = coalesce(?, note),
    packages_json = ?,
    reboot_verified = 1,
    rebooted_at = ?,
    reporter = coalesce(?, reporter),
    is_test = coalesce(?, is_test),
    proof_level = ?,
    submit_ip = ?,
    updated_at = ?
  WHERE id = ? AND owner = ?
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

/**
 * 字面量回包：`plan_submit` 回 bigint，包新增 / 印章在「入参不成立」时回 JSON `null`
 * （原函数就是安静返回 null，客户端据此说"后端没接受"）。包成对象客户端就读不出来了。
 */
function literalReply(literal, status = 200) {
  // 一律先转成字符串再当 body：WebIDL 会把 Number 隐式转换，但那属于实现细节 —— 万一运行时改成
  // 拒绝非字符串 body，`plan-submits` 那种「回裸 bigint」就会 500，而客户端会把它当成「边缘没答」
  // 整条回退去 Supabase，同一份方案就被写了两次。
  return new Response(typeof literal === "string" ? literal : String(literal), {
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

/** 与 comment-write.js / vote-write.js 同一个格式：UTC 六位微秒。 */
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

/** 数字 id 同时接受 JSON 数字与十进制字符串；不合法返回 null。 */
function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value) && value.length <= MAX_ID_LENGTH) return value;
  return null;
}

/** 非负整数（rom_version / sdk）；不合法返回 null。 */
function parseCount(value) {
  if (value === undefined || value === null) return 0;
  if (typeof value === "number" && Number.isSafeInteger(value) && value >= 0) return value;
  if (typeof value === "string" && /^[0-9]{1,9}$/.test(value)) return Number(value);
  return null;
}

/**
 * 三态布尔：`true` / `false` 之外还认 1 / 0 与 "true"/"false"（客户端 JSON 里两种都出现过）。
 * 没传返回 undefined，传了但读不懂返回 null（调用方转成 400）。
 */
function parseBool(value) {
  if (value === undefined || value === null) return undefined;
  if (typeof value === "boolean") return value;
  if (value === 1 || value === 0) return value === 1;
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    if (text === "true" || text === "1" || text === "yes") return true;
    if (text === "false" || text === "0" || text === "no") return false;
  }
  return null;
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 两条都记（而不是超了就提前返回），否则换身份继续刷时 IP 计数永远不会累加。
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

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

/**
 * 本地 id 用「毫秒 ×1000 + 三位随机数」：16 位十进制，客户端当 long 读得动，
 * 又远高于 Supabase bigserial 的当前量级，回灌时不会撞号（与 comment-write.js 同一做法）。
 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

/** 64 位小写 hex：与 PG 那两个去横线 uuid 拼起来的长度一致。 */
function newNonce() {
  const bytes = crypto.getRandomValues(new Uint8Array(NONCE_HEX_LENGTH / 2));
  return [...bytes].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * 客户端发的是 Supabase 的函数式参数名（`p_pkg` / `p_name` / `p_removal` / `p_notes` /
 * `p_title` / `p_plan` / `p_nonce` / `p_id`），这几条端点自己用短名。做一层别名映射，端点就能
 * 直接顶替那几个 RPC：客户端只改 URL，body 一个字不用动。
 *
 * `p_voter` / `p_author_id` / `p_token` 照旧允许出现，但**不采用**：身份只认请求头里的 token。
 */
const PARAM_ALIASES = {
  pkg: ["p_pkg", "packageName"],
  name: ["p_name"],
  removal: ["p_removal"],
  notes: ["p_notes"],
  device: ["p_device"],
  author: ["p_author"],
  authorId: ["p_author_id"],
  title: ["p_title"],
  plan: ["p_plan"],
  nonce: ["p_nonce"],
  planId: ["p_id"],
  kind: ["p_kind"],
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

function text(value, limit) {
  return String(value ?? "").trim().slice(0, limit);
}

/**
 * 包新增上报的入参。结构性问题（字段类型不对）返回 `{field}` → 400；
 * 内容不成立（包名不像包名、档位不在那五个里、名字空、说明太短）返回 `{rejected: true}`，
 * 照原函数回 JSON `null` —— 客户端那句「后端没接受这条」就是这么来的。
 */
function parseAdditionPayload(payload) {
  for (const key of ["pkg", "name", "removal", "notes"]) {
    if (typeof payload[key] !== "string") return { field: key };
  }
  for (const key of ["device", "author", "authorId"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }

  const pkg = text(payload.pkg, MAX_PKG_LENGTH);
  const name = text(payload.name, MAX_NAME_LENGTH);
  const removal = text(payload.removal, 20);
  const notes = text(payload.notes, MAX_NOTES_LENGTH);
  if (pkg === "" || !PACKAGE_PATTERN.test(pkg)) return { rejected: true };
  if (!REMOVALS.has(removal)) return { rejected: true };
  if (name === "") return { rejected: true };
  if (notes.length < NOTES_MIN_LENGTH) return { rejected: true };

  return {
    value: {
      pkg,
      name,
      removal,
      notes,
      device: text(payload.device, MAX_DEVICE_LENGTH),
      author: text(payload.author, MAX_AUTHOR_LENGTH),
      // 自报的 author_id 只在没有 token 身份时才用得上；这里走到这一步一定有身份。
      authorId: text(payload.authorId, MAX_AUTHOR_ID_LENGTH),
    },
  };
}

/** 印章票：`p_pkg` + `p_title`（+ 自报显示名 `p_name`）。 */
function parseStampPayload(payload) {
  if (typeof payload.pkg !== "string") return { field: "pkg" };
  if (typeof payload.title !== "string") return { field: "title" };
  if (payload.name !== undefined && payload.name !== null && typeof payload.name !== "string") {
    return { field: "name" };
  }

  const pkg = text(payload.pkg, MAX_PKG_LENGTH);
  if (pkg === "") return { rejected: true };
  // 原函数：`p_title is null or p_title not in (…)` → 安静回 null。
  if (!STAMP_TITLE_SET.has(payload.title)) return { rejected: true };

  return {
    value: {
      pkg,
      title: payload.title,
      name: text(payload.name, MAX_VOTER_NAME_LENGTH),
    },
  };
}

/**
 * 方案的入参：客户端把整份 plan 塞在 `p_plan` 里，外面还有 `p_token` / `p_nonce` / `p_id`。
 * 校验逐条照 `plan_submit`：reboot_verified 必须 true、rebooted_at 在窗口内、
 * 包列表 1–200 条。
 */
function parsePlanPayload(payload, now) {
  const plan = payload.plan;
  if (plan === null || typeof plan !== "object" || Array.isArray(plan)) return { field: "plan" };

  if (parseBool(plan.reboot_verified) !== true) return { field: "reboot_verified" };

  const bootRaw = plan.rebooted_at;
  if (typeof bootRaw !== "string" || bootRaw.trim() === "") return { field: "rebooted_at" };
  const bootMs = Date.parse(bootRaw);
  if (!Number.isFinite(bootMs)) return { field: "rebooted_at" };
  if (bootMs > now + REBOOT_FUTURE_MS) return { field: "rebooted_at" };
  if (bootMs < now - REBOOT_MAX_AGE_MS) return { field: "rebooted_at" };

  if (!Array.isArray(plan.packages)) return { field: "packages" };
  const packages = plan.packages
    .filter((entry) => typeof entry === "string")
    .map((entry) => entry.trim().slice(0, MAX_PACKAGE_NAME_LENGTH))
    .filter((entry) => entry.length > 0);
  if (packages.length === 0 || packages.length > MAX_PLAN_PACKAGES) return { field: "packages" };

  const romVersion = parseCount(plan.rom_version);
  if (romVersion === null) return { field: "rom_version" };
  const sdk = parseCount(plan.sdk);
  if (sdk === null) return { field: "sdk" };
  const isTest = parseBool(plan.test);
  if (isTest === null) return { field: "test" };

  let planId = null;
  if (payload.planId !== undefined && payload.planId !== null && payload.planId !== 0) {
    planId = parseId(payload.planId);
    if (!planId) return { field: "planId" };
  }

  if (payload.nonce !== undefined && payload.nonce !== null && typeof payload.nonce !== "string") {
    return { field: "nonce" };
  }

  // 没带的字段留 null：更新那条路靠 SQL 的 coalesce 保留旧值（原函数也是 coalesce），
  // 插入那条路在 submitPlan 里补默认值（'unknown' / 'Untitled' / 0）。
  const optional = (value, limit) => (typeof value === "string" ? value.trim().slice(0, limit) : null);

  return {
    value: {
      brand: optional(plan.brand, MAX_BRAND_LENGTH),
      model: optional(plan.model, MAX_MODEL_LENGTH),
      rom: optional(plan.rom, MAX_ROM_LENGTH),
      marketName: optional(plan.market_name, MAX_MARKET_NAME_LENGTH),
      codename: optional(plan.codename, MAX_CODENAME_LENGTH),
      romBuild: optional(plan.rom_build, MAX_ROM_BUILD_LENGTH),
      title: optional(plan.title, MAX_PLAN_TITLE_LENGTH),
      note: optional(plan.note, MAX_PLAN_NOTE_LENGTH),
      reporter: optional(plan.reporter, MAX_REPORTER_LENGTH),
      romVersion: plan.rom_version === undefined || plan.rom_version === null ? null : romVersion,
      sdk: plan.sdk === undefined || plan.sdk === null ? null : sdk,
      isTest: isTest === undefined ? null : isTest,
      packages,
      bootAt: canonicalUtc(bootMs),
      planId,
      nonce: typeof payload.nonce === "string" ? payload.nonce.trim() : "",
    },
  };
}

// ---------------------------------------------------------------- 包新增上报

/**
 * 回「这个包现在的档案」：与 `package_addition_get` 同形（14 个键）。
 * 票数 = 投影里的基线合计 + 本机 0013 票表里这一条的行数。
 */
async function additionState(env, record, identity, baseline) {
  const id = String(record.id);
  let local = null;
  try {
    local = await env.DB.prepare(ADDITION_VOTE_COUNTS_SQL).bind(id).first();
  } catch {
    local = null;
  }
  let mine = null;
  try {
    const row = await env.DB.prepare(ADDITION_MINE_SQL).bind(id, identity.userId).first();
    if (row) mine = Number(row.agree) === 1;
  } catch {
    mine = null;
  }

  const agrees = Number(baseline?.agrees ?? 0) + Number(local?.agrees ?? 0);
  const disagrees = Number(baseline?.disagrees ?? 0) + Number(local?.disagrees ?? 0);
  const shareOk = agrees * ADDITION_SHARE_DENOMINATOR >= Math.max(agrees + disagrees, 1) * ADDITION_SHARE_NUMERATOR;

  return {
    id,
    pkg: String(record.pkg ?? ""),
    name: String(record.name ?? ""),
    removal: String(record.removal ?? ""),
    notes: String(record.notes ?? ""),
    author: String(record.author ?? ""),
    // 投影（0006）不投 device：上游来的那一行这一格只能空着。
    device: String(record.device ?? ""),
    applied: Boolean(Number(record.applied ?? 0)) || (agrees >= ADDITION_NEEDED && shareOk),
    published: Boolean(Number(record.published ?? 0)),
    agrees,
    disagrees,
    mine,
    needed: ADDITION_NEEDED,
    share: ADDITION_SHARE_VALUE,
  };
}

/**
 * 上报（或改写）一个总库里没有的包：提交即通过（needed = 1），提交人顺手一票认同。
 *
 * 上游档案（`package_additions_snapshot` 里有这个 pkg）不归我们改，直接把现状答回去 ——
 * 原函数在 `existing.published` 时也是这个分支，只是它还允许改写未 published 的上游行；
 * 投影是只读的，这里改写不了，落实差异写进 session-tasks 档案。
 */
async function addAddition(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);

  let snapshot = null;
  try {
    snapshot = await env.DB.prepare(ADDITION_SNAPSHOT_SQL).bind(parsed.pkg).first();
  } catch {
    snapshot = null;
  }
  if (snapshot) return reply(await additionState(env, snapshot, identity, snapshot), 200);

  let record = await env.DB.prepare(ADDITION_LOCAL_SQL).bind(parsed.pkg).first();
  // 本地行永远不会 published；留着这一支是为了将来回灌时语义不变。
  if (record && Number(record.published) === 1) {
    return reply(await additionState(env, record, identity, null), 200);
  }

  if (record) {
    await env.DB.prepare(ADDITION_UPDATE_SQL).bind(
      parsed.name, parsed.removal, parsed.notes, parsed.device,
      parsed.author, parsed.author,
      identity.userId, identity.userId,
      stamp, String(record.id),
    ).run();
  } else {
    let inserted = false;
    for (let attempt = 0; attempt < ID_ATTEMPTS && !inserted; attempt += 1) {
      const id = newLocalId(now);
      try {
        await env.DB.prepare(ADDITION_INSERT_SQL).bind(
          id, parsed.pkg, parsed.name, parsed.removal, parsed.notes, parsed.device,
          parsed.author, identity.userId, stamp, stamp,
        ).run();
        inserted = true;
      } catch {
        // id 撞了或 pkg 被另一请求抢先插进去：重新读一次，交给下面那段改写。
      }
    }
    record = await env.DB.prepare(ADDITION_LOCAL_SQL).bind(parsed.pkg).first();
    if (!record) return reply({ error: "write_failed" }, 503);
    if (!inserted) {
      await env.DB.prepare(ADDITION_UPDATE_SQL).bind(
        parsed.name, parsed.removal, parsed.notes, parsed.device,
        parsed.author, parsed.author,
        identity.userId, identity.userId,
        stamp, String(record.id),
      ).run();
    }
  }

  // 改写之后重读：答复要用库里那一份（改写路径手上的 record 是写之前读的）。
  const refreshed = await env.DB.prepare(ADDITION_LOCAL_BY_ID_SQL).bind(String(record.id)).first();
  if (refreshed) record = refreshed;

  // 提交人自投一票认同（原函数 `if author_id_text <> ''` 那一段）。
  await env.DB.prepare(ADDITION_SELF_VOTE_SQL).bind(String(record.id), identity.userId, stamp).run();

  const state = await additionState(env, record, identity, null);
  // 结算：原函数每次写完都调 `private.package_addition_settle`，这里等价地落 applied。
  if (state.agrees >= ADDITION_NEEDED
      && state.agrees * ADDITION_SHARE_DENOMINATOR >= Math.max(state.agrees + state.disagrees, 1) * ADDITION_SHARE_NUMERATOR
      && Number(record.applied) !== 1) {
    try {
      await env.DB.prepare(ADDITION_SETTLE_SQL).bind(stamp, stamp, parsed.pkg).run();
      const settled = await env.DB.prepare(ADDITION_LOCAL_BY_ID_SQL).bind(String(record.id)).first();
      if (settled) return reply(await additionState(env, settled, identity, null), 200);
    } catch {
      // 结算写不进去就当还没通过：票已经落库，下一次上报会重跑这一步。
    }
  }
  return reply(state, 200);
}

// ---------------------------------------------------------------- 印章

/**
 * 某个包每枚章的票数（`private.stamp_counts` 的本地版）：六个词固定顺序，没票的也带一行 0。
 * 约定：D1/SQLite 只能按 `count(*)` 出数，比例与「谁最多」都在 JS 里算。
 */
function stampCounts(rows) {
  const counts = new Map(STAMP_TITLES.map((title) => [title, 0]));
  for (const row of rows ?? []) {
    const title = String(row.title);
    if (!counts.has(title)) continue;
    counts.set(title, counts.get(title) + Number(row.votes ?? 0));
  }
  return counts;
}

/**
 * 票最多的那一枚（`order by c.n desc, c.title limit 1`）：平票取标题码位小的一个。
 *
 * 注意：PG 那句是**按数据库排序规则**取，中文标题的先后取决于线上 collation；D1 这边只能
 * 用码位比较。平票极少见（两枚章票数完全相等且都过 12 票），差异落在"先盖哪一枚"上，
 * 不影响门槛判定。
 */
function topStamp(counts) {
  let best = null;
  for (const [title, votes] of counts) {
    if (votes <= 0) continue;
    if (best === null || votes > best.votes || (votes === best.votes && title < best.title)) {
      best = { title, votes };
    }
  }
  return best;
}

async function writeStamp(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);
  await env.DB.prepare(STAMP_UPSERT_SQL).bind(
    parsed.pkg, parsed.title, identity.userId, parsed.name, stamp, stamp,
  ).run();

  const rows = await env.DB.prepare(STAMP_COUNTS_SQL).bind(parsed.pkg).all();
  const counts = stampCounts(rows?.results ?? []);
  let total = 0;
  for (const votes of counts.values()) total += votes;

  const top = topStamp(counts);
  if (top && total > 0
      && top.votes >= STAMP_NEEDED
      && top.votes * STAMP_SHARE_DENOMINATOR >= total * STAMP_SHARE_NUMERATOR) {
    try {
      await env.DB.prepare(STAMP_SETTLE_SQL).bind(parsed.pkg, top.title, top.votes, stamp).run();
    } catch {
      // 结算写不进去就当还没盖上：票已经落库，下一次盖章会重跑这一步。
    }
  }

  const appliedRow = await env.DB.prepare(STAMP_APPLIED_SQL).bind(parsed.pkg).first();
  const mineRow = await env.DB.prepare(STAMP_MINE_SQL).bind(parsed.pkg, identity.userId).first();

  // 答复形状照 `stamp_votes_for`：字段名不能改（客户端 `parseStamps` 按这些键读）。
  return reply({
    counts: STAMP_TITLES.map((title) => {
      const votes = counts.get(title) ?? 0;
      return {
        title,
        votes,
        // 原函数 `round(votes / total, 4)`；total = 0 时是 0。
        share: total === 0 ? 0 : Math.round((votes / total) * 10000) / 10000,
        mine: mineRow ? String(mineRow.title) === title : false,
      };
    }),
    applied: appliedRow ? String(appliedRow.title) : "",
    applied_votes: Number(appliedRow?.votes ?? 0),
    needed: STAMP_NEEDED,
    share: STAMP_SHARE_VALUE,
    share_needed: STAMP_SHARE_VALUE,
    total,
  }, 200);
}

// ---------------------------------------------------------------- 上传挑战

/** 签发一次性挑战：绑来源 IP、5 分钟可用、用一次即作废。返回 `{nonce, ttl}`。 */
async function issueChallenge(env, request, payload, now) {
  const kind = payload.kind === undefined || payload.kind === null ? "plan_submit" : payload.kind;
  // 原函数：`if coalesce(p_kind, '') <> 'plan_submit' then raise exception 'unknown challenge kind'`。
  if (kind !== "plan_submit") return invalid("kind");

  const issuedAt = canonicalUtc(now);
  const purgeBefore = canonicalUtc(now - CHALLENGE_PURGE_SECONDS * 1000);
  try {
    // 挑战表不留历史：过期的一律清掉，避免无界增长（原函数同一句）。
    await env.DB.prepare(NONCE_PURGE_SQL).bind(purgeBefore).run();
  } catch {
    // 清理失败不影响签发：多留几行旧 nonce 也不会有副作用。
  }

  const nonce = newNonce();
  await env.DB.prepare(NONCE_INSERT_SQL).bind(nonce, clientIp(request).slice(0, MAX_IP_LENGTH), issuedAt).run();
  return reply({ nonce, ttl: CHALLENGE_TTL_SECONDS }, 200);
}

// ---------------------------------------------------------------- 方案

/** 消费挑战：本 IP 签发、5 分钟内、还没用过。失败返回 false。 */
async function consumeChallenge(env, nonce, ip, now) {
  if (nonce === "") return true;
  if (nonce.length !== NONCE_HEX_LENGTH || !/^[0-9a-f]+$/.test(nonce)) return false;
  const notBefore = canonicalUtc(now - CHALLENGE_TTL_SECONDS * 1000);
  const result = await env.DB.prepare(NONCE_CONSUME_SQL)
    .bind(canonicalUtc(now), nonce, notBefore, ip.slice(0, MAX_IP_LENGTH))
    .run();
  return Number(result?.meta?.changes ?? 0) === 1;
}

/**
 * 上传一份方案（新建，或带 `p_id` 更新自己已有的那条）。
 *
 * 成功回 bigint（客户端 `jsonPrimitive.longOrNull`）；`p_id` 不是自己的 → 403，不存在 → 404。
 * 先烧挑战再写行：原函数两条语句在同一个事务里，D1 这边顺序执行，写失败就多重取一次挑战
 * （客户端每次提交本来就会重新取），方向是更严格。
 */
async function submitPlan(env, identity, parsed, request, now) {
  const ip = clientIp(request);
  const stamp = canonicalUtc(now);

  if (parsed.nonce !== "") {
    const ok = await consumeChallenge(env, parsed.nonce, ip, now);
    if (!ok) return invalid("nonce");
  }
  const proofLevel = parsed.nonce !== "" ? "challenge" : "self-reported";
  // 身份只认请求头 token，所以 owner 一定是它（原函数是 identity_of(token) ?? 自报 owner）。
  const owner = identity.userId;
  const reporter = parsed.reporter ?? owner;
  const packagesJson = JSON.stringify(parsed.packages);

  if (parsed.planId) {
    const row = await env.DB.prepare(PLAN_OWNER_SQL).bind(parsed.planId).first();
    if (!row) return reply({ error: "not_found" }, 404);
    if (String(row.owner) !== String(owner)) return reply({ error: "forbidden" }, 403);

    await env.DB.prepare(PLAN_UPDATE_SQL).bind(
      parsed.brand, parsed.model, parsed.marketName, parsed.codename, parsed.rom,
      parsed.romVersion, parsed.romBuild, parsed.sdk, parsed.title, parsed.note,
      packagesJson, parsed.bootAt, parsed.reporter,
      parsed.isTest === null ? null : (parsed.isTest ? 1 : 0),
      proofLevel, ip.slice(0, MAX_IP_LENGTH), stamp,
      parsed.planId, owner,
    ).run();
    return literalReply(parsed.planId);
  }

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(PLAN_INSERT_SQL).bind(
        id, parsed.brand ?? "unknown", parsed.model ?? "unknown",
        parsed.marketName ?? "", parsed.codename ?? "", parsed.rom ?? "unknown",
        parsed.romVersion ?? 0, parsed.romBuild ?? "", parsed.sdk ?? 0,
        parsed.title ?? "Untitled", parsed.note ?? "", packagesJson, parsed.bootAt,
        reporter, owner, parsed.isTest === true ? 1 : 0, proofLevel, ip.slice(0, MAX_IP_LENGTH),
        stamp, stamp,
      ).run();
      if (Number(result?.meta?.changes ?? 0) === 1) return literalReply(id);
    } catch {
      // id 撞了：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 四条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：`/api/v1/package-additions` 上的 GET/HEAD 会这样
 * （读请求继续交给快照读侧），未知路径也一样。
 */
export async function contentWrite(request, env) {
  const { pathname } = new URL(request.url);
  const route = ROUTES.get(pathname);
  if (!route) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  if (request.method !== "POST") return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });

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

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  try {
    if (await isBanned(env, identity.userId)) return reply({ error: "banned" }, 403);
  } catch {
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而全站写不进去。
  }

  const now = Date.now();
  let validated;
  if (route.action === "addition") validated = parseAdditionPayload(payload);
  else if (route.action === "stamp") validated = parseStampPayload(payload);
  else if (route.action === "plan") validated = parsePlanPayload(payload, now);
  else validated = { value: { kind: payload.kind } };
  if (validated.field) return invalid(validated.field);
  // 内容不成立：照原函数安静回 null（不是 4xx，客户端读的是正文）。
  if (validated.rejected) return literalReply("null");

  try {
    const retryAfter = await throttle(env, route.bucket, [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    if (route.action === "addition") return await addAddition(env, identity, validated.value, now);
    if (route.action === "stamp") return await writeStamp(env, identity, validated.value, now);
    if (route.action === "plan") return await submitPlan(env, identity, validated.value, request, now);
    return await issueChallenge(env, request, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
