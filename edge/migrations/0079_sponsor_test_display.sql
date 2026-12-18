-- Temporary test display: approve the 0.01 sponsor claim so it appears on the wall.
-- Safe to replay: the insert is keyed by the claim id and the update only touches a pending claim.
INSERT INTO sponsor_entries (
  id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
)
SELECT id, owner, name, 0.01, 0, 'money', 'test display', anonymous, 0, 'admin', created_at
  FROM sponsor_claims
 WHERE id = '1797581058377105' AND claimed_amount = 0.01 AND status = 'pending'
ON CONFLICT(id) DO NOTHING;

UPDATE sponsor_claims
   SET status = 'approved', confirmed_amount = 0.01, payment_time = created_at,
       reviewed_at = '2026-12-18T08:10:00.000000Z', reviewer = 'admin',
       sponsor_entry_id = id
 WHERE id = '1797581058377105' AND status = 'pending';
