-- 0143：按账号记录「互动通知从哪里开始重新算」的清除水位。
--
-- 通知是查询时从评论 / 赞 / 投票现算的，不单独存通知行；清除时只推进这里的个人水位，
-- 来源内容原样保留。读侧同时过滤列表与摘要，旧通知不会在下次请求或换设备后复活。

CREATE TABLE IF NOT EXISTS inbox_clear (
  user_id TEXT PRIMARY KEY NOT NULL,
  cleared_at TEXT NOT NULL
) STRICT;
