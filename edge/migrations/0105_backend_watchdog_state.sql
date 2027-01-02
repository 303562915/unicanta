CREATE TABLE IF NOT EXISTS backend_watchdog_state (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  owner TEXT NOT NULL,
  lease_until INTEGER NOT NULL,
  cooldown_until INTEGER NOT NULL DEFAULT 0
);
