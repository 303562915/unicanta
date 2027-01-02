-- 0133_airport_snapshot_freshness.sql
--
-- 机场读取视图已经把 D1 本地写入（新增、审核、排序等）并进来，但清单的
-- loaded_at 仍停在 Supabase 刷新停用前。读接口据此发出超过 12 小时的
-- X-Snapshot-Age-Seconds，客户端会丢掉整份仍包含新机场的 D1 响应，退回
-- 不含新机场的静态快照，表现为「社区里没有这家」且点不开。
--
-- 只推进时间戳，不改 snapshot_metadata 的 generation / row_count；快照表
-- 行数仍由读取侧的清单校验，机场的本地行继续由 airport_entries_visible 合并。
UPDATE snapshot_metadata
   SET loaded_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
       source_updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
 WHERE domain = 'airport_entries';
