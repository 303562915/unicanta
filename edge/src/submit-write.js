// 提交写侧：D1 是权威写入点（Supabase 数据面整体 402，`recommend_suggestion_add` /
// `description_fix_add` 都提不上去）。
//
// 这两个域的**投票**半边已经在 `vote-write.js` 里搬完了，缺的是**提交**：投票只能投在已有条目上，
// 新条目一条也提不出来。结构与 `vote-write.js` 一样：按 `method + pathname` 分发，身份只认请求头里的
// token（`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的
// `write_throttle`（principal + IP 双 key 各记一次）。identity.js 只 import，不改。
//
// 两条路由（都是 POST；GET/HEAD 返回 null，好让 index.js 把读请求继续交给快照读侧 ——
// `GET /api/v1/recommendations` 与 `GET /api/v1/description-fixes` 本来就是读路由）：
//   POST /api/v1/recommendations    ← `recommend_suggestion_add`
//   POST /api/v1/description-fixes  ← `description_fix_add`
//
// 参数名、校验、归一化、落库字段、返回形状、重复提交的语义逐条照 Supabase 那两份原文
// （`20261121120000_recommend_suggestions.sql`、`20261120150000_description_fixes.sql`，
// 以及后来的 `20261123170000_identity_token_batch2.sql`、`20261215120000_recommend_suggestion_dedupe.sql`）。

import { identityConfigured, resolveIdentity } from "./identity.js";

const RECOMMEND_PATH = "/api/v1/recommendations";
const DESCRIPTION_PATH = "/api/v1/description-fixes";
// 撤回 / 删除自己提交的描述修正（`description_fix_delete` 的本地版）。
const DESCRIPTION_DELETE_PATH = "/api/v1/description-fix-deletes";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`；
// 那两个 add 函数**原文没有限速**（20261123170000 只给 vote 加了），所以额度取提交类的 5/min。
const ROUTES = new Map([
  [RECOMMEND_PATH, { action: "recommend", bucket: "recommend_suggestion_add" }],
  [DESCRIPTION_PATH, { action: "description", bucket: "description_fix_add" }],
  [DESCRIPTION_DELETE_PATH, { action: "descriptionDelete", bucket: "description_fix_delete" }],
]);

const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["recommend_suggestion_add", 5],
  ["description_fix_add", 5],
  ["description_fix_delete", 20],
]);

// 长度上限逐条照原文的 `left(btrim(...), n)`：超长是**截断**，不是拒绝。唯一的例外是 url——
// 截到 300 之后还要过 GitHub 项目根的格式闸，所以超长链接会以 `invalid_url` 被拒。
const MAX_NAME_LENGTH = 60;
const MAX_URL_LENGTH = 300;
const MAX_SUMMARY_LENGTH = 300;
const MAX_LICENSE_LENGTH = 40;
const MAX_AUTHOR_LENGTH = 60;
const MAX_CATEGORY_LENGTH = 20;
const MAX_PKG_LENGTH = 200;
const MAX_BODY_LENGTH = 4000;
const MAX_NOTE_LENGTH = 300;
const ID_ATTEMPTS = 3;

// 原文的六个分类；不在其中的一律落到 tools（不是拒绝 —— 句子与票数才是这条的判据）。
const CATEGORIES = new Set(["system", "store", "privacy", "files", "media", "tools", "privilege"]);

// 原文的三条 URL 闸（`~*` 大小写不敏感）：
//   1. 必须是 https://(www.)github.com/<owner>/<repo> 这一层，不多不少；
//   2. 仓库段不能以 `.git.git` 收尾（`[A-Za-z0-9._-]+` 允许点，所以单靠第 1 条拦不住）；
//   3. 仓库段不能是 `.` / `..`。
const GITHUB_PROJECT = /^https:\/\/(www\.)?github\.com\/[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\/[A-Za-z0-9._-]+$/i;
const GITHUB_REPO_SEGMENT = /^https:\/\/(www\.)?github\.com\/[^/]+\/([^/?#]+)/i;
const GITHUB_DOT_REPO = /^https:\/\/(www\.)?github\.com\/[^/]+\/(\.|\.\.)$/i;

// 推荐条目：至少 10 个认同票、且赞成率 ≥ 80%（10:2 通过，10:3 不通过）；
// 描述修正：总票数至少 10，且认同率 ≥ 80%（8/10、16/20 通过）。用整数比较，不用浮点。
const RECOMMEND_NEEDED_VOTES = 10;
const DESCRIPTION_NEEDED_VOTES = 10;
const SHARE_NUMERATOR = 4;
const SHARE_DENOMINATOR = 5;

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

// ---------------------------------------------------------------- 推荐条目

// 「我已经提过这个项目、还没上榜的那一条」——原文 `existing` 那一段，命中就是改写它。
const RECOMMEND_OWN_PENDING_SQL = `
  SELECT id FROM recommend_suggestions
   WHERE lower(url) = ? AND author_id = ? AND applied = 0
   ORDER BY created_at DESC
   LIMIT 1
