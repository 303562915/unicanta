// 称号读侧：`titles_for` / `titles_of` / `title_progress` 的 D1 版。
//
// 原文权威定义在 server/supabase/migrations/20261204030000_user_titles.sql（Supabase 数据面整体 402，
// 那三个函数已经调不通）。这里逐条照抄它的判定口径与返回形状，只把数据源换成 D1：
//
//   titles_for(p_owner)        -> GET /api/v1/titles               全目录 + 进度（客户端 TitleStore 唯一调的）
//   private.titles_of(p_owner) -> GET /api/v1/titles?shape=compact 只回已获得的（原样返回数组）
//   private.title_progress     -> GET /api/v1/title-progress       判定用的原始数
//
// 身份口径（照原文，不是照我的偏好）：
//   * `titles_for` 原文 `grant execute ... to anon`，`p_owner` 就是个普通参数 —— 谁都能看谁的称号，
//     认不出 token 也照答（客户端主页、称号页都靠它）。所以这里**不**因为 token 认不出而 401：
//     请求头能认就用它的 user_id 当默认 owner，认不出就退回 `?owner=` / 空 owner（空 owner = 只有目录）。
//   * `private.title_progress` 原文 `revoke all from public`，只有内部 security definer 函数能调 ——
//     没有匿名入口。所以这条要求身份：没 token 或 token 认不出都是 401，`?owner=` 与身份不一致是 403。
//
// 两处**有意的偏义**：
//   1. 评论条数/覆盖页面数 = 本地权威表 `comments` ∪ 上游影子 `community_comments_shadow`，按 id
//      （页面按 kind+target）去重。影子在 0022 之前只有显示名、没有 `author_id`，那时这里只能数本地行，
//      老用户的评论白丢；0022 补上 `author_id` 之后影子行按 id 计入，认不出的（`author_id = ''`）仍然不算。
//      去重是保险：本地写只进 `comments`，影子只进上游事件，两边 id 空间本来不交汇（见档案里的探针）。
//   2. 元老那条原文要 `min(canta_users.id) + 499`（整表聚合）。这里算一次落 `title_read_cache`，
//      之后每请求只读一行；见 ceiling() 的注释。
//
// 成本：每次请求 3 条语句（边界值 1 行 + 本地计数 1 行 + 影子增量 1 行），每条都带等值条件。
// 空 owner 直接 0 条语句。

import { resolveIdentity } from "./identity.js";

const TITLES_PATH = "/api/v1/titles";
const PROGRESS_PATH = "/api/v1/title-progress";
const LEADERBOARD_PATH = "/api/v1/title-leaderboard";

// 原文 `left(btrim(coalesce(p_owner, '')), 40)`。
const MAX_OWNER_LENGTH = 40;
// 原文 `u.id <= (select min(v.id) + 499 ...)`：最早 500 个。
const FOUNDER_WINDOW = 499;
const FOUNDER_CEILING_KEY = "founder_ceiling";
const MAX_SHAPE_LENGTH = 16;

// 只有 `staff` 会从手工授予里读出来（原文：`(p -> 'manual') ? 'staff'`）。
const STAFF_TITLE = "staff";

const ALLOWED_SHAPES = new Set(["full", "compact"]);

function jsonResponse(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      // 称号是 per-owner 现算的，且 token 会改写答案（没 owner 参数时 owner 取自 token），
      // 同一 URL 对不同身份内容不同 —— 不能被共享缓存。
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function";
}

/** 27 位规范 UTC（六位小数 + Z），与写侧 canonicalUtc() 同一形状，文本序即时间序。 */
export function canonicalUtcNow(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 原文的 owner 规范化：去空白、截 40、空串当没有。 */
function normalizeOwner(value) {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, MAX_OWNER_LENGTH);
}

// ---------------------------------------------------------------------------------------------
// SQL：每条都带等值条件（owner / author_id），没有一条是整表过滤。
// ---------------------------------------------------------------------------------------------

// 元老边界值：`min(canta_users.id) + 499`。只算一次，之后按主键读一行。
const CEILING_SQL = `
  SELECT value FROM title_read_cache WHERE key = '${FOUNDER_CEILING_KEY}'
`;
// 冷启动时算一次整表聚合（原文那句 min 的等价物）。落库后就不再跑。
const CEILING_SCAN_SQL = `
  SELECT min(cast(user_id AS INTEGER)) AS lo FROM identity_principal
`;
const CEILING_SEED_SQL = `
  INSERT INTO title_read_cache (key, value, updated_at) VALUES (?, ?, ?)
  ON CONFLICT(key) DO NOTHING
`;

