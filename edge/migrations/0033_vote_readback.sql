-- 投票域的「写在本机、读还压在投影上」那三个缺口（0033）。
--
-- 背景：Supabase 数据面整体 402 之后，包投票（0010 的 `package_votes`）、级别修正行（0013 的
-- `level_fixes`）、三维度选票（0013 的 `level_fix_ballots`）都已经在边缘**写**进去了，但读侧
-- `snapshot-read.js` 这三条路由只查 `*_snapshot` 投影 —— 投影是 `snapshot-refresh` 整表覆盖的
-- 上游快照，本机刚写的那几行永远不在里面。现象就是「我刚投的那一票投完就消失」：写成功、点开
-- 这一页又变回没人投过。
--
-- 做法与 0015 / 0023 / 0025 / 0031 完全一致：**投影一个字不改**，另起三个并集视图，读侧把这三条
-- 路由的 `FROM` 换成视图（`ROUTES[…].view`），清单校验（`readyManifest` 的 `count(*)`）仍然只核
-- 投影表 —— 视图会比投影多出本机写入的行，拿视图去核 `row_count` 会让整个域 fail-closed。
--
-- 三条规矩，三条都不能破：
--
--  1. **列名与列序逐字沿用投影表**（0003 声明的顺序）。`snapshot-read.js` 按列名取，而
--     `CREATE VIEW` 改列序不会报错，只会让字段错位 —— 那是这一层最贵的一种错。
--  2. **一个包（一条提案 / 一档选项）只出一行**。投影那一支是上游算好的**基线**（历史票拆不回
--     逐个人，见 0010 的头注释），本机新票在 0010 / 0013 的票表里，两边都出会变成两行同样的东西。
--     所以：投影行 = 基线 + 本机票；本机行只在「投影里根本没有这一格」时出现。这与
--     `vote-write.js` / `levelfix-write.js` 回给客户端的那几个数是**同一个式子**。
--  3. **没有任何身份列**。票表里的 `voter` 只用来**计数**，不进视图（它会进 `?package=` 的
--     WHERE 子句之外什么都不沾）。「我投过哪一档」由读口按请求头 token 单独查（见
--     `snapshot-read.js` 的 `my_choice`），不靠这两张视图。
--
-- 幂等：`DROP VIEW IF EXISTS` + `CREATE VIEW`，整份重放两遍不炸（`verify-writes-sqlite.mjs`
-- 第二轮就是这么跑）。不碰 `package_votes_snapshot` / `level_fixes_snapshot` /
-- `level_fix_ballots_snapshot`，不碰 0010 / 0013 的票表，不改 0003。

-- ---------------------------------------------------------------- 包投票（package_votes_visible）
-- 列序照 0003 的 `package_votes_snapshot`：pkg, source_id_order, yes_votes, no_votes, unknown_votes,
-- total_votes, snapshot_generation。
--
-- 三态照原表：`can_remove = 1` 可以删、`= 0` 不可以删、`IS NULL` 不知道（「不知道」不进 yes/no
-- 任何比例，所以它单独一格）。`total_votes` 用三格相加现算，而不是沿用投影那一格：本机行把三格
-- 都改了，合计必须跟着改，否则 `total_votes` 会小于实际票数。
--
-- 本机那一支的分页键：聚合行没有 id，用 `min(rowid)`（0010 的表是 STRICT 但没有 WITHOUT ROWID，
-- 所以有 rowid）补零到 128 位。为什么不用 `printf('%0128d', …)`：与 0009 / 0023 同一条理由，
-- `%d` 走 int64，补出来的键有可能与值对不上，游标翻页会跳页。`rowid` 只用来排序与翻页，
-- 不含任何身份信息（也不是 `voter`）。
DROP VIEW IF EXISTS package_votes_visible;

CREATE VIEW package_votes_visible AS
SELECT
  s.pkg AS pkg,
  s.source_id_order AS source_id_order,
  s.yes_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove = 1) AS yes_votes,
  s.no_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove = 0) AS no_votes,
  s.unknown_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove IS NULL) AS unknown_votes,
  s.yes_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove = 1)
    + s.no_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove = 0)
    + s.unknown_votes + (SELECT count(*) FROM package_votes v WHERE v.pkg = s.pkg AND v.can_remove IS NULL)
    AS total_votes,
  s.snapshot_generation AS snapshot_generation
FROM package_votes_snapshot s
UNION ALL
SELECT
  v.pkg AS pkg,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(v.rowid) AS TEXT))) || CAST(min(v.rowid) AS TEXT) AS source_id_order,
  sum(CASE WHEN v.can_remove = 1 THEN 1 ELSE 0 END) AS yes_votes,
  sum(CASE WHEN v.can_remove = 0 THEN 1 ELSE 0 END) AS no_votes,
  sum(CASE WHEN v.can_remove IS NULL THEN 1 ELSE 0 END) AS unknown_votes,
  count(*) AS total_votes,
  'local' AS snapshot_generation
