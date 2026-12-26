-- 0116: private agent backend session used by the Worker's own product monitor.
CREATE TABLE IF NOT EXISTS haoka_private_auth (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  token TEXT NOT NULL DEFAULT '',
  expires_at INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL DEFAULT ''
);
