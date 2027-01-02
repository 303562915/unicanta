// 投票写侧：D1 是权威写入点（Supabase 数据面整体 402，`plan_vote` / `package_vote_choice` /
// `description_fix_vote` / `recommend_suggestion_vote` 全都写不进）。
//
// 结构与 comment-write.js 一样：按 `method + pathname` 分发，身份只认请求头里的 token
// （`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的
// `write_throttle`（principal + IP 双 key 各记一次）。identity.js 只 import，不改。
//
// 四条路由（都是 POST；GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/plan-votes             ← `plan_vote` / `plan_unvote`
//   POST /api/v1/package-votes          ← `package_vote_choice`（yes / no / unknown）
//   POST /api/v1/description-fixes/vote ← `description_fix_vote`
//   POST /api/v1/recommendations/vote   ← `recommend_suggestion_vote`
//
// 票数 = 0002/0003 快照里的基线 + 本机（0010）的票。为什么不是纯本地：快照只有合计，历史票
// 拆不回逐个人（见 0010 的表头注释）。

import { identityConfigured, resolveIdentity } from "./identity.js";
import { settleDescriptionFixes, settleRecommendations } from "./submit-write.js";

const PLAN_PATH = "/api/v1/plan-votes";
const PACKAGE_PATH = "/api/v1/package-votes";
const DESCRIPTION_VOTE_PATH = "/api/v1/description-fixes/vote";
const RECOMMEND_VOTE_PATH = "/api/v1/recommendations/vote";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`，
// 端口和额度对得上，客户端不需要知道自己在被哪个桶计数。
const ROUTES = new Map([
  [PLAN_PATH, { action: "plan", bucket: "plan_vote" }],
  [PACKAGE_PATH, { action: "package", bucket: "package_vote" }],
  [DESCRIPTION_VOTE_PATH, { action: "description", bucket: "description_fix_vote" }],
  [RECOMMEND_VOTE_PATH, { action: "recommend", bucket: "recommend_suggestion_vote" }],
]);

// 额度照 Supabase 原函数：plan_vote / package_vote 30、description_fix_vote /
// recommend_suggestion_vote 20，每分钟。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["plan_vote", 30],
  ["package_vote", 30],
  ["description_fix_vote", 20],
  ["recommend_suggestion_vote", 20],
]);

// 与 Supabase 的 `left(p_pkg, 200)`、plan_votes 的 bigint id 同一个口径。
const MAX_TARGET_LENGTH = 200;
const MAX_ID_LENGTH = 20;
const MAX_BRAND_LENGTH = 60;
const MAX_MODEL_LENGTH = 80;
const MAX_CODENAME_LENGTH = 80;
const MAX_ROM_LENGTH = 60;
const MAX_BODY_BYTES = 8 * 1024;

// 推荐条目：至少 10 个认同票、且赞成率 ≥ 80%；描述修正：总票数至少 10 且认同率 ≥ 80%。
// 用整数比较，不用浮点，避免边界忽左忽右。
const RECOMMEND_NEEDED_VOTES = 10;
const DESCRIPTION_NEEDED_VOTES = 10;
const NEEDED_SHARE_NUMERATOR = 4;
const NEEDED_SHARE_DENOMINATOR = 5;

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

// 基线：0002/0003 的投影。读不出来就当 0（基线只影响显示的数，不该让一次投票 503）。
const PLAN_BASELINE_SQL = `SELECT votes FROM plans_snapshot WHERE id = ?`;
const PACKAGE_BASELINE_SQL = `
  SELECT yes_votes, no_votes, unknown_votes FROM package_votes_snapshot WHERE pkg = ?
`;
const FIX_BASELINE_SQL = `SELECT agrees, disagrees FROM description_fixes_snapshot WHERE id = ?`;
const RECOMMEND_BASELINE_SQL = `SELECT agrees, disagrees FROM recommendations_snapshot WHERE id = ?`;
// 0023 之后「推荐条目」和「描述修正」都能在边缘**提交**了，所以新条目的 id 只在本地表里、不在投影里。
// 只查投影的话，用户刚提交完给自己的条目投个票会拿到 `null`（「查不到」）—— 与 0014 那个缺包投票的洞同型。
const RECOMMEND_LOCAL_SQL = `SELECT id, url FROM recommend_suggestions WHERE id = ?`;
const FIX_LOCAL_SQL = `SELECT id, pkg FROM description_fixes WHERE id = ?`;

// 0050：取消不再删行 —— 旧逐人行带着 baseline_present 标记（它已经计入快照），删掉会让
// 「快照 − 基线」里的基线一起消失，计数减不掉。置 active = 0 保留标记，票数 = 快照 +
// sum(active − baseline_present)；重复投 / 重新投只是把 active 置回 1，不会多出第二票。
const PLAN_INSERT_SQL = `
  INSERT INTO plan_votes (plan_id, voter, created_at) VALUES (?, ?, ?)
  ON CONFLICT(plan_id, voter) DO UPDATE SET active = 1, created_at = excluded.created_at
