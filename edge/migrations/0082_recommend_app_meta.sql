-- 推荐目录的版本缓存和 UniCanta 完成 APK 网络下载计数。
-- 独立于 recommendations_snapshot：打包目录和社区投稿共用 canonical project URL，
-- 上游快照刷新不覆盖这里的本地下载累计；不保存 token 或设备凭据。
CREATE TABLE IF NOT EXISTS recommend_app_meta (
  project TEXT PRIMARY KEY NOT NULL CHECK(length(project) BETWEEN 8 AND 300),
  latest_version TEXT CHECK(latest_version IS NULL OR length(latest_version) BETWEEN 1 AND 200),
  prerelease INTEGER NOT NULL DEFAULT 0 CHECK(prerelease IN (0, 1)),
  meta_checked_at INTEGER NOT NULL DEFAULT 0 CHECK(meta_checked_at >= 0),
  refresh_lease_until INTEGER NOT NULL DEFAULT 0 CHECK(refresh_lease_until >= 0),
  refresh_retry_after INTEGER NOT NULL DEFAULT 0 CHECK(refresh_retry_after >= 0),
  download_count INTEGER NOT NULL DEFAULT 0 CHECK(download_count >= 0)
) STRICT;

-- event_id 由客户端在一次实际网络下载成功后生成；同一用户的重试不会重复累计。
CREATE TABLE IF NOT EXISTS recommend_app_download_events (
  project TEXT NOT NULL CHECK(length(project) BETWEEN 8 AND 300),
  user_id TEXT NOT NULL CHECK(length(user_id) BETWEEN 1 AND 60),
  event_id TEXT NOT NULL CHECK(length(event_id) = 36),
  created_at INTEGER NOT NULL CHECK(created_at >= 0),
  PRIMARY KEY(project, user_id, event_id)
) STRICT;

-- A successful insert is the only thing that increments the aggregate. Duplicate event ids do not
-- fire the trigger; the event insert and this counter update share the same D1 transaction.
CREATE TRIGGER IF NOT EXISTS recommend_app_download_count_on_event
AFTER INSERT ON recommend_app_download_events
BEGIN
  INSERT INTO recommend_app_meta (project, download_count) VALUES (NEW.project, 1)
  ON CONFLICT(project) DO UPDATE SET download_count = recommend_app_meta.download_count + 1;
END;

-- Leave headroom below GitHub's unauthenticated 60 requests/hour limit for unrelated Worker reads.
CREATE TABLE IF NOT EXISTS recommend_app_meta_api_budget (
  window_start INTEGER PRIMARY KEY NOT NULL CHECK(window_start >= 0),
  used INTEGER NOT NULL DEFAULT 0 CHECK(used >= 0)
) STRICT;
