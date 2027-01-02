// 分享方案域：D1 是权威写入点（Supabase 数据面整体 402，`shared_plans` / `shared_plan_add` /
// `shared_plan_vote` 三个函数调用不通，推荐页第三格「分享方案」整块是死的：拉不到、发不了、投不了）。
//
// 骨架与 `post-write.js` / `vote-write.js` / `submit-write.js` 一致：按 `method + pathname` 分发，
// 身份只认请求头里的 token（`Authorization: Bearer` / `X-Canta-Token`），`identity_ban` 命中就 403，
// 限速走 0007 的 `write_throttle`（principal + IP 双 key 各记一次）。`identity.js` 只 import，不改。
//
// 八条路由（都是 POST；GET/HEAD 返回 null，把「这条路径上的读」让回去）：
//   POST /api/v1/shared-plans           ← `shared_plans`（读整张榜；客户端本来就是 POST + 正文）
//   POST /api/v1/shared-plans/add       ← `shared_plan_add`（发布一份清单）
//   POST /api/v1/shared-plans/vote      ← `shared_plan_vote`（投一票「推荐」）
//   POST /api/v1/shared-plans/voters    ← 读一份清单的推荐人（公开清单匿名可读，私有清单仅 owner token）
//   POST /api/v1/shared-plans/comments  ← 读评论（公开清单匿名可读；私有清单仅 owner token，按时间升序）
//   POST /api/v1/shared-plans/comment   ← 发一条评论（要身份）
//
// 原文：`server/supabase/migrations/20261215160000_shared_plans.sql`。字段、截断口径、排序、
// 可见性、返回形状逐条照它，差别只有三处（都写在下面各自的注释里）：
//
//  1. **身份**：原文 `coalesce(private.identity_of(p_token), p_voter/p_author_id 自报)`，边缘没有
//     `identity_of`，所以只认请求头 token，正文里的 `p_voter` / `p_author_id` / `p_token` 一律不采用。
//  2. **列表不强制身份**：原文 `p_voter` 是客户端自报（只影响 `mine` 那一格）。边缘这条允许匿名读，
//     `mine` 只在带了 token 时才可能为真 —— 强制 401 会把「列表拉不到」这个正在修的问题原样留着。
//     发布、投票、发评论照原文必须是认得出的身份（401）。
//  3. **图标前缀**：原文只收 `RGBA64:64x64:%`，而客户端发的是 `icon64:64:`（`SharedPlans.kt` 的
//     `SHARED_PLAN_ICON_PREFIX`），所以线上 Supabase 那边**每一份清单的图标都被丢掉了**。这里三个
//     前缀都收，客户端真正发的那个才画得出来。
//
// 相对原文**多出来**的三样（客户端 4.3.x 的详情页要用，原文那份契约里没有）：
//
//  - **图标格式换成 `icon565:<side>:<base64>`**：side=48，每像素 2 字节 RGB565 大端，
//    48×48×2 = 4608 字节 → base64 6144 字符（整串 6155）。比原来的 `icon64:`（64×64 ARGB，
//    base64 后约 21.8 KB）小 3.5 倍，同样的 D1 语句预算能多放三个图标。
//  - **清单每项多一个 `version`**：形如 `2.4.0 (261126)`，详情页照着显示；上限 40 字符，缺省空串。
//  - **清单每项多一个 `source`**：安装来源包名（`com.android.vending` / `com.coolapk.market`），
//    按包名原样存、不翻译，上限 60 字符，缺省空串。
//  - **评论**：`shared_plan_comments`（0035）一张表 + 两条端点，清单行上带 `comments` 计数。
//  - **清单行上的 `updated_at`**：与 `created_at` 同形（27 位），详情页要显示「最后更新」。
//
// 清单字段照原文存一个 JSON 数组（`apps_json`），并额外加了「整份清单的图标总预算」——见 ICON_BUDGET
// 那段注释：D1 的单条 SQL 语句有长度上限，几十个应用 × 6 KB 图标的 JSON 一条语句塞不进去。

import { identityConfigured, resolveIdentity } from "./identity.js";
import { notifyFavoriteItemComment } from "./favorites.js";

const LIST_PATH = "/api/v1/shared-plans";
const ADD_PATH = "/api/v1/shared-plans/add";
const UPDATE_PATH = "/api/v1/shared-plans/update";
const DELETE_PATH = "/api/v1/shared-plans/delete";
const VOTE_PATH = "/api/v1/shared-plans/vote";
const VOTERS_PATH = "/api/v1/shared-plans/voters";
// 注意这两条是**两个不同字符串**：复数（`comments`）是读，单数（`comment`）是写。
const COMMENTS_PATH = "/api/v1/shared-plans/comments";
const COMMENT_PATH = "/api/v1/shared-plans/comment";

