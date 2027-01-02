-- 0121：记录开发版构建号（例如 dev 2466），主页展示为 `开发版 4.3.0 (dev 2466)`。
-- 空串表示旧客户端未上报；`0` 表示稳定版 / 测试版等非开发版构建。
ALTER TABLE identity_app_version
  ADD COLUMN app_build TEXT NOT NULL DEFAULT ''
  CHECK (length(app_build) <= 20);
