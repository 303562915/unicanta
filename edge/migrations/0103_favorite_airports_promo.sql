-- 0103：收藏机场活动邮件提醒的基线
--
-- notified_promo 存上次已通知/见过的活动签名；NULL = 迁移后还没建基线，
-- 第一次定时检查只记录不发信，避免把存量里的旧活动一次性群发。
ALTER TABLE favorite_airports ADD COLUMN notified_promo TEXT;
