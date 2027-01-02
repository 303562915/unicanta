-- 消息中心「互动消息」的已读位置，按「人 + 分类」一行（0099）。
--
-- 0018 的 `inbox_seen` 一个人只有一个 `seen_at`，是整箱一个水位；客户端现在把已读拆成四栏
-- （reply / plan_comment / comment_heart / plan_heart），而游标此前只存在手机本地。
-- 卸载重装 / 清应用数据之后本地游标没了，整段历史通知会被重新算成未读。
-- 这张表把四栏各自的游标落到账号名下，重装后从服务端恢复；只往前推（比大小取晚的）。
--
-- 时间列与 0018 同一口径：UTC 六位微秒定长字符串，文本序即时间序。

CREATE TABLE IF NOT EXISTS inbox_seen_kinds (
  user_id TEXT NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  kind TEXT NOT NULL
    CHECK (kind IN ('reply', 'plan_comment', 'comment_heart', 'plan_heart')),
  seen_at TEXT NOT NULL CHECK (length(seen_at) = 27 AND substr(seen_at, 20, 1) = '.'
    AND substr(seen_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(seen_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (user_id, kind)
) STRICT;
