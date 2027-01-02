-- 提交写侧权威表（0023）：把 `recommend_suggestion_add` / `description_fix_add` 这两条「提交」
-- 搬到边缘。
--
-- 背景：这两个域的**投票**半边已经在 0010 搬过来了（`description_fix_votes` / `recommend_votes`），
-- 但**提交**半边没有 —— `public.recommend_suggestion_add` / `public.description_fix_add` 还在 Supabase，
-- 而 Supabase 数据面整体 402。于是投票能投（针对已有条目），新条目一条也提不出来：表单点提交还是 402。
-- 这两张表 + `submit-write.js` 补的就是这一半。
--
-- 只有新建表，没有 `ALTER TABLE ADD COLUMN`：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，而 CI 会把
-- migrations 目录**重放两遍**验幂等，给已有表加列在第二遍就炸（0022 就是这么被逼着整表重建的）。
-- `recommendations_snapshot` / `description_fixes_snapshot` 一律不重建、不改动。
--
-- 时间列的 CHECK 与 0007/0010 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`），
-- `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 推荐的提交
-- 列与 Supabase 的 `public.recommend_suggestions` 对齐（name/url/category/summary/license/author/
-- author_id/applied/created_at/updated_at），`icon` 不在里面：上游的 `icon` 由维护者按条回填，
-- `recommend_suggestion_add` 不接收它（见 20261202120000），提交者填不了。
CREATE TABLE IF NOT EXISTS recommend_suggestions (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  -- 与 `left(btrim(p_name), 60)` 同一个上限。
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
  -- `left(btrim(p_url), 300)`；格式校验在写侧（GitHub 项目根），这里只卡长度与唯一性。
  url TEXT NOT NULL CHECK (length(url) BETWEEN 1 AND 300),
  category TEXT NOT NULL DEFAULT 'tools'
    CHECK (category IN ('system', 'store', 'privacy', 'files', 'media', 'tools')),
  summary TEXT NOT NULL DEFAULT '' CHECK (length(summary) <= 300),
  license TEXT NOT NULL DEFAULT '' CHECK (length(license) <= 40),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  -- 解析出来的 principal（数字 id），不是客户端自报的 `p_author_id`。
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 一个项目一条：上游 20261215120000 的规则是「项目已经有任何一行就不再新建」，这里用唯一索引把
-- 它钉在库这一层（写侧的拒绝分支先跑，索引只是最后一道）。
CREATE UNIQUE INDEX IF NOT EXISTS recommend_suggestions_project_idx
  ON recommend_suggestions (lower(url));
-- 「我提过什么」：去重键是 (项目, 身份)，这条索引服务的正是那个查询。
CREATE INDEX IF NOT EXISTS recommend_suggestions_author_idx
  ON recommend_suggestions (author_id, created_at DESC);

-- ---------------------------------------------------------------- 描述修正的提交
-- 列与 `public.description_fixes` 对齐。`agrees` / `disagrees` 不落列：那是票表的聚合，
-- 与 0003 的投影表同一个口径（读侧现算）。
CREATE TABLE IF NOT EXISTS description_fixes (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 「一个人在一个包上只留一条待审」：上游是「找到自己那条未 applied 的就改写」，唯一索引同样只是兜底。
-- 已 applied 的不受约束（一个人可以继续提新的），所以是部分索引。
CREATE UNIQUE INDEX IF NOT EXISTS description_fixes_pending_author_idx
  ON description_fixes (pkg, author_id) WHERE applied = 0;
-- 读侧按包取一页，已通过的优先；与 0003 投影表那条索引同形。
CREATE INDEX IF NOT EXISTS description_fixes_pkg_idx
  ON description_fixes (pkg, applied DESC, created_at DESC);

-- ---------------------------------------------------------------- 读回并集
-- 为什么写侧必须有读侧：`snapshot-read.js` 只读 `*_snapshot` 投影（那是从 Supabase 灌进来的），
-- 本地新提交的行不在里面 —— 提交成功、刷新一下又没了，等于没提交。做法照 0009/0015/0016：
-- 写侧一个字不改，读侧多认一张视图，两边在同一组列上 union。
--
-- 视图列名/顺序逐字照投影表，`snapshot-read.js` 的 SELECT / WHERE / ORDER BY 一个字不用改
-- （只需给这两条路由补上 `view:`）。
--
-- 两处口径：
--   * 票数：投影那份是上游算好的基线，本机新票在 `recommend_votes` / `description_fix_votes`
--     （0010）。**两段都加**——否则给老条目投的票在列表里永远不显示；且与 `vote-write.js` 回给
--     客户端的那两个数是同一个式子（基线 + 本机行数）。
--   * `source_id_order`：投影那边是「上游 id 左补零到 128 位」。本地 id 同样是十进制 TEXT（16 位：
--     毫秒 ×1000 + 三位随机数，见 `submit-write.js` 的 `newLocalId`），所以用同一个式子补零：
--     `substr(hex(zeroblob(64)), 1, 128 - length(id)) || id`。不用 `printf('%0128d', …)`：%d 走
--     int64，16 位会被截断，补出来的键与 id 对不上、游标翻页会跳页（0009 踩过）。
--   * 推荐条目按**项目**去重：本地行可能和投影里同一条是同一个项目（存量的重复行、或回灌后重
--     提交），两段都出就会看到两张卡。所以投影那一段滤掉「本地已有同项目」的行，以本地那行为准。
--     描述修正不去重：同一句话可以两个人各提一条，那是两行票，不是一张卡出现两次。
DROP VIEW IF EXISTS recommendations_visible;

CREATE VIEW recommendations_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.category AS category,
  s.summary AS summary,
  s.license AS license,
  s.author AS author,
  s.author_id AS author_id,
  s.icon AS icon,
  s.applied AS applied,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.agrees + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM recommendations_snapshot s
WHERE NOT EXISTS (
  SELECT 1 FROM recommend_suggestions l WHERE lower(l.url) = lower(s.url)
)
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.name AS name,
  l.url AS url,
  l.category AS category,
  l.summary AS summary,
  l.license AS license,
  l.author AS author,
  l.author_id AS author_id,
  -- 提交者填不了图标（上游也一样），本地行这一格只能是空串。
  '' AS icon,
  l.applied AS applied,
  l.created_at AS created_at,
  l.updated_at AS updated_at,
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM recommend_suggestions l;

DROP VIEW IF EXISTS description_fixes_visible;

CREATE VIEW description_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.body AS body,
  s.note AS note,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.agrees + (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.agree = 0) AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM description_fixes_snapshot s
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.pkg AS pkg,
  l.body AS body,
  l.note AS note,
  l.author AS author,
  l.author_id AS author_id,
  l.applied AS applied,
  (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = l.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = l.id AND v.agree = 0) AS disagrees,
  l.created_at AS created_at,
  l.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM description_fixes l;
