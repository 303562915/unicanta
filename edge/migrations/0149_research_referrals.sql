-- Personal invitations are separate from media promotion claims and their manual review rules.
-- Codes are random 192-bit base64url values, never derived from a public account id.
CREATE TABLE IF NOT EXISTS research_invite_codes (
  owner TEXT PRIMARY KEY NOT NULL
    CHECK (length(owner) BETWEEN 1 AND 20 AND owner NOT GLOB '*[^0-9]*'),
  code TEXT NOT NULL UNIQUE
    CHECK (length(code) = 32 AND code NOT GLOB '*[^A-Za-z0-9_-]*'),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27)
) STRICT;

-- The invitee primary key is the lifetime binding: competing requests/codes have one winner.
CREATE TABLE IF NOT EXISTS research_referrals (
  invitee TEXT PRIMARY KEY NOT NULL
    CHECK (length(invitee) BETWEEN 1 AND 20 AND invitee NOT GLOB '*[^0-9]*'),
  inviter TEXT NOT NULL
    CHECK (length(inviter) BETWEEN 1 AND 20 AND inviter NOT GLOB '*[^0-9]*'),
  code TEXT NOT NULL CHECK (length(code) = 32 AND code NOT GLOB '*[^A-Za-z0-9_-]*'),
  redeemed_at TEXT NOT NULL CHECK (length(redeemed_at) = 27),
  CHECK (invitee <> inviter)
) STRICT;
CREATE INDEX IF NOT EXISTS research_referrals_inviter_idx ON research_referrals(inviter, invitee);
CREATE UNIQUE INDEX IF NOT EXISTS points_ledger_research_invite_ref_idx
  ON points_ledger(ref) WHERE reason = 'research_invite';

-- One insertion transaction commits the relation, +50 ledger entry and permanent title together.
-- A failed ledger/title write aborts the relation; a duplicate invitee runs no trigger.
CREATE TRIGGER IF NOT EXISTS research_referral_grants
AFTER INSERT ON research_referrals
BEGIN
  INSERT INTO points_ledger (user_id, delta, reason, ref, created_at)
  VALUES (NEW.inviter, 50, 'research_invite', 'research-invite:' || NEW.invitee, NEW.redeemed_at);

  INSERT INTO title_grant (owner, title, granted_at, expires_at)
  SELECT NEW.inviter, 'promotion_ambassador_l1', NEW.redeemed_at, NULL
   WHERE (SELECT count(*) FROM research_referrals WHERE inviter = NEW.inviter) >= 5
  ON CONFLICT(owner, title) DO UPDATE SET expires_at = NULL WHERE title_grant.expires_at IS NOT NULL;
END;
