-- 0072：旧逐人票里 `#<数字>` 形态的 voter/actor 回填为当前 D1 身份号。
--
-- 背景：旧客户端/历史数据里有一小批逐人票把身份写成 `#<canta_users.id>`（如 `#10108`）。
-- 0049 导入后这些行保留原字符串，聚合计数正确（基线行净增量 0），但带 token 的读侧按
-- `voter = 当前 identity.userId` 匹配不到，`my_vote` / `mine` 点不亮，撤票/重投会按新票处理。
--
-- 规则（只有能证明的才回填）：
--   * 只处理 `#<十进制数字>`，且数字部分必须是 `identity_principal_alias.real_user_id`
--     （存量导入的真实 canta_users.id，对应 D1 当前身份）；
--   * 同目标已经存在规范化身份行时不动（`NOT EXISTS`）：该用户本来就已能被识别，保留原行
--     不影响计数（原行仍是基线、净增量 0），也避免主键冲突/重复；
--   * 只改 voter / actor 列，不改 active / baseline_* / created_at 等任何计数或时间列；
--   * 主键变更在单行 UPDATE 内完成；行数、基线数、视图聚合均不变。
--
-- 幂等：回填后再跑，`voter` 已不带 `#`，WHERE 不再命中；冲突行因 `NOT EXISTS` 继续跳过。
-- 回滚：本次更新不丢信息（仅去掉 `#`），备份由 session-tasks 数据脚本在应用前导出完整 8 表。

-- ---------------------------------------------------------------- 方案票
UPDATE plan_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(plan_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM plan_votes x
      WHERE x.plan_id = plan_votes.plan_id
        AND x.voter = substr(plan_votes.voter, 2)
   );

-- ---------------------------------------------------------------- 包投票
UPDATE package_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(package_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM package_votes x
      WHERE x.pkg = package_votes.pkg
        AND x.voter = substr(package_votes.voter, 2)
   );

-- ---------------------------------------------------------------- 描述修正票
UPDATE description_fix_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(description_fix_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM description_fix_votes x
      WHERE x.fix_id = description_fix_votes.fix_id
        AND x.voter = substr(description_fix_votes.voter, 2)
   );

-- ---------------------------------------------------------------- 推荐票
UPDATE recommend_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(recommend_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM recommend_votes x
      WHERE x.suggestion_id = recommend_votes.suggestion_id
        AND x.voter = substr(recommend_votes.voter, 2)
   );

-- ---------------------------------------------------------------- 帖子点赞
UPDATE post_likes
   SET actor = substr(actor, 2)
 WHERE actor GLOB '#[0-9]*'
   AND substr(actor, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(post_likes.actor, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM post_likes x
      WHERE x.post_id = post_likes.post_id
        AND x.actor = substr(post_likes.actor, 2)
   );

-- ---------------------------------------------------------------- 级别修正票
UPDATE level_fix_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(level_fix_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM level_fix_votes x
      WHERE x.fix_id = level_fix_votes.fix_id
        AND x.voter = substr(level_fix_votes.voter, 2)
   );

-- ---------------------------------------------------------------- 三维度选票
UPDATE level_fix_ballots
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(level_fix_ballots.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM level_fix_ballots x
      WHERE x.pkg = level_fix_ballots.pkg
        AND x.dimension = level_fix_ballots.dimension
        AND x.voter = substr(level_fix_ballots.voter, 2)
   );

-- ---------------------------------------------------------------- 包新增票
UPDATE package_addition_votes
   SET voter = substr(voter, 2)
 WHERE voter GLOB '#[0-9]*'
   AND substr(voter, 2) NOT GLOB '*[^0-9]*'
   AND EXISTS (
     SELECT 1 FROM identity_principal_alias a
      WHERE CAST(a.real_user_id AS TEXT) = substr(package_addition_votes.voter, 2)
   )
   AND NOT EXISTS (
     SELECT 1 FROM package_addition_votes x
      WHERE x.addition_id = package_addition_votes.addition_id
        AND x.voter = substr(package_addition_votes.voter, 2)
   );
