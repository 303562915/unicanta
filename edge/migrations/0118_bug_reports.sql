CREATE TABLE IF NOT EXISTS bug_reports (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL,
  request_id TEXT NOT NULL CHECK (length(request_id) = 36),
  title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 100),
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  images TEXT NOT NULL CHECK (
    json_valid(images) AND json_type(images) = 'array' AND json_array_length(images) <= 5
  ),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'accepted', 'fixed', 'rejected')),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, request_id)
) STRICT;

CREATE INDEX IF NOT EXISTS bug_reports_status_id ON bug_reports (status, id DESC);
CREATE INDEX IF NOT EXISTS bug_reports_user_id ON bug_reports (user_id, id DESC);
