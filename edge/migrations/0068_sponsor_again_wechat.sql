-- 0068：把微信 AGAIN 的 10 元赞助补进 App 当前读取的 Cloudflare D1 赞助榜。
-- Supabase 源记录为 id=72；该域全量快照刷新目前被 plans 500 行上限阻塞，故只对齐此行。
-- 重跑安全；row_count 从实际表行数重算，读 API 的完整性门槛保持成立。

INSERT INTO sponsor_entries_snapshot (
  id, source_id_order, owner, name, amount_yuan, amount_exact, token_count,
  kind, anonymous, created_at, snapshot_generation
) VALUES (
  '72', substr(hex(zeroblob(64)), 1, 126) || '72', '', 'AGAIN', 10, 10, 0,
  'money', 0, '2026-12-18T04:31:32.783629Z',
  coalesce((SELECT generation FROM snapshot_metadata WHERE domain = 'sponsor_entries'), 'manual-20261218')
)
ON CONFLICT(id) DO UPDATE SET
  source_id_order = excluded.source_id_order,
  owner = excluded.owner,
  name = excluded.name,
  amount_yuan = excluded.amount_yuan,
  amount_exact = excluded.amount_exact,
  token_count = excluded.token_count,
  kind = excluded.kind,
  anonymous = excluded.anonymous,
  created_at = excluded.created_at,
  snapshot_generation = excluded.snapshot_generation;

INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
VALUES (
  'sponsor_entries', 'manual-20261218-again',
  (SELECT count(*) FROM sponsor_entries_snapshot),
  '2026-12-18T04:31:32.783629Z',
  strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
)
ON CONFLICT(domain) DO UPDATE SET
  generation = excluded.generation,
  row_count = excluded.row_count,
  source_updated_at = excluded.source_updated_at,
  loaded_at = excluded.loaded_at;
