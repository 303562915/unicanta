// 级别修正 + 包新增上报的写侧：D1 是权威写入点。
//
// 背景与 comment-write.js / vote-write.js 一样：Supabase 数据面整体 402（`exceed_egress_quota`），
// `level_fix_vote` / `level_fix_ballot_vote_v2` / `package_addition_vote` 都在那边，客户端点了没反应。
// 结构与那两个文件一致：按 `method + pathname` 分发，身份只认请求头 token
// （`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的
// `write_throttle`（principal + IP 双 key 各记一次）。identity.js 只 import，不改。
//
// 四条路由（都是 POST；GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/level-fixes        ← `level_fix_add`（提一条级别修正；与它同名的 GET 归快照读侧）
//   POST /api/v1/level-fixes/vote   ← `level_fix_vote`（按单条提案计票的老路径）
//   POST /api/v1/level-fix-ballots  ← `level_fix_ballot_vote_v2`（三维度选票，当前客户端走这条）
//   POST /api/v1/package-addition-votes ← `package_addition_vote`
//
// `POST /api/v1/level-fixes`（提一条级别修正 / `level_fix_add`）以前**故意没做**：那时
// `LevelFixRepository.propose()` 在仓库里没有任何调用点，做一条没人发的写入口只会多维护一份校验。
// 现在它接上了（应用详情页「级别有异议？」那一行），而且 Supabase 402 之后这条 RPC 写不进去 ——
// 用户能点的功能不能只剩一句「提交失败」，所以补上。口径逐条照原函数：
//   * 同一 (包, 身份) 已有一条悬空提案（未通过、未被顶掉）时**改写**它，不新建；
//   * 入参不成立（包名为空 / 档位不在那五个里）时照原函数回字面量 `null`；
//   * 限速桶 `level_fix_add`，5 次 / 60 秒（与 `private.throttle_write('level_fix_add', 5, 60)` 对得上）。
//
// 没搬的是原函数末尾那句 `private.level_fix_settle(pkg)`（按档位合并等价提案、够票就 applied）：
// 那条结算在边缘由三维度选票那一支的 `settleBallots` 负责，本机悬空提案的票数在
// `level_fixes_visible` / `writeFixVote` 里现算，`applied` 仍只有结算才会翻。
//
// 兜底：本文件只负责 POST。路径上的 GET 由 index.js 交给 snapshot-read.js（level-fix-ballots /
// level-fixes 都是已有投影），这里绝不接管读。

import { identityConfigured, resolveIdentity } from "./identity.js";

