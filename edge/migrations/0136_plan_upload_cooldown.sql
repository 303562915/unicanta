-- 0136：方案上传冷却期（同一身份两次提交至少间隔 12 小时）。
-- 表按 owner 记最后一次成功上传时间；content-write.js 在提交前检查、成功后更新。
-- 幂等：IF NOT EXISTS；首次从每个身份最新本地方案 updated_at 初始化，已有冷却记录不覆盖。

CREATE TABLE IF NOT EXISTS plan_upload_cooldowns (
  owner TEXT NOT NULL PRIMARY KEY
    CHECK (length(owner) BETWEEN 1 AND 120),
  last_upload_at TEXT NOT NULL
    CHECK (length(last_upload_at) = 27 AND substr(last_upload_at, 20, 1) = '.'
      AND substr(last_upload_at, 27, 1) = 'Z'
      AND replace(replace(replace(replace(replace(last_upload_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
          NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL
    CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
      AND substr(updated_at, 27, 1) = 'Z'
      AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
          NOT GLOB '*[^0-9]*')
) STRICT;

INSERT OR IGNORE INTO plan_upload_cooldowns (owner, last_upload_at, updated_at)
SELECT owner, max(updated_at), max(updated_at)
  FROM plans
 WHERE owner <> ''
 GROUP BY owner
ON CONFLICT(owner) DO UPDATE SET
  last_upload_at = excluded.last_upload_at,
  updated_at = excluded.updated_at;
