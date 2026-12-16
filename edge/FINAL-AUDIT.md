# 迁移终审：非聊天域 → Cloudflare

> 这份只回答一个问题：**每一域到底迁完了没有，证据在哪。**
> 不写设计、不写「应该」；数字都是 2026-12-16 线上/CI 实测。

## 0. 三层证据（缺一层就不算迁完）

| 层 | 命令 | 现在的结果 |
|---|---|---|
| 分支/参数 | `cd edge && npx vitest run` | **855 用例 / 26 文件** |
| SQL / 约束 / 视图 | `node edge/scripts/verify-writes-sqlite.mjs`（真 `node:sqlite`） | **149 条断言** |
| 线上只读（CI 每日） | `node edge/scripts/verify-edge-live.mjs` | **29 条** |
| 线上读写全量 | `node edge/scripts/verify-edge-live.mjs --write --clean` | **98 条，71/71 路由点名** |
| 路由是否真挂上 | `node edge/scripts/verify-edge-routes.mjs` | **69 / 69，0 条 404** |
| 迁移 | 真 D1 `d1_migrations` | **31 / 31** |

真 D1 上的对象：**92**。`EDGE_WRITE_KILL` 覆盖 **12 个域**，线上实开过一次（写 503 / 读照旧）。

## 1. 逐域

「线上」列指的是 `--write --clean` 那 94 条里的具体断言，不是推断。

| 域 | 读 | 写 | 线上证据 | 回填（真 D1 行数） |
|---|---|---|---|---|
| **identity** | `/identity-resolve`、`/user-profile`、`/profile`、`/followers`、`/following`、`/ban-status` | `/identity-bind`、`/identity-code`、`/identity-code/recover`、`/user-login`、`/profile-name`、`/profile-avatar`、`/profile-bio`、`/follow` | bind 建号 → `resolve` 同号 → 换 token 收养同一个 id → 设码 → **用码找回同一个 id**；改名回 `{id,name}`；`ban-status` 读得到；关注/取关幂等 | `identity_principal` **10907**、`identity_principal_alias` **10891**、`identity_profile` **373**、凭据指纹只有 HMAC |
| **comments** | `/comments?kind=plan&target=` | `/comments`、`/comments/like` | 写进去**立刻能在并集视图读到**；点赞/取消；删自己的 | `community_comments_shadow` **1082**、`comment_likes` 5 |
| **posts** | `/posts`、`/post-comments`、`/post-boosts` | 同上 + `/post-likes`、`/post-deletes`、`/post-comment-deletes` | 发帖（正文门槛按字符）→ 列表可见 → 回帖 → 点赞/取消 → 删帖 | `posts_snapshot` 10、`post_comments_snapshot` 26、`post_boosts_snapshot` 1 |
| **content** | `/plans`、`/package-additions` | `/plans`(DELETE)、`/plan-note`、`/plan-deletes`、`/plan-submits`、`/stamps`、`/package-additions`、`/upload-challenge` | 改备注对非作者回 **403「只有作者本人能改」**；拿别人的方案删回 **403「只有作者本人能删」**（这两条是**正确行为**）；提交包新增落库 | `plans_snapshot` **450**、`package_additions_snapshot` 57 |
| **votes** | `/package-votes`、`/description-fixes`、`/level-fixes`、`/recommendations` | 各 `/vote` | 每域投票落库、重复投不翻倍、目标不存在回 `null` | `package_votes_snapshot` **888**、`description_fixes_snapshot` 159、`level_fixes_snapshot` 5、`recommendations_snapshot` **58** |
| **levelfix** | `/level-fixes/vote`、`/level-fix-ballots` | 同上 + `/package-addition-votes` | 三维度投票、`unknown` 不进分母不参与结算 | `level_fix_ballots_snapshot` **284** |
| **airport** | `/airport-entries`、`/crowd-airports` | `/airport-votes`、`/airport-ratings`、`/airport-subscriptions`、`/airport-comments`、`/crowd-airports`、`/crowd-airport-pledges` | 投票/打分/评论落库；**订阅要「投过票或打过分」才解锁**（返回 `unlocked:true`）；众筹发布 + 认购 | `airport_entries_snapshot` **72**、`crowd_airports_snapshot` 1 |
| **points** | `/points-account`、`/point-offers`、`/point-my-codes` | `/points-check-in`、`/point-offers/publish`、`/point-offers/redeem` | 账户 → 签到 → 挂单 → 货架能查到 → 我的码 → **自己挂的自己兑不了**（业务拒绝） | 新建域，暂无历史 |
| **account** | `/profile`、`/user-profile`、`/followers`、`/following`、`/ban-status` | `/user-login`、`/profile-name`、`/profile-avatar`、`/profile-bio`、`/follow` | 见 identity 行；`user-profile` 里 `codename` **只给本人** | 同上 |
| **submit** | `/recommendations`、`/description-fixes` | 同上（提交口） | 推荐条目提交（GitHub 链接格式闸）、描述修正提交 | 见 votes 行 |
| **sponsor** | `/sponsor-entries`（墙） | `/sponsor-entries`（记一笔）、`/sponsor-entries/mine`（我的）、`/sponsor-entries/hide`（摘掉） | 记一笔 `{id,duplicate}`；`mine` 回数组且含刚记的；摘自己的 `true`、摘别人的 `false`（`found` 语义）；**投影旧账也能摘**（`0031` 覆盖表） | `sponsor_entries_snapshot` 34 |\n| **telemetry** | — | `/crash-reports`、`/tweak-reports`、`/operation-failures`、`/telemetry-challenges`、`/telemetry-events` | 五条全匿名跑通；空批次被拒（不烧挑战） | `crash_reports` 5、`operation_failures` 4、`telemetry_events` 3 |
| **sharedplans** | `/shared-plans` | `/shared-plans/add`、`/shared-plans/vote` | 发布 → 列表里查得到（`apps` 是数组、`mine` 是布尔）→ 投票 | 新域 |
| **deletion** | `/deletion-get` | `/deletion-sync` | 公开名单匿名可读；**私密名单匿名读不到、本人带 token 读得到**；2000 条能过、2001 条被 CHECK 拒 | — |
| **inbox / titles** | `/inbox`、`/inbox-summary`、`/titles`、`/title-progress` | `/inbox-seen` | 水位写入；标题读取 | `title_read_cache` 1 |