// 路径 → 动作 + 限速桶 + 要不要身份。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
// `shared_plans`（读）在原文里不限速；这条端点是个 POST，所以按读口给 20/min（见任务口径）。
// 评论两个桶都 20/min（与 `comment_add` 同口径），读写分开计：翻详情页评论不该吃掉发评论的额度。
const ROUTES = new Map([
  [LIST_PATH, { action: "list", bucket: "shared_plans", identityRequired: false }],
  [ADD_PATH, { action: "add", bucket: "shared_plan_add", identityRequired: true }],
  [UPDATE_PATH, { action: "update", bucket: "shared_plan_update", identityRequired: true }],
  [DELETE_PATH, { action: "delete", bucket: "shared_plan_delete", identityRequired: true }],
  [VOTE_PATH, { action: "vote", bucket: "shared_plan_vote", identityRequired: true }],
  [VOTERS_PATH, { action: "voters", bucket: "shared_plans_voters", identityRequired: false }],
  [COMMENTS_PATH, { action: "comments", bucket: "shared_plans_comments", identityRequired: false }],
  [COMMENT_PATH, { action: "comment", bucket: "shared_plan_comment", identityRequired: true }],
]);

const WINDOW_SECONDS = 60;
// 额度照原文：`shared_plan_add` 5、`shared_plan_vote` 30，每分钟；两个读口 20，评论写口 20。
const QUOTA = new Map([
  ["shared_plans", 20],
  ["shared_plan_add", 5],
  ["shared_plan_vote", 30],
  ["shared_plans_voters", 20],
  ["shared_plans_comments", 20],
  ["shared_plan_comment", 20],
  ["shared_plan_update", 5],
  ["shared_plan_delete", 5],
]);

// 长度口径逐条对齐原文的 `left(btrim(...), n)`：超长是**截断**（不是拒绝），空标题 / 空清单才是拒绝。
const MAX_TITLE_LENGTH = 60;
const MAX_SUMMARY_LENGTH = 300;
const MAX_AUTHOR_LENGTH = 60;
const MAX_MODEL_LENGTH = 60;
const MAX_ROM_LENGTH = 60;
const MAX_PACKAGE_LENGTH = 120;
const MAX_APP_NAME_LENGTH = 60;
// 清单每项带的版本号，形如 `2.4.0 (261126)`（versionName + 括号里的 versionCode）：详情页照着显示。
const MAX_APP_VERSION_LENGTH = 40;
// 清单每项带的**安装来源包名**（`com.android.vending` / `com.coolapk.market` 这类），客户端从
// `AppInfo.installerPackage` 取。按包名原样存，**不翻译成中文名** —— 翻译放客户端，后端不该维护
// 一张应用商店名表（新增商店要改后端 + 迁移，客户端就地加一条映射就行）。
const MAX_APP_SOURCE_LENGTH = 60;
const MAX_COVER_IMAGE_LENGTH = 300000;
// 单个图标串的长度上限。客户端发的是 `icon565:48:<base64>`：11 字符前缀 + 6144 字符 base64 = 6155，
// 留到 7000 是为了将来 side 涨到 64（64×64×2 = 8192 字节 → base64 10924，那时再调这个数）。
// 旧的 `icon64:`（64×64 ARGB，base64 后约 21.8 KB）现在会被这一道挡掉 —— 老客户端的图标会变空，
// 但清单本身照常入库，不是拒绝整份清单。
const MAX_APP_ICON_LENGTH = 7000;
// 新客户端不再上传压缩像素图：`icon` 可以留空，或只存一条清晰的 http(s) 图标地址。
const MAX_APP_ICON_URL_LENGTH = 500;
const MAX_URL_LENGTH = 2048;
const MAX_APPS = 300;
// 评论正文上限，与 Supabase `comment_add` 的 `left(btrim(p_body), 200)` 同口径。
const MAX_COMMENT_BODY_LENGTH = 200;
// 原文 `limit 60`：一屏能读完的份数。
const MAX_PLANS = 60;
const MAX_ID_LENGTH = 20;
const ID_ATTEMPTS = 3;
// 正文上限：清单最多 300 项，每项图标 6155 字符（`icon565:48:`），最坏 ≈ 1.8 MB，所以给到 4 MB
// （其余写侧只有几 KB，别照抄它们的 8 KB）。
const MAX_BODY_BYTES = 4 * 1024 * 1024;

// 「超长」与「截断」的分界：10 倍上限以内按原文截断（客户端表单可能只是没数清），超过就是别的东西
// （比如把整份 JSON 塞进 p_title），按请求体畸形回 400 —— 静默截断成 60 字反而更难查。
const HARD_TITLE_LENGTH = MAX_TITLE_LENGTH * 10;
const HARD_SUMMARY_LENGTH = MAX_SUMMARY_LENGTH * 10;
const HARD_AUTHOR_LENGTH = MAX_AUTHOR_LENGTH * 10;
// 评论正文超过 10 倍上限（2000 字符）当畸形请求回 400，2000 以内按 200 截断。
const HARD_COMMENT_BODY_LENGTH = MAX_COMMENT_BODY_LENGTH * 10;