const ADD_PATH = "/api/v1/level-fixes";
const FIX_VOTE_PATH = "/api/v1/level-fixes/vote";
const BALLOT_PATH = "/api/v1/level-fix-ballots";
const ADDITION_VOTE_PATH = "/api/v1/package-addition-votes";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`，
// 端口和额度对得上，客户端不需要知道自己在被哪个桶计数。
const ROUTES = new Map([
  [ADD_PATH, { action: "add", bucket: "level_fix_add" }],
  [FIX_VOTE_PATH, { action: "fix", bucket: "level_fix_vote" }],
  [BALLOT_PATH, { action: "ballot", bucket: "level_fix_ballot" }],
  [ADDITION_VOTE_PATH, { action: "addition", bucket: "package_addition_vote" }],
]);

// 额度照原函数：level_fix_add 5、level_fix_vote 20、level_fix_ballot 30、package_addition_vote 20，每分钟。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["level_fix_add", 5],
  ["level_fix_vote", 20],
  ["level_fix_ballot", 30],
  ["package_addition_vote", 20],
]);

// 三维度各自的选项白名单。20261129120000 起三个维度都多一项 `unknown`
// （我了解过、但不表态）：它不进百分比分母、不参与结算、不下发。
const UNKNOWN = "unknown";
const LEVEL_CHOICES = new Set(["Recommended", "Advanced", "Expert", "Unsafe", UNKNOWN]);
const IMPACT_CHOICES = new Set(["breaks", "bootloop", UNKNOWN]);
const SYSTEM_CHOICES = new Set(["yes", "no", UNKNOWN]);
const DIMENSIONS = new Map([
  ["level", LEVEL_CHOICES],
  ["impact", IMPACT_CHOICES],
  ["system", SYSTEM_CHOICES],
]);

// 长度口径照原函数的 left()：pkg 200、note 300、显示名 40、署名 60。
const MAX_PKG_LENGTH = 200;
const MAX_NOTE_LENGTH = 300;
const MAX_NAME_LENGTH = 40;
const MAX_AUTHOR_LENGTH = 60;
const MAX_ID_LENGTH = 20;
const MAX_BODY_BYTES = 8 * 1024;
const ID_ATTEMPTS = 3;

// `level_fix_add` 收的档位是名单那五个词。**不含 `unknown`**：那只是三维度选票里的一句弃权，
// 不是一条提案（原函数的 `removal_text not in (…)` 里同样没有它）。
const REMOVAL_CHOICES = new Set(["Recommended", "Advanced", "Expert", "Unsafe", "System"]);

// 门槛照 `private.level_fix_needed` / `private.level_fix_share_needed`：30 票起，同包每通过一次
// +10；认同票要占本维度**已决**票（不含 unknown）的 70%。整数比较，不用 0.7 乘，避免浮点尾巴
// 让边界忽左忽右。
const NEEDED_BASE = 30;
const NEEDED_STEP = 10;
const SHARE_NUMERATOR = 7;
const SHARE_DENOMINATOR = 10;
// 原函数把这个数当 float 交给客户端（`'share', private.level_fix_share_needed()`）。
const SHARE_VALUE = 0.7;

// 包新增的门槛（20261129235500 起 1 票 = 提交人自己说了算）与 60% 认同率。
const ADDITION_NEEDED = 1;
const ADDITION_SHARE_NUMERATOR = 3;
const ADDITION_SHARE_DENOMINATOR = 5;
const ADDITION_SHARE_VALUE = 0.6;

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

// 提案的两种来源：0003 的快照投影（上游历史）与本机 0013 的权威行（三维度结算写出来的）。
// 两边都查，是因为结算会把通过的档位写成一条本地 applied 行，而历史提案只在投影里。
const SNAPSHOT_FIX_BY_ID_SQL = `
  SELECT id, pkg, removal, applied, agrees, disagrees FROM level_fixes_snapshot WHERE id = ?
`;
const LOCAL_FIX_BY_ID_SQL = `
  SELECT id, pkg, removal, applied FROM level_fixes WHERE id = ?
