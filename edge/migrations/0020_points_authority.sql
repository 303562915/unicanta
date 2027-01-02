-- 兑换中心权威表（0020）：积分账本 + 货架 + 码池。
--
-- 背景：Supabase 数据面整体 402，兑换中心（`StoreScreen` → `CdkCenterSection`）整块空了 ——
-- 余额、货架、贴码上架、兑换、我的码五个 RPC 一起写不进去。做法与 0007 / 0011 / 0014 / 0016 一样：
-- D1 变成权威写入点，读侧也先由这里答（没有快照投影可吃：这一块在 Supabase 里本来就是实时的）。
--
-- 三条设计约束，都是被上一轮的坑逼出来的：
--
--   1. **积分是账本不是余额列。** 没有 `balance` 列，余额永远是 `sum(delta)`。Supabase 那边除了账本
--      还多一个 `point_accounts.balance` 列，两处数字一旦不一致就只能靠人工猜谁对；这里只有一处真相，
--      对账永远能回答「这分是怎么来的」。`earned` / `spent` 同理，按 delta 的正负现算。
--
--   2. **D1 没有跨语句事务，一条 HTTP 请求里也不能发 `/batch`。** 所以「扣分 + 发一个码」不能写成
--      「先查再写」，必须是几条**各自带条件**的语句，失败就补偿。具体压法见 `points-write.js` 的
--      兑换段：`UPDATE … WHERE id = (SELECT …) RETURNING code` 单语句领码，然后是带
--      `WHERE (SELECT sum(delta) …) >= price` 的单语句扣分（余额不可能被扣成负数）。为什么不把扣分
--      和领码写进一条语句：SQLite（D1 的引擎）**不支持数据修改型 CTE**，`WITH … UPDATE` 在 PostgreSQL
--      能写，在这里不能。所以只能在「先领码后扣分（失败回滚码）」与「先扣分后领码（失败退款）」之间选，
--      选前者，理由写在 `points-write.js` 里。
--
--   3. **码池是唯一交付物。** Supabase 的 `point_offers` 还有一个 `deliverable` 一栏（网站交付内容），
--      D1 这一版只做码池那条路：`point_offer_publish_codes` 上架时 `deliverable` 恒为空，
--      兑换永远从池子里取一个。所以这里留着一列（口径对齐、将来回灌能对得上），但写侧不往里写东西。
--
-- 全 `IF NOT EXISTS`：`edge/scripts/verify-writes-sqlite.mjs` 会把 migrations 目录整个跑两遍验幂等。
-- 不碰 `write_throttle`（0007 已经建了，本轮五个桶共用那张表），不改任何既有表。
--
-- 时间列用 0007 那套 27 位微秒形式（`2026-12-16T00:00:00.000000Z`，写侧统一 `canonicalUtc()`），
-- 与 0005 的 24 位毫秒并存：这两张表是本轮新建的，跟着写侧走，不与身份表的时间戳互相校验。
--
-- `user_id` / `seller_id` / `claimed_by` 与 `identity_principal.user_id` 同一口径（1–20 位十进制），
-- 这样两边 join 不需要类型转换。**注意 D1 没有外键**（0005 的注释已经说过理由）：孤儿行在代码里
-- 兜，不靠约束。

-- ---------------------------------------------------------------- 积分账本
--
-- 一行一笔，只追加、不改、不删：`delta` 正数进账、负数花出去，`reason` 是原因码
-- （check_in / redeem / sold / refund / grant），`ref` 指回那一笔关联的东西（码行 id）。
-- 有 `ref` 才能回答「这 300 分是哪一次兑换」——`id` 是自增整数而不是客户端 id，因为账本行
-- 不给客户端看（客户端只读余额）。
CREATE TABLE IF NOT EXISTS points_ledger (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- 0 是一笔什么都没记的流水，写进来只会把对账搅浑；单笔上下限挡住写错的量级。
  delta INTEGER NOT NULL CHECK (delta <> 0 AND delta BETWEEN -1000000 AND 1000000),
  -- 与 Supabase 的 `left(reason, 40)` / `left(ref, 80)` 同一口径。
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 40),
  ref TEXT NOT NULL DEFAULT '' CHECK (length(ref) <= 80),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- 余额 / 收支都是 `WHERE user_id = ?` 的聚合，按 (user_id, id) 走索引即可（id 同时是时间序）。
CREATE INDEX IF NOT EXISTS points_ledger_user_idx ON points_ledger(user_id, id);

-- 签到那一笔的幂等键：同一个人同一天只允许有一条 `reason = 'check_in'` 的流水。
--
-- 为什么需要它：D1 没有跨语句事务，「先写签到表、再加分」或反过来都可能只做到一半，而两个请求同时
-- 签到更会各插一行、各加 10 分。所以加分这件事本身要有一个**数据库级的唯一闸**：`ref` 写成
-- `checkin:<user_id>:<day>`，`INSERT … ON CONFLICT DO NOTHING` 的第二个人拿到的 `meta.changes` 是 0，
-- 于是不加分。部分索引只盖 check_in 那几行（兑换的 ref 是 `code:<id>`，本来就各不相同）。
--
-- 它是**唯一真相**：账本这一行在就等于「今天这 10 分已经发过」，签到表那一行只是个派生记录
-- （`streak` / `today_points` 靠它）。这一句是 `points-write.js` 里「先加账本、后写签到表」的依据 ——
-- 顺序反过来，中途挂掉就会变成「签到表有行、账本没钱」，而第二个人再调也补不上（他的第一条语句
-- 撞主键、changes = 0，于是跳过加分），那 10 分就永远发不出去了。
CREATE UNIQUE INDEX IF NOT EXISTS points_ledger_checkin_ref_idx
  ON points_ledger(ref) WHERE reason = 'check_in';

