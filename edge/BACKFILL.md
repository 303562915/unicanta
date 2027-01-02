# 回灌计划（Cloudflare → Supabase）

> 历史归档：这份早期回灌设计已停用，相关上游同步代码与工作流已经移除。当前数据由 Cloudflare D1 维护，不执行本文的 Supabase 回灌方案；现行入口见 [README.md](README.md)。

> 状态：**设计，未实施**。Supabase 数据面从 2026-12-10 起整体 402（`exceed_egress_quota`），
> 所以这份东西现在**一行都跑不了**，写下来是为了不把"该想清楚的事"留给将来手忙脚乱的时候。

## 1. 为什么需要它

用户的口径是「除聊天以外全部迁到 Cloudflare」，而**老版本客户端只读 Supabase**。
Supabase 恢复那天，会出现两个方向的缺口：

| 缺口 | 现象 | 这一份管不管 |
|---|---|---|
| 新内容只进了 D1 | 老客户端看不到 402 期间产生的一切（评论/投票/帖子/机场/积分） | **管**，见第 3 节 |
| 新用户只在 D1 | 老客户端（和聊天）不知道这个人存在 | 已由 `identity-mirror.js` 在建号时 best-effort 回写，**不在**本文件范围 |
| D1 里的投影是 Supabase 的副本 | 恢复后投影会重新灌，覆盖的是副本不是权威 | 不需要动：投影本来就该跟着上游走 |

## 2. 铁律：**CF 的 id 不要往 Supabase 里塞**

边缘的自铸 id 是 `毫秒×1000 + 随机三位`（16 位，≈1.8e15）；Supabase 那边多是 `bigserial`。
两边 id 空间不同源，硬塞只有两个结果：撞上历史行，或者把对方的序列顶到天上。

所以回灌一律**让 Supabase 自己分配 id**，然后在 CF 侧记一张映射表：

```sql
-- 0029（未实现）
CREATE TABLE IF NOT EXISTS supabase_id_map (
  domain    TEXT NOT NULL,              -- 'comment' | 'plan' | 'post' | ...
  local_id  TEXT NOT NULL,
  remote_id TEXT NOT NULL,
  pushed_at TEXT NOT NULL,
  PRIMARY KEY (domain, local_id)
) STRICT;
```

有了它，回灌就是幂等的：推过的行下次直接跳过，重跑不会产生第二份。

## 3. 顺序（有依赖，不能随便换）

1. **身份**：先确保每个 CF principal 在 `canta_users` 里有行。否则后面所有带 `owner`/`author_id` 的行
   都会指向一个不存在的人。`identity-mirror.js` 已经在做，回灌只需**补历史**（402 之前建号、之后没再开过 App 的人）。
2. **评论**（`comments` 里 `source_system='edge'` 的那些）：`community_comments` 的 `author_id` 是文本身份号，
   不依赖序列，所以它是最容易验证的一批。**先拿它跑通整条链路**。
3. **投票**：`plan_votes` / `package_votes` / `description_fix_votes` / `recommend_votes`。
   主键是 `(目标, 投票人)`，天然幂等 —— 但见第 5 节的**双计陷阱**。
4. **帖子域**：`community_posts` / `post_comments` / `post_boosts` / `sponsor_entries`。
5. **机场**：`airport_entries` / `airport_votes` / `airport_ratings` / `crowd_airports`。
6. **积分**：`points_ledger` —— **最后做**，因为它是账本，任何一次重复都会让余额永久偏移。

## 4. 不要回灌的东西

- 13 张 `*_snapshot` 投影（它们是 Supabase 的副本，回灌等于把副本推回原件）。
- `write_throttle` / `comment_events_processed` / `snapshot_metadata`（边缘自己的一次性状态）。
- `content_deletions` / `content_edits` 这类**墓碑与覆盖表**：它们只在边缘有意义，回灌要把效果落成
  「删掉那一行」或「改成新值」，而不是把墓碑搬过去。
- `identity_recovery_code` / `identity_ban_fingerprint`：只存指纹，且 Supabase 那边的封禁表结构不同。

## 5. 双计陷阱（最需要先想清楚的一条）

现在所有并集视图都是「**投影基线 + 本机增量**」：

```sql
-- 0015/0023/0025 里的口径，简化版
SELECT ... (snapshot.agrees + local.agrees) AS agrees FROM ...
```

这在 402 期间是对的。**一旦把本机投票回灌进 Supabase，同一票就会被算两次**（上游基线里已经有了，
本地还加一遍）。所以在跑第 3 步之前必须先决定：