/**
 * 整份清单的图标总预算（字符数）。
 *
 * 为什么需要：D1 的单条 SQL 语句有长度上限（约 100 KB），而这条端点把整份清单当一个 JSON 参数绑进
 * 一条 INSERT。不设预算的话「发布」在真实数据上必然 500/503，而 FakeD1 与单元测试看不出来。
 *
 * 为什么是 80000：新图标格式 `icon565:48:<base64>` 整串 6155 字符（6144 字符 base64 + 11 字符前缀），
 * 80000 / 6155 ≈ 13 个图标，JSON 外壳（包名、名字、版本号）再占几 KB，一条 INSERT 稳定落在 100 KB
 * 以下。方案卡只画 `apps.take(4)` 的四宫格（`SharePlansScreen.kt` 的 `SharePlanIconCollage`），
 * 13 个图标足够让 2×2 宫格在任何一份清单上都填满 —— 这正是这次要修的问题。
 *
 * 历史：这个值原来是 48000，配的是旧图标 `icon64:64:<base64>`（每个约 21848 字符）—— 48000/21848 = 2.19，
 * 所以**用户选 4 个软件时后两个图标全是空串**，界面上的 2×2 宫格缺两格。换 `icon565` 之后每个图标
 * 降到 6155 字符，同样的预算口径下面才够用；如果哪天图标格式再变大，这个数要跟着重算，
 * 判据是「预算 / 单个图标长度 ≥ 4，且总 JSON < 100 KB」。
 *
 * 超预算的项照常入库，只是图标记空串（与原文「超限图标丢掉」同一个处理 `case when … else '' end`）。
 */
const ICON_BUDGET = 80000;

// 客户端真正发的图标格式：`icon565:` 是现在这个（`SharedPlans.kt` 的 `SHARED_PLAN_ICON_PREFIX`，
// 后面跟边长与 base64 的 RGB565 像素）；`icon64:` 是上一版客户端发的（64×64 ARGB），留着免得老包
// 一夜之间全丢图标；`RGBA64:64x64:` 是原文那条从未匹配上的老前缀（留着，别的端可能真发过）。
const ICON_PREFIXES = ["icon565:", "icon64:", "RGBA64:64x64:"];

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

// 读整张榜：排序与原文一致（推荐数多的在前，同分按时间新的在前），每行带上 `recommends` 与 `mine`。
// 推荐数是现算的相关子查询（SQLite 没有 LATERAL，也没有窗口函数之外的好写法；分享清单只有几十份，
// 一次全表扫过去比「先查 top60 再逐条查票」少一次往返）。
const LIST_SQL = `
  SELECT s.id AS id, s.title AS title, s.summary AS summary, s.apps_json AS apps_json,
         s.author AS author, s.author_id AS author_id, s.model AS model, s.rom AS rom,
         s.created_at AS created_at, s.updated_at AS updated_at,
         (SELECT count(*) FROM shared_plan_votes v WHERE v.plan_id = s.id) AS recommends,
         (SELECT count(*) FROM shared_plan_comments c
           WHERE c.plan_id = s.id AND c.hidden = 0) AS comments,
         CASE WHEN ? = '' THEN 0 ELSE EXISTS (
           SELECT 1 FROM shared_plan_votes v WHERE v.plan_id = s.id AND v.voter = ?
         ) END AS mine,
          coalesce((SELECT visibility FROM shared_plan_settings x WHERE x.plan_id = s.id), 'public') AS visibility,
          coalesce((SELECT cover_image FROM shared_plan_settings x WHERE x.plan_id = s.id), '') AS cover_image,
   CASE WHEN ? = '' THEN 0 WHEN s.author_id = ? THEN 1 ELSE 0 END AS is_owner
    FROM shared_plans s
    WHERE (coalesce((SELECT visibility FROM shared_plan_settings x WHERE x.plan_id = s.id), 'public') = 'public' OR (COALESCE(?, '') <> '' AND s.author_id = ?))
      AND NOT EXISTS (SELECT 1 FROM admin_shared_plan_moderation m WHERE m.plan_id = s.id AND m.hidden = 1)
   ORDER BY recommends DESC, s.created_at DESC
   LIMIT ${MAX_PLANS}
`;

const PLAN_EXISTS_SQL = `SELECT 1 AS one FROM shared_plans WHERE id = ?`;
const VOTER_PLAN_SQL = `
  SELECT s.author_id AS author_id,
         coalesce((SELECT visibility FROM shared_plan_settings x WHERE x.plan_id = s.id), 'public') AS visibility
    FROM shared_plans AS s
   WHERE s.id = ?
`;
const VOTER_LIST_SQL = `
  SELECT v.voter AS user_id, coalesce(p.display_name, '') AS display_name
    FROM shared_plan_votes v
    LEFT JOIN identity_principal p ON p.user_id = v.voter
   WHERE v.plan_id = ?
   ORDER BY v.created_at ASC, v.voter ASC
`;
const PLAN_INSERT_SQL = `
  INSERT INTO shared_plans (
    id, title, summary, apps_json, author, author_id, model, rom, created_at, updated_at, origin
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'local')
`;

