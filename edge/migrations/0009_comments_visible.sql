-- 读侧统一视图（0009）：把「Supabase 影子」和「CF 直写」拼成同一条时间线。
--
-- 为什么加：0007 之后新评论直接写 `comments`（D1 是写入权威），但 comment-read.js 只查
-- `community_comments_shadow` 且要求 source_system = 'supabase'。结果是写入成功、读侧不可见 ——
-- 用户发完评论刷新一下就没了。写侧不改，读侧只多认一张表，两边在同一组列上 union。
--
-- 形状差异全在这里抹平，读侧的行校验一条都不放松：
--   * source_system：影子是 'supabase'，`comments` 统一报 'edge'。
--   * source_id：`comments.id` 本来就是十进制 TEXT（0007 的 CHECK 保证 [1-9] 开头、纯数字），直接当 source_id。
--   * source_id_order：读侧要求 128 位纯数字且逐字等于 source_id 左补零。这里用
--     `substr(hex(zeroblob(64)), 1, 128 - length(id)) || id`（hex(zeroblob(64)) 就是 128 个 '0'）。
--     不用 `printf('%0128d', id)`：%d 走 int64，`comments.id` 的 CHECK 允许 20 位，
--     超过 9223372036854775807 会被 printf 截到 9223372036854775807，补零结果和 source_id 对不上，
--     整页会因 invalid_shadow_row 变 503。字符串拼接没有这个上限。
--   * created_at / created_at_order：`comments.created_at` 的 CHECK 已经是 27 位规范串（六位小数 + Z），
--     读侧又要求两者逐字相等，所以同一列取两次。
--   * deleted_at：视图已滤掉墓碑，这一列恒为 NULL，读侧 `deleted_at !== null` 的断言照旧成立。
--
-- 幂等：先 drop 再建 —— 单纯 `CREATE VIEW IF NOT EXISTS` 虽然能重复 apply，但视图一旦建好，
-- 后面同名 CREATE 不会覆盖，改这个视图就只能靠人工 drop。drop + create 让「重复 apply 等于最新定义」。

DROP VIEW IF EXISTS comments_visible;

CREATE VIEW comments_visible AS
SELECT
  source_system,
  source_id,
  source_id_order,
  parent_source_id,
  kind,
  target,
  author,
  device_model,
  system_name,
  body,
  created_at,
  created_at_order,
  deleted_at
FROM community_comments_shadow
WHERE source_system = 'supabase' AND deleted_at IS NULL
UNION ALL
SELECT
  'edge' AS source_system,
  id AS source_id,
  substr(hex(zeroblob(64)), 1, 128 - length(id)) || id AS source_id_order,
  parent_id AS parent_source_id,
  kind AS kind,
  target AS target,
  author AS author,
  device_model AS device_model,
  system_name AS system_name,
  body AS body,
  created_at AS created_at,
  created_at AS created_at_order,
  NULL AS deleted_at
FROM comments
WHERE deleted_at IS NULL
  -- 0007 的 CHECK 只保证「27 位 + 第 20 位是 . + 以 Z 结尾 + 其余都是数字或 -/T/:」，不保证 - 和 T 的位置。
  -- 一行非规范串会让整页抛 invalid_shadow_row 变 503，先在这里滤掉，别让一行坏数据打掉整条线程。
  --
  -- 这里不用「27 个字符类」的 GLOB：D1 实测直接报 `LIKE or GLOB pattern too complex`
  -- （SQLITE_ERROR 7500），整页 503 —— 比它要防的那行坏数据更糟。逐位 substr 是同一个意思，
  -- 但没有模式复杂度限制。
  AND length(created_at) = 27
  AND substr(created_at, 5, 1) = '-'
  AND substr(created_at, 8, 1) = '-'
  AND substr(created_at, 11, 1) = 'T'
  AND substr(created_at, 14, 1) = ':'
  AND substr(created_at, 17, 1) = ':'
  AND substr(created_at, 20, 1) = '.'
  AND substr(created_at, 27, 1) = 'Z';
