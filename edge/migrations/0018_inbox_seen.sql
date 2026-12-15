-- 消息中心（通知）的已读水位（0018）。
--
-- 为什么只有一张表、一个人一个水位：通知内容一律**查询时现算**（comments / comment_likes /
-- plan_votes / post_comments / post_boosts），写侧不加「发通知」的钩子，所以也没有通知明细表。
-- 需要落库的只有一件事：这个人读到哪儿了。
--
-- 主键就是 user_id：一个身份一行，往前推靠 UPDATE，不插第二行。没有行 = 从头算，也就是
-- 「未读数 = created_at > coalesce(seen_at, 0) 的条数」。
--
-- 时间列与 0007/0010/0011/0014 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`）。
-- 定长 + 只有数字与 -/T/:/./Z，所以文本序就是时间序，`seen_at > created_at` 这种比较成立。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。

CREATE TABLE IF NOT EXISTS inbox_seen (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  seen_at TEXT NOT NULL CHECK (length(seen_at) = 27 AND substr(seen_at, 20, 1) = '.'
    AND substr(seen_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(seen_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- ---------------------------------------------------------------- 推导用的索引
-- 现算意味着读侧要按「谁写的 / 谁传的」反查，下面四条索引就是给这四条路径开的口子。
-- 不加的话，`community_comments_shadow` 与三张 `*_snapshot` 会被整表扫一遍 —— 免费额度
-- 5M 行/天，2026-12-15 就是这样挂过一次。

-- 上游影子评论只有 author（显示名），没有 author_id：认「我写的评论」只能按名字等值查。
CREATE INDEX IF NOT EXISTS comment_shadow_author_idx
  ON community_comments_shadow(author)
  WHERE deleted_at IS NULL;

-- 上游方案没有 owner 索引（0002 只建了 brand/model/rom），「我传过的方案」那条要按 owner 收窄。
CREATE INDEX IF NOT EXISTS plans_snapshot_owner_idx
  ON plans_snapshot(owner);

-- 同上：上游帖子按作者收窄。0006 只建了 (category, source_id_order)。
CREATE INDEX IF NOT EXISTS posts_snapshot_author_idx
  ON posts_snapshot(author_id);

-- 推荐条目的详情页落点靠 url 反查 id（与 inbox_page 的 `ref` 同一件事），0002 没有这条索引。
CREATE INDEX IF NOT EXISTS recommendations_snapshot_url_idx
  ON recommendations_snapshot(url);