// 判定需要的全部计数 + 元老/维护者两个布尔，一条语句拿完（5 个标量子查询 + 2 个 EXISTS）。
//
// 两个「方案数」「赞助数」都走对应的 `*_visible` 视图：投影表的 overlay/墓碑已经在视图里滤过，
// 本地表也按 hidden / 墓碑口径收过。原文只有一张表，这边两张（本地权威 + 投影），视图替我们把
// 删除、隐藏掉的行去掉，和客户端读到的可见内容保持同一口径。
const COUNTS_SQL = `
  SELECT
    (SELECT count(*) FROM sponsor_entries_visible
       WHERE owner = ? AND anonymous = 0) AS sponsor,
    (SELECT count(*) FROM plans_visible WHERE owner = ?) AS plans,
    (SELECT count(*) FROM comments
       WHERE author_id = ? AND deleted_at IS NULL) AS comments,
    (SELECT count(*) FROM (
       SELECT DISTINCT kind, target FROM comments
        WHERE author_id = ? AND deleted_at IS NULL)) AS targets,
    EXISTS (SELECT 1 FROM title_grant
             WHERE owner = ? AND title = '${STAFF_TITLE}'
               AND (expires_at IS NULL OR expires_at > ?)) AS staff,
    EXISTS (SELECT 1 FROM identity_principal
             WHERE user_id = ? AND cast(user_id AS INTEGER) <= ?) AS founder
`;

// 影子表的增量：只算「本地 `comments` 里没有的那部分」，加在 COUNTS_SQL 的两个数上就是并集。
// 拆成独立一条语句有两个原因：COUNTS_SQL 的绑定位次一个都不动（写侧/读侧都按它对齐），
// 以及影子是投影 —— 读不出来只该少算（退回只数本地行的老口径），不该让称号页 503。
const SHADOW_COUNTS_SQL = `
  SELECT
    (SELECT count(*) FROM community_comments_shadow s
       WHERE s.author_id = ? AND s.deleted_at IS NULL
         AND NOT EXISTS (SELECT 1 FROM comment_hidden_overlay o
                          WHERE o.source_system = 'supabase' AND o.source_id = s.source_id)
         AND NOT EXISTS (SELECT 1 FROM comments c WHERE c.id = s.source_id)) AS extra_comments,
    (SELECT count(*) FROM (
       SELECT DISTINCT s.kind, s.target FROM community_comments_shadow s
        WHERE s.author_id = ? AND s.deleted_at IS NULL
          AND NOT EXISTS (SELECT 1 FROM comment_hidden_overlay o
                           WHERE o.source_system = 'supabase' AND o.source_id = s.source_id)
          AND NOT EXISTS (SELECT 1 FROM comments c
                           WHERE c.author_id = ? AND c.deleted_at IS NULL
                             AND c.kind = s.kind AND c.target = s.target))) AS extra_targets
`;

// `title_progress` 的 `manual` 是标题数组（原文 `jsonb_agg(x.title order by x.granted_at)`）。
const GRANTS_SQL = `
  SELECT title FROM title_grant
   WHERE owner = ? AND (expires_at IS NULL OR expires_at > ?)
   ORDER BY granted_at
`;

const BAN_SQL = `
  SELECT user_id FROM identity_ban WHERE user_id = ?
`;

const NO_COUNTS = Object.freeze({ sponsor: 0, plans: 0, comments: 0, targets: 0, staff: false, founder: false });

// ---------------------------------------------------------------------------------------------
// 目录：key / 文案 / need / unit 逐字照抄原文 `titles_for` 的 items，顺序也一样。
// ---------------------------------------------------------------------------------------------

const SCORE_WEIGHTS = Object.freeze({
  plans: 4, comments: 1, fixes: 3, posts: 2, sponsors: 5,
  feedback: 5, shared_plans: 4, recommendations: 3, post_replies: 1,
});
// 评论、修正的明细仅展示，计分只用上面的合计字段。
const BOARD_COUNTS = [
  ...Object.keys(SCORE_WEIGHTS),
  "plan_comments", "app_comments", "recommend_comments", "airport_comments",
  "description_fixes", "level_fixes", "package_additions",
];
const SCORE_SQL = Object.entries(SCORE_WEIGHTS).map(([key, weight]) => `t.${key} * ${weight}`).join(" + ");
const BOARD_LIMIT = 20;

