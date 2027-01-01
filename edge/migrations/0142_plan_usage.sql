-- 0142: record confirmed use of a community plan.
-- One row per (plan, adopter): the owner can see unique people helped, repeat uses,
-- and the latest use without exposing credentials or device identifiers.
CREATE TABLE IF NOT EXISTS plan_usage (
  plan_id TEXT NOT NULL CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  user_id TEXT NOT NULL CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*' AND substr(user_id, 1, 1) <> '0'),
  first_used_at TEXT NOT NULL CHECK (length(first_used_at) = 27 AND substr(first_used_at, 20, 1) = '.' AND substr(first_used_at, 27, 1) = 'Z'),
  last_used_at TEXT NOT NULL CHECK (length(last_used_at) = 27 AND substr(last_used_at, 20, 1) = '.' AND substr(last_used_at, 27, 1) = 'Z'),
  use_count INTEGER NOT NULL DEFAULT 1 CHECK (use_count > 0),
  PRIMARY KEY (plan_id, user_id)
) STRICT;

CREATE INDEX IF NOT EXISTS plan_usage_plan_recent_idx ON plan_usage(plan_id, last_used_at DESC);
CREATE INDEX IF NOT EXISTS plan_usage_user_idx ON plan_usage(user_id, plan_id);
