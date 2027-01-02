-- 0120：主页展示客户端通道（stable / beta / dev）。
-- 旧客户端不带通道字段时保留已有值（见 identity-app-version.js）。
ALTER TABLE identity_app_version
  ADD COLUMN app_channel TEXT NOT NULL DEFAULT ''
  CHECK (app_channel IN ('', 'stable', 'beta', 'dev'));