// 先在全部有昵称的贡献者中排名，再取公开榜和当前身份。没有昵称也能查看自己的分项。
const LEADERBOARD_SQL = `
  WITH plan_counts AS (
    SELECT owner, count(*) AS n FROM plans p WHERE owner <> ''
      AND NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id)
     GROUP BY owner
  ),
  comment_counts AS (
    SELECT author_id AS owner, count(*) AS n,
           sum(kind = 'plan') AS plan_comments, sum(kind = 'app') AS app_comments,
           sum(kind = 'recommend') AS recommend_comments, sum(kind = 'airport') AS airport_comments
      FROM comments WHERE deleted_at IS NULL AND author_id <> '' GROUP BY author_id
  ),
  fix_counts AS (
    SELECT owner, sum(n) AS n,
           sum(n) FILTER (WHERE kind = 'description') AS description_fixes,
           sum(n) FILTER (WHERE kind = 'level') AS level_fixes,
           sum(n) FILTER (WHERE kind = 'package') AS package_additions
      FROM (
        SELECT author_id AS owner, 'description' AS kind, count(*) AS n FROM description_fixes WHERE author_id <> '' GROUP BY author_id
        UNION ALL
        SELECT author_id, 'level', count(*) FROM level_fixes WHERE author_id <> '' GROUP BY author_id
        UNION ALL
        SELECT author_id, 'package', count(*) FROM package_additions WHERE author_id <> '' GROUP BY author_id
      ) GROUP BY owner
  ),
  post_counts AS (
    SELECT author_id AS owner, count(*) AS n FROM community_posts p WHERE author_id <> ''
      AND NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id)
     GROUP BY author_id
  ),
  sponsor_counts AS (
    SELECT owner, count(*) AS n FROM sponsor_entries
     WHERE hidden = 0 AND anonymous = 0 AND owner <> '' GROUP BY owner
  ),
  feedback_counts AS (
    SELECT user_id AS owner, count(*) AS n FROM bug_reports
     WHERE deleted_at IS NULL AND user_id <> '' GROUP BY user_id
  ),
  shared_counts AS (
    SELECT p.author_id AS owner, count(*) AS n FROM shared_plans p
      LEFT JOIN shared_plan_settings x ON x.plan_id = p.id
      LEFT JOIN admin_shared_plan_moderation m ON m.plan_id = p.id
     WHERE p.author_id <> '' AND coalesce(x.visibility, 'public') = 'public' AND coalesce(m.hidden, 0) = 0
     GROUP BY p.author_id
  ),
  recommendation_counts AS (
    SELECT r.author_id AS owner, count(*) AS n FROM recommendations_visible r
     WHERE r.applied = 1 AND r.author_id <> '' GROUP BY r.author_id
  ),
  reply_counts AS (
    SELECT r.author_id AS owner, count(DISTINCT r.id) AS n FROM post_comments_visible r
     WHERE r.author_id <> '' AND EXISTS (SELECT 1 FROM posts_visible p WHERE p.id = r.post_id)
     GROUP BY r.author_id
  ),
  -- D1 单个复合 SELECT 最多 5 项；分组后仍由外层 UNION 跨组去重。
  core_owners AS (
    SELECT owner FROM plan_counts
    UNION SELECT owner FROM comment_counts
    UNION SELECT owner FROM fix_counts
    UNION SELECT owner FROM post_counts
    UNION SELECT owner FROM sponsor_counts
  ),
  owners AS (
    SELECT owner FROM core_owners
    UNION SELECT owner FROM feedback_counts
    UNION SELECT owner FROM shared_counts
    UNION SELECT owner FROM recommendation_counts
    UNION SELECT owner FROM reply_counts
  ),
  totals AS (
    SELECT o.owner,
           coalesce(p.n, 0) AS plans,
           coalesce(c.n, 0) AS comments,
           coalesce(c.plan_comments, 0) AS plan_comments,
           coalesce(c.app_comments, 0) AS app_comments,
           coalesce(c.recommend_comments, 0) AS recommend_comments,
           coalesce(c.airport_comments, 0) AS airport_comments,
           coalesce(f.n, 0) AS fixes,
           coalesce(f.description_fixes, 0) AS description_fixes,
           coalesce(f.level_fixes, 0) AS level_fixes,
           coalesce(f.package_additions, 0) AS package_additions,
           coalesce(b.n, 0) AS posts,
           coalesce(s.n, 0) AS sponsors,
           coalesce(g.n, 0) AS feedback,
           coalesce(h.n, 0) AS shared_plans,
           coalesce(a.n, 0) AS recommendations,
           coalesce(r.n, 0) AS post_replies
      FROM owners o
      LEFT JOIN plan_counts p ON p.owner = o.owner
      LEFT JOIN comment_counts c ON c.owner = o.owner
      LEFT JOIN fix_counts f ON f.owner = o.owner
      LEFT JOIN post_counts b ON b.owner = o.owner
      LEFT JOIN sponsor_counts s ON s.owner = o.owner
      LEFT JOIN feedback_counts g ON g.owner = o.owner
      LEFT JOIN shared_counts h ON h.owner = o.owner
      LEFT JOIN recommendation_counts a ON a.owner = o.owner
      LEFT JOIN reply_counts r ON r.owner = o.owner
  ),
  scored AS (
    SELECT t.*, coalesce(i.display_name, '') AS name, (${SCORE_SQL}) AS score,
           trim(coalesce(i.display_name, ''), char(9, 10, 13, 32, 160, 12288)) <> '' AS eligible
      FROM totals t LEFT JOIN identity_principal i ON i.user_id = t.owner
  ),
  ranked AS (
    SELECT s.*, sum(CASE WHEN eligible THEN 1 ELSE 0 END) OVER () AS total,
           CASE WHEN eligible THEN row_number() OVER (
             PARTITION BY eligible ORDER BY score DESC, comments DESC, name COLLATE NOCASE, owner
           ) ELSE 0 END AS rank
    FROM scored s
  )
  SELECT r.*, coalesce(x.bio, '') AS bio
    FROM ranked r LEFT JOIN identity_profile_extra x ON x.user_id = r.owner
   WHERE r.rank BETWEEN 1 AND ${BOARD_LIMIT} OR r.owner = ?
   ORDER BY r.rank
`;

