// 用户产内容的三条写侧：包新增上报 / 印章票 / 上传方案。D1 是权威写入点。
//
// 背景与 comment-write.js / vote-write.js / post-write.js / levelfix-write.js 完全一样：Supabase
// 数据面整体 402（`exceed_egress_quota`），`package_addition_add` / `stamp_vote` / `plan_submit`
// 全写不进去。结构与那四份一致：按 `method + pathname` 分发，身份只认请求头 token
// （`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的
// `write_throttle`（principal + IP 双 key 各记一次）。identity.js 只 import，不改。
//
// 四条路由（GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/package-additions  ← `package_addition_add`（与快照读同路径，POST 归这里）
//   POST /api/v1/stamps             ← `stamp_vote`（同路径上 `readStamps` 接 GET/HEAD，见下）
//   POST /api/v1/plan-submits       ← `plan_submit`（新路径：`/api/v1/plans` 是快照读）
//   POST /api/v1/upload-challenge   ← `upload_challenge`（上面那条的前置，签发一次性挑战）
//
// 0025 追加的两条「改/删自己方案」：
//   POST /api/v1/plan-note          ← `plan_set_note`（只改说明，签名里是裸布尔）
//   DELETE /api/v1/plans            ← `plan_delete`（`/api/v1/plans` 同时是快照读，GET 归读侧）
//   POST /api/v1/plan-deletes       ← `plan_delete`（客户端今天只有 `CommunityRpc.post`，见 post-write.js）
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
const PLAN_NOTE_PATH = "/api/v1/plan-note";
const PLANS_PATH = "/api/v1/plans";
const PLAN_DELETES_PATH = "/api/v1/plan-deletes";

// 路径 → 动词 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
// `allow` 是 405 时回的 `Allow` 头：`/api/v1/plans` 同时是快照读路径，DELETE 归这里、GET 归读侧；
// `/api/v1/stamps` 同理 —— GET/HEAD 归本文件的 `readStamps`（`stamp_votes_for` 的 D1 版），
// 所以那一条的 `allow` 把 GET/HEAD 一起写上。
const ROUTES = new Map([
  [ADDITION_PATH, { allow: "POST", post: { action: "addition", bucket: "package_addition_add" } }],
  [STAMP_PATH, { allow: "GET, HEAD, POST", post: { action: "stamp", bucket: "stamp_vote" } }],
  [PLAN_PATH, { allow: "POST", post: { action: "plan", bucket: "plan_submit" } }],
  [CHALLENGE_PATH, { allow: "POST", post: { action: "challenge", bucket: "upload_challenge" } }],
  [PLAN_NOTE_PATH, { allow: "POST", post: { action: "planNote", bucket: "plan_set_note" } }],
  [PLANS_PATH, { allow: "GET, DELETE", delete: { action: "planDelete", bucket: "plan_delete" } }],
  [PLAN_DELETES_PATH, { allow: "POST", post: { action: "planDelete", bucket: "plan_delete" } }],
]);

// 额度照原函数：package_addition_add 5、stamp_vote 20、plan_submit 5、upload_challenge 30，每分钟。
// `plan_set_note` / `plan_delete` 原文没有 `throttle_write`（那两条是手工推的老函数），按「找不到就
// 20/min」的口径补上；两个桶分开记，改说明不该把删方案的额度用掉。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["package_addition_add", 5],
  ["stamp_vote", 20],
  ["plan_submit", 5],
  ["upload_challenge", 30],
  ["plan_set_note", 20],
  ["plan_delete", 20],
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
const STAMP_TITLES = ["毒瘤", "病毒", "远控", "遥测", "广告", "弹窗"];
const STAMP_TITLE_SET = new Set(STAMP_TITLES);
// 门槛照 `private.stamp_settle`：10 票 + 占全部章票 55%。55% = 11/20，用整数比，不用浮点。
const STAMP_NEEDED = 10;
const STAMP_SHARE_NUMERATOR = 11;
const STAMP_SHARE_DENOMINATOR = 20;
const STAMP_SHARE_VALUE = 0.55;
const MAX_VOTER_NAME_LENGTH = 40;

