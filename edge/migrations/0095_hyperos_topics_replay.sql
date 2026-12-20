-- Reassert the topic table after 0094 was already applied on older D1 instances.
-- IF NOT EXISTS keeps local migration replay and future deploys safe.
CREATE TABLE IF NOT EXISTS hyperos_subscription_topics (
  user_id TEXT PRIMARY KEY NOT NULL,
  weekly_progress INTEGER NOT NULL DEFAULT 1 CHECK (weekly_progress IN (0,1)),
  rom_announcements INTEGER NOT NULL DEFAULT 1 CHECK (rom_announcements IN (0,1)),
  hyperos_guides INTEGER NOT NULL DEFAULT 1 CHECK (hyperos_guides IN (0,1)),
  updated_at TEXT NOT NULL DEFAULT ''
) STRICT;