const RECENT_TITLE_GRANTS_SQL = `
  SELECT g.owner, coalesce(i.display_name, '') AS name, g.title, g.granted_at
    FROM title_grant g
    LEFT JOIN identity_principal i ON i.user_id = g.owner
   WHERE g.expires_at IS NULL OR g.expires_at > ?
   ORDER BY g.granted_at DESC, g.owner ASC, g.title ASC
   LIMIT 12
`;

function leaderboardScore(entry) {
  return Object.entries(SCORE_WEIGHTS).reduce((sum, [key, weight]) => sum + entry[key] * weight, 0);
}

function leaderboardEntry(row, titles) {
  const entry = {
    owner: String(row.owner ?? ""),
    name: String(row.name ?? ""),
    avatar_url: String(row.avatar_url ?? ""),
    bio: String(row.bio ?? ""),
    titles,
    demo: false,
  };
  for (const key of BOARD_COUNTS) entry[key] = Math.max(0, Number(row[key] ?? 0) || 0);
  return { ...entry, score: leaderboardScore(entry) };
}

export function leaderboardBody(realRows = [], titlesByOwner = new Map(), grantRows = [], viewer = "") {
  // SQL 已按全榜名次排序。不得将榜外的本人行重新截成第 21 位或混入公开列表。
  const items = realRows
    .filter((row) => String(row.name ?? "").trim() && (row.rank == null || (row.rank > 0 && row.rank <= BOARD_LIMIT)))
    .slice(0, BOARD_LIMIT)
    .map((row, index) => ({
      ...leaderboardEntry(row, titlesByOwner.get(String(row.owner)) ?? []), rank: row.rank ?? index + 1,
    }));
  const ownRow = viewer && realRows.find((row) => String(row.owner) === viewer);
  const me = viewer ? items.find((item) => item.owner === viewer) ?? {
    ...leaderboardEntry(ownRow ?? { owner: viewer }, []), rank: ownRow?.rank ?? 0,
  } : null;
  const recent_grants = grantRows.map((row) => {
    const title = String(row.title ?? "");
    const known = CATALOG.find((entry) => entry.key === title || entry.label === title);
    return {
      owner: String(row.owner ?? ""),
      name: String(row.name ?? ""),
      title,
      label: known?.label ?? title,
      variant: known?.variant ?? "gold",
      granted_at: String(row.granted_at ?? ""),
    };
  });
  const total = Math.max(0, Number(realRows[0]?.total ?? items.length) || 0);
  return { updated_at: new Date().toISOString(), total, items, recent_grants, me, weights: SCORE_WEIGHTS };
}

const CATALOG = Object.freeze([
  {
    key: "sponsor",
    label: "赞助者",
    variant: "gold",
    desc: "给项目捐过钱或 token 的人",
    how: "任意一笔未隐藏、未匿名的赞助（金额与时间点开称号可见）",
    need: 1,
    unit: "笔",
  },
  {
    key: "founder",
    label: "元老",
    variant: "red",
    desc: "最早注册的一批人",
    how: "身份号在最早 500 个之内",
    need: 1,
    unit: "",
  },
  {
    key: "author",
    label: "方案作者",
    variant: "cyan",
    desc: "把自己的卸载方案传上来过",
    how: "上传至少 1 个方案",
    need: 1,
    unit: "个",
  },
  {
    key: "reviewer_10",
    label: "评价者",
    variant: "green",
    desc: "开始认真写评价了",
    how: "10 条评价，且分布在至少 5 个不同页面",
    need: 10,
    unit: "条",
  },
  {
    key: "reviewer_50",
    label: "评价家",
    variant: "green",
    desc: "评价写得又稳又多",
    how: "50 条评价，且分布在至少 15 个不同页面（同一个包下面刷不算）",
    need: 50,
    unit: "条",
  },
  {
    key: "reviewer_200",
    label: "首席评测",
    variant: "green",
    desc: "社区里最靠得住的那批评价者",
    how: "200 条评价，且分布在至少 40 个不同页面",
    need: 200,
    unit: "条",
  },
  {
    key: "staff",
    label: "维护者",
    variant: "gold",
    desc: "社区维护者",
    how: "由维护者手工授予",
    need: 1,
    unit: "",
  },
  ...[
    ["promotion_ambassador_l1", "推广大使 L1", "gold", "成功邀请 5 位用户，或审核通过一条符合 L1 标准的推广作品"],
    ["promotion_ambassador_l2", "推广大使 L2", "cyan", "审核通过一条符合 L2 标准的推广作品"],
    ["promotion_ambassador_l3", "推广大使 L3", "green", "审核通过一条符合 L3 标准的推广作品"],
  ].map(([key, label, variant, how]) => ({
    key, label, variant,
    desc: key === "promotion_ambassador_l1" ? "邀请用户或通过推广作品审核" : "推广 UniCanta 并通过作品审核",
    how, need: 1, unit: "",
  })),
]);

