-- 推广大使申报与人工审核（0148）：证据材料仅本人/审核员可读，获批等级写入 title_grant。
CREATE TABLE IF NOT EXISTS promotion_ambassador_claims (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 40),
  platform TEXT NOT NULL CHECK (platform IN ('coolapk', 'bilibili', 'douyin', 'other')),
  post_url TEXT NOT NULL CHECK (length(post_url) BETWEEN 8 AND 500),
  evidence_url TEXT NOT NULL CHECK (length(evidence_url) BETWEEN 8 AND 500),
  views INTEGER NOT NULL DEFAULT 0 CHECK (views BETWEEN 0 AND 2000000000),
  favorites INTEGER NOT NULL DEFAULT 0 CHECK (favorites BETWEEN 0 AND 2000000000),
  likes INTEGER NOT NULL DEFAULT 0 CHECK (likes BETWEEN 0 AND 2000000000),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 500),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected')),
  requested_level INTEGER NOT NULL CHECK (requested_level BETWEEN 1 AND 3),
  reviewed_level INTEGER CHECK (reviewed_level IS NULL OR reviewed_level BETWEEN 1 AND requested_level),
  review_note TEXT NOT NULL DEFAULT '' CHECK (length(review_note) <= 500),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40),
  reviewed_at TEXT CHECK (reviewed_at IS NULL OR length(reviewed_at) BETWEEN 20 AND 40),
  reviewer TEXT NOT NULL DEFAULT '' CHECK (length(reviewer) <= 80),
  CHECK (
    (status = 'pending' AND reviewed_level IS NULL AND reviewed_at IS NULL AND reviewer = '')
    OR (status = 'approved' AND reviewed_level IS NOT NULL AND reviewed_at IS NOT NULL AND length(reviewer) > 0)
    OR (status = 'rejected' AND reviewed_level IS NULL AND reviewed_at IS NOT NULL AND length(reviewer) > 0 AND length(trim(review_note)) > 0)
  )
) STRICT;
CREATE UNIQUE INDEX IF NOT EXISTS promotion_ambassador_claims_pending_post_idx
  ON promotion_ambassador_claims(owner, post_url) WHERE status = 'pending';
CREATE INDEX IF NOT EXISTS promotion_ambassador_claims_owner_idx
  ON promotion_ambassador_claims(owner, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS promotion_ambassador_claims_status_idx
  ON promotion_ambassador_claims(status, created_at DESC, id DESC);