-- ---------------------------------------------------------------- 签到
--
-- 原函数里积分只有两个来源：`points_check_in`（每天 +10，按 Asia/Shanghai 换日）与卖出东西
-- （`sold` 全额进卖家账）。**没有赞助送分、也没有管理员发放**（grep 过 `point_apply` 的全部调用点）。
--
-- 这张表是签到那个路由的**派生记录**：`streak` / `checked_in_today` / `today_points` 从这里算。
-- 「今天这 10 分发没发」不看它，看账本那一行（`points_ledger_checkin_ref_idx`）—— 两张表不可能
-- 一起写成功，所以必须指定其中一个是真相，另一个可以在下一次调用时补齐。
CREATE TABLE IF NOT EXISTS points_checkins (
  user_id TEXT NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- Asia/Shanghai 的日期，`YYYY-MM-DD`。主键含日期，所以一天只有一行。
  day TEXT NOT NULL CHECK (
    length(day) = 10 AND substr(day, 5, 1) = '-' AND substr(day, 8, 1) = '-'
    AND replace(day, '-', '') NOT GLOB '*[^0-9]*'
  ),
  points INTEGER NOT NULL DEFAULT 10 CHECK (points BETWEEN 0 AND 1000),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  PRIMARY KEY (user_id, day)
) STRICT;

-- ---------------------------------------------------------------- 货架
--
-- 一列一行商品，字段口径逐列对齐 Supabase 的 `public.point_offers`：`price` 夹在 1–5000
-- （`private.point_price_min/max`）、`stock` 0–999（`private.point_stock_max`）、`kind` 四选一。
-- `seller` 是卖家写的署名，`seller_id` 才是收分的身份码 —— 与 `point_offers` 的
-- `owner_id` / `owner` 是同一对东西，只是这里用了客户端那两个字段名（`CdkOffer.seller`），
-- 免得读侧还要再翻译一次。
CREATE TABLE IF NOT EXISTS point_offers (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 80),
  detail TEXT NOT NULL DEFAULT '' CHECK (length(detail) <= 400),
  price INTEGER NOT NULL CHECK (price BETWEEN 1 AND 5000),
  stock INTEGER NOT NULL DEFAULT 0 CHECK (stock BETWEEN 0 AND 999),
  kind TEXT NOT NULL DEFAULT 'airport' CHECK (kind IN ('airport', 'invite', 'account', 'other')),
  -- 只为一列对齐 Supabase 而留：本版写侧恒为空串，交付内容在码池里。
  deliverable TEXT NOT NULL DEFAULT '' CHECK (length(deliverable) <= 600),
  seller TEXT NOT NULL DEFAULT '' CHECK (length(seller) <= 60),
  seller_id TEXT NOT NULL
    CHECK (length(seller_id) BETWEEN 1 AND 20 AND seller_id NOT GLOB '*[^0-9]*'),
  -- 下架是卖家的事，库存归零不改这一列（原函数同样的选择：卖完的东西留在架上显示「卖完」）。
  active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
  sold INTEGER NOT NULL DEFAULT 0 CHECK (sold >= 0),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- 货架排序照 `point_offers`：`where active order by price asc, created_at desc limit 120`。
-- 部分索引只盖在架的那一堆行上（下架的行不参与这个查询）。
CREATE INDEX IF NOT EXISTS point_offers_shelf_idx
  ON point_offers(price, created_at DESC, id DESC) WHERE active = 1;

-- ---------------------------------------------------------------- 码池
--
-- 一行一个码。`claimed_by` 为 NULL = 还没被取走；取走时写上买家的身份码与时间。
-- `unique (offer_id, code)` 与 Supabase 的同名约束一致：同一批里重复贴的码只存一次
-- （写侧也先去重，这条是最后一道闸）。
CREATE TABLE IF NOT EXISTS point_offer_codes (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  offer_id INTEGER NOT NULL CHECK (offer_id > 0),
  code TEXT NOT NULL CHECK (length(code) BETWEEN 1 AND 600),
  claimed_by TEXT
    CHECK (claimed_by IS NULL
      OR (length(claimed_by) BETWEEN 1 AND 20 AND claimed_by NOT GLOB '*[^0-9]*')),
  claimed_at TEXT
    CHECK (claimed_at IS NULL
      OR (length(claimed_at) = 27 AND substr(claimed_at, 20, 1) = '.' AND substr(claimed_at, 27, 1) = 'Z'
          AND replace(replace(replace(replace(replace(claimed_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
              NOT GLOB '*[^0-9]*')),
  UNIQUE (offer_id, code)
) STRICT;

-- 兑换要找的永远是「这件商品还没被取走的第一个码」：部分索引只盖住那一小堆行，
-- 顺序 (offer_id, id) 与 `ORDER BY id LIMIT 1` 一致，D1 不用排序。
CREATE INDEX IF NOT EXISTS point_offer_codes_free_idx
  ON point_offer_codes(offer_id, id) WHERE claimed_by IS NULL;

-- 「我的码」按买家 + 取走时间倒序取。
CREATE INDEX IF NOT EXISTS point_offer_codes_taken_idx
  ON point_offer_codes(claimed_by, claimed_at DESC, id DESC) WHERE claimed_by IS NOT NULL;
