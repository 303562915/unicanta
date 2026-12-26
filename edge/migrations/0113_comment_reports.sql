-- 0113: community comment reports and the 10-vote jury ban.
-- One active/resolved case per comment; every judge has one vote per case.
CREATE TABLE IF NOT EXISTS comment_reports (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  comment_source TEXT NOT NULL CHECK (comment_source IN ('supabase', 'edge')),
  comment_id TEXT NOT NULL
    CHECK (length(comment_id) BETWEEN 1 AND 20 AND comment_id NOT GLOB '*[^0-9]*' AND substr(comment_id, 1, 1) <> '0'),
  kind TEXT NOT NULL CHECK (kind IN ('plan', 'app', 'recommend', 'airport')),
  target TEXT NOT NULL CHECK (length(target) BETWEEN 1 AND 200),
  comment_body TEXT NOT NULL DEFAULT '' CHECK (length(comment_body) <= 4000),
  comment_author TEXT NOT NULL DEFAULT '' CHECK (length(comment_author) <= 60),
  comment_author_id TEXT NOT NULL CHECK (length(comment_author_id) BETWEEN 1 AND 60),
  reporter_id TEXT NOT NULL CHECK (length(reporter_id) BETWEEN 1 AND 60),
  reporter_name TEXT NOT NULL DEFAULT '' CHECK (length(reporter_name) <= 64),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'banned')),
  agree_count INTEGER NOT NULL DEFAULT 0 CHECK (agree_count >= 0),
  disagree_count INTEGER NOT NULL DEFAULT 0 CHECK (disagree_count >= 0),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27
    AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  resolved_at TEXT CHECK (
    resolved_at IS NULL OR (
      length(resolved_at) = 27
      AND substr(resolved_at, 20, 1) = '.'
      AND substr(resolved_at, 27, 1) = 'Z'
      AND replace(replace(replace(replace(replace(resolved_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
          NOT GLOB '*[^0-9]*'
    )
  ),
  resolved_user_id TEXT,
  resolved_user_name TEXT NOT NULL DEFAULT '' CHECK (length(resolved_user_name) <= 64),
  UNIQUE (comment_source, comment_id)
) STRICT;

CREATE INDEX IF NOT EXISTS comment_reports_status_created_idx
  ON comment_reports(status, created_at DESC);

CREATE TABLE IF NOT EXISTS comment_report_votes (
  report_id TEXT NOT NULL CHECK (length(report_id) BETWEEN 1 AND 20),
  voter_id TEXT NOT NULL CHECK (length(voter_id) BETWEEN 1 AND 60),
  voter_name TEXT NOT NULL DEFAULT '' CHECK (length(voter_name) <= 64),
  vote INTEGER NOT NULL CHECK (vote IN (-1, 1)),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27
    AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  PRIMARY KEY (report_id, voter_id)
) STRICT;

CREATE INDEX IF NOT EXISTS comment_report_votes_report_idx
  ON comment_report_votes(report_id, created_at ASC);