`;
// 「这个项目已经有任何一行了」（谁提的、待审还是已上榜都算）—— 20261215120000 补的那道闸。
// 查并集视图：投影里的条目也算「已经在列表里」，否则本地会再收一条重复的项目。
const RECOMMEND_OCCUPIED_SQL = `
  SELECT id FROM recommendations_visible WHERE lower(trim(url)) = ? LIMIT 1
`;
const RECOMMEND_INSERT_SQL = `
  INSERT INTO recommend_suggestions (
    id, name, url, category, summary, license, author, author_id, applied, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
`;
// 改写不动 url：那是去重键，改了就成了另一个项目。
const RECOMMEND_UPDATE_SQL = `
  UPDATE recommend_suggestions
     SET name = ?, summary = ?, category = ?, license = ?, author = ?, updated_at = ?
   WHERE id = ?
`;
// 上传时先写入 GitHub raw 直链，定时推荐图标工作流随后把它改写成 Pages 静态地址。
const ICON_OVERLAY_EXISTS_SQL = "SELECT 1 AS present FROM recommendation_icon_overlay WHERE id = ? LIMIT 1";
const ICON_OVERLAY_INSERT_SQL = `
  INSERT INTO recommendation_icon_overlay (id, icon, updated_at) VALUES (?, ?, ?)
  ON CONFLICT(id) DO NOTHING
`;
const RECOMMEND_SETTLE_ROWS_SQL = `
  SELECT s.id AS id,
         s.created_at AS created_at,
         (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1) AS agrees,
         (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0) AS disagrees
    FROM recommend_suggestions s
   WHERE lower(s.url) = ?
`;
const RECOMMEND_SETTLE_SQL = `
  UPDATE recommend_suggestions SET applied = CASE WHEN id = ? THEN 1 ELSE 0 END WHERE lower(url) = ?
`;

// ---------------------------------------------------------------- 描述修正

const FIX_OWN_PENDING_SQL = `
  SELECT id FROM description_fixes
   WHERE pkg = ? AND author_id = ? AND applied = 0
   ORDER BY created_at DESC
   LIMIT 1
`;
const FIX_INSERT_SQL = `
  INSERT INTO description_fixes (
    id, pkg, body, note, author, author_id, applied, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, 0, ?, ?)
`;
const FIX_UPDATE_SQL = `
  UPDATE description_fixes
     SET body = ?, note = ?, author = ?, updated_at = ?
   WHERE id = ?
`;
const FIX_SETTLE_ROWS_SQL = `
  SELECT f.id AS id,
         f.created_at AS created_at,
         (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = f.id AND v.agree = 1) AS agrees,
         (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = f.id AND v.agree = 0) AS disagrees
    FROM description_fixes f
   WHERE f.pkg = ?
`;
const FIX_SETTLE_SQL = `
  UPDATE description_fixes SET applied = CASE WHEN id = ? THEN 1 ELSE 0 END WHERE pkg = ?
`;

// 撤回 / 删除自己的修正。本机行直接删；投影行删不掉，写一行墓碑，读侧视图两支都按它过滤。
// 票跟着一起清（原表 FK cascade；D1 这两张表没有外键）。墓碑对本地行也写一份，防止以后回灌
// 时同一条又出现在投影里。
const FIX_DELETE_TARGET_SQL = `
  SELECT v.id AS id, v.pkg AS pkg, v.author_id AS author_id
    FROM description_fixes_visible v
   WHERE v.id = ?
`;
const FIX_LOCAL_DELETE_SQL = `DELETE FROM description_fixes WHERE id = ? AND author_id = ?`;
const FIX_VOTES_PURGE_SQL = `DELETE FROM description_fix_votes WHERE fix_id = ?`;
const FIX_TOMBSTONE_SQL = `
  INSERT OR IGNORE INTO description_fix_deletions (fix_id, author_id, created_at) VALUES (?, ?, ?)
`;
const FIX_TOMBSTONE_OWNER_SQL = `SELECT author_id FROM description_fix_deletions WHERE fix_id = ?`;

// 请求体上限。原文不限（PostgREST 那边才管），这里只防一个几 MB 的正文把一次写放大成一次全表扫描：
// 4000 字正文按 UTF-8 算最多 12 KB，留出 JSON 转义的余量。
const MAX_BODY_BYTES = 32 * 1024;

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

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-write.js / vote-write.js 同一个格式：UTC 六位微秒。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/**
 * 本地 id 用「毫秒 ×1000 + 三位随机数」：16 位十进制，客户端当 long 读得动，又远高于 Supabase
 * bigserial 的当前量级，回灌时不会撞号（与 comment-write.js / content-write.js 同一做法）。
 * 0015/0023 的并集视图正是靠这个位数把它排在投影行前面（最新在上）。
 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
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
 * 客户端现在发的是 Supabase 的函数式参数名（`p_name` / `p_url` / `p_summary` / `p_category` /
 * `p_license` / `p_author` / `p_pkg` / `p_body` / `p_note`），这两条端点自己用短名。做一层别名映射，
 * 端点就能直接顶替那两个 RPC：客户端只改 URL，body 一个字不用动。
 *
 * `p_author_id` / `p_token` 照旧允许出现，但**不采用**身份：身份只认请求头里的 token。
 */
const PARAM_ALIASES = {
  name: ["p_name"],
  url: ["p_url"],
  summary: ["p_summary"],
  category: ["p_category"],
  license: ["p_license"],
  author: ["p_author"],
  pkg: ["p_pkg", "packageName"],
  body: ["p_body"],
  note: ["p_note"],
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

/** 照 `left(btrim(coalesce(x, '')), n)`：非字符串当空串，两头空白去掉，再截断。 */
function text(value, limit) {
  return String(value ?? "").trim().slice(0, limit);
}

/** 缺字段/类型不对返回 `{field}` → 400。与原文的 `if … = '' then return null` 同一道闸。 */
function parseRecommendPayload(payload) {
  for (const key of ["name", "url"]) {
    if (typeof payload[key] !== "string") return { field: key };
  }
  for (const key of ["summary", "category", "license", "author"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }

  const name = text(payload.name, MAX_NAME_LENGTH);
  const url = text(payload.url, MAX_URL_LENGTH);
  if (name === "" || url === "") return { field: name === "" ? "name" : "url" };

  // 开源项目仍要求 GitHub 项目根；闭源/官网允许 https 网站，进入同一投票候选池。
  if (!isAllowedRecommendUrl(url)) return { invalidUrl: true };

  const category = text(payload.category, MAX_CATEGORY_LENGTH).toLowerCase();
  return {
    value: {
      name,
      url,
      summary: text(payload.summary, MAX_SUMMARY_LENGTH),
      category: CATEGORIES.has(category) ? category : "tools",
      license: text(payload.license, MAX_LICENSE_LENGTH),
      author: text(payload.author, MAX_AUTHOR_LENGTH),
    },
  };
}

function isAllowedRecommendUrl(url) {
  if (isGithubProject(url)) return true;
  let parsed;
  try { parsed = new URL(url); } catch { return false; }
  if (parsed.protocol !== "https:" || !parsed.hostname) return false;
  if (parsed.username || parsed.password) return false;
  const host = parsed.hostname.toLowerCase();
  // GitHub 仍只接受项目根，不能把 /tree/main、/releases 之类路径混进候选池。
  return host !== "github.com" && host !== "www.github.com";
}

function isGithubProject(url) {
  if (!GITHUB_PROJECT.test(url)) return false;
  const repo = GITHUB_REPO_SEGMENT.exec(url)?.[2] ?? "";
  if (/\.git\.git$/i.test(repo)) return false;
  if (GITHUB_DOT_REPO.test(url)) return false;
  return true;
}

function parseDescriptionFixPayload(payload) {
  for (const key of ["pkg", "body"]) {
    if (typeof payload[key] !== "string") return { field: key };
  }
  for (const key of ["note", "author"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }

  // 原文 `left(btrim(coalesce(p_pkg, '')), 200)`：包名不做格式校验（上游也不做），只截断。
  const pkg = text(payload.pkg, MAX_PKG_LENGTH);
  const body = text(payload.body, MAX_BODY_LENGTH);
  if (pkg === "" || body === "") return { field: pkg === "" ? "pkg" : "body" };

  return {
    value: {
      pkg,
      body,
      note: text(payload.note, MAX_NOTE_LENGTH),
      author: text(payload.author, MAX_AUTHOR_LENGTH),
    },
  };
}

/** 撤回 / 删除只要一个修正 id；接受 JSON 数字或十进制字符串，字段名兼容 p_id / id。 */
function parseDescriptionFixDeletePayload(payload) {
  const raw = payload.id ?? payload.p_id ?? payload.fix_id;
  const id = typeof raw === "number" && Number.isSafeInteger(raw) && raw > 0
    ? String(raw)
    : typeof raw === "string" && /^[1-9][0-9]{0,19}$/.test(raw.trim())
      ? raw.trim()
      : null;
  if (id === null) return { field: "p_id" };
  return { value: { id } };
}

/**
 * 推荐条目的结算（`private.recommend_settle` 的本地版）：门槛是「认同票 ≥ 10 且 80% 同意」。
 * 只在本机表上算：本机行的票在 `recommend_votes` 里，投影那一条的票在本机不存在，
 * 硬把它算进来会凭空抬高一整条基线。
 */
export async function settleRecommendations(env, project) {
  // 投票路径传进来的是表里原样的 URL（GitHub owner/repo 可能带大写），SQL 比较的是 lower(url)，
  // 不归一就一行都匹配不到 → 票数满了 applied 还停在 0。提交路径本来就传小写，这里统一兜住。
  const key = String(project).trim().toLowerCase();
  const rows = await env.DB.prepare(RECOMMEND_SETTLE_ROWS_SQL).bind(key).all();
  const winner = pickWinner(rows?.results, RECOMMEND_NEEDED_VOTES);
  await env.DB.prepare(RECOMMEND_SETTLE_SQL).bind(winner ?? "", key).run();
}

/** 描述修正的结算（`private.description_fix_settle` 的本地版）：总票数 ≥ 10 且认同率 ≥ 80%。 */
export async function settleDescriptionFixes(env, pkg) {
  const rows = await env.DB.prepare(FIX_SETTLE_ROWS_SQL).bind(pkg).all();
  const winner = pickWinner(rows?.results, DESCRIPTION_NEEDED_VOTES, true);
  await env.DB.prepare(FIX_SETTLE_SQL).bind(winner ?? "", pkg).run();
}

/**
 * 推荐与描述修正都取票数最多的合格条目，平票给更早提出的；两者都要求认同率 ≥ 80%。
 * 推荐的最低数按认同票计，描述修正按总票数计。
 */
function pickWinner(rows, neededVotes, byTotal = false) {
  let winner = null;
  let best = null;
  for (const row of rows ?? []) {
    const agrees = Number(row.agrees ?? 0);
    const disagrees = Number(row.disagrees ?? 0);
    const total = agrees + disagrees;
    if ((byTotal ? total : agrees) < neededVotes) continue;
    if (agrees * SHARE_DENOMINATOR < Math.max(total, 1) * SHARE_NUMERATOR) continue;
    const createdAt = String(row.created_at ?? "");
    if (best === null
        || agrees > best.agrees
        || (agrees === best.agrees && createdAt < best.createdAt)) {
      winner = String(row.id);
      best = { agrees, createdAt };
    }
  }
  return winner;
}

// ---------------------------------------------------------------- 推荐条目的写

/**
 * 推荐一个新软件。重复提交的语义照原文（两个迁移叠起来的最终版）：
 *   * 同一个人 + 同一个项目、还没上榜 → **改写**自己那条（不是新增，也不是报错）；
 *   * 项目已经有任何一行（别人提的、待审或已上榜）→ **拒绝**，回 `duplicate`；
 *   * 别的身份提别的项目 → 新增。
 */
async function fillRecommendationIcon(env, id, url, resolveIcon, stamp, uploadIcon) {
  if (typeof resolveIcon !== "function") return;
  try {
    const existing = await env.DB.prepare(ICON_OVERLAY_EXISTS_SQL).bind(String(id)).first();
    if (existing) return;
    const resolved = await resolveIcon(url);
    if (typeof resolved !== "string" || resolved.length === 0 || resolved.length > 300 || !/^https:\/\//i.test(resolved)) return;
    // 先解析出 GitHub raw 直链，再尽量转存到我们的图床（cloudflare-imgbed-erh）；转存失败就用 raw 直链兜底。
    let icon = resolved;
    if (typeof uploadIcon === "function") {
      try {
        const hosted = await uploadIcon(resolved, url, String(id));
        if (typeof hosted === "string" && hosted.length > 0 && hosted.length <= 300 && /^https:\/\//i.test(hosted)) {
          icon = hosted;
        }
      } catch {
        // 图床失败不挡上传，保留 raw 直链。
      }
    }
    await env.DB.prepare(ICON_OVERLAY_INSERT_SQL).bind(String(id), icon, stamp).run();
  } catch {
    // 图标是附赠项：解析失败不能挡住推荐上传；定时工作流会再补。
  }
}

async function submitRecommendation(env, identity, parsed, now, resolveIcon, uploadIcon) {
  const stamp = canonicalUtc(now);
  const project = parsed.url.toLowerCase();

  let existing = null;
  try {
    existing = await env.DB.prepare(RECOMMEND_OWN_PENDING_SQL)
      .bind(project, identity.userId).first();
  } catch {
    existing = null;
  }

  if (existing) {
    await env.DB.prepare(RECOMMEND_UPDATE_SQL).bind(
      parsed.name, parsed.summary, parsed.category, parsed.license, parsed.author,
      stamp, String(existing.id),
    ).run();
    await settleQuietly(() => settleRecommendations(env, project));
    await fillRecommendationIcon(env, existing.id, parsed.url, resolveIcon, stamp, uploadIcon);
    return reply({ id: Number(existing.id) }, 200);
  }

  let occupied = null;
  try {
    occupied = await env.DB.prepare(RECOMMEND_OCCUPIED_SQL).bind(project).first();
  } catch {
    occupied = null;
  }
  if (occupied) {
    // 拒绝而不是合并：这一条是人写的介绍与分类，合并会把两种说法混成一条，投票也会被并到
    // 一条别人写的条目上。直接说清「已经在列表里了」，让他去那一行投票就是。
    return reply({ error: "duplicate", message: "这个软件已经在推荐列表里了，不用重复提交" }, 409);
  }

  let id = null;
  for (let attempt = 0; attempt < ID_ATTEMPTS && id === null; attempt += 1) {
    const candidate = newLocalId(now);
    try {
      await env.DB.prepare(RECOMMEND_INSERT_SQL).bind(
        candidate, parsed.name, parsed.url, parsed.category, parsed.summary, parsed.license,
        parsed.author, identity.userId, stamp, stamp,
      ).run();
      id = candidate;
    } catch {
      // id 撞了（几乎不可能）或同项目被另一个请求抢先插进去：重试一次，交给下面的唯一索引判决。
    }
  }
  if (id === null) {
    const again = await env.DB.prepare(RECOMMEND_OCCUPIED_SQL).bind(project).first();
    if (again) return reply({ error: "duplicate", message: "这个软件已经在推荐列表里了，不用重复提交" }, 409);
    return reply({ error: "write_failed" }, 503);
  }

  // 原文每次写完都调 `private.recommend_settle(url)`。刚插进去的这一条没有票，结算不会改任何东西，
  // 但同项目若已有本机行（理论上被上面的闸拦住），这一步会把 `applied` 收回到唯一一条上。
  await settleQuietly(() => settleRecommendations(env, project));
  await fillRecommendationIcon(env, id, parsed.url, resolveIcon, stamp, uploadIcon);
  return reply({ id: Number(id) }, 200);
}

// ---------------------------------------------------------------- 描述修正的写

/**
 * 提交一处描述修正。重复提交的语义照原文：
 *   * 同一个人 + 同一个包、还没通过 → **改写**自己那条（这就是「编辑我的建议」）；
 *   * 已经通过的那条不动 —— 想改一条已生效的描述就新提一条；
 *   * 别的身份对同一个包 → 新增（同一句话可以两个人各提一条，各算各的票）。
 */
async function submitDescriptionFix(env, identity, parsed, now) {
  const stamp = canonicalUtc(now);

  let existing = null;
  try {
    existing = await env.DB.prepare(FIX_OWN_PENDING_SQL).bind(parsed.pkg, identity.userId).first();
  } catch {
    existing = null;
  }

  if (existing) {
    await env.DB.prepare(FIX_UPDATE_SQL).bind(
      parsed.body, parsed.note, parsed.author, stamp, String(existing.id),
    ).run();
    await settleQuietly(() => settleDescriptionFixes(env, parsed.pkg));
    return reply({ id: Number(existing.id) }, 200);
  }

  let id = null;
  for (let attempt = 0; attempt < ID_ATTEMPTS && id === null; attempt += 1) {
    const candidate = newLocalId(now);
    try {
      await env.DB.prepare(FIX_INSERT_SQL).bind(
        candidate, parsed.pkg, parsed.body, parsed.note, parsed.author, identity.userId, stamp, stamp,
      ).run();
      id = candidate;
    } catch {
      // id 撞了或「同包同人一条待审」的唯一索引被另一个请求抢先：重读一次，走改写分支。
    }
  }
  if (id === null) {
    const again = await env.DB.prepare(FIX_OWN_PENDING_SQL).bind(parsed.pkg, identity.userId).first();
    if (!again) return reply({ error: "write_failed" }, 503);
    await env.DB.prepare(FIX_UPDATE_SQL).bind(
      parsed.body, parsed.note, parsed.author, stamp, String(again.id),
    ).run();
    await settleQuietly(() => settleDescriptionFixes(env, parsed.pkg));
    return reply({ id: Number(again.id) }, 200);
  }

  await settleQuietly(() => settleDescriptionFixes(env, parsed.pkg));
  return reply({ id: Number(id) }, 200);
}

/**
 * 撤回 / 删除自己提交的一处描述修正：只有作者本人能操作。
 *
 * 本机行硬删，票一起清；投影行（Supabase 时代提的那条）删不掉，写一条墓碑，由
 * `description_fixes_visible` 两支都滤掉。已采纳的修正也允许作者撤回 —— 撤回后重新结算该包，
 * 没有别的合格条目就退回官方说明。重复删同一条（例如上一次成功后响应丢了）按成功回答。
 */
async function deleteDescriptionFix(env, identity, parsed, now) {
  const target = await env.DB.prepare(FIX_DELETE_TARGET_SQL).bind(parsed.id).first();
  if (!target) {
    const removed = await env.DB.prepare(FIX_TOMBSTONE_OWNER_SQL).bind(parsed.id).first();
    if (removed && String(removed.author_id ?? "") === String(identity.userId)) {
      return reply({ ok: true }, 200);
    }
    return reply({ ok: false, error: "这条修正已经不在了" }, 200);
  }
  if (String(target.author_id ?? "") !== String(identity.userId)) {
    return reply({ ok: false, error: "只有作者本人能撤回或删除" }, 403);
  }

  const stamp = canonicalUtc(now);
  // 墓碑先写：它要的那张表是本功能的新迁移，没打上时这里就会失败，不会先删掉本机行再报 503。
  await env.DB.prepare(FIX_TOMBSTONE_SQL).bind(parsed.id, identity.userId, stamp).run();
  await env.DB.prepare(FIX_LOCAL_DELETE_SQL).bind(parsed.id, identity.userId).run();
  await env.DB.prepare(FIX_VOTES_PURGE_SQL).bind(parsed.id).run();
  await settleQuietly(() => settleDescriptionFixes(env, String(target.pkg ?? "")));
  return reply({ ok: true }, 200);
}

/** 结算是一次附带动作：写不进去就当还没通过，票已经落库，下一次写会重跑。 */
async function settleQuietly(run) {
  try {
    await run();
  } catch {
    // 见上。
  }
}

/**
 * 两条提交路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这两个路径上的 GET/HEAD 会这样，好让 index.js 把读请求
 * （`recommendations` / `descriptionFixes` 的快照读）照旧交出去 —— 这两条路径本来就是读写同路。
 */
export async function submitWrite(request, env, options = {}) {
  const { pathname } = new URL(request.url);
  const route = ROUTES.get(pathname);
  if (!route) return null;
  if (request.method === "GET" || request.method === "HEAD") {
    // 两条读写同路（recommendations / description-fixes）把 GET 让给快照读侧；
    // 删除路径没有读侧，GET/HEAD 就照常回 405。
    if (route.action === "descriptionDelete") {
      return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
    }
    return null;
  }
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
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而全站提交不了。
  }

  const validated = route.action === "recommend"
    ? parseRecommendPayload(payload)
    : route.action === "descriptionDelete"
      ? parseDescriptionFixDeletePayload(payload)
      : parseDescriptionFixPayload(payload);
  if (validated.field) return invalid(validated.field);
  if (validated.invalidUrl) {
    return reply({ error: "invalid_url", message: "recommendation must link a GitHub project or https website" }, 400);
  }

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
    if (route.action === "recommend") {
      return await submitRecommendation(env, identity, validated.value, now, options.resolveIcon, options.uploadIcon);
    }
    if (route.action === "descriptionDelete") {
      return await deleteDescriptionFix(env, identity, validated.value, now);
    }
    return await submitDescriptionFix(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
