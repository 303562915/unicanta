-- One-time, anonymous in-app source survey. The opaque id only makes retries idempotent;
-- no account, device, or network identifier is stored with a response.
CREATE TABLE IF NOT EXISTS discovery_source_surveys (
  id TEXT PRIMARY KEY NOT NULL CHECK (
    length(id) = 32 AND id NOT GLOB '*[^0-9a-f]*'
  ),
  source TEXT NOT NULL CHECK (source IN ('douyin', 'coolapk', 'friend', 'other', 'skipped')),
  source_link TEXT NOT NULL DEFAULT '' CHECK (length(source_link) <= 500),
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
) STRICT;
CREATE INDEX IF NOT EXISTS discovery_source_surveys_source_idx
  ON discovery_source_surveys (source, created_at);
