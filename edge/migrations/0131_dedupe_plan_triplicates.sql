-- 0131：清理 0130 迁移上线后方案上传被重复插入三份的存量数据。
--
-- 根因：0130 的 plans_order_keys_local_ins 触发器会额外插入一行，D1 的 meta.changes
-- 因此不再等于 1；旧 submitPlan 用 `meta.changes === 1` 判定插入成功，失败后循环
-- ID_ATTEMPTS（3）次，把同一份方案连续插入三次。这里只合并“内容与时间完全一致”的
-- 多份副本，保留 id 最小的一条，并把票、评论、收藏迁到保留行。
--
-- 幂等：映射表每次重建；没有重复时所有后续语句都是空操作。

DROP TABLE IF EXISTS _plan_dedupe_map;

CREATE TABLE _plan_dedupe_map (
  drop_id TEXT PRIMARY KEY NOT NULL,
  keep_id TEXT NOT NULL
);

WITH ranked AS (
  SELECT id,
         first_value(id) OVER (
           PARTITION BY owner, brand, model, market_name, codename, rom, rom_version,
                        rom_build, sdk, title, note, packages_json, reboot_verified,
                        rebooted_at, reporter, is_test, proof_level, submit_ip, created_at
           ORDER BY CAST(id AS INTEGER), id
         ) AS keep_id,
         row_number() OVER (
           PARTITION BY owner, brand, model, market_name, codename, rom, rom_version,
                        rom_build, sdk, title, note, packages_json, reboot_verified,
                        rebooted_at, reporter, is_test, proof_level, submit_ip, created_at
           ORDER BY CAST(id AS INTEGER), id
         ) AS rn
    FROM plans
)
INSERT INTO _plan_dedupe_map (drop_id, keep_id)
SELECT id, keep_id FROM ranked WHERE rn > 1;

-- 票：先迁到保留行；同一投票人对多份副本各投过一票时只保留保留行已有的一票。
INSERT OR IGNORE INTO plan_votes (plan_id, voter, created_at, baseline_present, active)
SELECT m.keep_id, v.voter, v.created_at, v.baseline_present, v.active
  FROM plan_votes v
  JOIN _plan_dedupe_map m ON m.drop_id = v.plan_id;

DELETE FROM plan_votes
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_map);

-- 评论：target 指向副本的评论统一迁到保留行，计数触发器会同步更新。
UPDATE comments
   SET target = (SELECT m.keep_id FROM _plan_dedupe_map m WHERE m.drop_id = comments.target)
 WHERE kind = 'plan'
   AND target IN (SELECT drop_id FROM _plan_dedupe_map);

-- 收藏：迁移收藏关系；已有保留行收藏时忽略冲突。
INSERT OR IGNORE INTO favorite_items (user_id, kind, item_id, position, created_at, updated_at)
SELECT f.user_id, f.kind, m.keep_id, f.position, f.created_at, f.updated_at
  FROM favorite_items f
  JOIN _plan_dedupe_map m ON f.kind = 'plan' AND f.item_id = m.drop_id;

DELETE FROM favorite_items
 WHERE kind = 'plan'
   AND item_id IN (SELECT drop_id FROM _plan_dedupe_map);

-- 方案说明覆盖（若存在）：先合并到保留行，再删副本的覆盖。
INSERT INTO content_edits (kind, id, payload_json, author_id, updated_at)
SELECT e.kind, m.keep_id, e.payload_json, e.author_id, e.updated_at
  FROM content_edits e
  JOIN _plan_dedupe_map m ON e.kind = 'plan' AND e.id = m.drop_id
ON CONFLICT(kind, id) DO NOTHING;

DELETE FROM content_edits
 WHERE kind = 'plan'
   AND id IN (SELECT drop_id FROM _plan_dedupe_map);

-- 删除副本本身；plans 的删除触发器会清理排序键表。
DELETE FROM plans
 WHERE id IN (SELECT drop_id FROM _plan_dedupe_map);

DELETE FROM plan_vote_stats
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_map)
   AND active_n = 0
   AND adjust_sum = 0;

DELETE FROM plan_comment_stats
 WHERE plan_id IN (SELECT drop_id FROM _plan_dedupe_map)
   AND n = 0;

DROP TABLE _plan_dedupe_map;
