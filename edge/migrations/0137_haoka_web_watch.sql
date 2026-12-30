-- Standalone web-page email subscriptions for private SIM/broadband updates.
-- Additive and safe to re-run. Emails are stored only for this web subscription channel.
CREATE TABLE IF NOT EXISTS haoka_web_watch_subscriptions (
  email TEXT PRIMARY KEY NOT NULL,
  email_notify INTEGER NOT NULL DEFAULT 1 CHECK (email_notify IN (0,1)),
  last_event_id INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS haoka_web_watch_categories (
  email TEXT NOT NULL,
  category TEXT NOT NULL,
  baseline_generation INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (email, category)
);
