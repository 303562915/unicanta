-- 0143: allow one verified email to identify multiple UniCanta accounts.
-- Each account still has one email/password row; email is no longer unique.
-- Login/recovery challenges are email-level (user_id = ''), while bind challenges stay per account.

CREATE TABLE IF NOT EXISTS user_email_accounts_new (
  user_id TEXT PRIMARY KEY NOT NULL,
  email TEXT NOT NULL COLLATE NOCASE,
  password_salt TEXT NOT NULL,
  password_hash TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO user_email_accounts_new
  (user_id, email, password_salt, password_hash, created_at, updated_at)
SELECT user_id, email, password_salt, password_hash, created_at, updated_at
  FROM user_email_accounts;

DROP TABLE user_email_accounts;
ALTER TABLE user_email_accounts_new RENAME TO user_email_accounts;
CREATE INDEX IF NOT EXISTS user_email_accounts_email_idx
  ON user_email_accounts (email);

CREATE TABLE IF NOT EXISTS user_email_challenges_new (
  email TEXT NOT NULL COLLATE NOCASE,
  purpose TEXT NOT NULL CHECK (purpose IN ('bind', 'recovery', 'login')),
  user_id TEXT NOT NULL DEFAULT '',
  code_fingerprint TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  consumed_at INTEGER,
  PRIMARY KEY (purpose, email, user_id)
) STRICT;

INSERT OR IGNORE INTO user_email_challenges_new
  (email, purpose, user_id, code_fingerprint, created_at, expires_at, attempts, consumed_at)
SELECT email, purpose, COALESCE(user_id, ''), code_fingerprint, created_at, expires_at, attempts, consumed_at
  FROM user_email_challenges;

DROP TABLE user_email_challenges;
ALTER TABLE user_email_challenges_new RENAME TO user_email_challenges;
CREATE INDEX IF NOT EXISTS user_email_challenges_expiry_idx
  ON user_email_challenges (expires_at);
