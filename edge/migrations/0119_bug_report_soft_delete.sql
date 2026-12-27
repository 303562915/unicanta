ALTER TABLE bug_reports ADD COLUMN deleted_at TEXT;
ALTER TABLE bug_reports ADD COLUMN permanent_deleting_at TEXT;

CREATE INDEX IF NOT EXISTS bug_reports_deleted_id ON bug_reports (deleted_at, id DESC);
