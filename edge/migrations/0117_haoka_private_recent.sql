-- 0117: latest backend NewProduct rows shown on the in-app shelf updates page.
CREATE TABLE IF NOT EXISTS haoka_private_recent (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  new_products_json TEXT NOT NULL DEFAULT '[]',
  updated_at TEXT NOT NULL DEFAULT ''
);
