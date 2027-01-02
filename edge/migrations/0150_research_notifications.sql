-- Review delivery is durable across Pages requests and Worker restarts. No app list or email
-- address is copied into the outbox; delivery resolves the current verified account email.
CREATE TABLE IF NOT EXISTS research_notification_outbox (
  application_id TEXT PRIMARY KEY NOT NULL,
  owner TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('approved', 'rejected')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27),
  sent_at TEXT,
  attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  next_attempt_at TEXT NOT NULL CHECK (length(next_attempt_at) = 27),
  lease_until TEXT,
  cancelled INTEGER NOT NULL DEFAULT 0 CHECK (cancelled IN (0, 1))
) STRICT;
CREATE INDEX IF NOT EXISTS research_notification_pending_idx
  ON research_notification_outbox(cancelled, sent_at, next_attempt_at);

CREATE TRIGGER IF NOT EXISTS research_review_notification
AFTER UPDATE OF status ON research_applications
WHEN OLD.status = 'pending' AND NEW.status IN ('approved', 'rejected') AND NEW.reviewed_at IS NOT NULL
BEGIN
  INSERT INTO research_notification_outbox
    (application_id, owner, status, created_at, next_attempt_at)
  VALUES (NEW.id, NEW.owner, NEW.status, NEW.reviewed_at, NEW.reviewed_at)
  ON CONFLICT(application_id) DO NOTHING;
END;
