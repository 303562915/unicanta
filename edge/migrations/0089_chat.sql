-- 聊天域（0089）：`conversations` / `conversation_members` / `messages` / `message_hidden` /
-- `group_rename_log` / `group_avatar_log` 六张表在 D1 的权威副本。
--
-- 原文是 `server/supabase/migrations/` 下 34 个文件拼出来的那一套（基表
-- `20261122200000_social.sql` + 之后每一次 `alter table` 加列）。这里把它们**收敛成当前形状**：
-- 不再重放那串加列历史，因为 SQLite 没有 `ADD COLUMN IF NOT EXISTS`，加列会让 CI 的第二遍重放报错
-- （`0004` 已经把那次一次性豁免用掉了）。
--
-- 为什么表名**不加前缀**：导入脚本要按名字一一对应地把 `public.messages` 搬进 `messages`，
-- 名字相同则脚本、核对查询、日后回灌都只有一份映射；加前缀只会多一层翻译。已核过，这六个名字
-- 与既有 D1 表没有冲突。
--
-- **id 用 INTEGER 而不是 TEXT**，与 0007 / 0029 的取舍不同，理由具体：
--   * 这些号是 Supabase 的 `bigserial`，当前最大值 5,242（`messages`）和 102（`conversations`），
--     离 JS 的 2^53 有十个数量级；`plan_id_seq` 那种「毫秒 ×1000 + 随机数」的 16 位号不存在这里。
--   * 聊天页每一条读口都是「按 id 翻页 + 按 id 倒序取最后一条」。TEXT 存号会让 `'999' > '1000'`
--     成立，必须 `CAST(id AS INTEGER)` 才能排对，而那一步会让 `(conversation_id, id)` 索引失效 ——
--     `conversations_for` 每次要扫完全部消息才能算出「最后一条」，这在大群里是灾难。
--   * INTEGER 主键即 rowid，区间扫是索引直读。
--
-- 时间列一律 0007 那套 27 位定长 UTC（`YYYY-MM-DDTHH:MM:SS.ssssssZ`），与 comments / posts /
-- shared_plans 同口径。27 位而不是 24 位的原因很具体：聊天按 `created_at` 算未读、按它排序，
-- Supabase 那边是微秒精度的 `timestamptz`，截成毫秒会让同毫秒的多条消息在两条端上排出不同顺序
-- —— 影子读阶段这种差异会被当成 bug 反复排查。ISO 字符串按字典序比较即按时间比较。
--
-- 外键一律不写，同 0005 / 0029：D1 的外键要每条连接上都开着才算数，写进 schema 会造出一个只在部分
-- 运行时成立的规则。级联删除在代码里做（退群最后一人走掉时删会话与消息）。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。

