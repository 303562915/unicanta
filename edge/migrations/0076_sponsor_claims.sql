-- 0076: sponsorship submissions stay out of the public wall until an administrator confirms payment.
CREATE TABLE IF NOT EXISTS sponsor_claims (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 60),
  claimed_amount REAL NOT NULL CHECK (claimed_amount > 0 AND claimed_amount <= 100000),
  name TEXT NOT NULL DEFAULT '' CHECK (length(name) <= 40),
  anonymous INTEGER NOT NULL DEFAULT 0 CHECK (anonymous IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected')),
  confirmed_amount REAL CHECK (confirmed_amount IS NULL OR (confirmed_amount > 0 AND confirmed_amount <= 100000)),
  payment_time TEXT CHECK (payment_time IS NULL OR length(payment_time) BETWEEN 20 AND 40),
  reviewed_at TEXT CHECK (reviewed_at IS NULL OR length(reviewed_at) BETWEEN 20 AND 40),
  reviewer TEXT NOT NULL DEFAULT '' CHECK (length(reviewer) <= 60),
  sponsor_entry_id TEXT CHECK (sponsor_entry_id IS NULL OR (length(sponsor_entry_id) BETWEEN 1 AND 20
    AND sponsor_entry_id NOT GLOB '*[^0-9]*' AND substr(sponsor_entry_id, 1, 1) <> '0'))
) STRICT;

CREATE INDEX IF NOT EXISTS sponsor_claims_status_created_idx
  ON sponsor_claims(status, created_at DESC);
CREATE INDEX IF NOT EXISTS sponsor_claims_owner_created_idx
  ON sponsor_claims(owner, created_at DESC);