// 评价三档的门槛（原文：n >= need 且 targets >= pages）。
const REVIEWER_TIERS = Object.freeze([
  { key: "reviewer_10", need: 10, pages: 5, label: "评价者", variant: "green" },
  { key: "reviewer_50", need: 50, pages: 15, label: "评价家", variant: "green" },
  { key: "reviewer_200", need: 200, pages: 40, label: "首席评测", variant: "green" },
]);

/** 某一档的进度：`value` 截到 `need`（原文 `least(n, need)`），`have` 要条数与页面数同时达标。 */
function reviewerState(counts, tier) {
  return {
    value: Math.min(counts.comments, tier.need),
    have: counts.comments >= tier.need && counts.targets >= tier.pages,
  };
}

/** 每一档的 value / have。顺序与 CATALOG 一致。 */
function statesOf(counts) {
  const tierOf = new Map(REVIEWER_TIERS.map((tier) => [tier.key, reviewerState(counts, tier)]));
  return {
    sponsor: { value: Math.min(counts.sponsor, 1), have: counts.sponsor > 0 },
    founder: { value: counts.founder ? 1 : 0, have: counts.founder },
    author: { value: Math.min(counts.plans, 1), have: counts.plans > 0 },
    reviewer_10: tierOf.get("reviewer_10"),
    reviewer_50: tierOf.get("reviewer_50"),
    reviewer_200: tierOf.get("reviewer_200"),
    staff: { value: counts.staff ? 1 : 0, have: counts.staff },
  };
}

/** 原文 `titles_for` 的完整返回。 */
export function titlesForBody(owner, counts, manual = []) {
  const states = statesOf(counts);
  const manualSet = new Set(manual);
  const items = CATALOG.map((entry) => {
    const manuallyGranted = manualSet.has(entry.key) || manualSet.has(entry.label);
    const state = states[entry.key] ?? { value: 0, have: false };
    return {
      key: entry.key,
      label: entry.label,
      variant: entry.variant,
      desc: entry.desc,
      how: manuallyGranted
        ? entry.key === "promotion_ambassador_l1" ? "成功邀请 5 位用户，或经推广作品审核通过后授予"
          : entry.key.startsWith("promotion_ambassador_") ? "经推广作品审核通过后授予" : "由管理员手工授予"
        : entry.how,
      need: entry.need,
      unit: entry.unit,
      value: manuallyGranted ? Math.max(state.value, 1) : state.value,
      have: state.have || manuallyGranted,
    };
  });
  const knownLabels = new Set(items.map((item) => item.label));
  const knownKeys = new Set(CATALOG.map((entry) => entry.key));
  for (const title of manual) {
    if (!title || title === STAFF_TITLE || knownLabels.has(title) || knownKeys.has(title)) continue;
    knownLabels.add(title);
    items.push({
      key: `manual:${encodeURIComponent(title)}`,
      label: title,
      variant: "gold",
      desc: "管理员授予的称号",
      how: "由管理员手工授予",
      need: 1,
      unit: "",
      value: 1,
      have: true,
    });
  }
  return {
    owner,
    // 评价那三档给页面用的原始数：进度条之外还要写「已覆盖 7/15 个页面」。
    comments: counts.comments,
    targets: counts.targets,
    items,
  };
}

/**
 * 原文 `private.titles_of` 的紧凑返回：只回已获得的 `key/label/variant`。
 *
 * 两条与原文一致的细节：
 *   * 评价三档**互斥**，只挂最高那一档（同时写「评价者」和「评价家」是重复信息）；
 *   * 一枚都没有时返回空数组（原文那条 quick 早退，绝大多数人都走这里）。
 */
