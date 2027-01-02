-- 修正 2026-12-23 提交的「输入法」推荐：应用真名是 Xime（仓库 ximeiorg/Xime），
-- 顺便补上简介。分类仍留 tools（recommend_suggestions 的 CHECK 只认那几类，不含 input）。
UPDATE recommend_suggestions
   SET name = 'Xime',
       summary = '基于 Rime 的自用安卓输入法，部分功能由本地 AI 模型驱动，支持五笔 / 拼音 / 自定义方案。',
       updated_at = strftime('%Y-%m-%dT%H:%M:%f000Z', 'now')
 WHERE id = '1797996067783551'
   AND lower(url) = 'https://github.com/ximeiorg/xime';
