# 迁移覆盖表（Supabase → Cloudflare）

> 历史迁移审计档案：下文是旧阶段的覆盖快照，包含当时尚未迁移的功能。当前业务使用 Cloudflare，旧同步模块已退役；当前模块与运维入口见 [README.md](README.md)，不再按本表判断线上缺口。

> 这份表的用途只有一个：**不许把"已经能读"说成"已经迁完"**。
> 名册来源是 `server/supabase/migrations/**` 里所有 `create function public.*`（共 **176** 个），
> 逐条对照边缘的 `edge/src/*.js` 与 `edge-pages/functions/**` 得出的结论。
> 复现方式：`node session-tasks/audit-rpc-coverage.mjs`（它列 176 个函数名 + 客户端在调哪些 + 边缘提没提到）。

状态只有四种：

- **写** —— 边缘有写入路由，客户端可以真写（并有 vitest + 真实 SQLite 断言）。
- **读** —— 边缘有读路由（快照投影，或专门的计算型读口）。
- **未迁** —— 客户端在调（或应该调），边缘还没有等价能力。**这些才是真缺口。**
- **不迁** —— 按用户口径明确不做（聊天）或不属于业务（运维/清理）。

## 1. 不迁：聊天（37 个）

用户口径原话：「我说的是群 或者个人聊天 评论不算」「除了聊天的」。

`ai_poll`、`chat_purge_images`、`conversation_*`（15 个）、`conversations_for`、`conversations_mark_all_read`、
`dm_open`、`group_*`（8 个）、`message_*`（9 个）、`messages_*`（4 个）。

这些留在 Supabase，边缘**不碰**它们的表。唯一的交集是：CF 上注册的新用户需要 `canta_users` 里有行，
否则 Supabase 恢复后聊不了 —— 已由 `identity-mirror.js` 在建号时 best-effort 回写解决（见 `identity.js` 注释）。

## 2. 不迁：运维 / 清理（16 个）

`admin_*`（10 个）、`purge_*`（5 个）、`healthz`、`canta_user_name_max`。
这些是控制台手工操作与保留期清理，跑在数据库侧，没有客户端调用。

> 2026-12：`admin_*` 中的 `admin_check / admin_users / admin_user_detail / admin_bans / admin_ban /
> admin_unban` 已由边缘版 `/api/v1/admin/*` 覆盖（D1 版，见 `edge/ADMIN.md`）；`admin_groups /
> admin_messages / admin_remove_message` 属于聊天域，仍未迁。`purge_* / healthz / canta_user_name_max`
> 仍属运维，不在边缘。

## 3. 已迁：写（58 条路由）

| 域 | 路由 | 迁移 |
|---|---|---|
| 身份 | `/identity-bind`、`/identity-resolve` | `0005` `0008` `0021` |
| 评论 | `/comments`（增删）、`/comments/like` | `0001` `0007` `0009` `0022` |
| 投票 | `/plan-votes`、`/package-votes`、`/description-fixes/vote`、`/recommendations/vote` | `0010` `0023` |
| 帖子 | `/posts`、`/post-comments`、`/post-boosts`、`/sponsor-entries` | `0011` |
| 级别修正 | `/level-fixes/vote`、`/level-fix-ballots`、`/package-addition-votes` | `0013` |
| 内容 | `/package-additions`、`/stamps`、`/plan-submits`、`/upload-challenge` | `0014` |
| 提交 | `/recommendations`、`/description-fixes` | `0023` |
| 机场 | `/airport-entries`、`/airport-votes`、`/airport-ratings`、`/airport-subscriptions`、`/crowd-airports`、`/crowd-airport-pledges`、`/airport-comments` | `0016` |
| 账号 | `/user-login`、`/profile-name`、`/ban-status` | `0017` |
| 资料 | `/profile-avatar`、`/profile-bio`、`/follow` | `0024` |
| 兑换 | `/points-account`、`/points-check-in`、`/point-offers`、`/point-offers/publish`、`/point-offers/redeem`、`/point-my-codes` | `0020` |
| 通知 | `/inbox-seen` | `0018` |
| 自己的内容 | `/post-likes`、`/post-deletes`、`/post-comment-deletes`、`/plan-note`、`/plan-deletes`、`/posts`（带 `p_id` 改帖） | `0025` |
| 恢复码 | `/identity-code`、`/identity-code/recover` | `0026` |
| 卸载清单 | `/deletion-sync`、`/deletion-get` | `0028` `0030` |
| 分享方案 | `/shared-plans`、`/shared-plans/add`、`/shared-plans/vote` | `0029` |
| 遥测 | `/update-reports` | `0012` |
| 诊断遥测 | `/crash-reports`、`/tweak-reports`、`/operation-failures`、`/telemetry-challenges`、`/telemetry-events` | `0027` |

## 4. 已迁：读