- **方案 A（推荐）**：回灌**不改**视图，但在回灌成功后把本机那几行标记成 `pushed = 1`，
  视图改成 `WHERE pushed = 0` 才算增量。改视图要按列对比（见 `0025` 的注释：`CREATE VIEW` 不允许改列名映射）。
- **方案 B**：不回灌投票，只回灌内容（评论/帖子/机场/积分流水）。老客户端看到的票数会偏低，但不会错。

选 A 要多一次迁移 + 一次视图重定义；选 B 是最小风险。**这个决定必须由用户拍板**，不要默默选一个。

## 6. 执行形态

不建议写进 Worker：那不是它的职责，而且需要 Management API 的 PAT（不该放进 Worker secret）。

建议做成一次性 GitHub Actions 工作流（`edge-backfill.yml`，`workflow_dispatch` 带 `domain` 与 `dry_run`）：

1. 从 D1 读出「未回灌」的行（`supabase_id_map` 里没有的）；
2. 用 Management API 的 `POST /v1/projects/{ref}/database/query` **整包发一次**（多语句是隐式事务，
   见仓库 `AGENTS.md` 第 10.1 节），带 `RETURNING id`；
3. 把返回的 `(local_id, remote_id)` 写进 `supabase_id_map`；
4. 每批上限 200 行，失败就整批回滚重来（幂等靠第 2 节的映射表）。

`dry_run` 只打印将要执行的 SQL 与行数，不写库 —— 第一次务必先 dry run。

## 7. 回灌之后要复查的三件事

1. 并集视图没有双计（第 5 节）。
2. `🩻 Edge live smoke` 与 `node edge/scripts/verify-edge-live.mjs --write` 都还绿 —— 回灌不应该改变边缘的读结果。
3. Supabase 侧的 `plans` / `community_comments` 行数与 `supabase_id_map` 的行数对得上（逐域核对）。

---

## 6. 已执行：身份的设备字段（2026-12-16，不依赖 Supabase）

`identity_profile(model, codename)` 原来**一行都没有** —— 只有客户端 bind 时带 model/codename 才写，
老用户没有。后果是 `/api/v1/user-profile` 里别人的主页机型全是空串，而 Supabase 时代是有的。

Supabase 读不了（数据面 402、管理 API SSL 失败），但 **D1 自己就有两个来源**：

```sql
-- 1) 提交过方案的人：model + codename 都有
INSERT INTO identity_profile (user_id, model, codename, updated_at)
SELECT owner, model, codename, '<27 位 canonicalUtc>'
  FROM plans_snapshot
 WHERE length(owner) BETWEEN 1 AND 20 AND owner NOT GLOB '*[^0-9]*' AND model <> ''
 GROUP BY owner
ON CONFLICT(user_id) DO UPDATE SET
  model    = CASE WHEN identity_profile.model    = '' THEN excluded.model    ELSE identity_profile.model    END,
  codename = CASE WHEN identity_profile.codename = '' THEN excluded.codename ELSE identity_profile.codename END,
  updated_at = excluded.updated_at;

-- 2) 评论过的人：只有 device_model
INSERT INTO identity_profile (user_id, model, codename, updated_at)
SELECT author, device_model, '', '<27 位 canonicalUtc>'
  FROM community_comments_shadow
 WHERE length(author) BETWEEN 1 AND 20 AND author NOT GLOB '*[^0-9]*'
   AND coalesce(device_model, '') <> ''
 GROUP BY author
ON CONFLICT(user_id) DO NOTHING;
```

实测结果：**364 + 9 = 373 行**，全部有机型。线上验证：

```
GET /api/v1/user-profile?owner=10003  → model="23113RKC6C"  name="elias"
GET /api/v1/user-profile?owner=10025  → model="M2006J10C"   name="行千里笑雄心"
GET /api/v1/user-profile?owner=10034  → model="RMX5200"     name=""
```

`codename` 对**别人**依旧不下发（只有本人能看到），这是 0011 的隐私口径，回填不改它。

### 两个坑

1. **`updated_at` 必须 27 位**（微秒形式，`2026-12-16T00:29:42.553000Z`）。
   `toISOString()` 只有 24 位，直接塞会被 CHECK 拒 —— 第一次跑就撞在这里。
2. **只填空值**。`identity_profile` 也是新客户端会写的表，覆盖会把它刚写的东西打回去。
   所以两段都是 `CASE WHEN ... = '' THEN ... ELSE ... END` / `DO NOTHING`。

### 还没补的

`canta_users` 里那些**既没提交过方案、也没评论过**的人（约 1 万），D1 侧没有任何来源。
那一步必须读 Supabase，等源恢复（见第 3 节）。
