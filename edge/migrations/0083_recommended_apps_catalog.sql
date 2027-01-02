-- 推荐目录的 D1 主数据。客户端有网时从这里读，离线时用本机上一次读到的缓存。
-- 单行 JSON 文档与打包目录同形（version/updated/apps），避免把 UI 字段拆成几十列；
-- 以后改目录只更新这一行，不再需要发版改本地 JSON。
CREATE TABLE IF NOT EXISTS recommended_apps_catalog (
  id TEXT PRIMARY KEY NOT NULL CHECK (id = 'current'),
  version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
  updated TEXT NOT NULL DEFAULT '',
  payload TEXT NOT NULL CHECK (json_valid(payload)),
  updated_at INTEGER NOT NULL CHECK (updated_at >= 0)
) STRICT;
