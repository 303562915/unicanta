-- 0040 电池健康上报（小米 bugreport 解析结果）
--
-- 一行 = 一个身份在某次日志采集时间对某机型的一组电池数据。
-- 同一 (user_id, log_capture_time, nickname) 重复上传只更新那一行，不追加重复记录。
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。

CREATE TABLE IF NOT EXISTS battery_reports (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  log_capture_time INTEGER NOT NULL CHECK (log_capture_time > 0),
  phone_brand TEXT NOT NULL DEFAULT '',
  nickname TEXT NOT NULL DEFAULT '',
  system_version TEXT NOT NULL DEFAULT '',
  estimated_battery_capacity INTEGER NOT NULL CHECK (estimated_battery_capacity >= 0),
  last_learned_battery_capacity INTEGER NOT NULL CHECK (last_learned_battery_capacity >= 0),
  min_learned_battery_capacity INTEGER NOT NULL CHECK (min_learned_battery_capacity >= 0),
  max_learned_battery_capacity INTEGER NOT NULL CHECK (max_learned_battery_capacity >= 0),
  design_capacity INTEGER NOT NULL CHECK (design_capacity >= 0),
  hardware_capacity INTEGER NOT NULL CHECK (hardware_capacity >= 0),
  cycle_count INTEGER NOT NULL CHECK (cycle_count >= 0),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_battery_reports_uni
  ON battery_reports (user_id, log_capture_time, nickname);

CREATE INDEX IF NOT EXISTS idx_battery_reports_user_time
  ON battery_reports (user_id, log_capture_time DESC);

CREATE INDEX IF NOT EXISTS idx_battery_reports_time
  ON battery_reports (log_capture_time DESC);
