-- One private application per account. A decision must erase the inventory in the same write.
CREATE TABLE IF NOT EXISTS research_applications (
  id TEXT PRIMARY KEY NOT NULL,
  owner TEXT NOT NULL UNIQUE
    CHECK (length(owner) BETWEEN 1 AND 20 AND owner NOT GLOB '*[^0-9]*'),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected')),
  apps_json TEXT,
  created_at TEXT NOT NULL,
  reviewed_at TEXT,
  CHECK (
    (status = 'pending' AND apps_json IS NOT NULL AND json_array_length(apps_json) > 0 AND reviewed_at IS NULL)
    OR (status <> 'pending' AND apps_json IS NULL AND reviewed_at IS NOT NULL)
  )
) STRICT;

CREATE INDEX IF NOT EXISTS research_applications_queue_idx
  ON research_applications(status, created_at DESC, id DESC);
