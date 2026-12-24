-- 0100：把已经能从 D1 内容行里认出来的机型补进 `identity_profile`。
--
-- 背景：管理后台「用户」页的设备列读 `identity_profile.model/codename`（0017），但客户端每次启动
-- 走的是 `identity-bind`，那条路以前只把设备字段写进 `identity_device_meta`，没写 `identity_profile`。
-- 服务端现已改成两条路都写；本迁移给存量用户补一轮，来源按可信度取：
--   1. `plans`（owner + model + codename，排除测试行）
--   2. `shared_plans`（author_id + model）
--   3. `comments`（author_id + device_model，只看未删除行）
-- 每条候选按用户取优先级最高、时间最新的一条；只补空值，不覆盖已有值，可重复执行。

WITH candidates(owner, model, codename, updated_at, priority) AS (
  SELECT p.owner, p.model, p.codename, p.updated_at, 1
    FROM plans p
   WHERE p.owner <> ''
     AND p.is_test = 0
     AND trim(p.model) <> ''
     AND lower(trim(p.model)) <> 'unknown'
  UNION ALL
  SELECT s.author_id, s.model, '', s.updated_at, 2
    FROM shared_plans s
   WHERE trim(s.model) <> ''
     AND lower(trim(s.model)) <> 'unknown'
  UNION ALL
  SELECT c.author_id, c.device_model, '', c.created_at, 3
    FROM comments c
   WHERE c.deleted_at IS NULL
     AND trim(c.device_model) <> ''
     AND lower(trim(c.device_model)) <> 'unknown'
),
ranked AS (
  SELECT owner, model, codename, updated_at,
         row_number() OVER (PARTITION BY owner ORDER BY priority ASC, updated_at DESC) AS rn
    FROM candidates
)
INSERT INTO identity_profile (user_id, model, codename, updated_at)
SELECT u.user_id,
       substr(r.model, 1, 80),
       substr(CASE WHEN lower(trim(r.codename)) = 'unknown' THEN '' ELSE r.codename END, 1, 80),
       strftime('%Y-%m-%dT%H:%M:%f000Z', 'now')
  FROM ranked r
  JOIN identity_principal u ON u.user_id = r.owner
 WHERE r.rn = 1
ON CONFLICT(user_id) DO UPDATE SET
  model = CASE WHEN identity_profile.model = '' THEN excluded.model ELSE identity_profile.model END,
  codename = CASE WHEN identity_profile.codename = '' THEN excluded.codename ELSE identity_profile.codename END,
  updated_at = excluded.updated_at
WHERE (identity_profile.model = '' AND excluded.model <> '')
   OR (identity_profile.codename = '' AND excluded.codename <> '');
