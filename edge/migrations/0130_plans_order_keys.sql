-- 0130：方案列表「取当页主键」的排序索引表。
--
-- plans_visible 的两个分支都带 per-row 反连接（content_deletions、plans 去重）和 content_edits
-- LEFT JOIN。列表第一段只取 id + source_id_order，但 D1 仍会把每一行的这些判断全部读一遍：
-- 2,000 行/次的视图扫描，其中绝大部分是排序键根本用不到的列。
--
-- 这里把「可见方案的 (id, source_id_order)」单独落成一张小表，由现有写入路径的触发器维护：
--   * plans_snapshot 增删改 → 按墓碑与本地同名行决定是否入表；
--   * plans（本机）增删改 → 本地行总是覆盖快照行，删除后回退到快照行；
--   * content_deletions(kind='plan') 增删 → 删除/恢复对应行。
-- 读侧只对「无筛选、无假排序（sort != newest）」的 plans 列表走这张表；有筛选时仍走视图，
-- 因为筛选列不在这张表里。表里只有两个文本列，按 source_id_order 建索引。
--
-- 幂等：表/触发器 IF NOT EXISTS；回填用 UPSERT 覆盖为从视图重算的真实值；CI 重放会重新校准。

CREATE TABLE IF NOT EXISTS plans_order_keys (
  id TEXT PRIMARY KEY NOT NULL,
  source_id_order TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS plans_order_keys_order_idx
  ON plans_order_keys (source_id_order DESC, id DESC);

INSERT INTO plans_order_keys (id, source_id_order)
SELECT id, source_id_order FROM plans_visible
 WHERE 1
ON CONFLICT(id) DO UPDATE SET source_id_order = excluded.source_id_order;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_snapshot_ins
AFTER INSERT ON plans_snapshot
BEGIN
  INSERT INTO plans_order_keys (id, source_id_order)
  SELECT NEW.id, NEW.source_id_order
   WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = NEW.id)
     AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = NEW.id)
  ON CONFLICT(id) DO UPDATE SET source_id_order = excluded.source_id_order;
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_snapshot_del
AFTER DELETE ON plans_snapshot
BEGIN
  DELETE FROM plans_order_keys
   WHERE id = OLD.id
     AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = OLD.id);
  -- 若本地 plans 还有同名行，快照删掉后仍由本地行占位（source_id_order 由 plans 触发器写）。
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_snapshot_upd
AFTER UPDATE OF source_id_order ON plans_snapshot
BEGIN
  UPDATE plans_order_keys SET source_id_order = NEW.source_id_order
   WHERE id = NEW.id
     AND NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = NEW.id)
     AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = NEW.id);
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_local_ins
AFTER INSERT ON plans
BEGIN
  INSERT INTO plans_order_keys (id, source_id_order)
  SELECT NEW.id,
         substr(hex(zeroblob(64)), 1, 128 - length(NEW.id)) || NEW.id
   WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = NEW.id)
  ON CONFLICT(id) DO UPDATE SET source_id_order = excluded.source_id_order;
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_local_del
AFTER DELETE ON plans
BEGIN
  DELETE FROM plans_order_keys WHERE id = OLD.id;
  INSERT INTO plans_order_keys (id, source_id_order)
  SELECT s.id, s.source_id_order FROM plans_snapshot s
   WHERE s.id = OLD.id
     AND NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = s.id)
  ON CONFLICT(id) DO UPDATE SET source_id_order = excluded.source_id_order;
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_tombstone_ins
AFTER INSERT ON content_deletions
WHEN NEW.kind = 'plan'
BEGIN
  DELETE FROM plans_order_keys WHERE id = NEW.id;
END;

CREATE TRIGGER IF NOT EXISTS plans_order_keys_tombstone_del
AFTER DELETE ON content_deletions
WHEN OLD.kind = 'plan'
BEGIN
  INSERT INTO plans_order_keys (id, source_id_order)
  SELECT s.id, s.source_id_order FROM plans_snapshot s
   WHERE s.id = OLD.id
     AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = OLD.id)
  ON CONFLICT(id) DO UPDATE SET source_id_order = excluded.source_id_order;
END;