## 2. 隐私口径（红线，一域都没破）

- D1 里**没有任何明文 token / device_key / 恢复码** —— 真 SQLite 整库扫 **74 张表 / 523 格，hits=0**（CI 每次跑）。
- 恢复码只存 `HMAC(secret, "recovery\0<code>")`；设码响应**不回显**恢复码（线上断言过）。
- `android_id` / `device_key` **一律不下发**（本人也没有）；`codename` 只给本人。
- 遥测五条**不读任何凭据**，限速键是 IP 的 SHA-256 前 32 位。
- 群聊 / 私聊 / 消息 / Realtime **一条路由都没进边缘**，仍在 Supabase，原样未动。

## 3. 还没做的（只有两条，都是外部原因）

1. **`identity_profile` 的剩下约 1 万行**：只有「提交过方案」或「评论过」的人能从 D1 补（373 行已补）。
   其余人的机型只在 Supabase 的 `canta_users` 里，而 Supabase 现在**数据面 402、管理 API SSL 连不上**。
   SQL 已备好（`BACKFILL.md` 第 6 节），源恢复即可跑。
2. **投影的新鲜度**：`X-Snapshot-Generated-At` 停在最后一次成功读 Supabase 的时刻。链路本身是好的
   （Worker cron `*/5 * * * *`），卡在源不可达；Supabase 一恢复，5 分钟内自动推上去。

## 4. 要用户拍板的三件事

1. **D1/Workers 要不要升付费**：免费档「行读」一天 5,000,000，正常跑一天就烧完，
   烧完就是全站 503（今天已经发生过两次，每次要等到 UTC 零点）。
2. **回灌投票的策略**（`BACKFILL.md` 第 5 节）：回灌投票要先把并集视图改成「基线已含本地」，否则同一票算两次；
   或者干脆不回灌。
3. **聊天侧身份怎么接**：边缘建号已经 best-effort 回写 `canta_users`，但存量评论/方案仍挂在边缘派生号上。
   要不要做一次性对账，取决于你更在意「老数据归属」还是「不再碰 Supabase」。

## 5. 两条操作提醒（2026-12-16 踩到的）

1. **`🧪 Edge D1 Test` 的 run 会被自动清掉**：仓库里有个「每 30 分钟删掉所有终态 run」的清理工作流，
   所以「三天前那次 855 / 149 / 92」在 API 里已经 404。要留证据得当场抓，或者看本文件这种落盘记录 ——
   **别拿「run 列表里没有」当成「没跑过」**。
2. **连续 push 会顶掉开发版发布**：`development-release.yml` 有 `is_head` 守卫，两次 push 间隔很近时，
   前一次的 Publish/Prune/Mirror 三步全是 `skipped`。`d813b25c` 这轮是单次 push，发布成功，dev = **1833**。
