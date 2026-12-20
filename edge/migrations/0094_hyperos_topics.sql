-- HyperOS announcement preferences live in a separate table so this migration is replay-safe.
-- Existing email subscriptions keep working without ALTER TABLE / duplicate-column hazards.
CREATE TABLE IF NOT EXISTS hyperos_subscription_topics (
  user_id TEXT PRIMARY KEY NOT NULL,
  weekly_progress INTEGER NOT NULL DEFAULT 1 CHECK (weekly_progress IN (0,1)),
  rom_announcements INTEGER NOT NULL DEFAULT 1 CHECK (rom_announcements IN (0,1)),
  hyperos_guides INTEGER NOT NULL DEFAULT 1 CHECK (hyperos_guides IN (0,1)),
  updated_at TEXT NOT NULL DEFAULT ''
) STRICT;