-- ---------------------------------------------------------------------------------------------
-- conversations：一行一个会话（私聊或群）
-- ---------------------------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS conversations (
  id INTEGER PRIMARY KEY NOT NULL,
  -- 原文 `20161122200000` 那张是 `'dm'` 默认，`20261123190000_group_admin.sql` 之后出现 `'group'`。
  -- 只这两态：第三种态没有代码会写，约束在这里是为了让「kind 写歪了」当场炸，而不是画出空会话。
  kind TEXT NOT NULL DEFAULT 'dm' CHECK (kind IN ('dm', 'group')),
  title TEXT NOT NULL DEFAULT '' CHECK (length(title) <= 120),
  created_by TEXT NOT NULL DEFAULT '' CHECK (length(created_by) <= 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 列表排序键（`pinned desc, last_message_at desc`）。发消息时推一次，与会话行同一次写。
  last_message_at TEXT NOT NULL CHECK (length(last_message_at) = 27 AND substr(last_message_at, 20, 1) = '.'
    AND substr(last_message_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_message_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  announcement TEXT NOT NULL DEFAULT '' CHECK (length(announcement) <= 2000),
  -- 群邀请码：`group_invite_create` 生成，`group_invite_join` 按它进群。私聊恒为 NULL。
  invite_code TEXT CHECK (invite_code IS NULL OR length(invite_code) BETWEEN 1 AND 32),
  intro TEXT NOT NULL DEFAULT '' CHECK (length(intro) <= 600),
  allow_image INTEGER NOT NULL DEFAULT 0 CHECK (allow_image IN (0, 1)),
  avatar TEXT NOT NULL DEFAULT '' CHECK (length(avatar) <= 500)
) STRICT;

-- 列表口径 `last_message_at desc, id desc`（`conversations_for` 的排序）。
CREATE INDEX IF NOT EXISTS conversations_last_idx ON conversations (last_message_at DESC, id DESC);
-- `group_invite_join` 按邀请码找会话，一行一次主键外的等值查询。
CREATE UNIQUE INDEX IF NOT EXISTS conversations_invite_idx
  ON conversations (invite_code) WHERE invite_code IS NOT NULL;

-- ---------------------------------------------------------------------------------------------
-- conversation_members：一行 = 某人在某会话里的状态
-- ---------------------------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS conversation_members (
  conversation_id INTEGER NOT NULL,
  member TEXT NOT NULL CHECK (length(member) BETWEEN 1 AND 60),
  member_name TEXT NOT NULL DEFAULT '' CHECK (length(member_name) <= 60),
  joined_at TEXT NOT NULL CHECK (length(joined_at) = 27 AND substr(joined_at, 20, 1) = '.'
    AND substr(joined_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(joined_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 未读的基准：`messages_for` 拿它和 message.id 比，不按时间比。
  last_read_at TEXT NOT NULL CHECK (length(last_read_at) = 27 AND substr(last_read_at, 20, 1) = '.'
    AND substr(last_read_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_read_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 置顶：非 NULL 即置顶，值本身只是记录何时置的（`conversations_for` 只判空）。
  pinned_at TEXT CHECK (pinned_at IS NULL OR (length(pinned_at) = 27 AND substr(pinned_at, 20, 1) = '.'
    AND substr(pinned_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(pinned_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  muted INTEGER NOT NULL DEFAULT 0 CHECK (muted IN (0, 1)),
  -- 我在这个群里的昵称（不改别人看到的名字，只改我自己在这条会话里的显示）。
  nickname TEXT NOT NULL DEFAULT '' CHECK (length(nickname) <= 60),
  -- 折叠（收进「不常用」那一格）。
  folded INTEGER NOT NULL DEFAULT 0 CHECK (folded IN (0, 1)),
  -- 「正在输入」：非 NULL 且足够新才算。客户端 `conversation_live` 每几秒读一次。
  typing_at TEXT CHECK (typing_at IS NULL OR (length(typing_at) = 27 AND substr(typing_at, 20, 1) = '.'
    AND substr(typing_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(typing_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  PRIMARY KEY (conversation_id, member)
) STRICT;

-- 唯一高频入口：`conversations_for` / 每个读口都要先判「我是不是这个会话的成员」。
-- 按 member 反查会话，覆盖（member, conversation_id）两列，索引本身就能出结果。
CREATE INDEX IF NOT EXISTS conversation_members_member_idx
  ON conversation_members (member, conversation_id);
-- `conversation_detail` 按入群时间出成员名单（`order by joined_at asc, member asc limit 200`）。
CREATE INDEX IF NOT EXISTS conversation_members_joined_idx
  ON conversation_members (conversation_id, joined_at, member);

-- ---------------------------------------------------------------------------------------------
-- messages：一行一条消息
-- ---------------------------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS messages (
  id INTEGER PRIMARY KEY NOT NULL,
  conversation_id INTEGER NOT NULL,
  sender TEXT NOT NULL CHECK (length(sender) BETWEEN 1 AND 60),
  sender_name TEXT NOT NULL DEFAULT '' CHECK (length(sender_name) <= 60),
  -- 原文无长度上限（`body text not null`）。这里给 8000，是「一条消息」的合理上限；
  -- 真正挡住超长正文的是写接口（原 `message_send` 的 2000 字截断），不是这条约束。
  body TEXT NOT NULL CHECK (length(body) <= 8000),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 撤回是标记，不是删行（`message_delete` 只把它置 1）：删了会让客户端手上那条 id 凭空消失。
  removed INTEGER NOT NULL DEFAULT 0 CHECK (removed IN (0, 1)),
  -- 原文 `kind` 默认 `'text'`；图片、分享方案、卡片各有取值，后端只当日志用，正文照样在 body 里。
  kind TEXT NOT NULL DEFAULT 'text' CHECK (length(kind) BETWEEN 1 AND 32),
  -- 原 `mentions text[]`：D1 里存 JSON 数组 `["10001","10002"]`，读侧 JSON.parse。
  -- `json_valid` 挡住写坏的字串，`json_type = 'array'` 挡住 `{}` / `"x"` / `1`。
  mentions_json TEXT NOT NULL DEFAULT '[]'
    CHECK (json_valid(mentions_json))
    CHECK (json_type(mentions_json) = 'array'),
  reply_to INTEGER,
  -- 置顶消息：非 NULL 即置顶。
  pinned_at TEXT CHECK (pinned_at IS NULL OR (length(pinned_at) = 27 AND substr(pinned_at, 20, 1) = '.'
    AND substr(pinned_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(pinned_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  pinned_by TEXT NOT NULL DEFAULT '' CHECK (length(pinned_by) <= 60)
) STRICT;

-- 聊天页主查询：某会话按 id 翻页（`messages_for` / `messages_before` / `messages_after`）。
-- INTEGER 主键 + 两列索引，`where conversation_id = ? and id > ? order by id` 走一次区间扫。
CREATE INDEX IF NOT EXISTS messages_conversation_idx ON messages (conversation_id, id);
-- 置顶消息列表（`messages_pinned`）与「这一会话有没有置顶」：部分索引只收置顶那几行。
CREATE INDEX IF NOT EXISTS messages_pinned_idx
  ON messages (conversation_id, pinned_at DESC) WHERE pinned_at IS NOT NULL;
-- 全站按时间（运营核对、清理任务）。
CREATE INDEX IF NOT EXISTS messages_created_idx ON messages (created_at);
-- 引用回复：`messages_for` 会按 `reply_to` 回查被引用的那一条（原文 `left join messages r on r.id = m.reply_to`）。
CREATE INDEX IF NOT EXISTS messages_reply_idx ON messages (reply_to) WHERE reply_to IS NOT NULL;

-- ---------------------------------------------------------------------------------------------
-- message_hidden：「这一条对我来说不显示」
-- ---------------------------------------------------------------------------------------------

-- 原文在 `private.message_hidden`（164k 行 / 23 MB，聊天域里最大的一张）。不是业务内容，是每个人
-- 自己的可见性掩码：进群时把之前的历史整段掩掉，就是它长成这样子的原因。
--
-- 主键改成 (message_id, owner) 而不是原表的自增 id：那张表的自增 id 从来没有被谁引用过，而查询
-- 永远是「这条消息对这个人是否隐藏」+「这个会话里我掩了哪些」两个方向，主键直接覆盖前者。
CREATE TABLE IF NOT EXISTS message_hidden (
  message_id INTEGER NOT NULL,
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (message_id, owner)
) STRICT;

-- 反方向：`messages_for` 要排除「我掩掉的那些」，按 owner 收一遍再和消息集求差。
CREATE INDEX IF NOT EXISTS message_hidden_owner_idx ON message_hidden (owner, message_id);

-- ---------------------------------------------------------------------------------------------
-- 群改名 / 换头像的审计日志
-- ---------------------------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS group_rename_log (
  id INTEGER PRIMARY KEY NOT NULL,
  conversation_id INTEGER NOT NULL,
  member TEXT NOT NULL CHECK (length(member) BETWEEN 1 AND 60),
  old_title TEXT NOT NULL DEFAULT '' CHECK (length(old_title) <= 120),
  new_title TEXT NOT NULL DEFAULT '' CHECK (length(new_title) <= 120),
  at TEXT NOT NULL CHECK (length(at) = 27 AND substr(at, 20, 1) = '.'
    AND substr(at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  ip TEXT NOT NULL DEFAULT '' CHECK (length(ip) <= 64)
) STRICT;

CREATE INDEX IF NOT EXISTS group_rename_log_conversation_idx
  ON group_rename_log (conversation_id, at DESC);

CREATE TABLE IF NOT EXISTS group_avatar_log (
  id INTEGER PRIMARY KEY NOT NULL,
  conversation_id INTEGER NOT NULL,
  member TEXT NOT NULL CHECK (length(member) BETWEEN 1 AND 60),
  old_url TEXT NOT NULL DEFAULT '' CHECK (length(old_url) <= 500),
  new_url TEXT NOT NULL DEFAULT '' CHECK (length(new_url) <= 500),
  at TEXT NOT NULL CHECK (length(at) = 27 AND substr(at, 20, 1) = '.'
    AND substr(at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  ip TEXT NOT NULL DEFAULT '' CHECK (length(ip) <= 64)
) STRICT;

CREATE INDEX IF NOT EXISTS group_avatar_log_conversation_idx
  ON group_avatar_log (conversation_id, at DESC);

-- ---------------------------------------------------------------------------------------------
-- 顺序分配器：边缘新发的会话号 / 消息号 / 两条日志号
-- ---------------------------------------------------------------------------------------------

-- 单行多列而不是一张表一个 name：四个计数器永远一起初始化，拆成四行只会多三次 INSERT OR IGNORE。
--
-- 导入脚本在灌完历史之后把四个数全部推到「本地最大号 + 1」（`import-chat-to-d1.mjs` 的最后一步），
-- 所以这里给的初值 1 只在「一条历史都没导」的空库上真正生效 —— 幂等靠 INSERT OR IGNORE，
-- 已存在的行不会被重置，重复 apply 不会把线上计数器打回 1。
CREATE TABLE IF NOT EXISTS chat_id_seq (
  singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
  next_conversation INTEGER NOT NULL CHECK (next_conversation >= 1),
  next_message INTEGER NOT NULL CHECK (next_message >= 1),
  next_rename_log INTEGER NOT NULL CHECK (next_rename_log >= 1),
  next_avatar_log INTEGER NOT NULL CHECK (next_avatar_log >= 1)
) STRICT;

INSERT OR IGNORE INTO chat_id_seq (singleton, next_conversation, next_message, next_rename_log, next_avatar_log)
VALUES (1, 1, 1, 1, 1);
