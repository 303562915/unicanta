-- 后台机场管理：手动调整机场在管理列表 / 公开机场接口里的顺序。
--
-- 不改 airport_entries / airport_entries_snapshot（投影会整表覆盖），单独记顺序。
-- position 越小越靠前；没有记录的行沿用原来的 source_id_order 倒序，排在已排序行之后。
-- 幂等：CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS。

CREATE TABLE IF NOT EXISTS airport_entry_order (
  entry_id TEXT NOT NULL PRIMARY KEY
    CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*' AND substr(entry_id, 1, 1) <> '0'),
  position INTEGER NOT NULL CHECK (position >= 0)
) STRICT;

CREATE INDEX IF NOT EXISTS airport_entry_order_position_idx
  ON airport_entry_order (position);
