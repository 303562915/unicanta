-- Remove the temporary 0.01 sponsor test entry and its claim.
DELETE FROM sponsor_entries
 WHERE id = '1797581058377105' AND owner = '10003' AND amount_yuan = 0.01;

DELETE FROM sponsor_claims
 WHERE id = '1797581058377105' AND owner = '10003' AND claimed_amount = 0.01;