// 主键 `(plan_id, voter)` 就是幂等的全部：第二次投同一票 changes=0，票数不会翻倍（与原文
// `on conflict (plan_id, voter) do nothing` 同一个语义）。原文也没有撤票/改票的入口。
const VOTE_INSERT_SQL = `
  INSERT INTO shared_plan_votes (plan_id, voter, created_at) VALUES (?, ?, ?)
  ON CONFLICT(plan_id, voter) DO NOTHING
`;
const VOTE_COUNT_SQL = `SELECT count(*) AS recommends FROM shared_plan_votes WHERE plan_id = ?`;
const PLAN_OWNER_SQL = `SELECT author_id FROM shared_plans WHERE id = ?`;
const PLAN_DELETE_SQL = `DELETE FROM shared_plans WHERE id = ? AND author_id = ?`;
const PLAN_UPDATE_SQL = `
  UPDATE shared_plans
     SET title = ?, summary = ?, apps_json = ?, updated_at = ?
   WHERE id = ? AND author_id = ?
`;
const SETTINGS_UPSERT_SQL = `
  INSERT INTO shared_plan_settings (plan_id, visibility, cover_image) VALUES (?, ?, ?)
  ON CONFLICT(plan_id) DO UPDATE SET visibility = excluded.visibility, cover_image = excluded.cover_image
`;
const SETTINGS_DELETE_SQL = `DELETE FROM shared_plan_settings WHERE plan_id = ?`;

