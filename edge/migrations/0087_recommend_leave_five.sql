-- 推荐投票继续审核：16 条待审中再通过 11 条，最终只留 5 条未通过。
-- 通过：Sky ADB / InstallerX-Revived / Shizuku-Next / ShizuCoreFetch / ObtainX / FlClash /
--       breezy-weather / PiliPlus / RustDesk / Muse / 哈基米。
-- 保留未通过：venera / Pensum / komikku / MineAPP / 肉呆去广告。
-- 同时把被投票结算改回 applied=false 的 4 条（KeePassDX / ReVanced Manager / 云析 / Komi Store）
-- 重新置为通过；Supabase 侧 applied 已同步处理。
UPDATE recommendations_snapshot SET applied = 1
WHERE id IN (
  '32', '52', '57', '27', '29', '46', '51', '1797497134116496', '33', '34', '47',
  '4', '17', '48', '54'
) AND coalesce(applied, 0) = 0;

UPDATE recommend_suggestions SET applied = 1
WHERE id IN (
  '32', '52', '57', '27', '29', '46', '51', '1797497134116496', '33', '34', '47',
  '4', '17', '48', '54'
) AND coalesce(applied, 0) = 0;
