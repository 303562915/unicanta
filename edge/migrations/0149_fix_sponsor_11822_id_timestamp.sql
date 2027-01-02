-- Align the sponsor entry's timestamp-derived ordering ID with its UTC created_at.
-- Migration 0148 encoded the Beijing-local time as UTC; keep its amount and timestamp unchanged.
UPDATE sponsor_entries
   SET id = '1798861080000001'
 WHERE id = '1798918680000001'
   AND owner = '11822'
   AND amount_yuan = 20.88
   AND created_at = '2027-01-02T03:38:00.000000Z';
