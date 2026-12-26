-- Haoka/broadband public catalog watchers. Additive and safe to re-run.
-- The catalog snapshot is server-side; account subscriptions never store an email in these tables.
CREATE TABLE IF NOT EXISTS haoka_catalog_meta (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  generation INTEGER NOT NULL DEFAULT 0,
  complete INTEGER NOT NULL DEFAULT 0,
  last_attempt_at TEXT NOT NULL DEFAULT '',
  last_success_at TEXT NOT NULL DEFAULT '',
  last_error TEXT NOT NULL DEFAULT '',
  product_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS haoka_catalog_snapshot (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  generation INTEGER NOT NULL DEFAULT 0,
  products_json TEXT NOT NULL DEFAULT '[]',
  categories_json TEXT NOT NULL DEFAULT '{}',
  updated_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS haoka_catalog_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  category TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('added','removed')),
  product_id TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  generation INTEGER NOT NULL,
  baseline_generation INTEGER NOT NULL,
  created_at TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS haoka_catalog_events_lookup
  ON haoka_catalog_events(category, id);
CREATE INDEX IF NOT EXISTS haoka_catalog_events_generation_idx
  ON haoka_catalog_events(generation, id);

CREATE TABLE IF NOT EXISTS haoka_watch_subscriptions (
  user_id TEXT PRIMARY KEY NOT NULL,
  email_notify INTEGER NOT NULL DEFAULT 1 CHECK (email_notify IN (0,1)),
  last_event_id INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS haoka_watch_categories (
  user_id TEXT NOT NULL,
  category TEXT NOT NULL,
  baseline_generation INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (user_id, category)
);

CREATE TABLE IF NOT EXISTS haoka_watch_products (
  user_id TEXT NOT NULL,
  product_id TEXT NOT NULL,
  baseline_generation INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (user_id, product_id)
);