`;
const FIX_VOTE_UPSERT_SQL = `
  INSERT INTO level_fix_votes (fix_id, voter, agree, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(fix_id, voter) DO UPDATE SET agree = excluded.agree, created_at = excluded.created_at
`;
// 0050：票数 = 快照基线 + 当前票 − 基线票。导入的旧行带着 baseline_agree，改票只改 agree，
// 基线方向保留，净增量正好是这次改票的影响。
const FIX_VOTE_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
    FROM level_fix_votes WHERE fix_id = ?
`;

// 三维度选票：主键 (pkg, dimension, voter) 就是幂等点，改主意是覆盖那一行。
const BALLOT_UPSERT_SQL = `
  INSERT INTO level_fix_ballots (pkg, dimension, choice, voter, voter_name, note, created_at, updated_at)
  VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(pkg, dimension, voter) DO UPDATE SET
    choice = excluded.choice,
    voter_name = CASE WHEN excluded.voter_name <> '' THEN excluded.voter_name
                      ELSE level_fix_ballots.voter_name END,
    -- 改成「不知道」时把旧档位留下的依据一并清掉，否则结算会取到一条不属于任何档位的说明。
    note = CASE
             WHEN excluded.choice = 'unknown' THEN ''
             WHEN excluded.dimension = 'level' AND excluded.note <> '' THEN excluded.note
             ELSE level_fix_ballots.note
           END,
    updated_at = excluded.updated_at
`;
const BALLOT_LOCAL_COUNTS_SQL = `
  SELECT dimension, choice, count(*) AS votes FROM level_fix_ballots WHERE pkg = ? GROUP BY dimension, choice
`;
const BALLOT_SNAPSHOT_COUNTS_SQL = `
  SELECT dimension, choice, votes FROM level_fix_ballots_snapshot WHERE pkg = ?
`;
// 基线票：导入时已在快照里的那一档（baseline_choice）。改票后 baseline_choice 仍记旧档位，
// 于是旧档位要减 1、新档位加 1（新档位由 BALLOT_LOCAL_COUNTS_SQL 的当前票补上）。
const BALLOT_BASELINE_COUNTS_SQL = `
  SELECT dimension, baseline_choice AS choice, count(*) AS votes
    FROM level_fix_ballots
   WHERE pkg = ? AND baseline_choice IS NOT NULL
   GROUP BY dimension, baseline_choice
`;
const BALLOT_MINE_SQL = `SELECT dimension, choice FROM level_fix_ballots WHERE pkg = ? AND voter = ?`;
// 下发的依据：这一档最近一条非空备注；「不知道」那几行不算。
const BALLOT_NOTE_SQL = `
  SELECT note FROM level_fix_ballots
   WHERE pkg = ? AND dimension = 'level' AND choice <> 'unknown' AND note <> ''
   ORDER BY updated_at DESC LIMIT 1
`;

// 结算落到本机的 applied 行（对应 `private.level_fix_ballot_settle` 的三步）。
const LOCAL_FIX_UPDATE_APPLIED_SQL = `
  UPDATE level_fixes SET impact = ?, system_app = ?, updated_at = ?
   WHERE pkg = ? AND removal = ? AND applied = 1 AND superseded_at IS NULL
`;
const LOCAL_FIX_INSERT_SQL = `
  INSERT INTO level_fixes (
    id, pkg, removal, impact, system_app, note, author, author_id, applied, applied_at, superseded_at,
    created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, '', '', 1, ?, NULL, ?, ?)
`;
const LOCAL_FIX_SUPERSEDE_SQL = `
  UPDATE level_fixes SET superseded_at = coalesce(superseded_at, ?), updated_at = ?
   WHERE pkg = ? AND id <> ? AND superseded_at IS NULL
`;

const SNAPSHOT_APPLIED_COUNT_SQL = `
  SELECT count(*) AS applied FROM level_fixes_snapshot WHERE pkg = ? AND applied = 1
`;
const LOCAL_APPLIED_COUNT_SQL = `
  SELECT count(*) AS applied FROM level_fixes WHERE pkg = ? AND applied = 1
`;
const SNAPSHOT_FIX_APPLIED_SQL = `
  SELECT applied FROM level_fixes_snapshot WHERE pkg = ? AND applied = 1 LIMIT 1
`;
const LOCAL_FIX_APPLIED_SQL = `
  SELECT applied FROM level_fixes WHERE pkg = ? AND applied = 1 LIMIT 1
`;

// ---------------------------------------------------------------- 提一条级别修正（`level_fix_add`）
// 原函数的「同一 (包, 身份) 已有悬空提案就改写它」照抄：未通过（`applied = 0`）且没被顶掉
// （`superseded_at IS NULL`）的那一条，改档位与依据；没有再插一条新的。
const LOCAL_PENDING_FIX_SQL = `
  SELECT id FROM level_fixes
   WHERE pkg = ? AND author_id = ? AND applied = 0 AND superseded_at IS NULL
   ORDER BY created_at DESC LIMIT 1
`;
const LOCAL_FIX_REWRITE_SQL = `
  UPDATE level_fixes SET removal = ?, note = ?, updated_at = ? WHERE id = ?
`;
// `impact` / `system_app` 留 NULL：它们由三维度选票的结算填，提案本身不表态
// （「没判过」与「判过不是系统应用」是两件事，见 0003 的列注释）。
const LOCAL_FIX_PROPOSAL_INSERT_SQL = `
  INSERT INTO level_fixes (
    id, pkg, removal, impact, system_app, note, author, author_id, applied, applied_at, superseded_at,
    created_at, updated_at
  ) VALUES (?, ?, ?, NULL, NULL, ?, ?, ?, 0, NULL, NULL, ?, ?)
`;

// 包新增：档案本体只在 0006 的投影里（本轮不建本地档案表），投票记在 0013 的票表。
const ADDITION_SNAPSHOT_SQL = `
  SELECT id, pkg, name, removal, notes, author, applied, published, agrees, disagrees
    FROM package_additions_snapshot WHERE id = ?
`;
const ADDITION_LOCAL_SQL = `
  SELECT id, pkg, name, removal, notes, author, applied, published
    FROM package_additions WHERE id = ?
`;
const ADDITION_VOTE_UPSERT_SQL = `
  INSERT INTO package_addition_votes (addition_id, voter, agree, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(addition_id, voter) DO UPDATE SET agree = excluded.agree, created_at = excluded.created_at
`;
const ADDITION_VOTE_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
    FROM package_addition_votes WHERE addition_id = ?
`;
const ADDITION_MINE_SQL = `SELECT agree FROM package_addition_votes WHERE addition_id = ? AND voter = ?`;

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
 * 字面量回包：原函数在「提案 / 上报不存在」时回 JSON `null`，客户端读它判「后端没接受」。
 * 包成对象它就读不出来了。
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
// 同一毫秒内两个身份各提一条时，旧实现（now*1000 + 随机 0..999）会撞 id（实测 CI 偶发）。
// 保留 16 位十进制格式（客户端当 long 读），用进程内单调递增兜住同毫秒碰撞。
let lastLocalFixId = 0;
function newLocalFixId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  let id = now * 1000 + random;
  if (id <= lastLocalFixId) id = lastLocalFixId + 1;
  lastLocalFixId = id;
  return String(id);
}

/**
 * 客户端发的是 Supabase 的函数式参数名（`p_id` / `p_pkg` / `p_dimension` / `p_choice` / `p_note` /
 * `p_name` / `p_agree`），这几条端点自己用短名。做一层别名映射，端点就能直接顶替那几个 RPC：
 * 客户端只改 URL，body 一个字不用动。
 *
 * `p_voter` / `p_token` 也照旧允许出现，但**不采用**：身份只认请求头里的 token（见文件头）。
 */
const PARAM_ALIASES = {
  id: ["p_id", "fixId", "additionId"],
  pkg: ["p_pkg", "packageName"],
  removal: ["p_removal"],
  dimension: ["p_dimension"],
  choice: ["p_choice"],
  note: ["p_note"],
  name: ["p_name", "voterName"],
  author: ["p_author"],
  authorId: ["p_author_id"],
  agree: ["p_agree"],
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

/** 提案票 / 上报票同一套参数：`p_id` + `p_agree`（原函数 `coalesce(p_agree, true)`，没传当赞成）。 */
function parseAgreePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  const agree = parseBool(payload.agree);
  if (agree === null) return { field: "agree" };
  return { value: { id, agree: agree !== false } };
}

function parseBallotPayload(payload) {
  if (typeof payload.pkg !== "string") return { field: "pkg" };
  const pkg = payload.pkg.trim();
  if (pkg.length === 0 || pkg.length > MAX_PKG_LENGTH) return { field: "pkg" };

  if (typeof payload.dimension !== "string") return { field: "dimension" };
  const dimension = payload.dimension.trim();
  const choices = DIMENSIONS.get(dimension);
  if (!choices) return { field: "dimension" };

  if (typeof payload.choice !== "string") return { field: "choice" };
  const choice = payload.choice.trim();
  if (!choices.has(choice)) return { field: "choice" };

  // 显示名与依据都是自报的展示字段，不是身份：截断，与 Supabase 的 left() 一致，不报错。
  if (payload.name !== undefined && payload.name !== null && typeof payload.name !== "string") {
    return { field: "name" };
  }
  if (payload.note !== undefined && payload.note !== null && typeof payload.note !== "string") {
    return { field: "note" };
  }
  return {
    value: {
      pkg,
      dimension,
      choice,
      // 「不知道」没有依据可挂：留了会被结算当成下发依据。
      note: choice === UNKNOWN ? "" : (payload.note ?? "").trim().slice(0, MAX_NOTE_LENGTH),
      name: (payload.name ?? "").trim().slice(0, MAX_NAME_LENGTH),
    },
  };
}

/**
 * `level_fix_add` 的参数：包名 + 档位 + 一句依据 + 署名。
 *
 * 与原函数一样，**入参不成立回字面量 `null` 而不是 400**（包名为空 / 档位不在那五个词里）：
 * 客户端 `LevelFixRepository.propose` 对 `null` 已经有一句专门的文案（「后端没接受这条
 * （档位不合法或被限速）」）；换成 400 只会让它退回 Supabase（那边 402），把那句话变成一句网络失败。
 *
 * `p_voter` / `p_token` / `p_author_id` 也照旧允许出现：身份只认请求头 token（见文件头），
 * `p_author_id` 只作为署名兜底，不参与认人。
 */
function parseProposalPayload(payload) {
  if (typeof payload.pkg !== "string") return { invalid: true };
  const pkg = payload.pkg.trim();
  if (pkg.length === 0 || pkg.length > MAX_PKG_LENGTH) return { invalid: true };

  if (typeof payload.removal !== "string") return { invalid: true };
  const removal = payload.removal.trim();
  if (!REMOVAL_CHOICES.has(removal)) return { invalid: true };

  // 署名与依据都是自报的展示字段：截断，与 Supabase 的 left() 一致，不报错。
  if (payload.note !== undefined && payload.note !== null && typeof payload.note !== "string") {
    return { field: "note" };
  }
  if (payload.author !== undefined && payload.author !== null && typeof payload.author !== "string") {
    return { field: "author" };
  }
  return {
    value: {
      pkg,
      removal,
      note: (payload.note ?? "").trim().slice(0, MAX_NOTE_LENGTH),
      author: (payload.author ?? "").trim().slice(0, MAX_AUTHOR_LENGTH),
    },
  };
}

/** `private.level_fix_needed(pkg)`：30 + 10 × 这个包已经通过过的条数。 */
async function neededFor(env, pkg) {
  let applied = 0;
  try {
    const [snapshot, local] = await env.DB.batch([
      env.DB.prepare(SNAPSHOT_APPLIED_COUNT_SQL).bind(pkg),
      env.DB.prepare(LOCAL_APPLIED_COUNT_SQL).bind(pkg),
    ]);
    applied = Number(snapshot?.results?.[0]?.applied ?? 0) + Number(local?.results?.[0]?.applied ?? 0);
  } catch {
    // 门槛读不出来按 30 算：这一格只影响显示，不该让一票写不进去。
    applied = 0;
  }
  return NEEDED_BASE + NEEDED_STEP * applied;
}

/**
 * 把快照合计、本机当前票、本机基线票合成「dimension → (choice → votes)」：
 * 快照 + 当前票 − 基线票。基线票就是导入时已经在快照里那一票；改票只改 choice，
 * baseline_choice 保留旧值，净增量正好是旧档 −1、新档 +1。分母只认已决票的地方由调用方过滤。
 */
function mergeBallotCounts(snapshotRows, localRows, baselineRows = []) {
  const merged = new Map([
    ["level", new Map()],
    ["impact", new Map()],
    ["system", new Map()],
  ]);
  for (const [rows, sign] of [[snapshotRows, 1], [localRows, 1], [baselineRows, -1]]) {
    for (const row of rows ?? []) {
      const bucket = merged.get(String(row.dimension));
      if (!bucket) continue;
      const choice = String(row.choice);
      bucket.set(choice, (bucket.get(choice) ?? 0) + sign * Number(row.votes ?? 0));
    }
  }
  return merged;
}

/** 某个维度票最多的一项（`unknown` 不参与；平票时 impact 取 breaks、system 取 yes）。 */
function topChoice(merged, dimension, preferred) {
  let best = null;
  for (const [choice, votes] of merged.get(dimension) ?? []) {
    if (choice === UNKNOWN || votes <= 0) continue;
    if (best === null || votes > best.votes) {
      best = { choice, votes };
    } else if (votes === best.votes && choice === preferred && best.choice !== preferred) {
      best = { choice, votes };
    }
  }
  return best?.choice ?? null;
}

function toObject(merged) {
  const out = {};
  for (const [dimension, bucket] of merged) {
    const row = {};
    for (const [choice, votes] of bucket) row[choice] = votes;
    out[dimension] = row;
  }
  return out;
}

/**
 * `private.level_fix_ballot_settle` 的本机版：级别档位过门槛就写一条 applied 行（后果 / 系统应用
 * 取票最多的一项跟着带出去），同包其它行作废。
 *
 * 少了「工作流把它并进 level_fixes.json」那一段——那一步读的是 Supabase，402 之后本来也不通；
 * 这里只负责让 `applied` 这一格说真话。
 */
async function settleBallots(env, pkg, merged, now) {
  const level = merged.get("level") ?? new Map();
  let totalLevel = 0;
  for (const [choice, votes] of level) {
    if (choice === UNKNOWN) continue;
    totalLevel += votes;
  }
  if (totalLevel <= 0) return;

  const needed = await neededFor(env, pkg);
  const winner = [...level]
    .filter(([choice]) => choice !== UNKNOWN)
    .map(([choice, votes]) => ({ choice, votes }))
    .filter(({ votes }) => votes >= needed && votes * SHARE_DENOMINATOR >= totalLevel * SHARE_NUMERATOR)
    .sort((left, right) => right.votes - left.votes || (left.choice < right.choice ? -1 : 1))[0];
  if (!winner) return;

  const impact = topChoice(merged, "impact", "breaks");
  const system = topChoice(merged, "system", "yes");

  let note = "";
  try {
    const row = await env.DB.prepare(BALLOT_NOTE_SQL).bind(pkg).first();
    note = String(row?.note ?? "");
  } catch {
    note = "";
  }

  const stamp = canonicalUtc(now);
  const systemApp = system === null ? null : (system === "yes" ? 1 : 0);
  try {
    const updated = await env.DB.prepare(LOCAL_FIX_UPDATE_APPLIED_SQL)
      .bind(impact, systemApp, stamp, pkg, winner.choice).run();
    let rowId = null;
    if (Number(updated?.meta?.changes ?? 0) === 0) {
      for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
        const id = newLocalFixId(now);
        try {
          const inserted = await env.DB.prepare(LOCAL_FIX_INSERT_SQL)
            .bind(id, pkg, winner.choice, impact, systemApp, note, stamp, stamp, stamp).run();
          if (Number(inserted?.meta?.changes ?? 0) === 1) {
            rowId = id;
            break;
          }
        } catch {
          // id 撞了：换个随机尾巴重试。
        }
      }
    }
    if (rowId) {
      await env.DB.prepare(LOCAL_FIX_SUPERSEDE_SQL).bind(stamp, stamp, pkg, rowId).run();
    }
  } catch {
    // 结算写不进去就当还没通过：票本身已经落库，下一次投票会重跑这一步。
  }
}

async function appliedFor(env, pkg) {
  try {
    const [snapshot, local] = await env.DB.batch([
      env.DB.prepare(SNAPSHOT_FIX_APPLIED_SQL).bind(pkg),
      env.DB.prepare(LOCAL_FIX_APPLIED_SQL).bind(pkg),
    ]);
    return Boolean(snapshot?.results?.[0]) || Boolean(local?.results?.[0]);
  } catch {
    return false;
  }
}

/**
 * 提一条级别修正（`level_fix_add`）：写 D1 的 `level_fixes`（0013 的权威表），回 `{"id": "…"}`。
 *
 * 为什么 `applied` 恒 0：这是一条**提案**，通过与否由三维度选票结算（`settleBallots`）或上游
 * 工作流说了算；原函数同样先写一条未通过的行再交给 `level_fix_settle`。
 *
 * 回包形状与 RPC 一致（`{id}`）：客户端 `propose` 读的就是 `jsonObject["id"]`。
 */
async function writeProposal(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);
  // 「同一 (包, 身份) 已有悬空提案就改写它」——照原函数，不新建第二条。
  try {
    const existing = await env.DB.prepare(LOCAL_PENDING_FIX_SQL)
      .bind(parsed.pkg, identity.userId).first();
    if (existing && existing.id !== undefined && existing.id !== null) {
      const id = String(existing.id);
      await env.DB.prepare(LOCAL_FIX_REWRITE_SQL)
        .bind(parsed.removal, parsed.note, stamp, id).run();
      return reply({ id }, 200);
    }
  } catch {
    // 0013 还没应用（表不存在）：当作「没有悬空提案」，下面那条 INSERT 会明确失败并回 503。
  }

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalFixId(now);
    try {
      const inserted = await env.DB.prepare(LOCAL_FIX_PROPOSAL_INSERT_SQL).bind(
        id, parsed.pkg, parsed.removal, parsed.note, parsed.author, identity.userId, stamp, stamp,
      ).run();
      if (Number(inserted?.meta?.changes ?? 0) === 1) return reply({ id }, 200);
    } catch {
      // id 撞了：换个随机尾巴重试（与结算那条同一做法）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 提案票（`level_fix_vote`）：提案不存在时照原函数回 JSON `null`。
 * 回包是 `{agrees, disagrees, applied, needed}`——客户端 `LevelFixRepository.vote` 就按这四个键解析。
 *
 * 没有搬 `private.level_fix_settle`（按档位合并的那一版）：它结算的是 `level_fix_add` 提上来的悬空
 * 提案，而这条路径本轮没做（见文件头），本机不存在悬空提案可结算。
 */
async function writeFixVote(env, identity, parsed, now) {
  const snapshot = await env.DB.prepare(SNAPSHOT_FIX_BY_ID_SQL).bind(parsed.id).first();
  const local = snapshot ? null : await env.DB.prepare(LOCAL_FIX_BY_ID_SQL).bind(parsed.id).first();
  const target = snapshot ?? local;
  if (!target) return literalReply("null");

  const pkg = String(target.pkg);
  await env.DB.prepare(FIX_VOTE_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.agree ? 1 : 0, canonicalUtc(now)).run();

  const counts = await env.DB.prepare(FIX_VOTE_COUNTS_SQL).bind(parsed.id).first();
  // 票数是「快照基线 + 本机票」：投影里只有合计，历史票拆不回逐个人（与 vote-write.js 同一个理由）。
  const agrees = Number(snapshot?.agrees ?? 0) + Number(counts?.agrees ?? 0);
  const disagrees = Number(snapshot?.disagrees ?? 0) + Number(counts?.disagrees ?? 0);
  return reply({
    agrees,
    disagrees,
    applied: Boolean(Number(target.applied ?? 0)),
    needed: await neededFor(env, pkg),
  }, 200);
}

/** 三维度选票：写票 → 结算 → 回「三个维度的完整计数」（形状同 `level_fix_ballot_state`）。 */
async function writeBallot(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);
  await env.DB.prepare(BALLOT_UPSERT_SQL).bind(
    parsed.pkg, parsed.dimension, parsed.choice, identity.userId, parsed.name, parsed.note, stamp, stamp,
  ).run();

  const [localCounts, snapshotCounts, baselineCounts] = await env.DB.batch([
    env.DB.prepare(BALLOT_LOCAL_COUNTS_SQL).bind(parsed.pkg),
    env.DB.prepare(BALLOT_SNAPSHOT_COUNTS_SQL).bind(parsed.pkg),
    env.DB.prepare(BALLOT_BASELINE_COUNTS_SQL).bind(parsed.pkg),
  ]);
  const merged = mergeBallotCounts(
    snapshotCounts?.results ?? [],
    localCounts?.results ?? [],
    baselineCounts?.results ?? [],
  );

  await settleBallots(env, parsed.pkg, merged, now);

  let mine = {};
  try {
    const rows = await env.DB.prepare(BALLOT_MINE_SQL).bind(parsed.pkg, identity.userId).all();
    for (const row of rows?.results ?? []) mine[String(row.dimension)] = String(row.choice);
  } catch {
    mine = {};
  }

  return reply({
    pkg: parsed.pkg,
    // 结算后重新算：刚通过的那一条会把门槛抬高 10（原函数也是跑完 settle 再取 state）。
    needed: await neededFor(env, parsed.pkg),
    share: SHARE_VALUE,
    applied: await appliedFor(env, parsed.pkg),
    votes: toObject(merged),
    mine,
  }, 200);
}

/**
 * 包新增票（`package_addition_vote`）：一人一包一票，重复投 = 改票。
 * 回包形状同 `package_addition_get`，客户端 `PackageAdditionsRepository.vote` 整份读。
 *
 * `applied` 按「票够且认同率过线」现算，不落盘：本轮没有本地档案表（投影 0006 是只读的），
 * 而门槛是 1 票 + 60%，现算与 Supabase 里那条 UPDATE 的结论一致。
 */
async function writeAdditionVote(env, identity, parsed, now) {
  // 先查投影（从 Supabase 灌进来的历史条目），查不到再查**本机写进去的那张表** ——
  // 0014 之后 `POST /api/v1/package-additions` 会把新上报写到 D1，如果这里只查投影，
  // 用户刚上报完一条就给它投票会得到 `null`（「查不到这条」），那条上报永远凑不满票。
  // 这个洞是 `edge/scripts/verify-writes-sqlite.mjs` 在真实 SQLite 上跑出来的，FakeD1 看不出来。
  let addition = await env.DB.prepare(ADDITION_SNAPSHOT_SQL).bind(parsed.id).first();
  let baselineAgrees = 0;
  let baselineDisagrees = 0;
  if (addition) {
    baselineAgrees = Number(addition.agrees ?? 0);
    baselineDisagrees = Number(addition.disagrees ?? 0);
  } else {
    try {
      addition = await env.DB.prepare(ADDITION_LOCAL_SQL).bind(parsed.id).first();
    } catch {
      // 0014 还没应用：本地表不存在，等价于「查不到」。
      addition = null;
    }
    if (!addition) return literalReply("null");
    // 本机建的那条没有基线：提交人自己的那一票由 content-write 记进 `package_addition_votes`，
    // 下面的计数已经包含它，这里不再叠基线，否则会重复算一票。
  }

  await env.DB.prepare(ADDITION_VOTE_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.agree ? 1 : 0, canonicalUtc(now)).run();

  const counts = await env.DB.prepare(ADDITION_VOTE_COUNTS_SQL).bind(parsed.id).first();
  const agrees = baselineAgrees + Number(counts?.agrees ?? 0);
  const disagrees = baselineDisagrees + Number(counts?.disagrees ?? 0);
  const shareOk = agrees * ADDITION_SHARE_DENOMINATOR >= Math.max(agrees + disagrees, 1) * ADDITION_SHARE_NUMERATOR;

  let mine = null;
  try {
    const row = await env.DB.prepare(ADDITION_MINE_SQL).bind(parsed.id, identity.userId).first();
    if (row) mine = Number(row.agree) === 1;
  } catch {
    mine = null;
  }

  return reply({
    id: String(addition.id),
    pkg: String(addition.pkg ?? ""),
    name: String(addition.name ?? ""),
    removal: String(addition.removal ?? ""),
    notes: String(addition.notes ?? ""),
    author: String(addition.author ?? ""),
    // 投影（0006）没有 device 列：这一格只能空着，客户端按空串画。
    device: "",
    applied: Boolean(Number(addition.applied ?? 0)) || (agrees >= ADDITION_NEEDED && shareOk),
    published: Boolean(Number(addition.published ?? 0)),
    agrees,
    disagrees,
    mine,
    needed: ADDITION_NEEDED,
    share: ADDITION_SHARE_VALUE,
  }, 200);
}

/**
 * 四条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：这四条路径上的 GET/HEAD 会这样（读请求继续交给快照读侧），
 * 未知路径也这样。`/api/v1/level-fixes` 是读写同路：POST 归这里（提一条提案），
 * GET 归 `snapshot-read.js`（0033 的 `level_fixes_visible`）。
 */
export async function levelfixWrite(request, env) {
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

  // 三条动作各有自己的入参：`add` 是「包 + 档位 + 依据 + 署名」，`ballot` 是「包 + 维度 + 选项」，
  // 提案票 / 上报票是「id + 同意与否」。
  const validated = route.action === "ballot"
    ? parseBallotPayload(payload)
    : route.action === "add"
      ? parseProposalPayload(payload)
      : parseAgreePayload(payload);
  // `invalid` 是「入参不成立」：原函数 `level_fix_add` 对它回字面量 `null`（客户端有一句专门的
  // 文案），所以这里也回 `null`，而不是 400 —— 400 只会让它退回 Supabase（那边 402）。
  if (validated.invalid) return literalReply("null");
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
    if (route.action === "add") return await writeProposal(env, identity, validated.value, now);
    if (route.action === "fix") return await writeFixVote(env, identity, validated.value, now);
    if (route.action === "ballot") return await writeBallot(env, identity, validated.value, now);
    return await writeAdditionVote(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
