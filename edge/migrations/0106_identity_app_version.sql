-- 0106：记录每个身份最近一次登录时上报的客户端版本。
-- 只存版本号本身（最多 40 字符），不存 token、设备键或 IP；旧客户端不带这个字段时不写入，保留原值。
CREATE TABLE IF NOT EXISTS identity_app_version (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  app_version TEXT NOT NULL CHECK (length(app_version) BETWEEN 1 AND 40),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

CREATE INDEX IF NOT EXISTS identity_app_version_version_idx
  ON identity_app_version(app_version);
