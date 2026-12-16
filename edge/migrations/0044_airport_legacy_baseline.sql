-- 0044：机场旧逐人票 / 评分 / 认筹的「基线抵扣」。
--
-- 背景：0016 的读回视图与 `airport-write.js` 的计数都是「快照聚合 + 本机行」直接相加。
-- 这依赖「Supabase 的旧逐人行永远不回流 D1」；一旦把 Supabase 里的
-- `airport_votes` / `airport_ratings` / `crowd_airport_pledges` 旧行导入本机表，
-- 快照聚合里已经算过的那一票又会被加一遍。另外 `SUBSCRIPTION_SEEN_SQL` 只看 local 表，
-- 老用户过去投过 / 评过、但 D1 里没有 local 行时会解锁失败 —— 导入后 local 有行自然解锁。
--
-- 方案：给三张本机表各加一个「基线标记」列，旧行导入时只打标记，不改写当前值：
--   * `airport_votes.baseline_agree`    —— NULL = 非基线；0/1 = 导入时 Supabase 旧票的方向
--   * `airport_ratings.baseline_stars`  —— NULL = 非基线；1..5 = 导入时 Supabase 旧星的星数
--   * `crowd_airport_pledges.baseline_present` —— 0 = 非基线；1 = 导入时 Supabase 旧认筹
-- 读侧口径改为：快照基线 + 当前 local 聚合 − 属于快照基线的 local 行。
--   * 票：agrees 减去 baseline_agree = 1 的行；disagrees 减去 baseline_agree = 0 的行。
--   * 星：rating_count 减去 baseline_stars IS NOT NULL 的行；星和减去 sum(baseline_stars)。
--     用户之后改分时 `stars` 被更新，但 `baseline_stars` 保留旧值，于是「旧值」被减掉、
--     「当前值」被加上，净增量正好是改分的影响。
--   * 认筹：joined 减去 baseline_present = 1 的行（同一身份重复点仍是一行，改不动标记）。
-- 以后本机新写的行三列保持 NULL / 0，就是纯粹的增量。
--
-- 幂等：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，照 0022 / 0030 的「建新表 → 复制 → 丢旧表 →
-- 改名 → 重建索引」重建；复制只取旧表已有的列（首跑时新列还不存在，重放时新列走默认值），
-- 所以 `verify-writes-sqlite.mjs` 的整份重放不会炸。已知代价同 0022：手工再重放一遍这份迁移时
-- 基线标记会退回 NULL / 0（行本身不丢）；线上靠 `d1_migrations` 台账只跑一次。
-- 挂在被重建表上的两个视图必须先拆后装（`ALTER TABLE … RENAME` 会重解析引用旧表的视图）。
-- 旧行导入脚本在 `session-tasks/`，不随迁移执行，也不回写任何值。

DROP VIEW IF EXISTS airport_entries_visible;
DROP VIEW IF EXISTS crowd_airports_visible;

-- ---------------------------------------------------------------- 票
CREATE TABLE IF NOT EXISTS airport_votes_v2 (
  entry_id TEXT NOT NULL CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_agree INTEGER CHECK (baseline_agree IS NULL OR baseline_agree IN (0, 1)),
  PRIMARY KEY (entry_id, voter)
) STRICT;

INSERT OR IGNORE INTO airport_votes_v2 (entry_id, voter, agree, created_at)
SELECT entry_id, voter, agree, created_at FROM airport_votes;

DROP TABLE IF EXISTS airport_votes;

ALTER TABLE airport_votes_v2 RENAME TO airport_votes;

-- ---------------------------------------------------------------- 星
CREATE TABLE IF NOT EXISTS airport_ratings_v2 (
  entry_id TEXT NOT NULL CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  stars INTEGER NOT NULL CHECK (stars BETWEEN 1 AND 5),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_stars INTEGER CHECK (baseline_stars IS NULL OR baseline_stars BETWEEN 1 AND 5),
  PRIMARY KEY (entry_id, voter)
) STRICT;

INSERT OR IGNORE INTO airport_ratings_v2 (entry_id, voter, stars, created_at)
SELECT entry_id, voter, stars, created_at FROM airport_ratings;

DROP TABLE IF EXISTS airport_ratings;

ALTER TABLE airport_ratings_v2 RENAME TO airport_ratings;

-- ---------------------------------------------------------------- 认筹
CREATE TABLE IF NOT EXISTS crowd_airport_pledges_v2 (
  crowd_id TEXT NOT NULL CHECK (length(crowd_id) BETWEEN 1 AND 20 AND crowd_id NOT GLOB '*[^0-9]*'),
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_present INTEGER NOT NULL DEFAULT 0 CHECK (baseline_present IN (0, 1)),
  PRIMARY KEY (crowd_id, owner)
) STRICT;

INSERT OR IGNORE INTO crowd_airport_pledges_v2 (crowd_id, owner, created_at)
SELECT crowd_id, owner, created_at FROM crowd_airport_pledges;

DROP TABLE IF EXISTS crowd_airport_pledges;

ALTER TABLE crowd_airport_pledges_v2 RENAME TO crowd_airport_pledges;

