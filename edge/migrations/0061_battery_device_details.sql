-- 0061 电池健康报告硬件详情独立表。
-- 独立表避免改动已有报告主表，旧报告通过查询 LEFT JOIN 自然显示“日志未提供”。
-- IF NOT EXISTS 使迁移重复执行幂等。
CREATE TABLE IF NOT EXISTS battery_report_device_details (
  user_id TEXT NOT NULL CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  log_capture_time INTEGER NOT NULL CHECK (log_capture_time > 0),
  nickname TEXT NOT NULL,
  market_name TEXT NOT NULL DEFAULT '',
  screen_vendor TEXT NOT NULL DEFAULT '',
  screen_size TEXT NOT NULL DEFAULT '',
  memory_size_gb INTEGER NOT NULL DEFAULT 0 CHECK (memory_size_gb >= 0),
  memory_vendor TEXT NOT NULL DEFAULT '',
  storage_size_gb INTEGER NOT NULL DEFAULT 0 CHECK (storage_size_gb >= 0),
  storage_vendor TEXT NOT NULL DEFAULT '',
  storage_model TEXT NOT NULL DEFAULT '',
  storage_health_a TEXT NOT NULL DEFAULT '',
  storage_health_b TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (user_id, log_capture_time, nickname)
) STRICT;

CREATE INDEX IF NOT EXISTS battery_report_device_details_time_idx
  ON battery_report_device_details (log_capture_time DESC);