// ---------------------------------------------------------------- 方案
const MAX_PLAN_TITLE_LENGTH = 12;
const MIN_PLAN_NOTE_LENGTH = 21;
const MAX_PLAN_NOTE_LENGTH = 2000;
const PLAN_UPLOAD_COOLDOWN_MS = 12 * 60 * 60 * 1000;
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
// 0050：相对快照的净增量 = 当前方向票 − 基线方向票（导入的历史票带着 baseline_agree）。
const ADDITION_VOTE_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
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
  INSERT INTO package_stamps (pkg, title, votes, applied_at, manual) VALUES (?, ?, ?, ?, 0)
  ON CONFLICT(pkg) DO UPDATE SET
    title = excluded.title, votes = excluded.votes, applied_at = excluded.applied_at
  WHERE package_stamps.manual = 0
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
// 0077：新建方案取短号（单条 UPDATE ... RETURNING，D1 上原子）。
const PLAN_ID_NEXT_SQL = `UPDATE plan_id_seq SET next_value = next_value + 1 WHERE singleton = 1 RETURNING next_value - 1 AS id`;
// 0076：上传没带营销名时按零售编号补名（model 存小写，绑定前也转小写）。
const DEVICE_NAME_SQL = `SELECT market_name FROM device_names WHERE model = ? LIMIT 1`;
// 更新投影里的旧方案（只在 `plans_snapshot` 里有行）时：读并集视图的当前行，合并成覆盖写进
// `content_edits`，由 `plans_visible` 的 coalesce 盖回投影值。
const PLAN_VISIBLE_ROW_SQL = `
SELECT owner, title, note, brand, model, market_name, codename, rom, rom_version, rom_build,
       sdk, packages_json, rebooted_at, is_test
  FROM plans_visible WHERE id = ?`;
// 不带 `p_id` 一律新建：同一个机型、同一个系统版本下允许多套方案（用户可在上传时选更新哪条，
// 或者另存一条新的）。不再按同 build 自动合并，避免把用户新传的一套方案吞进旧行。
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
// 同一身份两次方案上传之间至少间隔 12 小时；表由 0136 迁移创建。
const PLAN_COOLDOWN_SQL = `SELECT last_upload_at FROM plan_upload_cooldowns WHERE owner = ?`;
const PLAN_COOLDOWN_UPSERT_SQL = `
  INSERT INTO plan_upload_cooldowns (owner, last_upload_at, updated_at)
  VALUES (?, ?, ?)
  ON CONFLICT(owner) DO UPDATE SET
    last_upload_at = excluded.last_upload_at,
    updated_at = excluded.updated_at
`;