-- 逐字照 0016：按身份查「我认过哪些团」。
CREATE INDEX IF NOT EXISTS crowd_airport_pledges_owner_idx
  ON crowd_airport_pledges(owner, created_at DESC);

-- ---------------------------------------------------------------- 机场读回并集
-- 列名 / 列序照 0016 的 `airport_entries_visible`，只改票 / 星的口径：
--   agrees/disagrees = 快照基线 + 当前 local 同边票数 − 属于快照基线的同边 local 票数
--   rating_count     = 快照人数 + 当前 local 行数 − 属于快照基线的 local 行数
--   stars            = (快照均分×快照人数 + 当前 local 星和 − 基线 local 星和) / rating_count
DROP VIEW IF EXISTS airport_entries_visible;

CREATE VIEW airport_entries_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.kind AS kind,
  s.author AS author,
  s.author_id AS author_id,
  s.created_at AS created_at,
  s.approved AS approved,
  s.agrees
    + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.baseline_agree = 0) AS disagrees,
  CASE WHEN s.rating_count
              + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
              - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL)
            = 0 THEN 0
       ELSE round((s.stars * s.rating_count
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = s.id), 0)
                   - coalesce((SELECT sum(r2.baseline_stars) FROM airport_ratings r2 WHERE r2.entry_id = s.id), 0))
                  * 1.0 / (s.rating_count
                   + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
                   - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL)), 2)
  END AS stars,
  s.rating_count
    + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
    - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL) AS rating_count,
  s.detail_json AS detail_json,
  s.snapshot_generation AS snapshot_generation,
  s.has_subscription AS has_subscription
FROM airport_entries_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = s.id)
UNION ALL
SELECT
  e.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(e.id)) || e.id AS source_id_order,
  e.name AS name,
  e.url AS url,
  e.summary AS summary,
  e.kind AS kind,
  e.author AS author,
  e.author_id AS author_id,
  e.created_at AS created_at,
  coalesce(s.approved, e.approved) AS approved,
  coalesce(s.agrees, 0)
    + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 1)
    - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.baseline_agree = 1) AS agrees,
  coalesce(s.disagrees, 0)
    + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 0)
    - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.baseline_agree = 0) AS disagrees,
  CASE WHEN coalesce(s.rating_count, 0)
              + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
              - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL)
            = 0 THEN 0
       ELSE round((coalesce(s.stars, 0) * coalesce(s.rating_count, 0)
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = e.id), 0)
                   - coalesce((SELECT sum(r2.baseline_stars) FROM airport_ratings r2 WHERE r2.entry_id = e.id), 0))
                  * 1.0 / (coalesce(s.rating_count, 0)
                   + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
                   - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL)), 2)
  END AS stars,
  coalesce(s.rating_count, 0)
    + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
    - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL) AS rating_count,
  e.detail_json AS detail_json,
  'local' AS snapshot_generation,
  CASE WHEN trim(e.subscribe_url) <> '' THEN 1 ELSE 0 END AS has_subscription
FROM airport_entries e
LEFT JOIN airport_entries_snapshot s ON s.id = e.id;

-- ---------------------------------------------------------------- 众筹读回并集
-- 列名 / 列序照 0016 的 `crowd_airports_visible`，只把 joined（以及 funded 判定里的 joined）
-- 改成「快照基线 + 当前 local 认筹 − 属于快照基线的 local 认筹」。
DROP VIEW IF EXISTS crowd_airports_visible;

CREATE VIEW crowd_airports_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.share AS share,
  s.author AS author,
  s.author_id AS author_id,
  s.target AS target,
  CASE WHEN s.status = 'open'
        AND s."joined"
          + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id)
          - (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id AND p.baseline_present = 1)
          >= s.target
       THEN 'funded' ELSE s.status END AS status,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.period AS period,
  s.total_price AS total_price,
  s.details AS details,
  s.group_id AS group_id,
  s."joined"
    + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id)
    - (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id AND p.baseline_present = 1) AS joined,
  s.snapshot_generation AS snapshot_generation
FROM crowd_airports_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM crowd_airports c WHERE c.id = s.id)
UNION ALL
SELECT
  c.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
  c.name AS name,
  c.url AS url,
  c.summary AS summary,
  c.share AS share,
  c.author AS author,
  c.author_id AS author_id,
  c.target AS target,
  CASE WHEN c.status <> 'open' THEN c.status
       WHEN coalesce(s.status, 'open') <> 'open' THEN s.status
       WHEN coalesce(s."joined", 0)
          + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id)
          - (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id AND p.baseline_present = 1)
          >= c.target
       THEN 'funded'
       ELSE 'open' END AS status,
  c.created_at AS created_at,
  c.updated_at AS updated_at,
  CASE WHEN c.period <> '' THEN c.period ELSE coalesce(s.period, '') END AS period,
  coalesce(c.total_price, s.total_price) AS total_price,
  CASE WHEN c.details <> '' THEN c.details ELSE coalesce(s.details, '') END AS details,
  coalesce(c.group_id, s.group_id) AS group_id,
  coalesce(s."joined", 0)
    + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id)
    - (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id AND p.baseline_present = 1) AS joined,
  'local' AS snapshot_generation
FROM crowd_airports c
LEFT JOIN crowd_airports_snapshot s ON s.id = c.id;
