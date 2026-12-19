-- 官方群自动加入（0091）：新身份一建出来就进「灰度测试群(12)」和「Bug 反馈群(18)」并置顶。
--
-- 原来这件事挂在 Supabase 的 `public.canta_users` AFTER INSERT 触发器上
-- （`20261124000000_auto_join_official_groups.sql` 那一支：对每个新用户 insert conversation_members
-- 并置 pinned_at）。聊天切到 D1 之后，新用户的 principal 是在 D1 里建的（Edge identity-bind），
-- Supabase 那个触发器不会跟过来 —— 不补这一条，切流之后注册的新人不会自动出现在两个官方群里。
--
-- 写成 D1 触发器而不是在 identity.js 里加几行：建号有好几条分支（新 token、新设备、收养、派生影子号），
-- 每条最后都落到 `INSERT INTO identity_principal`；挂在表上只需要一条，也不会漏掉任何一条分支。
--
-- 时间用 SQLite 自己拼 27 位 UTC：`strftime('%f')` 给的是 `SS.SSS`（毫秒），补 `000Z` 凑够六位小数。
-- 12 / 18 两个号写死在下面，与 Supabase 那个触发器（以及 `OfficialGroups` 客户端常量）保持一致。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍。

CREATE TRIGGER IF NOT EXISTS identity_principal_auto_join_official_groups
AFTER INSERT ON identity_principal
BEGIN
  INSERT OR IGNORE INTO conversation_members
    (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
  SELECT c.id,
         NEW.user_id,
         coalesce(NEW.display_name, ''),
         strftime('%Y-%m-%dT%H:%M:%f000Z', 'now'),
         strftime('%Y-%m-%dT%H:%M:%f000Z', 'now'),
         strftime('%Y-%m-%dT%H:%M:%f000Z', 'now'),
         0, '', 0, NULL
    FROM conversations c
   WHERE c.id IN (12, 18)
     AND c.kind = 'group';
END;