FROM package_votes v
-- 投影里已经有这个包时，本机那几票已经算进上面那一支的基线里了，这里不能再出一行。
WHERE NOT EXISTS (SELECT 1 FROM package_votes_snapshot s WHERE s.pkg = v.pkg)
GROUP BY v.pkg;

-- ---------------------------------------------------------------- 级别修正行（level_fixes_visible）
-- 列序照 0003 的 `level_fixes_snapshot`：id, source_id_order, pkg, removal, impact, system_app,
-- notes_json, author, author_id, applied, applied_at, superseded_at, created_at, updated_at,
-- agrees, disagrees, snapshot_generation。
--
-- 两处口径：
--   * 票数：投影那一支是上游算好的基线，本机新票在 0013 的 `level_fix_votes` 里，两段都要加 ——
--     否则给一条历史提案投的票在列表里永远不显示（与 0023 给推荐 / 描述修正补票数同型）。
--   * `notes_json`：投影里是上游的 jsonb（`{维度: 说明}`）；本机表 0013 只有一个 `note` 文本列
--     （结算时从选票里取出来的一句依据）。所以本机行拼成 `{"zh": note, "en": note}`，空备注就是 `{}` ——
--     与 Supabase 的 `level_fix_add`（`jsonb_build_object('zh', note, 'en', note)`）**逐字同形**，
--     客户端 `LevelFix.note(language, fallback="en")` 两种界面语言都取得到同一句话。
--
-- 本机行的 id 是「毫秒 ×1000 + 三位随机数」（16 位十进制，见 `levelfix-write.js` 的
-- `newLocalFixId`），与投影那一边的上游 id 同一个补零式子。
DROP VIEW IF EXISTS level_fixes_visible;

CREATE VIEW level_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.removal AS removal,
  s.impact AS impact,
  s.system_app AS system_app,
  s.notes_json AS notes_json,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.applied_at AS applied_at,
  s.superseded_at AS superseded_at,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.agrees + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM level_fixes_snapshot s
UNION ALL
SELECT
  w.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(w.id)) || w.id AS source_id_order,
  w.pkg AS pkg,
  w.removal AS removal,
  w.impact AS impact,
  w.system_app AS system_app,
  CASE WHEN w.note = '' THEN '{}' ELSE json_object('zh', w.note, 'en', w.note) END AS notes_json,
  w.author AS author,
  w.author_id AS author_id,
  w.applied AS applied,
  w.applied_at AS applied_at,
  w.superseded_at AS superseded_at,
  w.created_at AS created_at,
  w.updated_at AS updated_at,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM level_fixes w
-- 同上：本机 id 与上游 id 不会撞，但万一撞了以投影那一行为准（本机行只是本地记账）。
WHERE NOT EXISTS (SELECT 1 FROM level_fixes_snapshot s WHERE s.id = w.id);

-- ---------------------------------------------------------------- 三维度选票（level_fix_ballots_visible）
-- 列序照 0003 的 `level_fix_ballots_snapshot`：pkg, dimension, choice, votes, source_id_order,
-- snapshot_generation。
--
-- 一行 = 一个 (包, 维度, 选项) 的票数。投影那一支是上游的基线合计，本机那一支是 0013 里
-- `level_fix_ballots` 按同样三格分组的计数；两边都有的格子合成一格（基线 + 本机票），
-- 只有本机有的格子（`unknown` 全都是本机的：上游从不收它）由第二支单独出。
--
-- 本机那一支的分页键同样是 `min(rowid)` 补零，理由见上面 `package_votes_visible`。
DROP VIEW IF EXISTS level_fix_ballots_visible;

CREATE VIEW level_fix_ballots_visible AS
SELECT
  s.pkg AS pkg,
  s.dimension AS dimension,
  s.choice AS choice,
  s.votes + (SELECT count(*) FROM level_fix_ballots b
              WHERE b.pkg = s.pkg AND b.dimension = s.dimension AND b.choice = s.choice) AS votes,
  s.source_id_order AS source_id_order,
  s.snapshot_generation AS snapshot_generation
FROM level_fix_ballots_snapshot s
UNION ALL
SELECT
  b.pkg AS pkg,
  b.dimension AS dimension,
  b.choice AS choice,
  count(*) AS votes,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(b.rowid) AS TEXT))) || CAST(min(b.rowid) AS TEXT) AS source_id_order,
  'local' AS snapshot_generation
FROM level_fix_ballots b
WHERE NOT EXISTS (
  SELECT 1 FROM level_fix_ballots_snapshot s
   WHERE s.pkg = b.pkg AND s.dimension = b.dimension AND s.choice = b.choice
)
GROUP BY b.pkg, b.dimension, b.choice;
