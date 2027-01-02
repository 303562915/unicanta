-- 0130：后台用户称号授予沿用 0019 的 title_grant 镜像表。
-- 0019 已创建表；这里补一条索引，让管理员详情和称号读口都按用户快速取数。
CREATE INDEX IF NOT EXISTS title_grant_owner_granted_idx
  ON title_grant(owner, granted_at, title);
