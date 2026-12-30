-- 0132：按“内容”而不是“时间戳”清理重复方案。
--
-- 0131 把 created_at / rebooted_at 也放进了分组键，所以同一份方案在不同时间重复上传
-- （例如用户 38040 的 1785/1788/1791，以及 37452 的多组重试）没有被合并。这里改为只按
-- 方案内容分组：作者、机型、ROM、标题、备注、包列表、是否测试；保留 id 最小的一条，
-- 其余从可见视图隐藏，并把票、评论、收藏、说明覆盖迁到保留行。
--
-- 同时覆盖 plans_snapshot 里的历史副本：快照行不能物理删除，用 content_deletions 墓碑隐藏。
-- 幂等：映射表每次重建；没有重复时所有后续语句都是空操作。

DROP TABLE IF EXISTS _plan_dedupe_content_map;

CREATE TABLE _plan_dedupe_content_map (
  drop_id TEXT PRIMARY KEY NOT NULL,
  keep_id TEXT NOT NULL
);

WITH ranked AS (
  SELECT id,
         first_value(id) OVER (
           PARTITION BY owner, brand, model, market_name, codename, rom, rom_version,
                        rom_build, sdk, title, note, packages_json, is_test
           ORDER BY CAST(id AS INTEGER), id
         ) AS keep_id,
         row_number() OVER (
           PARTITION BY owner, brand, model, market_name, codename, rom, rom_version,
                        rom_build, sdk, title, note, packages_json, is_test
           ORDER BY CAST(id AS INTEGER), id
         ) AS rn
    FROM plans_visible
)
INSERT INTO _plan_dedupe_content_map (drop_id, keep_id)
SELECT id, keep_id FROM ranked WHERE rn > 1;

-- 票：迁移到保留行；同一投票人重复时保留保留行已有的一票。
INSERT OR IGNORE INTO plan_votes (plan_id, voter, created_at, baseline_present, active)
SELECT m.keep_id, v.voter, v.created_at, v.baseline_present, v.active
  FROM plan_votes v
  JOIN _plan_dedupe_content_map m ON m.drop_id = v.plan_id;

DELETE FROM plan_votes
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_content_map);

-- 评论：target 指向副本的统一迁到保留行。
UPDATE comments
   SET target = (SELECT m.keep_id FROM _plan_dedupe_content_map m WHERE m.drop_id = comments.target)
 WHERE kind = 'plan'
   AND target IN (SELECT drop_id FROM _plan_dedupe_content_map);

-- 收藏：迁移收藏关系；已有保留行收藏时忽略冲突。
INSERT OR IGNORE INTO favorite_items (user_id, kind, item_id, position, created_at, updated_at)
SELECT f.user_id, f.kind, m.keep_id, f.position, f.created_at, f.updated_at
  FROM favorite_items f
  JOIN _plan_dedupe_content_map m ON f.kind = 'plan' AND f.item_id = m.drop_id;

DELETE FROM favorite_items
 WHERE kind = 'plan'
   AND item_id IN (SELECT drop_id FROM _plan_dedupe_content_map);

-- 方案说明覆盖：先合并到保留行，再删副本覆盖。
INSERT INTO content_edits (kind, id, payload_json, author_id, updated_at)
SELECT e.kind, m.keep_id, e.payload_json, e.author_id, e.updated_at
  FROM content_edits e
  JOIN _plan_dedupe_content_map m ON e.kind = 'plan' AND e.id = m.drop_id
ON CONFLICT(kind, id) DO NOTHING;

DELETE FROM content_edits
 WHERE kind = 'plan'
   AND id IN (SELECT drop_id FROM _plan_dedupe_content_map);

-- 所有副本都加墓碑：本机行删除后若快照里还有同名行，也不会重新冒出来。
INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at)
SELECT 'plan', m.drop_id, coalesce(v.owner, ''),
       strftime('%Y-%m-%dT%H:%M:%f000Z', 'now')
  FROM _plan_dedupe_content_map m
  LEFT JOIN plans_visible v ON v.id = m.drop_id;

-- 删除本机副本；快照副本由上面的墓碑隐藏。
DELETE FROM plans
 WHERE id IN (SELECT drop_id FROM _plan_dedupe_content_map);

DELETE FROM plan_vote_stats
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_content_map)
   AND active_n = 0
   AND adjust_sum = 0;

DELETE FROM plan_comment_stats
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_content_map)
   AND n = 0;

DROP TABLE _plan_dedupe_content_map;