// 评论（0035）。读法固定「这一份、没被按住、从旧到新」：`(plan_id, created_at)` 那条复合索引正好
// 覆盖等值 + 排序；`id` 再排一次是为了同一毫秒发的两条有稳定顺序（时间串一样时 SQLite 不保证次序，
// 客户端翻页会看到评论跳来跳去）。
const COMMENT_LIST_SQL = `
  SELECT id AS id, author AS author, author_id AS author_id, body AS body, model AS model,
         created_at AS created_at
    FROM shared_plan_comments
   WHERE plan_id = ? AND hidden = 0
   ORDER BY created_at ASC, id ASC
`;
// `author` 留空串：边缘的 identity 只有 userId，没有显示名（不要去 identity 表再查一次，那是多一次往返）。
// `hidden` 写 0：目前没有把某条按住的端点，要封某条得手工 update（见 0035 文件头）。
const COMMENT_INSERT_SQL = `
  INSERT INTO shared_plan_comments (
    id, plan_id, author_id, author, body, model, created_at, hidden
  ) VALUES (?, ?, ?, '', ?, ?, ?, 0)
`;
// 写口回包里的 `comments`：与列表那一列同一个口径（hidden = 0 才算）。
const COMMENT_COUNT_SQL = `
  SELECT count(*) AS comments FROM shared_plan_comments WHERE plan_id = ? AND hidden = 0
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
 * 字面量回包：原文认不出身份 / 标题空 / 清单空 / 目标不存在时都回 SQL `null`，客户端
 * （`SharedPlans.kt` 的 `add` / `vote`）就是拿 `null` 当「没发出去 / 没投上」。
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

/** 与 comment-write.js / vote-write.js 同一个格式：UTC 六位微秒定长（27 位）。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 本地 id：毫秒 ×1000 + 三位随机数（与 comment-write.js / submit-write.js 同一做法）。 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

/** `allowEmpty`：读口允许空正文（客户端可能只发 POST 不带 body），写口照旧当畸形。 */
async function readJson(request, { allowEmpty = false } = {}) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength === 0) return allowEmpty ? { value: {} } : { invalid: true };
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

/** 按**字符**截断（与 PostgreSQL 的 `left()` 一致）：`slice` 会把代理对劈开。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
}

function charCount(value) {
  return Array.from(String(value ?? "")).length;
}

/** 照 `left(btrim(coalesce(x, '')), n)`：非字符串当空串，两头空白去掉，再截断。 */
function text(value, limit) {
  return leftChars(String(value ?? "").trim(), limit);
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
 * 匿名读没有 principal，只剩 IP 一条 —— 别把空 principal 当 key，那会变成一个全世界共用的桶。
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
 * 客户端发的是 Supabase 的函数式参数名（`p_title` / `p_summary` / `p_apps` / `p_author` / `p_model` /
 * `p_rom` / `p_id` / `p_voter` / `p_token`），这三条端点自己用短名。做一层别名映射，端点就能直接顶替
 * 那三个 RPC：客户端只改 URL，正文一个字不用动（见 `SharedPlans.kt` 的 `list` / `add` / `vote`）。
 *
 * `p_voter` / `p_author_id` / `p_token` 照旧允许出现，但**不采用**：身份只认请求头里的 token。
 */
const PARAM_ALIASES = {
  title: ["p_title"],
  summary: ["p_summary"],
  apps: ["p_apps"],
  author: ["p_author"],
  model: ["p_model"],
  rom: ["p_rom"],
  id: ["p_id"],
  voter: ["p_voter"],
  body: ["p_body"],
  visibility: ["p_visibility"],
  coverImage: ["p_cover_image"],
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
 * 清单：只认数组；每项取 `package` / `name` / `version` / `source` / `icon`，包名空的丢掉，最多 300 项
 * —— 逐条照原文那段 `jsonb_agg(jsonb_build_object(...) … limit 300)`，多出来的 `version` 与 `source`
 * 原文没有这两格（客户端 4.3.x 详情页要用）。
 *
 * `source` 是**安装来源包名**（`com.android.vending` / `com.coolapk.market` 这类，客户端从
 * `AppInfo.installerPackage` 取），按包名原样存、不翻译成中文名 —— 翻译放客户端，后端不该维护一张
 * 应用商店名表。
 *
 * 与原文的另一处差别是图标预算：见 ICON_BUDGET。
 */
function cleanApps(rawApps) {
  if (rawApps !== undefined && rawApps !== null && !Array.isArray(rawApps)) return { field: "apps" };
  const source = Array.isArray(rawApps) ? rawApps : [];
  const items = [];
  let budget = ICON_BUDGET;
  for (const entry of source) {
    if (items.length >= MAX_APPS) break;
    if (entry === null || typeof entry !== "object" || Array.isArray(entry)) continue;
    const pkg = text(entry.package, MAX_PACKAGE_LENGTH);
    if (pkg === "") continue;
    let icon = "";
    const rawIcon = typeof entry.icon === "string" ? entry.icon.trim() : "";
    if (rawIcon !== ""
        && rawIcon.length <= MAX_APP_ICON_URL_LENGTH
        && (rawIcon.startsWith("https://") || rawIcon.startsWith("http://"))) {
      // 新格式只接受清晰图标 URL，不再让客户端内嵌压缩像素。
      icon = rawIcon;
    } else if (rawIcon !== ""
        && rawIcon.length <= MAX_APP_ICON_LENGTH
        && rawIcon.length <= budget
        && ICON_PREFIXES.some((prefix) => rawIcon.startsWith(prefix))) {
      // 老客户端兼容：仍收旧的压缩格式，但新写入不再产生它。
      icon = rawIcon;
      budget -= rawIcon.length;
    }
    items.push({
      package: pkg,
      name: text(entry.name, MAX_APP_NAME_LENGTH),
      version: text(entry.version, MAX_APP_VERSION_LENGTH),
      source: text(entry.source, MAX_APP_SOURCE_LENGTH),
      icon,
      url: text(entry.url, MAX_URL_LENGTH),
      note: text(entry.note, 500),
      status: entry.status === "pending" ? "pending" : "",
    });
  }
  return { value: items };
}

/**
 * 发布的入参。原文顺序：先 `left(btrim(p_title), 60)`，空标题回 null；再清洗清单，清洗完是空数组
 * 也回 null。所以在解析层只做「类型 + 硬上限」，真正的拒绝留给 `addPlan`（回的是 SQL null，
 * 不是 400 —— 客户端那一支就是「没发出去」）。
 */
function parseAddPayload(payload) {
  for (const key of ["title", "summary", "author", "model", "rom", "visibility", "coverImage"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }
  if (charCount(String(payload.title ?? "").trim()) > HARD_TITLE_LENGTH) return { field: "title" };
  if (charCount(String(payload.summary ?? "").trim()) > HARD_SUMMARY_LENGTH) return { field: "summary" };
  if (charCount(String(payload.author ?? "").trim()) > HARD_AUTHOR_LENGTH) return { field: "author" };
  if (charCount(String(payload.model ?? "").trim()) > HARD_AUTHOR_LENGTH) return { field: "model" };
  if (charCount(String(payload.rom ?? "").trim()) > HARD_AUTHOR_LENGTH) return { field: "rom" };
  const visibility = String(payload.visibility ?? "public").trim();
  if (visibility !== "public" && visibility !== "private") return { field: "visibility" };
  const coverImage = String(payload.coverImage ?? "").trim();
  if (coverImage.length > MAX_COVER_IMAGE_LENGTH) return { field: "coverImage" };
  const apps = cleanApps(payload.apps);
  if (apps.field) return { field: apps.field };

  return {
    value: {
      title: text(payload.title, MAX_TITLE_LENGTH),
      summary: text(payload.summary, MAX_SUMMARY_LENGTH),
      author: text(payload.author, MAX_AUTHOR_LENGTH),
      model: text(payload.model, MAX_MODEL_LENGTH),
      rom: text(payload.rom, MAX_ROM_LENGTH),
      apps: apps.value,
      visibility,
      coverImage,
    },
  };
}

/** 投票的入参：只认目标 id（原文签名 `(p_id, p_voter, p_token)`），`p_voter` 不采用。 */
function parseVotePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  return { value: { id } };
}

/** 读评论的入参：只认清单 id（`p_id` / `id`），没有别的字段。 */
function parseCommentsPayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  return { value: { id } };
}

/** 读推荐人名单：只认清单 id；身份信息不接受客户端自报。 */
function parseVotersPayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  return { value: { id } };
}

/**
 * 发评论的入参：清单 id + 正文 + 机型。
 *
 * 正文照 `left(btrim(p_body), 200)`：两头空白去掉、超长截断（不拒绝）；去掉空白后是空的就交给
 * `addComment` 回 SQL null（客户端那一支是「没发出去」）。超过 10 倍上限（2000 字符）才当畸形请求：
 * 那种长度不像一句评论，更像把整份 JSON 塞进了 `p_body`，静默截成 200 字反而更难查。
 */
function parseManagePayload(payload, { deleting = false, updating = true } = {}) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  if (deleting) return { value: { id } };
  if (!updating) return { value: { id } };
  for (const key of ["title", "summary", "visibility", "coverImage"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }
  if (payload.apps !== undefined && payload.apps !== null && !Array.isArray(payload.apps)) return { field: "apps" };
  if (charCount(String(payload.title ?? "").trim()) > HARD_TITLE_LENGTH) return { field: "title" };
  if (charCount(String(payload.summary ?? "").trim()) > HARD_SUMMARY_LENGTH) return { field: "summary" };
  const visibility = String(payload.visibility ?? "public").trim();
  if (visibility !== "public" && visibility !== "private") return { field: "visibility" };
  const coverImage = String(payload.coverImage ?? "").trim();
  if (coverImage.length > MAX_COVER_IMAGE_LENGTH) return { field: "coverImage" };
  const apps = cleanApps(payload.apps);
  if (apps.field) return { field: apps.field };
  if (apps.value.length === 0) return { field: "apps" };
  return {
    value: {
      id,
      title: text(payload.title, MAX_TITLE_LENGTH),
      summary: text(payload.summary, MAX_SUMMARY_LENGTH),
      apps: apps.value,
      visibility,
      coverImage,
    },
  };
}

function parseDeletePayload(payload) {
  return parseManagePayload(payload, { deleting: true });
}

function parseUpdatePayload(payload) {
  return parseManagePayload(payload);
}

function parseCommentPayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  for (const key of ["body", "model"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }
  const body = String(payload.body ?? "");
  if (charCount(body.trim()) > HARD_COMMENT_BODY_LENGTH) return { field: "body" };
  return {
    value: {
      id,
      body: text(body, MAX_COMMENT_BODY_LENGTH),
      model: text(payload.model, MAX_MODEL_LENGTH),
    },
  };
}

/** action → 入参解析器。`list` 不需要参数（客户端可能只发一坨 `{p_voter}`），所以不入表。 */
const PARSERS = {
  add: parseAddPayload,
  vote: parseVotePayload,
  voters: parseVotersPayload,
  comments: parseCommentsPayload,
  comment: parseCommentPayload,
  update: parseUpdatePayload,
  delete: parseDeletePayload,
};

/** 一行 → 客户端 `SharedPlan` 的形状（键名逐条对齐 `SharedPlans.kt` 的 `@SerialName`）。 */
function planJson(row) {
  let apps = [];
  try {
    const parsed = JSON.parse(String(row.apps_json ?? "[]"));
    if (Array.isArray(parsed)) apps = parsed;
  } catch {
    // 有 CHECK 挡着，这里只是「万一」：读不动的清单当空，不让整张榜 503。
  }
  return {
    id: Number(row.id),
    title: String(row.title ?? ""),
    summary: String(row.summary ?? ""),
    apps,
    author: String(row.author ?? ""),
    author_id: String(row.author_id ?? ""),
    model: String(row.model ?? ""),
    rom: String(row.rom ?? ""),
    created_at: String(row.created_at ?? ""),
    // 与 `created_at` 同形（27 位 UTC 微秒）：客户端详情页要显示「最后更新」。0029 建表时就有这一列，
    // 本轮的 INSERT 也把同一枚时间戳写进两格，所以老行与新建行都有值。
    updated_at: String(row.updated_at ?? ""),
    recommends: Number(row.recommends ?? 0),
    // 评论数（0035）：详情页三个 tab 上那个角标。现算的相关子查询，只数 hidden = 0 的。
    comments: Number(row.comments ?? 0),
    // 客户端这一格是 Kotlin `Boolean`：SQLite 给的是 0/1，直接照搬会被反序列化成 `false` 或报错。
    mine: Number(row.mine ?? 0) === 1,
    visibility: String(row.visibility ?? "public"),
    cover_image: String(row.cover_image ?? ""),
    is_owner: Number(row.is_owner ?? 0) === 1,
  };
}

/** 一行评论 → 客户端形状（键名与 `SharedPlanComment` 对齐；`id` 与清单一样按数字回）。 */
function commentJson(row) {
  return {
    id: Number(row.id),
    author: String(row.author ?? ""),
    author_id: String(row.author_id ?? ""),
    body: String(row.body ?? ""),
    model: String(row.model ?? ""),
    created_at: String(row.created_at ?? ""),
  };
}

/** 读整张榜：`[]` 是「现在一份都没有」，与原文 `coalesce(jsonb_agg(...), '[]')` 一致。 */
async function listPlans(env, identity) {
  const voter = identity ? identity.userId : "";
  const result = await env.DB.prepare(LIST_SQL).bind(voter, voter, voter, voter, voter, voter).all();
  const rows = result?.results ?? [];
  return reply(rows.filter(Boolean).map(planJson), 200);
}

/**
 * 发一份清单：`{id}` / `null`（标题空、清单空）。
 *
 * 重复发布的语义照原文：**不去重**。同一个人把同一份清单发三次就是三份，各自独立计票 ——
 * 原文的 `shared_plan_add` 里没有任何唯一约束或改写分支（与 0023 那两条提交口不一样）。
 */
async function addPlan(env, identity, parsed, now) {
  if (parsed.title === "") return literalReply("null");
  if (parsed.apps.length === 0) return literalReply("null");

  const stamp = canonicalUtc(now);
  const appsJson = JSON.stringify(parsed.apps);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      await env.DB.batch([
        env.DB.prepare(PLAN_INSERT_SQL).bind(
          id, parsed.title, parsed.summary, appsJson, parsed.author, identity.userId,
          parsed.model, parsed.rom, stamp, stamp,
        ),
        env.DB.prepare(SETTINGS_UPSERT_SQL).bind(id, parsed.visibility, parsed.coverImage),
      ]);
      if (await env.DB.prepare(PLAN_OWNER_SQL).bind(id).first()) return reply({ id: Number(id) }, 200);
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 投一票「推荐」：`{recommends}`（这一份现在的推荐数）/ `null`（清单不存在）。
 *
 * 语义照原文：**一台机器一份清单一票**（主键 `(plan_id, voter)`），重复点不翻倍，也没有「改成不推荐」
 * 的入口；原文同样**不禁止投自己**（没有 `author_id <> voter` 那道闸），所以自己给自己投会算一票。
 */
async function votePlan(env, identity, parsed, now) {
  const target = await env.DB.prepare(VOTER_PLAN_SQL).bind(parsed.id).first();
  if (!target) return literalReply("null");
  if (String(target.visibility ?? "public") !== "public"
      && (!identity || String(target.author_id ?? "") !== identity.userId)) {
    return reply({ error: "not_found" }, 404);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  await env.DB.prepare(VOTE_INSERT_SQL)
    .bind(parsed.id, identity.userId, canonicalUtc(now)).run();
  const total = await env.DB.prepare(VOTE_COUNT_SQL).bind(parsed.id).first();
  return reply({ recommends: Number(total?.recommends ?? 0) }, 200);
}

/**
 * 读一份清单的评论：`[{…}]`（从旧到新）/ `null`（清单不存在）。
 *
 * 没有评论回 `[]`（不是 null）：清单在、只是没人说话，客户端那一支是「空列表」而不是「拉不到」。
 * 清单不存在回 null 是照原文那套「目标不存在就是 SQL null」的口径 —— 顺带挡住「拿一个瞎编的 id
 * 反复扫表」：那种请求连评论表都不碰。
 */
async function listComments(env, identity, parsed) {
  const target = await env.DB.prepare(VOTER_PLAN_SQL).bind(parsed.id).first();
  if (!target) return literalReply("null");
  if (String(target.visibility ?? "public") !== "public"
      && (!identity || String(target.author_id ?? "") !== identity.userId)) {
    return reply({ error: "not_found" }, 404);
  }
  const result = await env.DB.prepare(COMMENT_LIST_SQL).bind(parsed.id).all();
  const rows = result?.results ?? [];
  return reply(rows.map(commentJson), 200);
}

/**
 * 读推荐人：公开清单按评论读口匿名可查；私有清单仅通过请求头解析出的 owner identity 可查。
 * 回包仅含 user_id 与 display_name（空名保持空，由客户端明确用「匿名 · #ID」回退），绝不序列化凭据表。
 */
async function listVoters(env, identity, parsed) {
  const target = await env.DB.prepare(VOTER_PLAN_SQL).bind(parsed.id).first();
  if (!target) return literalReply("null");
  if (String(target.visibility ?? "public") !== "public"
      && (!identity || String(target.author_id ?? "") !== identity.userId)) {
    return reply({ error: "not_found" }, 404);
  }
  const result = await env.DB.prepare(VOTER_LIST_SQL).bind(parsed.id).all();
  const rows = result?.results ?? [];
  return reply(rows.filter(Boolean).map((row) => ({
    user_id: String(row.user_id ?? ""),
    display_name: String(row.display_name ?? ""),
  })), 200);
}

/**
 * 发一条评论：`{id, comments}`（新评论 id + 这一份现在的评论数）/ `null`（正文空、清单不存在）。
 *
 * 去重语义照原文：**不去重**，同一个人连发三条就是三条。`author` 写空串（边缘的 identity 只有 userId）；
 * 机型取客户端自报的 `p_model`，与发布清单那一格同口径。
 *
 * id 撞号按 `addPlan` 的做法重试（`ID_ATTEMPTS` 次）；主键冲突被约束拒绝，换一个随机尾巴再来。
 */
async function updatePlan(env, identity, parsed, now) {
  const owner = await env.DB.prepare(PLAN_OWNER_SQL).bind(parsed.id).first();
  if (!owner || String(owner.author_id) !== identity.userId) return literalReply("null");
  if (parsed.title === "" || parsed.apps.length === 0) return literalReply("null");
  const appsJson = JSON.stringify(parsed.apps);
  const updated = await env.DB.prepare(PLAN_UPDATE_SQL).bind(
    parsed.title, parsed.summary, appsJson, canonicalUtc(now), parsed.id, identity.userId,
  ).run();
  if (Number(updated?.meta?.changes ?? 0) !== 1) return literalReply("null");
  await env.DB.prepare(SETTINGS_UPSERT_SQL).bind(parsed.id, parsed.visibility, parsed.coverImage).run();
  return reply({ id: Number(parsed.id) }, 200);
}

async function deletePlan(env, identity, parsed) {
  const owner = await env.DB.prepare(PLAN_OWNER_SQL).bind(parsed.id).first();
  if (!owner || String(owner.author_id) !== identity.userId) return literalReply("null");
  await env.DB.batch([
    env.DB.prepare("DELETE FROM shared_plan_comments WHERE plan_id = ?").bind(parsed.id),
    env.DB.prepare("DELETE FROM shared_plan_votes WHERE plan_id = ?").bind(parsed.id),
    env.DB.prepare(SETTINGS_DELETE_SQL).bind(parsed.id),
  ]);
  const deleted = await env.DB.prepare(PLAN_DELETE_SQL).bind(parsed.id, identity.userId).run();
  if (Number(deleted?.meta?.changes ?? 0) !== 1) return literalReply("null");
  return reply({ id: Number(parsed.id), deleted: true }, 200);
}

async function addComment(env, identity, parsed, now, ctx = null) {
  const target = await env.DB.prepare(VOTER_PLAN_SQL).bind(parsed.id).first();
  if (!target) return literalReply("null");
  if (String(target.visibility ?? "public") !== "public"
      && (!identity || String(target.author_id ?? "") !== identity.userId)) {
    return reply({ error: "not_found" }, 404);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);
  if (parsed.body === "") return literalReply("null");

  const stamp = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(COMMENT_INSERT_SQL)
        .bind(id, parsed.id, identity.userId, parsed.body, parsed.model, stamp).run();
      if (Number(result?.meta?.changes ?? 0) === 1) {
        // 收藏了这份分享集的人立刻收到新评论邮件（不等定时任务）；失败不影响评论本身。
        const job = notifyFavoriteItemComment(env, {
          kind: "shared_plan",
          itemId: parsed.id,
          author: identity.displayName || `#${identity.userId}`,
          body: parsed.body,
          excludeUserId: identity.userId,
          now,
        }).catch(() => ({ ok: false }));
        if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(job);
        else await job;
        const total = await env.DB.prepare(COMMENT_COUNT_SQL).bind(parsed.id).first();
        return reply({ id: Number(id), comments: Number(total?.comments ?? 0) }, 200);
      }
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 五条路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：不认识的路径，以及这五条路径上的 GET/HEAD（好让 index.js
 * 把读请求照旧交给后面的分支处理）。
 */