- **13 个快照投影域**（`edge/src/snapshot-read.js`）：plans、recommendations、airport-entries、crowd-airports、
  package-votes、description-fixes、level-fixes、level-fix-ballots、posts、post-comments、post-boosts、
  sponsor-entries、package-additions。其中 8 个走并集视图（`*_visible`），**投影 ∪ 本地写入**。
- **计算型读口**：评论（`/comments`，游标分页）、通知（`/inbox`、`/inbox-summary`）、称号（`/titles`、
  `/title-progress`）、资料（`/profile`、`/user-profile`、`/followers`、`/following`）。
- 这些覆盖了原名的：`plans_*`、`plan_get`、`plan_catalog`、`plan_comments_for`、`comments_for/by_author/
  by_targets/replies_to`、`recommend_suggestions`、`description_fixes_for/current`、`level_fixes_for/
  ballots_for/pending/history`、`package_*` 的读侧、`airport_entries/comments_for/comment_count`、
  `crowd_airports`、`posts_list`、`post_get`、`sponsor_wall/by_owner/mine`、`hearts_for_owner/
  plan_hearts_for_owner`、`titles_for`、`inbox_*`、`points_*`、`user_profile`、`profile_get`、
  `banned_identities`。

## 4.5 边缘已就绪但客户端还没接

这些**服务端已经能用了**，但客户端仍在调 Supabase 的 RPC，所以从 App 的角度看还没生效。
不要把它们算成已完成，也不要算成未迁。

**目前没有**：所有边缘已有的读写路由，客户端都已接上
（诊断遥测 `2421d1fb`、卸载清单 `5ed6fb03`、分享方案 `e86097c1`）。

三条判法值得记住，别在下次接线时踩：
- 诊断遥测：**2xx 且 `ok !== false`** 才算成功 —— 业务拒绝是 `200 {ok:false}`，当成功会静默丢数据。
- 卸载清单：`false` 是**业务拒绝**（owner 与身份不一致），不是网络失败，所以不回退。
- 分享方案：`200 + null` 同理；另外 `mine` 必须容忍 **0/1 与布尔两种形态**（SQLite 的 0/1 会让 Kotlin `Boolean` 直接抛，
  一抛就是整条数组解析失败、页面变成「一份都没有」）。

两处判法值得记住，别在下次接线时踩：
- 诊断遥测的成功判法是 **2xx 且 `ok !== false`** —— 业务拒绝是 `200 {ok:false}`，当成功会静默丢数据。
- 卸载清单的 `false` 是**业务拒绝**（`p_owner` 与边缘身份不一致），与网络失败不同，所以不回退 Supabase。
  另外边缘的 200 条名单上限比原文严，客户端**刻意没有自己截断**（截断等于悄悄丢数据）。

## 5. 未迁（真缺口，按价值排序）

| 函数 | 影响 | 备注 |
|---|---|---|

| `airport_detail_set` / `level_fix_mark_published` / `package_addition_mark_published` | 管理侧发布/改详情 | 没有客户端调用点，属运维 |
| `comment_outbox_*` | 上游 outbox 的 claim/ack/nack | 由 `comment-sync.js` 的 GET/ACK 路径承担 |
| `plan_comment` | 老的「方案评论数」 | 已由 `/comments` 的 count 覆盖，名字不同 |

## 6. 读侧仍然是 Supabase 权威的部分

那 13 张 `*_snapshot` 投影**是从 Supabase 灌进来的副本**，不是"迁移完成的标志"：
- Supabase 数据面 402 期间，投影停在最后一次成功刷新的那一代（`snapshot_metadata.loaded_at`）。
- 边缘的读 = 投影 ∪ 本地写入，所以**新内容读得到**，但**老内容不会更新**。
- 重刷靠 `refresh-snapshots.mjs` / Worker cron；Supabase 恢复前它只能失败。
- 因此：**「读得出来」不等于「已经迁完」**。判据是第 3 节那 37 条写路由 + 第 5 节这张缺口表。

## 7. 验收证据索引

| 层 | 位置 | 现在 |
|---|---|---|
| 分支/参数绑定 | `edge/src/*.test.js`（vitest） | 26 文件 / 832 用例 |
| SQL / 约束 / 视图 | `edge/scripts/verify-writes-sqlite.mjs`（真 `node:sqlite`） | 131 条断言 |
| 线上真实读写 | `edge/scripts/verify-edge-live.mjs`（默认只读） | 23 条只读；`--write` 另跑写侧 |
| 迁移幂等 | CI 逐份真重放 | 66 份重放 + 2 份已知一次性（`0004`、`0074`） |
| 隐私 | 上述脚本里的「不回显凭据」断言 + `0021`/`0024` 的口径 | 全过 |
| 回滚 | `edge/ROLLBACK.md` + `EDGE_WRITE_KILL` | 4 条测试钉住 |