`;
const PLAN_DELETE_SQL = `UPDATE plan_votes SET active = 0 WHERE plan_id = ? AND voter = ?`;
const PLAN_COUNT_SQL = `
  SELECT coalesce(sum(active - baseline_present), 0) AS votes FROM plan_votes WHERE plan_id = ?
`;

const PACKAGE_UPSERT_SQL = `
  INSERT INTO package_votes (pkg, voter, can_remove, brand, model, codename, rom, rom_version, sdk,
                             created_at, updated_at)
  VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(pkg, voter) DO UPDATE SET
    can_remove = excluded.can_remove,
    brand = excluded.brand,
    model = excluded.model,
    codename = excluded.codename,
    rom = excluded.rom,
    rom_version = excluded.rom_version,
    sdk = excluded.sdk,
    updated_at = excluded.updated_at
`;
// 三格合计共用一段 SELECT，作用域只差 WHERE：
//   _ALL    整张表（对应 all_yes / all_no / all_unknown）—— 返回「相对快照的净增量」，已减去
//           0050 的基线行；快照里历史票的合计已经在 baseline 里，不能再加一遍
//   _DEVICE 本机（model + rom + rom_version，对应 yes / no / unknown）—— 快照没有设备列，
//           所以这里是当前本机票表的原始计数（历史行带着设备列一起回灌，正好补回设备明细）
//   _SYSTEMS 本机机型内按系统版本分组（对应 systems）—— 同上，原始计数
const PACKAGE_COUNT_COLUMNS = `
  count(*) AS total,
  sum(CASE WHEN can_remove = 1 THEN 1 ELSE 0 END) AS yes_votes,
  sum(CASE WHEN can_remove = 0 THEN 1 ELSE 0 END) AS no_votes,
  sum(CASE WHEN can_remove IS NULL THEN 1 ELSE 0 END) AS unknown_votes
`;
const PACKAGE_DELTA_COLUMNS = `
  coalesce(sum(CASE WHEN can_remove = 1 THEN 1 ELSE 0 END), 0)
    - coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove = 1 THEN 1 ELSE 0 END), 0) AS yes_votes,
  coalesce(sum(CASE WHEN can_remove = 0 THEN 1 ELSE 0 END), 0)
    - coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove = 0 THEN 1 ELSE 0 END), 0) AS no_votes,
  coalesce(sum(CASE WHEN can_remove IS NULL THEN 1 ELSE 0 END), 0)
    - coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove IS NULL THEN 1 ELSE 0 END), 0) AS unknown_votes
`;
const PACKAGE_ALL_SQL = `SELECT ${PACKAGE_DELTA_COLUMNS} FROM package_votes WHERE pkg = ?`;
const PACKAGE_DEVICE_SQL = `
  SELECT ${PACKAGE_COUNT_COLUMNS} FROM package_votes
   WHERE pkg = ?
     AND (? = '' OR (lower(model) = lower(?) AND rom = ? AND rom_version = ?))
`;
const PACKAGE_SYSTEMS_SQL = `
  SELECT rom, rom_version,
         sum(CASE WHEN can_remove = 1 THEN 1 ELSE 0 END) AS yes_votes,
         sum(CASE WHEN can_remove = 0 THEN 1 ELSE 0 END) AS no_votes,
         sum(CASE WHEN can_remove IS NULL THEN 1 ELSE 0 END) AS unknown_votes
    FROM package_votes
   WHERE pkg = ?
     AND (? = '' OR (lower(model) = lower(?) AND (? = '' OR lower(codename) = lower(?))))
   GROUP BY rom, rom_version
