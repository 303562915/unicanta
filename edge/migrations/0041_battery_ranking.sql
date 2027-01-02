-- 0041 电池健康排名索引
--
-- 排名查询固定按 nickname + phone_brand 等值过滤、用 cycle_count 区间圈「相近循环」。
-- 这条索引覆盖这些过滤列（范围列之后的 log_capture_time 不参与排序，最终排序由 SQLite 完成）。
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。

CREATE INDEX IF NOT EXISTS idx_battery_reports_ranking
  ON battery_reports (nickname, phone_brand, cycle_count, log_capture_time DESC);
