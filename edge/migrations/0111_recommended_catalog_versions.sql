-- 0111：推荐目录版本历史（W15 真实消费配置的版本/回滚）。
-- 目录本体仍在 recommended_apps_catalog（客户端在线优先读取），本表只追加每次保存/删除/回滚的快照。
CREATE TABLE IF NOT EXISTS recommended_apps_catalog_versions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  version INTEGER NOT NULL CHECK (version >= 1),
  updated TEXT NOT NULL DEFAULT '' CHECK (length(updated) <= 40),
  payload TEXT NOT NULL CHECK (json_valid(payload)),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS recommended_apps_catalog_versions_version_idx
  ON recommended_apps_catalog_versions(version DESC, id DESC);