`;

const FIX_UPSERT_SQL = `
  INSERT INTO description_fix_votes (fix_id, voter, agree, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(fix_id, voter) DO UPDATE SET agree = excluded.agree, created_at = excluded.created_at
`;
// 同样返回「相对快照的净增量」：当前方向票数减去基线方向票数（基线方向保存在 baseline_agree，
// 改票时 agree 被覆盖、baseline_agree 保留旧值，净增量正好是这次改票的影响）。
const FIX_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
    FROM description_fix_votes WHERE fix_id = ?
`;
const RECOMMEND_UPSERT_SQL = `
  INSERT INTO recommend_votes (suggestion_id, voter, agree, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(suggestion_id, voter) DO UPDATE SET agree = excluded.agree, created_at = excluded.created_at
`;
const RECOMMEND_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
    FROM recommend_votes WHERE suggestion_id = ?
`;

// `package_vote_counts` 里那套 rom → 系统名的映射（原样照抄，大小写敏感）。
const SYSTEM_LABELS = new Map([
  ["hyperos", "HyperOS"],
  ["miui", "MIUI"],
  ["oneui", "One UI"],
  ["coloros", "ColorOS"],
  ["realmeui", "realme UI"],
  ["originos", "OriginOS"],
  ["funtouch", "Funtouch OS"],
  ["magicos", "MagicOS"],
  ["emui", "EMUI"],
  ["oxygenos", "OxygenOS"],
  ["nothingos", "Nothing OS"],
]);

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
 * 成功的字面量回包：`plan_vote` / `plan_unvote` 回 bigint，`description_fix_vote` 找不到修正时
 * 回 JSON `null`。客户端读的是 `jsonPrimitive.longOrNull`，包成对象它就读不出来了。
 */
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
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-read.js / comment-write.js 同一个格式：UTC 六位微秒。 */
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

/** 基线读失败当 0：投影缺一行不该让这一票写不进去。 */
async function baselineFirst(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

/**
 * 客户端现在发的是 Supabase 的函数式参数名（`p_id` / `p_voter` / `p_pkg` / `p_choice` /
 * `p_agree` / `p_brand` …），而这几条端点自己用短名。做一层别名映射，端点就能直接顶替那几个
 * RPC：客户端只改 URL，body 一个字不用动。
 *
 * 只在短名缺席时才看长名，所以两种写法混发也不会打架。
 */
const PARAM_ALIASES = {
  id: ["p_id"],
  planId: ["p_plan_id", "plan_id"],
  pkg: ["p_pkg", "p_package", "packageName"],
  voter: ["p_voter"],
  choice: ["p_choice", "p_can_remove", "can_remove"],
  agree: ["p_agree"],
  unvote: ["p_unvote", "p_unvoted", "p_cancel"],
  brand: ["p_brand"],
  model: ["p_model"],
  codename: ["p_codename"],
  rom: ["p_rom"],
  romVersion: ["p_rom_version"],
  sdk: ["p_sdk"],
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

function parsePlanPayload(payload) {
  const raw = payload.id ?? payload.planId;
  const id = parseId(raw);
  if (!id) return { field: "id" };
  const unvote = parseBool(payload.unvote);
  if (unvote === null) return { field: "unvote" };
  return { value: { id, unvote: unvote === true } };
}

/**
 * 三态：yes / no / unknown。也接受布尔与 1/0（旧客户端调 `package_vote(…, p_can_remove, …)`，
 * 那个入口只会写 true/false），以及 0/1 字符串。
 */
function parseVerdict(value) {
  if (value === undefined || value === null) return { missing: true };
  if (typeof value === "boolean") return { value: value ? 1 : 0 };
  if (value === 1 || value === 0) return { value };
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    if (text === "yes" || text === "can_remove" || text === "true" || text === "1") return { value: 1 };
    if (text === "no" || text === "cannot_remove" || text === "false" || text === "0") return { value: 0 };
    if (text === "unknown" || text === "not_sure") return { value: null };
  }
  return { invalid: true };
}

function parsePackagePayload(payload) {
  if (typeof payload.pkg !== "string") return { field: "pkg" };
  const pkg = payload.pkg.trim();
  if (pkg.length === 0 || pkg.length > MAX_TARGET_LENGTH) return { field: "pkg" };

  const verdict = parseVerdict(payload.choice);
  if (verdict.missing) return { field: "choice" };
  if (verdict.invalid) return { field: "choice" };

  // 设备字段是自报的展示信息，不是身份：照 Supabase 的 left() 截断，不报错。
  const romVersion = parseCount(payload.romVersion);
  if (romVersion === null) return { field: "romVersion" };
  const sdk = parseCount(payload.sdk);
  if (sdk === null) return { field: "sdk" };

  return {
    value: {
      pkg,
      canRemove: verdict.value,
      brand: String(payload.brand ?? "").trim().slice(0, MAX_BRAND_LENGTH),
      model: String(payload.model ?? "").trim().slice(0, MAX_MODEL_LENGTH),
      codename: String(payload.codename ?? "").trim().slice(0, MAX_CODENAME_LENGTH),
      rom: String(payload.rom ?? "").trim().slice(0, MAX_ROM_LENGTH),
      romVersion,
      sdk,
    },
  };
}

/**
 * 描述修正票 / 推荐票同一套参数：`p_id` + `p_agree`。
 * `coalesce(p_agree, true)`：原函数没传就当赞成，这里照做（不自己收紧成必填）。
 */
function parseAgreePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  const agree = parseBool(payload.agree);
  if (agree === null) return { field: "agree" };
  return { value: { id, agree: agree !== false } };
}

/** 推荐条目：认同票达到门槛 + 80%认同率。 */
function settled(agrees, disagrees, neededVotes) {
  const total = Math.max(agrees + disagrees, 1);
  return agrees >= neededVotes && agrees * NEEDED_SHARE_DENOMINATOR >= total * NEEDED_SHARE_NUMERATOR;
}

/** 描述修正：总票数达到 10，且认同率至少 80%（8/10、16/20 通过）。 */
function descriptionSettled(agrees, disagrees) {
  const total = agrees + disagrees;
  return total >= DESCRIPTION_NEEDED_VOTES
    && agrees * NEEDED_SHARE_DENOMINATOR >= total * NEEDED_SHARE_NUMERATOR;
}

function systemLabel(rom, romVersion) {
  const base = SYSTEM_LABELS.get(String(rom ?? "")) ?? "Android";
  // 与 SQL 里的 case 一致：只有 rom 认得出来、且不是 android/空 时才拼版本号。
  const named = String(rom ?? "");
  return romVersion > 0 && named !== "" && named !== "android" ? `${base} ${romVersion}` : base;
}

/** `plan_vote` 的返回：票数（bigint）。取消走同一个桶、同一份计数。 */
async function writePlanVote(env, identity, parsed, now) {
  if (parsed.unvote) {
    await env.DB.prepare(PLAN_DELETE_SQL).bind(parsed.id, identity.userId).run();
  } else {
    // 主键 (plan_id, voter) 就是幂等的全部：第二次投同一票 changes=0，票数不会翻倍。
    await env.DB.prepare(PLAN_INSERT_SQL).bind(parsed.id, identity.userId, canonicalUtc(now)).run();
  }
  const local = await env.DB.prepare(PLAN_COUNT_SQL).bind(parsed.id).first();
  const baseline = await baselineFirst(env, PLAN_BASELINE_SQL, [parsed.id]);
  const votes = Number(baseline?.votes ?? 0) + Number(local?.votes ?? 0);
  return literalReply(String(votes));
}

/** `package_vote_counts` 的返回：设备作用域 + 全部机型 + 按系统版本的明细。 */
async function writePackageVote(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);
  await env.DB.prepare(PACKAGE_UPSERT_SQL).bind(
    parsed.pkg, identity.userId, parsed.canRemove, parsed.brand, parsed.model, parsed.codename,
    parsed.rom, parsed.romVersion, parsed.sdk, stamp, stamp,
  ).run();

  // 快照只有全机型合计，没有设备列；所以 yes/no/unknown 的基线只能是合计（本机那部分由本地票补）。
  const baseline = await baselineFirst(env, PACKAGE_BASELINE_SQL, [parsed.pkg]);
  const all = await env.DB.prepare(PACKAGE_ALL_SQL).bind(parsed.pkg).first();
  const device = await env.DB.prepare(PACKAGE_DEVICE_SQL)
    .bind(parsed.pkg, parsed.model, parsed.model, parsed.rom, parsed.romVersion).first();
  const systems = await env.DB.prepare(PACKAGE_SYSTEMS_SQL)
    .bind(parsed.pkg, parsed.model, parsed.model, parsed.codename, parsed.codename).all();

  const baseYes = Number(baseline?.yes_votes ?? 0);
  const baseNo = Number(baseline?.no_votes ?? 0);
  const baseUnknown = Number(baseline?.unknown_votes ?? 0);

  // 同一 label 的本地行要合并（不同 rom_version 会落到不同 label，但空 rom 会落到同一个 Android）。
  const bySystem = new Map();
  for (const row of systems?.results ?? []) {
    const label = systemLabel(row.rom, Number(row.rom_version ?? 0));
    const bucket = bySystem.get(label) ?? { yes: 0, no: 0, unknown: 0 };
    bucket.yes += Number(row.yes_votes ?? 0);
    bucket.no += Number(row.no_votes ?? 0);
    bucket.unknown += Number(row.unknown_votes ?? 0);
    bySystem.set(label, bucket);
  }
  const systemsJson = {};
  for (const [label, bucket] of bySystem) systemsJson[label] = bucket;

  return reply({
    yes: baseYes + Number(device?.yes_votes ?? 0),
    no: baseNo + Number(device?.no_votes ?? 0),
    all_yes: baseYes + Number(all?.yes_votes ?? 0),
    all_no: baseNo + Number(all?.no_votes ?? 0),
    unknown: baseUnknown + Number(device?.unknown_votes ?? 0),
    all_unknown: baseUnknown + Number(all?.unknown_votes ?? 0),
    systems: systemsJson,
  }, 200);
}

/**
 * 描述修正票：修正本身必须在投影里（`description_fixes_snapshot`），否则照原函数回 `null`。
 * 回包是 `{agrees, disagrees, applied}`——客户端 `DescriptionFixVote` 就按这三键解析。
 */
async function writeDescriptionFixVote(env, identity, parsed, now) {
  const fix = await env.DB.prepare(FIX_BASELINE_SQL).bind(parsed.id).first();
  const baselineAgrees = Number(fix?.agrees ?? 0);
  const baselineDisagrees = Number(fix?.disagrees ?? 0);
  // 本机新提的修正也会在这里投票；保留 pkg，票变动后重算 applied，免得列表一直卡在旧状态。
  let localFix = null;
  try {
    localFix = await env.DB.prepare(FIX_LOCAL_SQL).bind(parsed.id).first();
  } catch {
    localFix = null; // 0023 没应用：等价于查不到
  }
  if (!fix && !localFix) return literalReply("null");

  await env.DB.prepare(FIX_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.agree ? 1 : 0, canonicalUtc(now)).run();

  const local = await env.DB.prepare(FIX_COUNTS_SQL).bind(parsed.id).first();
  const agrees = baselineAgrees + Number(local?.agrees ?? 0);
  const disagrees = baselineDisagrees + Number(local?.disagrees ?? 0);
  let applied = descriptionSettled(agrees, disagrees);
  if (localFix?.pkg) {
    try {
      await settleDescriptionFixes(env, String(localFix.pkg));
      const settledRow = await env.DB.prepare("SELECT applied FROM description_fixes WHERE id = ?")
        .bind(parsed.id).first();
      applied = Number(settledRow?.applied ?? 0) === 1;
    } catch {
      // The vote and counts have already been written; a later write can retry settlement.
    }
  }
  return reply({ agrees, disagrees, applied }, 200);
}

/** 推荐条目票：与描述修正票同构，投影表是 `recommendations_snapshot`。 */
async function writeRecommendVote(env, identity, parsed, now) {
  const entry = await env.DB.prepare(RECOMMEND_BASELINE_SQL).bind(parsed.id).first();
  const baselineAgrees = Number(entry?.agrees ?? 0);
  const baselineDisagrees = Number(entry?.disagrees ?? 0);
  // 同 `writeDescriptionFixVote`：本机刚提交的条目只在本地表里；投影行也可能有同 id 的本地行，
  // 一并查出来，投完票后把本地 `recommend_suggestions.applied` 结算掉，D1 列表不必等桥接回来。
  let localEntry = null;
  try {
    localEntry = await env.DB.prepare(RECOMMEND_LOCAL_SQL).bind(parsed.id).first();
  } catch {
    localEntry = null;
  }
  if (!entry && !localEntry) return literalReply("null");

  await env.DB.prepare(RECOMMEND_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.agree ? 1 : 0, canonicalUtc(now)).run();

  const local = await env.DB.prepare(RECOMMEND_COUNTS_SQL).bind(parsed.id).first();
  const agrees = baselineAgrees + Number(local?.agrees ?? 0);
  const disagrees = baselineDisagrees + Number(local?.disagrees ?? 0);
  if (localEntry?.url) {
    await settleRecommendations(env, String(localEntry.url));
  }
  return reply({ agrees, disagrees, applied: settled(agrees, disagrees, RECOMMEND_NEEDED_VOTES) }, 200);
}

/**
 * 四条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这四个路径上的 GET/HEAD 会这样，好让 index.js 把读请求
 * （快照读侧）照旧交出去。
 */
export async function voteWrite(request, env) {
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
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而全站投不了票。
  }

  const validated = route.action === "plan"
    ? parsePlanPayload(payload)
    : route.action === "package"
      ? parsePackagePayload(payload)
      : parseAgreePayload(payload);
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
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
    if (route.action === "plan") return await writePlanVote(env, identity, validated.value, now);
    if (route.action === "package") return await writePackageVote(env, identity, validated.value, now);
    if (route.action === "description") return await writeDescriptionFixVote(env, identity, validated.value, now);
    return await writeRecommendVote(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