export function titlesOfBody(counts, manual = []) {
  const out = [];
  if (counts.sponsor > 0) out.push({ key: "sponsor", label: "赞助者", variant: "gold" });
  if (counts.founder) out.push({ key: "founder", label: "元老", variant: "red" });
  if (counts.plans > 0) out.push({ key: "author", label: "方案作者", variant: "cyan" });
  for (let index = REVIEWER_TIERS.length - 1; index >= 0; index -= 1) {
    const tier = REVIEWER_TIERS[index];
    if (reviewerState(counts, tier).have) {
      out.push({ key: tier.key, label: tier.label, variant: tier.variant });
      break;
    }
  }
  if (counts.staff || manual.includes(STAFF_TITLE)) out.push({ key: "staff", label: "维护者", variant: "gold" });
  const earnedKeys = new Set(out.map((title) => title.key));
  const earnedLabels = new Set(out.map((title) => title.label));
  for (const title of manual) {
    if (!title) continue;
    const known = CATALOG.find((entry) => entry.key === title || entry.label === title);
    if (known) {
      if (earnedKeys.has(known.key)) continue;
      earnedKeys.add(known.key);
      earnedLabels.add(known.label);
      out.push({ key: known.key, label: known.label, variant: known.variant });
      continue;
    }
    if (title === STAFF_TITLE || earnedLabels.has(title)) continue;
    earnedLabels.add(title);
    out.push({ key: `manual:${encodeURIComponent(title)}`, label: title, variant: "gold" });
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// 取数
// ---------------------------------------------------------------------------------------------

/**
 * 元老边界值 = `min(identity_principal.user_id) + 499`。
 *
 * 原文是 `min(canta_users.id) + 499`，都是「最早注册的 500 个」这个意思；差别只在数据面：
 * 这里的 min 是 D1 认识的身份（0008 导入的真 id 加上本侧派生的影子 id），不是 Supabase 的全局最小值。
 * 导入不全时边界会偏大一点 —— 但原文那条式子本身就依赖 min，没有更准的等价物，且它不能每请求跑一遍。
 *
 * 读不到 / 算不出来都返回 null（= 没人算元老），不抛错：称号页不该因为一行缓存挂掉。
 */
async function founderCeiling(env) {
  try {
    const cached = await env.DB.prepare(CEILING_SQL).first();
    if (cached && typeof cached.value === "string" && /^[0-9]{1,20}$/.test(cached.value)) {
      return cached.value;
    }
  } catch {
    // 缓存表读不出来就走下面现算一次，不影响本次回答。
  }

  let lo;
  try {
    lo = (await env.DB.prepare(CEILING_SCAN_SQL).first())?.lo;
  } catch {
    return null;
  }
  const min = Number(lo);
  if (!Number.isSafeInteger(min) || min <= 0) return null;
  const ceiling = String(min + FOUNDER_WINDOW);

  // 落库失败不算错：下一次请求再算一遍，结果一样。`DO NOTHING` 保证先写进去的那份不被覆盖。
  try {
    await env.DB.prepare(CEILING_SEED_SQL).bind(FOUNDER_CEILING_KEY, ceiling, canonicalUtcNow()).run();
  } catch {
    // 同上。
  }
  return ceiling;
}

async function loadCounts(env, owner, now) {
  const ceiling = await founderCeiling(env);
  const row = await env.DB.prepare(COUNTS_SQL).bind(
    owner, owner, owner, owner, owner,
    now,
    owner, ceiling,
  ).first();
  if (!row) return NO_COUNTS;
  return {
    sponsor: Math.max(0, Number(row.sponsor ?? 0) || 0),
    plans: Math.max(0, Number(row.plans ?? 0) || 0),
    comments: Math.max(0, Number(row.comments ?? 0) || 0),
    targets: Math.max(0, Number(row.targets ?? 0) || 0),
    staff: Number(row.staff ?? 0) === 1,
    founder: Number(row.founder ?? 0) === 1,
  };
}

async function loadShadowCounts(env, owner) {
  try {
    const row = await env.DB.prepare(SHADOW_COUNTS_SQL).bind(owner, owner, owner).first();
    return {
      comments: Math.max(0, Number(row?.extra_comments ?? 0) || 0),
      targets: Math.max(0, Number(row?.extra_targets ?? 0) || 0),
    };
  } catch {
    // 影子表还没有 author_id 列 / 读不出来：退回「只数本地行」，与 0022 之前的答案一致。
    return { comments: 0, targets: 0 };
  }
}

async function loadGrants(env, owner, now) {
  try {
    const result = await env.DB.prepare(GRANTS_SQL).bind(owner, now).all();
    const rows = Array.isArray(result?.results) ? result.results : [];
    return rows.map((row) => String(row.title)).filter((title) => title.length > 0);
  } catch {
    // 授予表还没建 / 读坏了：当作没有手工称号，页面照旧能开。
    return [];
  }
}

/**
 * `private.titles_of(p_owner)` 的等价物，给**别的模块**用（聊天消息里的 `sender_titles` 就是它）。
 *
 * 单独导出一个函数而不是让调用方自己拼：`titlesOfBody` 只吃计数，而计数是四条 SQL（边界值、
 * 本地计数、影子增量、手工授予）叠出来的，复述一遍迟早和 `/api/v1/titles?shape=compact` 走岔。
 *
 * 沿用同一套「读不出来不算错」的取舍：任何一条读失败都退回「这一项 0」，返回空数组而不是抛错
 * —— 聊天页少挂一枚称号不是错误，整页 500 才是。空 owner 直接空数组，一条语句都不发。
 */
export async function titlesOfOwner(env, owner, now = canonicalUtcNow()) {
  const who = normalizeOwner(owner);
  if (!who || !hasD1(env)) return [];
  try {
    let counts = await loadCounts(env, who, now);
    const shadow = await loadShadowCounts(env, who);
    counts = {
      ...counts,
      comments: counts.comments + shadow.comments,
      targets: counts.targets + shadow.targets,
    };
    const manual = await loadGrants(env, who, now);
    if (manual.length > 0) counts = { ...counts, staff: counts.staff || manual.includes(STAFF_TITLE) };
    return titlesOfBody(counts, manual);
  } catch {
    return [];
  }
}

/**
 * 一批人的称号 —— 给聊天消息行的 `sender_titles` 用。
 *
 * 一页 30 条消息可能有十几位发送者；逐个调 `titlesOfOwner` 是 3 条 SQL × 人数，全是串行往返，
 * 实测一页要 4 秒。这里改成按表各一条 `IN (...)` 查询、并发跑完，再在内存里按人拼回
 * `titlesOfBody`。口径与 `titlesOfOwner` 逐项一致；任何一条查询失败就退回「那一项 0」。
 * 返回 Map（owner → 称号数组）；空 owner 不查库。
 */
export async function titlesOfOwners(env, owners, now = canonicalUtcNow()) {
  const list = [...new Set((owners ?? []).map((o) => normalizeOwner(String(o ?? ""))).filter(Boolean))].slice(0, 64);
  const out = new Map();
  if (list.length === 0 || !hasD1(env)) return out;

  const ph = list.map((_, index) => `?${index + 1}`).join(",");
  const safe = async (sql, params) => {
    try {
      const result = await env.DB.prepare(sql).bind(...params).all();
      return Array.isArray(result?.results) ? result.results : [];
    } catch {
      return [];
    }
  };
  const overlaySkip = `NOT EXISTS (SELECT 1 FROM comment_hidden_overlay o
       WHERE o.source_system = 'supabase' AND o.source_id = s.source_id)`;

  const [ceiling, sponsorRows, planRows, commentRows, shadowRows, shadowTargetRows, grantRows] = await Promise.all([
    founderCeiling(env).catch(() => null),
    safe(`SELECT owner, count(*) AS n FROM sponsor_entries_visible
           WHERE anonymous = 0 AND owner IN (${ph}) GROUP BY owner`, list),
    safe(`SELECT owner, count(*) AS n FROM plans_visible WHERE owner IN (${ph}) GROUP BY owner`, list),
    safe(`SELECT author_id AS owner, count(*) AS comments,
                 count(DISTINCT kind || char(31) || target) AS targets
            FROM comments WHERE deleted_at IS NULL AND author_id IN (${ph})
           GROUP BY author_id`, list),
    safe(`SELECT s.author_id AS owner, count(*) AS n FROM community_comments_shadow s
           WHERE s.author_id IN (${ph}) AND s.deleted_at IS NULL AND ${overlaySkip}
             AND NOT EXISTS (SELECT 1 FROM comments c WHERE c.id = s.source_id)
           GROUP BY s.author_id`, list),
    safe(`SELECT owner, count(*) AS n FROM (
            SELECT DISTINCT s.author_id AS owner, s.kind, s.target FROM community_comments_shadow s
             WHERE s.author_id IN (${ph}) AND s.deleted_at IS NULL AND ${overlaySkip}
               AND NOT EXISTS (SELECT 1 FROM comments c
                                WHERE c.author_id = s.author_id AND c.deleted_at IS NULL
                                  AND c.kind = s.kind AND c.target = s.target)
          ) GROUP BY owner`, list),
    safe(`SELECT owner, title FROM title_grant
           WHERE owner IN (${ph}) AND (expires_at IS NULL OR expires_at > ?${list.length + 1})`,
      [...list, now]),
  ]);

  const countOf = (rows) => new Map(rows.map((row) => [String(row.owner), Number(row.n ?? 0) || 0]));
  const sponsors = countOf(sponsorRows);
  const plans = countOf(planRows);
  const shadow = countOf(shadowRows);
  const shadowTargets = countOf(shadowTargetRows);
  const comments = new Map(commentRows.map((row) => [String(row.owner), row]));
  const grants = new Map();
  for (const row of grantRows) {
    const owner = String(row.owner);
    if (!grants.has(owner)) grants.set(owner, []);
    grants.get(owner).push(String(row.title));
  }

  const ceilingNumber = ceiling !== null && /^[0-9]{1,20}$/.test(String(ceiling)) ? Number(ceiling) : null;
  for (const owner of list) {
    const local = comments.get(owner);
    const counts = {
      sponsor: sponsors.get(owner) ?? 0,
      plans: plans.get(owner) ?? 0,
      comments: (Number(local?.comments ?? 0) || 0) + (shadow.get(owner) ?? 0),
      targets: (Number(local?.targets ?? 0) || 0) + (shadowTargets.get(owner) ?? 0),
      staff: (grants.get(owner) ?? []).includes(STAFF_TITLE),
      founder: ceilingNumber !== null && /^[0-9]{1,20}$/.test(owner) && Number(owner) <= ceilingNumber,
    };
    out.set(owner, titlesOfBody(counts, grants.get(owner) ?? []));
  }
  return out;
}

async function loadLeaderboard(env, now, identity) {
  const viewer = identity?.userId ?? "";
  let rows;
  let grantRows = [];
  try {
    const result = await env.DB.prepare(LEADERBOARD_SQL).bind(viewer).all();
    if (result?.success === false || !Array.isArray(result?.results)) return null;
    rows = result.results;
  } catch {
    // 读取失败不能被当作本人 0 分，客户端应保留上次的榜单。
    return null;
  }
  try {
    const result = await env.DB.prepare(RECENT_TITLE_GRANTS_SQL).bind(now).all();
    grantRows = Array.isArray(result?.results) ? result.results : [];
  } catch {
    grantRows = [];
  }
  const owners = rows.filter((row) => row.rank > 0 && row.rank <= BOARD_LIMIT).map((row) => String(row.owner));
  const titlesByOwner = owners.length > 0 ? await titlesOfOwners(env, owners, now) : new Map();
  const board = leaderboardBody(rows, titlesByOwner, grantRows, viewer);
  // 零贡献的用户没有聚合行，仍显示已验证身份的昵称。
  if (board.me?.score === 0) board.me.name = identity.displayName ?? "";
  return board;
}

// ---------------------------------------------------------------------------------------------
// 请求
// ---------------------------------------------------------------------------------------------

function routeOf(pathname) {
  if (pathname === TITLES_PATH) return "titles";
  if (pathname === PROGRESS_PATH) return "progress";
  if (pathname === LEADERBOARD_PATH) return "leaderboard";
  return null;
}

/**
 * 查询串白名单。重复参数、未知参数一律 400（与 `comment-read.js` 同一套规矩）：
 * 静默忽略未知参数会让调用方以为过滤生效了。
 */
function parseQuery(url, route) {
  const allowed = route === "titles"
    ? new Set(["owner", "shape"])
    : route === "leaderboard"
      ? new Set()
      : new Set(["owner"]);
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (!allowed.has(key) || values.has(key)) return null;
    values.set(key, value);
  }

  const owner = normalizeOwner(values.get("owner") ?? "");

  let shape = "full";
  if (route === "titles" && values.has("shape")) {
    shape = values.get("shape");
    if (typeof shape !== "string" || shape.length > MAX_SHAPE_LENGTH || !ALLOWED_SHAPES.has(shape)) return null;
  }

  return { owner, shape };
}

/** 这次请求有没有带凭据。认不出凭据和没带凭据是两件事，`/titles` 里要区分对待。 */
function credentialPresent(request) {
  const authorization = (request.headers.get("Authorization") ?? "").trim();
  if (/^Bearer\s+[^\s]+$/i.test(authorization)) return true;
  return (request.headers.get("X-Canta-Token") ?? "").trim().length > 0;
}

export async function readTitles(request, env) {
  const url = new URL(request.url);
  const route = routeOf(url.pathname);
  // 不是这两条路径就交回去（写侧模块用 null 表示「不接管」，这里照同一套约定）。
  if (!route) return null;

  if (request.method !== "GET" && request.method !== "HEAD") {
    return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD" });
  }

  if (!hasD1(env)) return jsonResponse({ error: "service_unavailable" }, 503);

  const query = parseQuery(url, route);
  if (!query) return jsonResponse({ error: "invalid_query" }, 400);

  let identity = null;
  if (credentialPresent(request)) {
    try {
      identity = await resolveIdentity(request, env);
    } catch {
      // IDENTITY_HMAC_SECRET 缺失时 resolveIdentity 抛错。这时认不出任何人 —— 对 `/titles`
      // 就是匿名（原文允许），对 `/title-progress` 就是下面那条 401，都不该炸成 500。
      identity = null;
    }
  }

  if (route === "progress") {
    // 原文 `private.title_progress` 没有匿名入口。
    if (!identity) return jsonResponse({ error: "unauthorized" }, 401);
    if (query.owner && query.owner !== identity.userId) {
      // 原文这个函数只给内部用，拿别人的 user_id 来问没有合法调用方。
      return jsonResponse({ error: "owner_mismatch" }, 403);
    }
  }

  if (identity) {
    try {
      const banned = await env.DB.prepare(BAN_SQL).bind(identity.userId).first();
      if (banned) return jsonResponse({ error: "banned" }, 403);
    } catch {
      // 封禁表读不出来时不拦：称号是只读页面，少一次封禁检查不是安全事件。
    }
  }

  const owner = query.owner || identity?.userId || "";
  const now = canonicalUtcNow();

  if (route === "leaderboard") {
    const board = await loadLeaderboard(env, now, identity);
    if (!board) return jsonResponse({ error: "read_failed" }, 503);
    return jsonResponse(request.method === "HEAD" ? null : board, 200);
  }

  let counts = NO_COUNTS;
  if (owner) {
    try {
      counts = await loadCounts(env, owner, now);
    } catch {
      return jsonResponse({ error: "read_failed" }, 503);
    }
    // 影子行作为增量并进来（同 id / 同页面已经在上面的数里出现过的不再计）。
    const shadow = await loadShadowCounts(env, owner);
    counts = { ...counts, comments: counts.comments + shadow.comments, targets: counts.targets + shadow.targets };
  }

  if (route === "progress") {
    const manual = await loadGrants(env, owner, now);
    const body = {
      sponsor: counts.sponsor,
      founder: counts.founder ? 1 : 0,
      plans: counts.plans,
      comments: counts.comments,
      targets: counts.targets,
      manual,
    };
    return jsonResponse(request.method === "HEAD" ? null : body, 200);
  }

  const manual = owner ? await loadGrants(env, owner, now) : [];
  if (query.shape === "compact") {
    // 原文 `private.titles_of` 返回的就是一个数组（不是对象）。
    return jsonResponse(request.method === "HEAD" ? null : titlesOfBody(counts, manual), 200);
  }

  return jsonResponse(request.method === "HEAD" ? null : titlesForBody(owner, counts, manual), 200);
}
