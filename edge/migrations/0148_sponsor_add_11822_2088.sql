-- 补录用户 11822 的 20.88 元赞助；旧快照中的 1.88 元记录保留不动。
-- 幂等：固定主键配合 ON CONFLICT，迁移重试不会重复记账。
INSERT INTO sponsor_entries (
  id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
) VALUES (
  '1798918680000001', '11822', 'CoisiniAdidas', 20.88, 0, 'money', '补录捐赠', 0, 0, 'manual', '2027-01-02T03:38:00.000000Z'
)
ON CONFLICT(id) DO NOTHING;