export async function sharedPlanWrite(request, env, ctx = null) {
  const { pathname } = new URL(request.url);
  const route = ROUTES.get(pathname);
  if (!route) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  if (request.method !== "POST") return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  // 读口容忍空正文（只是读，凭什么非得带 JSON）；写口照旧：类型不对就是畸形请求。
  if (route.identityRequired
      && !request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const parsedBody = await readJson(request, { allowEmpty: !route.identityRequired });
  if (parsedBody.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  // Vote/comment handlers defer the anonymous check until after private-resource visibility is known,
  // so private resources return the same not_found for anonymous and non-owner callers.
  if (!identity && route.identityRequired && route.action !== "vote" && route.action !== "comment") {
    return reply({ error: "identity_required" }, 401);
  }

  // 带了 token 才判得了封禁；匿名读没有身份可判，也判不出什么。
  if (identity) {
    try {
      if (await isBanned(env, identity.userId)) return reply({ error: "banned" }, 403);
    } catch {
      // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而整片读不了。
    }
  }

  const validated = PARSERS[route.action]
    ? PARSERS[route.action](payload)
    : { value: {} };
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
  try {
    const keys = identity
      ? [`principal:${identity.userId}`, `ip:${clientIp(request)}`]
      : [`ip:${clientIp(request)}`];
    const retryAfter = await throttle(env, route.bucket, keys, now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    if (route.action === "list") return await listPlans(env, identity);
    if (route.action === "add") return await addPlan(env, identity, validated.value, now);
    if (route.action === "update") return await updatePlan(env, identity, validated.value, now);
    if (route.action === "delete") return await deletePlan(env, identity, validated.value);
    if (route.action === "vote") return await votePlan(env, identity, validated.value, now);
    if (route.action === "voters") return await listVoters(env, identity, validated.value);
    if (route.action === "comments") return await listComments(env, identity, validated.value);
    return await addComment(env, identity, validated.value, now, ctx);
  } catch {
    // 读口失败说「服务不可用」，写口才说「写失败」：读侧那句话别让用户以为自己在发布。
    const reading = route.action === "list" || route.action === "comments" || route.action === "voters";
    return reply({ error: reading ? "service_unavailable" : "write_failed" }, 503);
  }
}