// ---------------------------------------------------------------- 0025：改 / 删自己的方案
// 归属一律读并集视图（`plans_visible` 已经滤掉墓碑），这样「本机提交的新方案」与「投影里的老方案」
// 走同一段判断。本机行能直接改/删；投影那一支改不了也删不掉（整表覆盖），只能落覆盖表 + 墓碑。
const PLAN_VIEW_SQL = `SELECT v.owner AS owner, v.note AS note FROM plans_visible AS v WHERE v.id = ?`;
const PLAN_SET_NOTE_SQL = `UPDATE plans SET note = ? WHERE id = ? AND owner = ?`;
const PLAN_LOCAL_DELETE_SQL = `DELETE FROM plans WHERE id = ? AND owner = ?`;
// 删方案带走它的票与评论（原表是 FK cascade；D1 这边两张表没有外键）。
const PLAN_VOTES_PURGE_SQL = `DELETE FROM plan_votes WHERE plan_id = ?`;
const PLAN_COMMENTS_TOMBSTONE_SQL = `
  UPDATE comments SET deleted_at = ? WHERE kind = 'plan' AND target = ? AND deleted_at IS NULL
`;
const PLAN_TOMBSTONE_SQL = `
  INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at) VALUES ('plan', ?, ?, ?)
`;
const PLAN_NOTE_EDIT_SQL = `
  INSERT INTO content_edits (kind, id, payload_json, author_id, updated_at) VALUES ('plan', ?, ?, ?, ?)
  ON CONFLICT(kind, id) DO UPDATE SET
    payload_json = json_patch(content_edits.payload_json, excluded.payload_json),
    author_id = excluded.author_id,
    updated_at = excluded.updated_at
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
 * 越权：403，不是 404。客户端这一轮会把非 2xx 当「边缘没答」回落 Supabase，
 * 但那是这条路径设计上的降级方向（与 `plan-submits` 改别人的方案同一口径），不是丢信息。
 */
function forbidden(message) {
  return reply({ ok: false, error: message }, 403);
}

/** 基线读失败当空：视图缺一行不该让这次写 503（与 post-write.js 的 `baselineFirst` 同一口径）。 */
async function firstOrNull(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

/**
 * 本地 id 用「毫秒 ×1000 + 三位随机数」：16 位十进制，客户端当 long 读得动，
 * 又远高于 Supabase bigserial 的当前量级，回灌时不会撞号（与 comment-write.js 同一做法）。
 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

/**
 * 新建方案取号：优先 plan_id_seq 的顺序短号（0077）；序列表还没迁上来（旧库 / 测试替身）时回退
 * 16 位的 newLocalId，不让缺表把上传挂掉。
 */
async function nextPlanId(env, now) {
  try {
    const row = await env.DB.prepare(PLAN_ID_NEXT_SQL).first();
    const id = Number(row?.id);
    if (Number.isSafeInteger(id) && id > 0) return String(id);
  } catch {
    // 表还没迁上来：退回本机时间号。
  }
  return newLocalId(now);
}

/**
 * 方案上传没带营销名时，按零售编号查 device_names（0076）。
 * 查不到、空名或表还没迁上来 → null，调用方保留上传者的原值。
 */
async function lookupDeviceName(env, model) {
  const key = typeof model === "string" ? model.trim().toLowerCase() : "";
  if (key === "") return null;
  try {
    const row = await env.DB.prepare(DEVICE_NAME_SQL).bind(key).first();
    const name = typeof row?.market_name === "string" ? row.market_name.trim().slice(0, MAX_MARKET_NAME_LENGTH) : "";
    return name === "" ? null : name;
  } catch {
    return null;
  }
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
  // 0025：方案说明与归属。`p_owner` 只是自报号码（原文要和秘密一起对上），identity 只认请求头 token。
  note: ["p_note"],
  owner: ["p_owner"],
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
  const title = optional(plan.title, MAX_PLAN_TITLE_LENGTH + 1);
  if (title === null || title.length === 0 || title.length > MAX_PLAN_TITLE_LENGTH) {
    return { field: "title" };
  }
  const note = optional(plan.note, MAX_PLAN_NOTE_LENGTH + 1);
  if (note === null || note.length < MIN_PLAN_NOTE_LENGTH || note.length > MAX_PLAN_NOTE_LENGTH) {
    return { field: "note" };
  }

  return {
    value: {
      brand: optional(plan.brand, MAX_BRAND_LENGTH),
      model: optional(plan.model, MAX_MODEL_LENGTH),
      rom: optional(plan.rom, MAX_ROM_LENGTH),
      marketName: optional(plan.market_name, MAX_MARKET_NAME_LENGTH),
      codename: optional(plan.codename, MAX_CODENAME_LENGTH),
      romBuild: optional(plan.rom_build, MAX_ROM_BUILD_LENGTH),
      title,
      note,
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

/**
 * 改自己方案的说明：`p_id` + `p_note`（客户端同时带着 `p_owner` / `p_token`）。
 *
 * 原文只改 `note`、只截 2000 字；`p_owner` 与 `p_token` 两样必须同时对上 `canta_users` 那一行。
 * 这里秘密换成请求头 token（身份的唯一来源），`p_owner` 只作一致性核对：对不上就是别人的号码，
 * 按原文口径什么也不改。`p_token` 一律不读、不存、不回显。
 */
function parsePlanNotePayload(payload) {
  const planId = parseId(payload.planId);
  if (!planId) return { field: "planId" };
  if (payload.note !== undefined && payload.note !== null && typeof payload.note !== "string") {
    return { field: "note" };
  }
  if (payload.owner !== undefined && payload.owner !== null && typeof payload.owner !== "string") {
    return { field: "owner" };
  }
  return {
    value: {
      planId,
      owner: typeof payload.owner === "string" && payload.owner.trim() !== "" ? payload.owner.trim() : null,
      // 原文是 `left(coalesce(p_note,''), 2000)`：只截不 trim，空串也是合法值（清空说明）。
      note: String(payload.note ?? "").slice(0, MAX_PLAN_NOTE_LENGTH),
    },
  };
}

/** 删自己方案：只认 `p_id`（外加可选的自报 `p_owner`，作用同 [parsePlanNotePayload]）。 */
function parsePlanDeletePayload(payload) {
  const planId = parseId(payload.planId);
  if (!planId) return { field: "planId" };
  if (payload.owner !== undefined && payload.owner !== null && typeof payload.owner !== "string") {
    return { field: "owner" };
  }
  return {
    value: {
      planId,
      owner: typeof payload.owner === "string" && payload.owner.trim() !== "" ? payload.owner.trim() : null,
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
 * 用码位比较。平票极少见（两枚章票数完全相等且都过 10 票），差异落在"先盖哪一枚"上，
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

/**
 * `stamp_votes_for` 的答复形状。**写侧与读侧共用这一份**：字段名不能改（客户端
 * `LevelFixRepository.parseStamps` 按这些键读），两支各写一份迟早会走样。
 *
 *  * `counts`：六个词固定顺序，没票的也带一行 0，页面不必自己补空行；
 *  * `share`：`round(votes / total, 4)`（原文口径），`total = 0` 时是 0；
 *  * `mine`：这个身份投的是不是这一枚（匿名读一律 false，见 `readStamps`）；
 *  * `applied` / `applied_votes`：`package_stamps` 里已经盖上去的那一枚（没有就是空串 + 0）；
 *  * `needed` / `share` / `share_needed` / `total`：门槛与合计。
 */
function stampSummaryBody({ counts, total, appliedRow, mineRow }) {
  return {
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
  };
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
  return reply(stampSummaryBody({ counts, total, appliedRow, mineRow }), 200);
}

/**
 * `GET` / `HEAD /api/v1/stamps?package=…` —— `stamp_votes_for` 的 D1 版（印章票数读）。
 *
 * 返回 `null` = 「这条请求不归我」：别的路径、以及 POST（写侧 `stamp_vote` 走 `contentWrite`）。
 * 于是 pages 那个文件可以「先试读 → 再试写 → 都不接手就 405」。
 *
 * 答复与写侧**同一份** [stampSummaryBody]：客户端 `parseStamps` 读的键一个不少，所以读回来与写完
 * 回来是同一份 [StampSummary]，页面不用分两种情况。
 *
 * `mine` 需要身份：带 token 且认得出人时按 `package_stamp_votes.voter = <身份号>` 现算（与写侧
 * 同一个 voter 口径），**没带 token 一律 false** —— 不为了这一格把匿名读变成 401，匿名页面上票数
 * 本来也该看得见。认不出的 token 同样按匿名处理：读侧没有副作用，不必像写侧那样拒。
 *
 * `package` 是必填且必须是合法包名：不合法回 400，而不是「不过滤」—— 那会让调用方把六个章的全站票数
 * 读成这个包的。
 */
export async function readStamps(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== STAMP_PATH) return null;
  if (request.method !== "GET" && request.method !== "HEAD") return null;

  const pkg = (url.searchParams.get("package") ?? "").trim();
  if (pkg === "" || pkg.length > MAX_PACKAGE_NAME_LENGTH || !PACKAGE_PATTERN.test(pkg)) {
    return reply({ error: "invalid_query", field: "package" }, 400);
  }
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  let viewer = null;
  if (identityConfigured(env)) {
    try {
      const resolved = await resolveIdentity(request, env);
      if (resolved) viewer = String(resolved.userId);
    } catch {
      // 认人失败就是「匿名」：这一格 false，票数照常给。
      viewer = null;
    }
  }

  let rows;
  let appliedRow = null;
  let mineRow = null;
  try {
    rows = await env.DB.prepare(STAMP_COUNTS_SQL).bind(pkg).all();
    appliedRow = await env.DB.prepare(STAMP_APPLIED_SQL).bind(pkg).first();
    if (viewer !== null) {
      mineRow = await env.DB.prepare(STAMP_MINE_SQL).bind(pkg, viewer).first();
    }
  } catch {
    // 0014 还没应用 / 表读不出来：503 让客户端回落 RPC（那条 402，页面于是画「没人盖过」）。
    return reply({ error: "service_unavailable" }, 503);
  }

  const counts = stampCounts(rows?.results ?? []);
  let total = 0;
  for (const votes of counts.values()) total += votes;

  if (request.method === "HEAD") return reply(null, 200);
  return reply(stampSummaryBody({ counts, total, appliedRow, mineRow }), 200);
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

function planCooldownRemaining(lastUploadAt, now) {
  if (typeof lastUploadAt !== "string" || lastUploadAt.trim() === "") return 0;
  const last = Date.parse(lastUploadAt);
  if (!Number.isFinite(last)) return 0;
  const remaining = last + PLAN_UPLOAD_COOLDOWN_MS - now;
  return remaining > 0 ? Math.ceil(remaining / 1000) : 0;
}

async function checkPlanCooldown(env, owner, now) {
  try {
    const row = await env.DB.prepare(PLAN_COOLDOWN_SQL).bind(owner).first();
    return planCooldownRemaining(row?.last_upload_at, now);
  } catch {
    // 迁移还没落地或 D1 暂时读不到时，先放行这一次；迁移完成后冷却立即生效。
    return 0;
  }
}

async function recordPlanUpload(env, owner, now) {
  const stamp = canonicalUtc(now);
  try {
    await env.DB.prepare(PLAN_COOLDOWN_UPSERT_SQL).bind(owner, stamp, stamp).run();
  } catch {
    // 冷却表是防刷增强，不应让已经写成功的方案变成失败。
  }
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
  // 身份只认请求头 token，所以 owner 一定是它（原函数是 identity_of(token) ?? 自报 owner）。
  const owner = identity.userId;

  const cooldown = await checkPlanCooldown(env, owner, now);
  if (cooldown > 0) {
    return reply({ error: "plan_upload_cooldown", retryAfter: cooldown }, 429);
  }

  if (parsed.nonce !== "") {
    const ok = await consumeChallenge(env, parsed.nonce, ip, now);
    if (!ok) return invalid("nonce");
  }
  const proofLevel = parsed.nonce !== "" ? "challenge" : "self-reported";
  const reporter = parsed.reporter ?? owner;
  const packagesJson = JSON.stringify(parsed.packages);
  // 没带营销名（三星这类没有系统属性的机型）→ 按 model 查 device_names 补；查不到保留原值。
  const marketName = typeof parsed.marketName === "string" && parsed.marketName.trim() !== ""
    ? parsed.marketName
    : ((await lookupDeviceName(env, parsed.model)) ?? parsed.marketName);

  if (parsed.planId) {
    const row = await env.DB.prepare(PLAN_OWNER_SQL).bind(parsed.planId).first();
    if (row) {
      if (String(row.owner) !== String(owner)) return reply({ error: "forbidden" }, 403);
      await env.DB.prepare(PLAN_UPDATE_SQL).bind(
        parsed.brand, parsed.model, marketName, parsed.codename, parsed.rom,
        parsed.romVersion, parsed.romBuild, parsed.sdk, parsed.title, parsed.note,
        packagesJson, parsed.bootAt, parsed.reporter,
        parsed.isTest === null ? null : (parsed.isTest ? 1 : 0),
        proofLevel, ip.slice(0, MAX_IP_LENGTH), stamp,
        parsed.planId, owner,
      ).run();
      await recordPlanUpload(env, owner, now);
      return literalReply(parsed.planId);
    }

    // 本机 `plans` 没有这一行：可能是迁移前留在 `plans_snapshot` 里的老方案（桥接前提交的）。
    // 老方案删不得也搬不得（票数与评论在快照那边），改写成 `content_edits` 覆盖；视图会把
    // 覆盖值盖到投影行上，下一次读立刻能看到新内容，票数/评论不受影响。
    const visible = await env.DB.prepare(PLAN_VISIBLE_ROW_SQL).bind(parsed.planId).first();
    if (!visible) return reply({ error: "not_found" }, 404);
    if (String(visible.owner) !== String(owner)) return reply({ error: "forbidden" }, 403);

    const pick = (value, fallback) => (value === null || value === undefined ? fallback : value);
    const merged = {
      title: pick(parsed.title, visible.title),
      note: pick(parsed.note, visible.note),
      brand: pick(parsed.brand, visible.brand),
      model: pick(parsed.model, visible.model),
      market_name: pick(marketName, visible.market_name),
      codename: pick(parsed.codename, visible.codename),
      rom: pick(parsed.rom, visible.rom),
      rom_version: pick(parsed.romVersion, visible.rom_version),
      rom_build: pick(parsed.romBuild, visible.rom_build),
      sdk: pick(parsed.sdk, visible.sdk),
      packages_json: packagesJson,
      rebooted_at: parsed.bootAt,
      is_test: pick(parsed.isTest === null ? null : (parsed.isTest ? 1 : 0), visible.is_test),
      updated_at: stamp,
    };
    await env.DB.prepare(PLAN_NOTE_EDIT_SQL)
      .bind(parsed.planId, JSON.stringify(merged), owner, stamp)
      .run();
    await recordPlanUpload(env, owner, now);
    return literalReply(parsed.planId);
  }

  // 不带 `p_id` = 新建一条。同一个机型 / 系统版本可以有多套方案（上传时由用户选择新建还是更新）。
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = await nextPlanId(env, now);
    try {
      await env.DB.prepare(PLAN_INSERT_SQL).bind(
        id, parsed.brand ?? "unknown", parsed.model ?? "unknown",
        marketName ?? "", parsed.codename ?? "", parsed.rom ?? "unknown",
        parsed.romVersion ?? 0, parsed.romBuild ?? "", parsed.sdk ?? 0,
        parsed.title ?? "Untitled", parsed.note ?? "", packagesJson, parsed.bootAt,
        reporter, owner, parsed.isTest === true ? 1 : 0, proofLevel, ip.slice(0, MAX_IP_LENGTH),
        stamp, stamp,
      ).run();
      // 写入成功即可返回。不能用 meta.changes === 1 判定：plans 上的 AFTER INSERT
      // 触发器（plans_order_keys）会改变 changes 计数，旧判断会误以为没写进去而继续循环，
      // 同一份方案因此被插入三次（2026-12-28 0130 迁移上线后的线上故障）。
      await recordPlanUpload(env, owner, now);
      return literalReply(id);
    } catch {
      // id 撞了：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 改自己方案的说明：成功回**裸布尔** `true`（客户端 `jsonPrimitive.booleanOrNull`）。
 *
 * 只有 `note` 能动：标题、包列表、重启结论都是上传那一刻的事实，事后改等于换一份方案。
 * 本机提交的方案直接 UPDATE；投影里的老方案改不动（整表覆盖），新值放 `content_edits`，
 * 由 0025 的 `plans_visible` 用 coalesce 盖上去 —— 否则老方案的说明永远改不了。
 */
async function setPlanNote(env, identity, parsed, now) {
  // 原文是「号码 + 秘密都对上才算」：自报号码不是本人，就当越权（403，与删方案同一口径）。
  if (parsed.owner !== null && parsed.owner !== String(identity.userId)) return forbidden("只有作者本人能改");

  const updated = await env.DB.prepare(PLAN_SET_NOTE_SQL)
    .bind(parsed.note, parsed.planId, identity.userId)
    .run();
  if (Number(updated?.meta?.changes ?? 0) > 0) return literalReply("true");

  // 本机没有这一行：要么是投影里的老方案（作者还是本人），要么根本不存在/不是他的。
  const visible = await firstOrNull(env, PLAN_VIEW_SQL, [parsed.planId]);
  if (!visible) return literalReply("false");
  if (String(visible.owner ?? "") !== String(identity.userId)) return forbidden("只有作者本人能改");

  const updatedAt = canonicalUtc(now);
  await env.DB.prepare(PLAN_NOTE_EDIT_SQL)
    .bind(parsed.planId, JSON.stringify({ note: parsed.note }), identity.userId, updatedAt)
    .run();
  return literalReply("true");
}

/**
 * 删自己方案：成功回裸布尔 `true`。
 *
 * 本机行硬删（与原函数一致），票与方案评论跟着走（原表 FK cascade）；投影里那一支删不掉，
 * 写一行墓碑，`plans_visible` 两支都按它过滤 —— 这是「删完读不回」的实现。
 */
async function deletePlan(env, identity, parsed, now) {
  if (parsed.owner !== null && parsed.owner !== String(identity.userId)) return forbidden("只有作者本人能删");

  const visible = await firstOrNull(env, PLAN_VIEW_SQL, [parsed.planId]);
  if (!visible) return literalReply("false");
  if (String(visible.owner ?? "") !== String(identity.userId)) return forbidden("只有作者本人能删");

  const createdAt = canonicalUtc(now);
  await env.DB.prepare(PLAN_LOCAL_DELETE_SQL).bind(parsed.planId, identity.userId).run();
  await env.DB.prepare(PLAN_VOTES_PURGE_SQL).bind(parsed.planId).run();
  await env.DB.prepare(PLAN_COMMENTS_TOMBSTONE_SQL).bind(createdAt, parsed.planId).run();
  await env.DB.prepare(PLAN_TOMBSTONE_SQL).bind(parsed.planId, identity.userId, createdAt).run();
  return literalReply("true");
}

/**
 * 写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：GET/HEAD（读请求继续交给快照读侧）、未知路径。
 */
export async function contentWrite(request, env) {
  const { pathname } = new URL(request.url);
  const entry = ROUTES.get(pathname);
  if (!entry) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  const route = entry[request.method.toLowerCase()];
  if (!route) return reply({ error: "method_not_allowed" }, 405, { Allow: entry.allow });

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
  else if (route.action === "planNote") validated = parsePlanNotePayload(payload);
  else if (route.action === "planDelete") validated = parsePlanDeletePayload(payload);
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
    if (route.action === "planNote") return await setPlanNote(env, identity, validated.value, now);
    if (route.action === "planDelete") return await deletePlan(env, identity, validated.value, now);
    return await issueChallenge(env, request, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
