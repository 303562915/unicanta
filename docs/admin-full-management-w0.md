# UniCanta 后台全量管理 W0 盘点与契约

> 验收基线：`session-tasks/lead-UniCanta后台全量管理任务书.md`
> 盘点时间：2026-12-25（Asia/Shanghai）
> 仓库基线：`master` @ `36b5df6f8`
> 范围：当前工作区源码、D1 迁移、workflow、前端后台页面与客户端 API 消费路径。未查询线上 D1/Cloudflare，线上迁移是否已应用一律标“未确认”。本文只写文档，未改业务代码、未改数据库、未提交、未推送。

## 0. 结论摘要

1. 当前后台基线是 **7 个静态菜单、7 个路由、21 个旧 POST action、一个共享管理员 token、部分审计写入**；不是已有多模块后台。证据：`edge-pages/admin-app/src/routers/modules/staticRouter.ts:16-31`、`edge/src/admin-console.js:50-72`、`edge/src/admin-console.js:1282-1349`。
2. 当前已有真实页面与操作的域：运营概览、用户查询/详情、封禁/解封、内容隐藏/恢复、机场目录新增/编辑/复制/排序/审核/赞踩维护、机场评价“仅作者可见”、赞助申报通过/驳回。W1 之后这些能力保留，不重做。
3. 创建 W0 盘点时工作区已经出现 **W0 基础件（当时未提交）**：
   - `edge/src/admin-core.js`：角色枚举、分页/长度限制、角色判定、审计事件工具、计划动作白名单；
   - `edge/migrations/0110_admin_management.sql`：审计事件、角色、用户备注、聊天成员移除快照、推荐/修正审核、赞助历史、诊断备注、配置版本、分享方案审核、积分作废码等辅助表；
   - `edge/src/admin-console.js` 已接入 `admin-core.js`，并已 `import "./admin-modules/index.js"`；
   - `edge/src/admin-modules/` 已生成 15 个模块文件（`access.js`、`airports.js`、`airport-reviews.js`、`audit.js`、`chat.js`、`config.js`、`content.js`、`dashboard.js`、`diagnostics.js`、`fixes.js`、`hyperos.js`、`points.js`、`recommend.js`、`sponsors.js`、`users.js`，均未提交），但 `index.js` 尚未生成；
   - `edge-pages/admin-app/src/views/admin/Dashboard.vue`、`components/admin/AdminWorkbench.vue`、`api/admin.ts` 的类型/方法扩展已出现（未提交）；`staticRouter.ts` 尚未追加新路由；
   - `edge/src/hyperos-reviews.js`、`edge/src/shared-plan-write.js`、`edge/src/points-write.js` 已加入隐藏/作废码的读侧过滤（未提交）。
4. **当前工作区存在阻断项**：`edge/src/admin-console.js:27` 引用的 `edge/src/admin-modules/index.js` 尚未生成。`admin-modules/` 目录已有 15 个模块文件，但缺少注册表，当前树加载管理入口会因模块解析失败而中断；W0 合并前需由 lead 补齐 `index.js` 或撤回该 import。上述 15 个模块导出的动作已在源码实现，但在注册表补齐前未注册；其余计划动作（工具等）仍为计划。
5. 已有数据但后台尚无完整页面/路由的域：推荐目录与推荐申请、描述/级别/包修正、积分/兑换/订单/码池、HyperOS 目录/评价/订阅、诊断遥测、分享方案目录、管理员角色/凭据管理、审计查询、系统配置。用户/封禁/内容/聊天/机场/机场评价/推荐/修正/分享方案/赞助/积分/HyperOS/诊断/配置/凭据/审计已有后端模块（未注册）；工具模块待生成。前端已有 `Dashboard.vue`、`Chat.vue`、`SharedPlans.vue`、`Recommendations.vue`、`Fixes.vue`、`Points.vue`、`HyperOS.vue`、`Diagnostics.vue`、`Audit.vue`、`System.vue`、`Access.vue`、`Tools.vue`，`staticRouter.ts` 已追加路由。W5 聊天已有 D1 表与 `/api/v1/chat`，后台模块已实现群组/成员/消息管理。
6. 不存在独立 IP 黑名单表或运行时读取链路；不存在独立 feedback 表；不存在已被客户端消费的通用 D1 配置/公告表。Tubu 的路线图/搭子/拼车/司机/住宿/商业领队/徒币/徒步考试等业务在 UniCanta 无对应域，统一标“不适用”。
7. 高冲突文件由 lead 独占：`edge/src/admin-console.js`、`edge/src/admin-core.js`、`edge/src/admin-console.test.js`、`edge-pages/admin-app/src/api/admin.ts`、`edge-pages/admin-app/src/routers/modules/staticRouter.ts`、`edge-pages/admin-app/src/views/admin/AdminView.vue`、`edge/migrations/0110_admin_management.sql`。

---

## 1. 总体架构与数据源矩阵

### 1.1 数据源分层

| 层 | 位置 | 作用 | 证据 |
|---|---|---|---|
| D1 权威写入表 | `edge/migrations/*.sql` | 评论、帖子、方案、投票、机场、赞助、积分、聊天、HyperOS 评价等本地权威行 | `0007`、`0010`、`0011`、`0014`、`0016`、`0020`、`0029`、`0089`、`0091` |
| D1 公开快照 | `*_snapshot` 表 + `snapshot-domains.js` | 已导入的历史公开基线继续保留；`snapshot-refresh` 只维护 D1 遥测聚合，不再连接旧库覆盖基线 | `edge/src/snapshot-domains.js`、`edge/src/snapshot-refresh.js`；`0002`、`0003`、`0006`、`0043`、`0067`、`0089` |
| D1 读侧并集视图 | `*_visible`、`comments_visible`、`airport_entries_visible` 等 | 快照基线 + 本机权威行/投票/overlay 的读侧并集 | `0015`、`0023`、`0025`、`0042`、`0046`、`0050`、`0058`、`0067`、`0073`、`0075`、`0076`、`0102`、`0103` |
| 本地 overlay | `comment_hidden_overlay`、`airport_comment_hidden_overlay`、`airport_admin_approval`、`airport_admin_votes`、`airport_entry_order`、`sponsor_hidden_overlay`、`content_deletions`、`admin_*_moderation` | 后台动作保持快照原样，只叠状态 | `0031`、`0032`、`0034`、`0042`、`0100`、`0101`、`0102`、`0103`、`0110` |
| 静态 JSON | `site/airports/catalog.json`、`site/apps/mirror.json`、`site/db/*.json` | 机场目录邀请链接、应用镜像、公开快照导出 | `site/airports/catalog.json`；`edge/src/admin-console.js:1123-1147` |
| 发布信息 | `site/latest.json`、`site/development.json` | 由 `pages.yml` 在部署时写入 `_site/`，仓库内无这两个文件 | `.github/workflows/pages.yml:214-278,303-365` |
| 客户端消费 | `composeApp/src/commonMain/kotlin/...` + `edge-pages/functions/api/v1/*` | 客户端读 `GET /api/v1/*`，写 `POST/DELETE /api/v1/*`；聊天另有 WebSocket | `edge/src/index.js:231-320`；`edge-pages/functions/api/v1/` |

### 1.2 业务域矩阵

> “后台现状”按当前工作区判断：已有 = 有页面/动作；部分 = 只有列表或部分动作；缺失 = 无后台入口；待数据设计 = 数据源/消费契约未定。计划动作名来自 `edge/src/admin-core.js:115-172`；当前已有 15 个模块，工具模块待生成。

| 业务域 / W | D1 表 / 快照表 | 权威写入模块 | 现有读接口 | 现有后台能力 | 客户端消费路径 | 敏感字段与脱敏要求 |
|---|---|---|---|---|---|---|
| 身份/用户 W2 | `identity_principal`、`identity_profile`、`identity_device_meta`、`identity_credential_fingerprint`、`identity_public_device`、`identity_app_version`、`identity_follow`、`identity_follow_effective`(视图)、`follows_snapshot`、`user_emails`、`favorite_apps`、`favorite_airports`、`favorite_items`、`admin_user_notes`(0110) | `identity.js`、`account-write.js`、`profile-write.js`、`identity-app-version.js`、`favorite-airports.js`、`identity-device-meta.js` | `POST /api/v1/user-login`、`identity-bind`、`identity-resolve`、`identity-code`、`GET /api/v1/profile`、`user-profile`、`followers`、`following`、`ban-status`、`banned-identities`、`favorite-apps`、`favorite-airports`、`favorites` | 部分：后端 `users-v2`/`user-detail-v2`/`user-note-save` 已实现（`admin-modules/users.js`）；旧 `users`/`user-detail` 保留；前端新页面缺失 | `composeApp/.../data/community/` 身份/资料/关注仓储；`edge/src/index.js:231-260` | token/device_key 只存 HMAC 指纹；`identity_credential_fingerprint.fingerprint` 仅展示前缀；邮箱、android_id、IP 地区按需展示并脱敏；详情不返回明文凭据 |
| 封禁 W3 | `identity_ban`、`identity_ban_fingerprint`；公开读 `banned-identities` | `admin-console.js:687-732`；`identity.js` 在 bind/resolve 强制 | `GET /api/v1/ban-status`、`GET /api/v1/banned-identities` | 部分：后端 `bans-v2`/`ban-v2`/`unban-v2` 已实现（`users.js`）；旧 `bans/ban/unban` 保留；前端新页面缺失 | 客户端 `BannedUsers.kt`、`ban-status`；启动拉名单缓存 | 指纹只展示前 12 位；不返回 token/device_key；`banned-identities` 只输出 id/reason/at |
| 评论/帖子/方案 W4 | `comments`、`comment_likes`、`community_comments_shadow`、`comment_hidden_overlay`、`content_deletions`、`content_edits`、`community_posts`、`post_comments`、`post_boosts`、`post_likes`、`plans`、`plan_votes`；快照 `posts_snapshot`、`post_comments_snapshot`、`post_boosts_snapshot`、`plans_snapshot`、`plan_votes_snapshot`；视图 `comments_visible`、`posts_visible`、`plans_visible` | `comment-write.js`、`post-write.js`、`content-write.js`、`vote-write.js`、`deletion-sync` | `GET /api/v1/comments`、`posts`、`post-comments`、`post-boosts`、`plans`、`plan-votes`、`deletion-get`；`POST/DELETE` 同名写口 | 部分：后端 `content-list`/`detail`/`context` 已实现（`content.js`）；旧 `content`/`content-moderate` 保留；前端新页面缺失 | `PlanRepository.kt`、`PostStore.kt`、`CommentEdgeRead.kt`；`edge-pages/functions/api/v1/comments.js` 等 | 正文、作者、设备型号；不返回身份凭据；隐藏/恢复动作写审计；`comments` 含 `kind='airport'`，W4 必须排除或跳转 W7 |
| 群聊/消息 W5 | `conversations`（`kind IN ('dm','group')`）、`conversation_members`、`messages`、`message_hidden`、`group_rename_log`、`group_avatar_log`、`chat_ai_jobs`、`chat_id_seq`；`admin_chat_member_removals`(0110) | `chat-write.js`、`chat-group.js`、`chat-ai.js`、`chat-route.js` | `POST /api/v1/chat`（body `fn` 分发）；`WS /api/v1/chat/socket` | 部分：后端 `chat-*` 已实现（`chat.js`）；前端 `Chat.vue` 已出现；旧只读/`removed` 保留；新路由未挂 | `ChatEdge.kt`、`ChatEdgeLive.kt`；`edge-pages/functions/api/v1/chat.js`、`chat/socket.js` | 消息正文、成员 ID、邀请码、`group_rename_log.ip`；后台展示正文需权限与审计；`removed` 是全局撤回，`message_hidden` 是每个 owner 的私有掩码 |
| 机场目录 W6 | `airport_entries`、`airport_entries_snapshot`、`airport_entries_visible`(视图)、`airport_entry_order`、`airport_admin_approval`、`airport_admin_votes`、`airport_votes`、`airport_ratings`、`airport_tag_votes`、`crowd_airports`、`crowd_airport_pledges`；静态 `site/airports/catalog.json` | `airport-write.js`；后台 `admin-console.js:968-1121`；`airport-catalog-sync.yml` | `GET /api/v1/airport-entries`、`airport-votes`、`airport-ratings`、`airport-tags`、`airport-subscriptions`、`crowd-airports`、`crowd-airport-pledges` | 部分：`airports`、`airport-save`、`airport-copy`、`airport-order`、`airport-approve`、`airport-votes-set`、`airport-catalog-signups`；`Airports.vue` 有增改复制排序审核赞踩 | `PlanRepository.kt` 读 `airport-entries`；`AirportReviews`/机场详情读 `airport-comments`、`airport-ratings`、`airport-votes` | `subscribe_url` 不进公开投影；邀请链接含邀请码，导出/日志按敏感处理；`detail_json` 结构化校验；不返回作者身份凭据 |
| 机场评价 W7 | `comments(kind='airport')`、`community_comments_shadow`、`airport_comment_hidden_overlay`；`airport_ratings`（机场级 1–5 星） | `comment-write.js`、`airport-write.js`；后台 `admin-console.js:840-899` | `GET /api/v1/comments?kind=airport&target=...`、`airport-comments` | 部分：`airport-comments`、`airport-review-airports`、`airport-comment-visibility`；无类别筛选、分页 UI、详情/历史 | 客户端机场详情/评价区读 `comments`；`airport-comments.js` | 正文、作者、设备；`author_only` 只对作者可见；恢复公开需审计；评分是机场级，不是每条评论自带 |
| 推荐软件目录 W8 | `recommended_apps_catalog`（单行 `id='current'`，`version/updated/payload` JSON）；`site/apps/mirror.json`；`recommended_apps.json` 打包种子 | `recommended-apps.js` 读；`recommend-catalog-sync.yml` 外部同步 | `GET /api/v1/recommended-apps` | 部分：后端 `recommend-catalog`/`recommend-catalog-save`/`recommend-catalog-delete` 已实现（`admin-modules/recommend.js`）；前端页面缺失 | 客户端 `RecommendedApps` 在线优先读 D1，离线回退缓存/随包 JSON | 目录无 PII；payload schema/版本需校验；不把密钥/下载 token 写入目录 |
| 推荐建议 W8 | `recommend_suggestions`、`recommend_votes`、`recommendations_snapshot`、`recommendations_visible`(视图)、`recommend_app_meta`、`recommend_app_download_events`、`recommendation_icon_overlay`、`bloat_publish_overlay`、`admin_recommend_reviews`(0110) | `submit-write.js`、`vote-write.js`、`recommend-app-meta.js`、`recommend-icon.js` | `GET /api/v1/recommendations`；`POST /api/v1/recommendations`、`/recommendations/vote`、`/recommend-app-meta` | 部分：后端 `recommend-suggestions`/`detail`/`suggestion-review` 已实现；前端页面缺失 | `PlanRepository.kt` 读 `recommendations`；`recommend-app-meta.js` | 作者 ID、提议 URL/正文；票数只存聚合，投票人明细不可假设存在；审核理由写审计 |
| 描述修正 W9 | `description_fixes`、`description_fix_votes`、`description_fixes_snapshot`、`description_fixes_visible`(视图)、`description_fix_deletions`、`admin_fix_reviews`(0110) | `submit-write.js`、`vote-write.js`、`description-fix-deletes` | `GET /api/v1/description-fixes`；`POST /api/v1/description-fixes`、`/vote`、`/description-fix-deletes` | 部分：后端 `fixes-description`/`fix-review` 已实现；前端页面缺失 | `PlanRepository.kt` 读 `description-fixes` | 正文、作者；审核理由与前后摘要写审计；不把用户投票明细导出 |
| 级别修正/选票 W9 | `level_fixes`、`level_fix_votes`、`level_fix_ballots`、`level_fixes_snapshot`、`level_fix_ballots_snapshot`、`level_fixes_visible`(视图)、`level_fix_ballots_visible`(视图)、`admin_fix_reviews`(0110) | `levelfix-write.js`、`vote-write.js` | `GET /api/v1/level-fixes`、`level-fix-ballots`、`level-fix-history`；`POST /api/v1/level-fixes`、`/vote` | 部分：后端 `fixes-level`/`fixes-level-ballots`/`fix-review` 已实现；前端页面缺失 | `LevelFixRepository.kt` 读 `level-fixes`、`level-fix-ballots` | `unknown` 不进百分比分母、不参与结算、不下发；三维度不可折叠成赞/踩；作者/投票人 ID 脱敏 |
| 包新增 W9 | `package_additions`、`package_addition_votes`、`package_additions_snapshot`、`package_additions_visible`(视图)、`package_votes`、`package_votes_snapshot`、`package_votes_visible`(视图)、`package_stamps`、`package_stamp_votes`、`package_scores_snapshot`、`package_scores_rom_snapshot`、`admin_fix_reviews`(0110) | `content-write.js`、`levelfix-write.js`、`vote-write.js` | `GET /api/v1/package-additions`、`package-addition-votes`、`package-votes`、`stamps`、`package-scores`；`POST` 同名写口 | 部分：后端 `fixes-packages`/`fix-review` 已实现；前端页面缺失 | `PlanRepository.kt`、`PackageAdditions.kt`、`PackageStamps` | 包名、备注、设备、作者；不返回作者凭据；`published` 只由上游工作流置位 |
| 分享方案 W10 | `shared_plans`、`shared_plan_votes`、`shared_plan_comments`、`shared_plan_settings`、`admin_shared_plan_moderation`(0110) | `shared-plan-write.js`；后台 `admin-console.js:830-833` 处理分享评论 | `GET /api/v1/shared-plans`、`/shared-plans/comments`、`/voters`；`POST /shared-plans/add`、`/vote`、`/update`、`/delete`、`/comment` | 部分：后端 `shared-plans*` 已实现（`content.js`）；前端 `SharedPlans.vue` 已出现；读侧隐藏过滤已加 | `SharedPlans.kt`、`SharePlansScreen`；`edge-pages/functions/api/v1/shared-plans*` | `apps_json` 清单、作者 ID、机型/ROM；用户私有收藏不进入公共导出；隐藏/恢复审计 |
| 赞助 W11 | `sponsor_claims`、`sponsor_entries`、`sponsor_entries_snapshot`、`sponsor_entries_visible`(视图)、`sponsor_hidden_overlay`、`admin_sponsor_claim_events`(0110) | `post-write.js`（榜单留言）、`admin-console.js:1161-1225`（申报审核） | `GET /api/v1/sponsor-claims`、`/sponsor-claims/mine`、`sponsor-entries`、`sponsor-entries/mine`、`sponsor-owner`；`POST /sponsor-entries`、`/hide` | 部分：旧 `sponsor-claims`/`sponsor-claim-review` + 后端 `sponsor-claims-v2`/`detail`/`review-v2`/`reopen`/`entries`/`entry-detail`/`entry-update` 已实现；前端页面缺失 | `Sponsors`/赞助榜页面读 `sponsor-entries`；`sponsor-claims.js` | 申报人 ID/姓名、金额、付款时间；不展示支付凭据；`reviewer` 当前固定 `admin`；审核理由写审计 |
| 积分/商城 W12 | `points_ledger`、`points_checkins`、`point_offers`、`point_offer_codes`、`point_orders`、`admin_point_code_voids`(0110)、`admin_idempotency`(0110) | `points-write.js` | `GET/POST /api/v1/points-account`、`points-check-in`、`point-offers`、`/publish`、`/redeem`、`point-my-codes`、`point-my-orders`、`point-ledger` | 部分：后端 `points-*` 全部动作已实现（`admin-modules/points.js`）；前端页面缺失；读侧已过滤作废码 | `CdkStore.kt` 读 `point-offers`、`point-my-codes`、`point-my-orders`、`point-ledger` | `point_offer_codes.code` 是明文兑换码，列表/日志/导出只展示掩码或状态；余额是 `sum(delta)`，账本 append-only；管理员调账必须写原因/幂等/审计 |
| HyperOS W13 | `hyperos_releases`、`hyperos_release_devices`、`hyperos_devices`、`hyperos_catalog_metadata`、`hyperos_reviews`、`hyperos_subscriptions`、`hyperos_subscription_topics`、`admin_hyperos_review_moderation`(0110) | `hyperos-catalog.js`、`hyperos-reviews.js`、`hyperos-notify.js` | `GET /api/v1/hyperos-catalog`、`hyperos-reviews`、`hyperos-subscription`；`POST /hyperos-reviews`、`/hyperos-subscription` | 部分：后端 `hyperos-*` 已实现（`hyperos.js`）；前端 `HyperOS.vue` 已出现；读侧隐藏过滤已加 | `HyperOSReviews.kt` 读 `hyperos-reviews`；`hyperos-catalog` 读目录；订阅页读 `hyperos-subscription` | 邮箱、关注机型、订阅偏好；邮箱脱敏；评价正文/作者脱敏；通知发送需预览/受众确认/结果日志 |
| 诊断/遥测 W14 | `update_reports`、`crash_reports`、`tweak_reports`、`operation_failures`、`telemetry_challenges`、`telemetry_events`、`battery_reports`、`battery_report_device_details`；视图 `update_failure_summary`、`crash_summary`、`tweak_failure_summary`、`operation_failure_summary`；`admin_diagnostic_notes`(0110) | `telemetry-write.js`、`telemetry-extra.js`、电池上报模块 | `GET/POST /api/v1/update-reports`、`crash-reports`、`tweak-reports`、`operation-failures`、`telemetry-challenges`、`telemetry-events`、`battery-reports`、`battery-ranking` | 部分：后端 `diagnostics-*` 已实现（`diagnostics.js`）；前端 `Diagnostics.vue` 已出现；聚类/导出待验收 | `Telemetry.kt`、`UpdateReport`、`PackageTelemetry`；`battery-reports` | 堆栈/诊断原文/output 可能含设备信息；`battery_reports.user_id`、nickname 需权限控制；不返回 token/IP；导出脱敏 |
| 管理员凭据/审计 W16/W17 | `admin_credential`、`admin_credential_roles`(0110)、`admin_audit_log`、`admin_audit_events`(0110)、`admin_idempotency`(0110) | `admin-console.js:519-543,1282-1349`；`admin-core.js:190-240` | 旧 `POST /api/v1/admin/check`；计划 `admin-me`、`access-list`、`access-roles`、`audit-log`、`audit-detail`、`audit-stats` | 部分：后端 `access-*` 与 `audit-*` 已实现；前端 `Audit.vue` 已出现；凭据管理页面缺失 | 后台登录页 `views/login/index.vue`；`stores/modules/auth.ts` | 只存 SHA-256 摘要；不返回 token/摘要；审计不含 token/密钥/明文 CDK；角色/操作者写审计 |
| 系统配置/发布信息 W15 | `admin_system_configs`、`admin_system_config_versions`(0110)；`backend_watchdog_state`(0105，读取方未确认)；发布信息来自 `.github/workflows/pages.yml` 生成的 `site/latest.json`/`development.json` 与 GitHub Releases | `config.js` 后台写入（未注册）；CI 生成发布信息 | 静态站点 JSON、GitHub Releases API；计划 `release-info`、`config-inventory`、`system-config`、`system-config-history` | 待数据设计：管理端 `config.js`/`System.vue` 已有；无通用配置消费方；发布信息只读 | 下载页/客户端更新检查读 `latest.json`、`development.json` | 不展示/写入 GitHub/Cloudflare secrets；配置值不含密钥；发布信息只读 |

### 1.3 关键迁移与源码证据索引

- 身份：`edge/migrations/0005_identity_private.sql:31-115`、`0017_account_authority.sql:24-35`、`0021_ban_fingerprint.sql:29-44`、`0045_profile_device_meta.sql`、`0059_profile_public_device.sql`、`0106_identity_app_version.sql:3-15`。
- 封禁：`edge/migrations/0005_identity_private.sql:94-107`、`0021_ban_fingerprint.sql:29-44`；旧后台 `edge/src/admin-console.js:653-732`。
- 评论/帖子/方案：`edge/migrations/0007_comment_write_authority.sql:14-82`、`0011_post_write_authority.sql:21-128`、`0014_content_write_authority.sql:27-125`、`0002_public_snapshots.sql`、`0006_more_public_domains.sql`。
- 聊天：`edge/migrations/0089_chat.sql:35-229`、`0090_chat_ai.sql`、`0091_chat_official_join.sql`、`0092_chat_read_indexes.sql`；`edge/src/chat-group.js:6,19-20,126,154-158,231-335`、`edge/src/chat-read.js:147-164,318-336`、`edge/src/chat-write.js:325-340`。
- 机场：`edge/migrations/0016_airport_write_authority.sql:35-119`、`0044_airport_legacy_baseline.sql`、`0047_airport_vote_and_crowd_cleanup.sql`、`0060_airport_votes_chuixueyun.sql`、`0101_airport_manage_order.sql`、`0102_airport_approval.sql`、`0103_airport_admin_votes.sql`、`0104_airport_signup_links.sql`、`0105_airport_no_signup_unapproved.sql`；`edge/src/admin-console.js:390-403,926-1121`。
- 机场评价：`edge/migrations/0100_airport_comment_visibility.sql:9-22`；`edge/src/admin-console.js:840-899`；`edge/src/comment-read.js` 的 `comments_visible` 读路径。
- 推荐：`edge/migrations/0083_recommended_apps_catalog.sql:4-10`、`0084_seed_recommended_apps_catalog.sql`、`0082_recommend_app_meta.sql`、`0023_submit_authority.sql:20-51`、`0097_recommend_privilege_apps.sql:8-87`；`edge/src/recommended-apps.js`、`edge/src/recommend-app-meta.js`、`edge/src/submit-write.js`、`edge/src/vote-write.js`。
- 修正：`edge/migrations/0023_submit_authority.sql:56-81`、`0013_levelfix_write_authority.sql:28-108`、`0014_content_write_authority.sql:27-107`、`0093_dedupe_description_fixes_view.sql`、`0096_description_fix_delete.sql`；`edge/src/levelfix-write.js`、`edge/src/submit-write.js`。
- 分享方案：`edge/migrations/0029_shared_plans.sql:24-74`、`0035_shared_plan_comments.sql:27-50`、`0062_shared_plan_manage.sql`；`edge/src/shared-plan-write.js:793`。
- 赞助：`edge/migrations/0076_sponsor_claims.sql:2-25`、`0011_post_write_authority.sql:108-128`、`0031_sponsor_hidden_overlay.sql`、`0068_sponsor_again_wechat.sql`；`edge/src/admin-console.js:1161-1225`。
- 积分：`edge/migrations/0020_points_authority.sql:41-165`、`0055_point_orders.sql:24-60`、`0110_admin_management.sql:127-141`；`edge/src/points-write.js:119-320,853-861,1214-1332`。
- HyperOS：`edge/migrations/0063_hyperos_catalog.sql:2-41`、`0076_hyperos_notifications.sql:2-9`、`0091_hyperos_reviews.sql:4-20`、`0094_hyperos_topics.sql:3-9`；`edge/src/hyperos-reviews.js:30-53`、`edge/src/hyperos-notify.js`。
- 诊断：`edge/migrations/0012_telemetry.sql:18-80`、`0027_telemetry_extra.sql:25-209`、`0040_battery_reports.sql:7-32`、`0061_battery_device_details.sql`；`edge/src/telemetry-write.js`、`edge/src/telemetry-extra.js`。
- 管理：`edge/migrations/0069_admin_console.sql:10-29`、`0110_admin_management.sql:5-141`；`edge/src/admin-core.js:4-247`；`edge/src/admin-console.js:27-28,50-73,577-596,1227-1349`。

---

## 2. 当前后台入口与路由/API 对照表（W0 基线校准）

### 2.1 现有菜单/路由/页面

| 菜单 | 路由 | 页面文件 | 实际组件 | 使用的 API 动作 |
|---|---|---|---|---|
| 运营概览 | `/overview` | `edge-pages/admin-app/src/views/admin/Overview.vue` | `AdminView mode="overview"` | `stats` |
| 用户管理 | `/users` | `Users.vue` | `AdminView mode="users"` | `users`、`user-detail`、`ban` |
| 封禁管理 | `/bans` | `Bans.vue` | `AdminView mode="bans"` | `bans`、`unban` |
| 内容审核 | `/content` | `Content.vue` | `AdminView mode="content"` | `content`、`content-moderate` |
| 机场管理 | `/airports` | `Airports.vue` | 独立页面 | `airports`、`airport-save`、`airport-copy`、`airport-order`、`airport-approve`、`airport-votes-set`、`airport-catalog-signups` |
| 机场评价管理 | `/airport-reviews` | `AirportReviews.vue` | `AdminView mode="airport-reviews"` | `airport-comments`、`airport-review-airports`、`airport-comment-visibility` |
| 赞助审核 | `/sponsors` | `Sponsors.vue` | `AdminView mode="sponsors"` | `sponsor-claims`、`sponsor-claim-review` |

证据：`staticRouter.ts:16-31`；`AdminView.vue:18-282`；`Airports.vue:1-320`；`api/admin.ts:25-47`；`edge-pages/functions/api/v1/admin/[action].js`。

### 2.2 现有 21 个旧 action

| action | 输入要点 | 输出形状 | 说明 |
|---|---|---|---|
| `check` | `token` 或 header | `true` | 保持布尔值，新增 `admin-me` 返回标签/角色 |
| `users` | `p_search`/`search`/`q`、`p_limit`/`limit`、`p_offset`/`offset` | 裸数组 | 现有搜索/分页，前端只用第一页 |
| `user-detail` | `p_user_id`/`user_id`/`id` | 对象 | 返回设备摘要、凭据指纹前缀、`groups:[]` |
| `bans` | 无 | 裸数组（最多 1000） | 用户封禁 + 指纹封禁合并 |
| `ban` | `p_user_id`/`user_id`、`p_reason`/`reason` | `{banned,user_id,fingerprints}` | 写 `identity_ban` + `identity_ban_fingerprint` |
| `unban` | `p_ban_id`/`ban_id`/`id`（`user:<id>` 或 `fp:<64hex>`） | 布尔值 | 解封用户或指纹 |
| `stats` | 无 | `{generated_at,cap,tables,uncovered}` | 16 张表，每表 `LIMIT 10000` |
| `content` | `domain`、`q`、`limit`、`offset` | 裸数组 | 7 个 domain；`groups` 只读 |
| `content-moderate` | `domain`、`id`、`hidden` | `{ok,domain,id,hidden}` | 评论/帖子/回帖/方案/分享评论/消息；`groups` 返回 `not_moderatable` |
| `airport-comments` | `q`、`airport_id`、`limit`、`offset` | 裸数组 | 机场评价列表 |
| `airport-comment-visibility` | `id`（`edge:`/`supabase:`）、`author_only`/`hidden` | `{ok,id,author_only}` | 仅作者可见/恢复公开 |
| `airport-review-airports` | 无 | 裸数组 | 评价机场聚合 |
| `airports` | `q`、`limit`、`offset` | 裸数组 | `ORDER BY v.agrees DESC, position...` |
| `airport-save` | 机场字段 | `{ok,id,created}` | 新增/编辑；默认 `approved=1` |
| `airport-copy` | `id`、`name` | `{ok,id}` | 复制固定 `approved=1` |
| `airport-order` | `ids[]` | `{ok,count}` | 全量删除后重插 `airport_entry_order` |
| `airport-approve` | `id`、`approved` | `{ok,id,approved}` | 写 `airport_admin_approval` |
| `airport-votes-set` | `id`、`agrees`、`disagrees` | `{ok,id,agrees,disagrees}` | 写 `airport_admin_votes` |
| `airport-catalog-signups` | 无 | `{name: signupUrl}` | 读 `site/airports/catalog.json` |
| `sponsor-claims` | `status`（`pending/approved/rejected/all`） | 裸数组（最多 200） | 状态筛选 |
| `sponsor-claim-review` | `id`、`action=approve/reject`、`confirmed_amount`、`payment_time` | `{ok,status,id}` | 通过会创建 `sponsor_entries` |

证据：`edge/src/admin-console.js:600-1225,1231-1276`；`api/admin.ts:25-47`。

### 2.3 已有能力：不要重做

- 用户查询/详情：`users`、`user-detail` 的现有字段与行为保留；新页面用 `users-v2`、`user-detail-v2` 扩展。
- 封禁/解封：`ban`、`unban` 保留；`ban-v2`、`unban-v2` 只做扩展字段/角色/审计，保持旧语义。
- 内容隐藏/恢复：`content-moderate` 保留；新增 `content-list`/`content-detail`/`content-context` 做分页、筛选、上下文；机场评论归 W7。
- 机场评价“仅作者可见”：`airport-comment-visibility` 保留；`airport-comment-visibility-v2` 扩展理由/历史，不重写 overlay 语义。
- 机场新增/编辑/复制/排序/审核/赞踩：`airport-save/copy/order/approve/votes-set` 保留；W6 只扩展筛选、分页、软删除、权威链接同步。
- 赞助申报审核：`sponsor-claim-review` 保留；W11 用 `sponsor-claim-review-v2`、`sponsor-claim-reopen`、`sponsor-entries` 扩展。
- 概览：`stats` 保留；W1 用 `dashboard` 做新仪表盘，旧 `stats` 继续可用。

### 2.4 本次扩展新增动作（当前已实现/计划）

`admin-core.js` 登记以下动作名。当前 `admin-modules/` 已有 15 个模块，下列动作已在源码实现；由于 `admin-modules/index.js` 尚未生成，它们尚未注册到 `admin-console.js` 的 `ACTIONS`，调用会得到 404。工具等其余动作仍为计划，待对应模块生成后由 `index.js` 统一注册。

**已实现的后端模块动作（源码存在，未注册）**

- `access.js`：`access-list`、`access-roles`、`access-create`、`access-revoke`、`access-role-set`
- `airports.js`：`airports-v2`、`airport-detail`、`airport-comments-v2`、`airport-comment-detail`
- `airport-reviews.js`：`airport-comment-visibility-v2`、`airport-comment-history`
- `audit.js`：`audit-log`、`audit-detail`、`audit-stats`、`admin-me`
- `chat.js`：`chat-groups`、`chat-group-detail`、`chat-group-members`、`chat-messages`、`chat-group-update`、`chat-message-moderate`、`chat-member-remove`、`chat-member-restore`
- `config.js`：`release-info`、`system-config`、`system-config-history`、`system-config-save`、`system-config-publish`、`system-config-rollback`、`config-inventory`
- `content.js`：`content-list`、`content-detail`、`content-context`、`shared-plans`、`shared-plan-detail`、`shared-plan-comments`、`shared-plan-moderate`、`shared-plan-comment-moderate`
- `dashboard.js`：`dashboard`
- `diagnostics.js`：`diagnostics-list`、`diagnostics-detail`、`diagnostics-summary`、`diagnostics-note-save`
- `fixes.js`：`fixes-description`、`fixes-level`、`fixes-level-ballots`、`fixes-packages`、`fix-review`
- `hyperos.js`：`hyperos-metadata`、`hyperos-releases`、`hyperos-devices`、`hyperos-reviews`、`hyperos-review-moderate`、`hyperos-topics`、`hyperos-subscriptions`
- `points.js`：`points-accounts`、`points-ledger`、`points-checkins`、`points-offers`、`points-offer-save`、`points-offer-toggle`、`points-orders`、`points-order-update`、`points-codes`、`points-codes-import`、`points-codes-void`、`points-adjust`
- `recommend.js`：`recommend-catalog`、`recommend-catalog-save`、`recommend-catalog-delete`、`recommend-suggestions`、`recommend-suggestion-detail`、`recommend-suggestion-review`
- `sponsors.js`：`sponsor-claims-v2`、`sponsor-claim-detail`、`sponsor-claim-review-v2`、`sponsor-claim-reopen`、`sponsor-entries`、`sponsor-entry-detail`、`sponsor-entry-update`
- `users.js`：`users-v2`、`user-detail-v2`、`user-note-save`、`bans-v2`、`ban-v2`、`unban-v2`

**已出现的前端页面/基础件（未提交）**

- `edge-pages/admin-app/src/views/admin/Dashboard.vue`：调用 `dashboard`，包含时间范围、卡片、待办、趋势、最近审计；后端 `dashboard.js` 已生成。
- `edge-pages/admin-app/src/components/admin/AdminWorkbench.vue`：通用列表/分页/筛选/详情/动作执行组件，供后续域页面复用。
- `edge-pages/admin-app/src/views/admin/` 新增：`Access.vue`、`Audit.vue`、`Chat.vue`、`Diagnostics.vue`、`Fixes.vue`、`HyperOS.vue`、`Points.vue`、`Recommendations.vue`、`SharedPlans.vue`、`System.vue`、`Tools.vue`。
- `edge-pages/admin-app/src/api/admin.ts`：新增 `PageRequest`/`PageResult`/`DashboardData`/`AuditRecord`/`AdminActionPayloads` 与 `adminPost`/`adminExport`，旧 `adminApi` 保留。
- `staticRouter.ts` 已追加新路由（默认 `/dashboard`，保留旧 `/overview`）；实际路由见 4.2。

**仍为计划的动作（未实现）**

- 机场目录：`airport-soft-delete`、`airport-restore`
- 机场评价：`airport-review-airports-v2`
- 工具：`tools-quality`、`tools-export`、`tools-batch-preview`、`tools-batch`、`tools-quality-fix`（`Tools.vue` 已出现，后端 `tools.js` 缺失）
- 其余旧 action（`airport-save`/`airport-copy`/`airport-order`/`airport-approve`/`airport-votes-set`/`airport-comment-visibility`/`content-moderate`/`ban`/`unban` 等）仍由旧 `admin-console.js` 实现，保持兼容。

> 角色映射见 `edge/src/admin-core.js:136-172`。`superadmin` 始终允许；未登记动作对非 `superadmin` 返回 403。

### 2.5 当前工作区状态（未提交）

- `edge/src/admin-console.js`：新增 `admin-core.js`/`admin-modules` import；新增角色判定与 `ctx`；旧 `audit()` 同时写 `admin_audit_log` 与 `admin_audit_events`（actor 固定 `admin`、role 空）。
- `edge/src/admin-core.js`：新增（untracked），见 1.3。
- `edge/migrations/0110_admin_management.sql`：新增（untracked），已建 0110 全部辅助表/索引。
- `edge/src/hyperos-reviews.js`：`LIST_SQL` 已加 `NOT EXISTS admin_hyperos_review_moderation hidden`。
- `edge/src/shared-plan-write.js`：`LIST_SQL` 已加 `NOT EXISTS admin_shared_plan_moderation hidden`。
- `edge/src/points-write.js`：库存同步、`has_pool`、领码 SQL 已排除 `admin_point_code_voids`。
- `edge/src/admin-modules/`：已生成 `access.js`、`airports.js`、`airport-reviews.js`、`audit.js`、`chat.js`、`config.js`、`content.js`、`dashboard.js`、`diagnostics.js`、`fixes.js`、`hyperos.js`、`points.js`、`recommend.js`、`sponsors.js`、`users.js`；`index.js` 尚未生成。
- `edge-pages/admin-app/src/views/admin/Dashboard.vue`：新增（untracked），调用 `dashboard`。
- `edge-pages/admin-app/src/views/admin/` 另新增：`Access.vue`、`Audit.vue`、`Chat.vue`、`Diagnostics.vue`、`Fixes.vue`、`HyperOS.vue`、`Points.vue`、`Recommendations.vue`、`SharedPlans.vue`、`System.vue`、`Tools.vue`（均未提交）。
- `edge-pages/admin-app/src/components/admin/AdminWorkbench.vue`：新增（untracked），通用列表/分页/筛选/详情/动作组件。
- `edge-pages/admin-app/src/api/admin.ts`：已扩展 `PageRequest`/`PageResult`/`DashboardData`/`AuditRecord`/`AdminActionPayloads` 与 `adminPost`/`adminExport`（未提交）。
- `edge-pages/admin-app/src/routers/modules/staticRouter.ts`：已追加新路由并更新默认入口为 `/dashboard`，保留旧 `/overview`。
- **阻断**：`edge/src/admin-modules/index.js` 尚未生成，`admin-console.js` 当前 import 会失败。W0 交付前需由 lead 补齐注册表或回退该 import；在补齐前，旧 21 个 action 与 15 个新模块的 action 均未通过当前入口加载。

---

## 3. 统一 API 契约

### 3.1 传输、认证、角色

- 统一入口：`POST /api/v1/admin/<action>`；`<action>` 为单段 kebab-case；非 POST 返回 405；未知 action 返回 404。证据：`admin-console.js:1282-1289`。
- Token 来源优先级：`X-Admin-Token` → `Authorization: Bearer <token>` → body `p_admin_token`/`token`（旧兼容）。证据：`admin-console.js:492-503`。
- Token 只参与 SHA-256 摘要比较；候选来自环境变量 `ADMIN_TOKEN_SHA256`（逗号/空白分隔的 64 位小写 hex）与 D1 `admin_credential` 未吊销行。Token 长度 8–512。证据：`admin-console.js:30-32,519-543`。
- 没有任何候选摘要时返回 503 `admin_not_configured`；D1 不可用返回 503 `service_unavailable`。认证是 fail-closed。证据：`admin-console.js:1289,1310-1311`。
- 角色枚举：`superadmin`、`system`、`content`、`airport`、`sponsor`、`readonly`。证据：`admin-core.js:4`。
- 角色判定：`roleAllowed(role, action)`；`superadmin` 始终通过；只读动作对任何有效角色开放；写动作按域白名单；未登记写动作对非 `superadmin` 返回 403。证据：`admin-core.js:115-188`。
- 角色来源：`admin_credential_roles` 按 `token_sha256` 查；表/行缺失时 `roleForHash()` 返回 `superadmin`（兼容旧行为）。该回退是当前风险，W16 需在角色表初始化后收紧为 fail-closed。证据：`admin-core.js:190-200`。
- `check` 保持布尔值；新增 `admin-me` 返回标签/角色/操作者摘要（计划动作）。证据：任务书 `3.1`；`admin-core.js:116`。

### 3.2 请求体与列表契约

- 请求体上限 16KB（`MAX_BODY_BYTES`）；超过返回 413 `payload_too_large`；JSON 非法或非对象返回 400 `invalid_json`。证据：`admin-core.js:11`、`admin-console.js:477-490,1291-1294`。
- 列表请求统一字段：

```json
{
  "q": "关键字（<=80）",
  "filters": { "status": "pending" },
  "limit": 50,
  "offset": 0,
  "sort": "created_at_desc"
}
```

- `q` 最长 80；`limit` 默认 50、最大 200；`offset` 最大 100000；`sort` 只接受域内白名单枚举；搜索参数化并使用 `LIKE ... ESCAPE`。证据：`admin-core.js:6-11,54-78`。
- 统一分页响应（以 `admin-core.paged()` 为准）：

```json
{
  "items": [],
  "total": 123,
  "limit": 50,
  "offset": 0,
  "has_more": true
}
```

- `has_more` 计算：`offset + items.length < total`。`total` 对精确计数可用数字；大表/统计上限场景允许 `null`，但当前 `paged()` 会把 `null` 转成 0，域模块若需 `null` 语义需 lead 调整 helper。证据：`admin-core.js:68-78`。
- 稳定排序必须带唯一 tie-breaker，例如 `created_at DESC, id DESC`、`updated_at DESC, id DESC`。域模块不得接受任意 SQL 字段/表达式。
- 旧 action 继续返回裸数组/布尔值；新 action 返回统一分页对象。迁移时前端与测试同一次改动，不做半迁移。

### 3.3 筛选枚举与长度限制

| 域 | 可用筛选枚举（以现有 schema 为准） | 备注 |
|---|---|---|
| 内容 | `domain`: `comments/posts/post_comments/plans/shared_plan_comments/groups/messages`；`hidden`: 0/1；`source`: `local/shadow`（按数据源） | `groups` 只读；`messages` 的 hidden 映射 `removed`；机场评论由 W7 处理 |
| 聊天 | `kind`: `dm/group`；`removed`: 0/1；`has_removed` 可按需 | `message_hidden` 是私有掩码，不作为全局筛选条件 |
| 机场 | `kind`: `airport/self/residential`；`approved`: 0/1；`has_subscription`: 0/1；`has_signup`: 0/1 | `kind` 是固定枚举；排序/来源按实际字段 |
| 机场评价 | `visibility`: `public/author_only/hidden/deleted`；`airport_id`、`author_id`、时间 | `author_only` 来自 overlay；`hidden` 来自 `comment_hidden_overlay`；`deleted` 来自 `deleted_at` |
| 赞助 | `status`: `pending/approved/rejected`；金额/时间范围 | 申报表没有审核备注/驳回原因列，扩展需 migration |
| 推荐建议 | `status`: `pending/approved/rejected/merged`（0110 审核表） | `recommendations_visible.applied` 是发布态，审核态在 `admin_recommend_reviews` |
| 修正 | `domain`: `description/level/package`；`status`: `pending/approved/rejected` | 级别维度 `level/impact/system`；`unknown` 是合法选项 |
| 积分 | 订单 `status`: `completed/refunded`；商品 `kind`: `airport/invite/account/other`；`active`: 0/1 | 码池状态：free/claimed/voided；列表不返回明文 code |
| HyperOS | 评价 `target_type`: `device/system`；`rating`: 1–5；订阅 `enabled`: 0/1 | 主题表是订阅偏好，不是内容专题 |
| 诊断 | `domain`: `update/crash/tweak/operation/telemetry`；处理状态 `open/processing/resolved/ignored` | 处理状态在 `admin_diagnostic_notes` |
| 审计 | `result`: `ok/failed/partial`；`role`、`domain`、`action`、`target_id`、时间 | 旧 `admin_audit_log` 无 actor/result |
| 角色/凭据 | `role` 六枚举；`revoked` 0/1 | 凭据列表只返回标签/摘要前缀/状态 |

通用长度：`q <= 80`；`reason <= 300`；审计 `detail <= 300`、`before_json/after_json <= 2000`；`target_id <= 120`；`actor <= 80`；`role <= 40`；`action <= 60`；请求体 `<= 16KB`。证据：`admin-core.js:6-11`、`0110_admin_management.sql:5-17`。

### 3.4 写操作、错误与审计

- 写操作返回 `{ ok: true, id }`；更新类可返回 `{ ok: true, id, changed }`；删除/软删返回 `{ ok: true, id, deleted: true }`。批量返回 `{ ok, results: [{ id, ok, error? }] }`，逐项结果，不把部分失败报成全部成功。幂等可用 `request_id`，落 `admin_idempotency`（0110）。
- 错误体统一 `{ "error": "machine_code" }`，可附 `message`/`field`。HTTP：400 参数错、401 未认证、403 无权限、404 不存在、409 状态冲突、413 过大、429 限流、500 内部错、503 服务不可用。响应不返回 SQL 错误或堆栈。证据：`admin-console.js:1286-1347`。
- 写动作审计双写：
  - `admin_audit_log`：`action/domain/target_id/detail/created_at`（旧表，0069）。
  - `admin_audit_events`：`action/domain/target_id/actor/role/result/reason/before_json/after_json/created_at`（0110）。
  - 证据：`admin-core.js:202-240`、`0110_admin_management.sql:5-22`。
- 审计字段语义：`actor` 为 `admin:<role>:<tokenHash前8位>` 或旧 `admin`；`role` 为角色枚举；`result` 为 `ok/failed/partial`；`reason` 为脱敏原因（<=300）；`before_json/after_json` 为脱敏前后摘要（<=2000）。
- 审计绝不包含 token、密钥、明文 CDK/兑换码、设备密钥、完整 IP、邮箱原文。敏感值只写状态/掩码/指纹前缀。
- 审计写失败保持已完成业务响应（当前 best-effort）；旧 `banUser`/`unban` 只把 `admin_audit_log` 放进 batch，未写 `admin_audit_events`，W17 需统一。证据：`admin-console.js:696-700,720-729`。
- 旧 `audit()` 写事件时 actor 固定 `admin`、role 空；旧记录展示为 `legacy admin`。W17 兼容处理。

### 3.5 限速与 fail-closed

- 全局限速：`admin_api` 240 次/分钟/IP；认证失败 `admin_auth_fail` 10 次/分钟/IP；固定 60 秒窗口，计数在 `write_throttle`。IP 先 SHA-256 摘要再作为 key，不落原始 IP。证据：`admin-console.js:39-41,505-517,1303-1324`。
- 限速/存储故障：返回 503 `service_unavailable`（fail-closed）。证据：`admin-console.js:1306-1308,1289`。
- 写动作/导出/批量可加更严格桶（如 `admin_write`、`admin_export`），需在域模块中调用同一 `write_throttle`，窗口与上限写进契约。
- 认证失败限速自身失败时当前放行（`overLimit=false`），只影响失败计数，不影响认证结论；W16 可改为 fail-closed。

### 3.6 旧接口兼容策略

1. 保留 21 个旧 action 名称、输入别名（`p_*` 与短名）与响应形状；旧前端保持现状。
2. 新增动作使用域前缀 + `v2` 或语义名：`users-v2`、`user-detail-v2`、`bans-v2`、`ban-v2`、`unban-v2`、`airports-v2`、`airport-comments-v2`、`airport-comment-visibility-v2`、`sponsor-claims-v2`、`sponsor-claim-review-v2`；以及 2.4 的新动作。
3. `check` 保持布尔；`admin-me` 新增标签/角色。
4. 旧 action 的裸数组/布尔响应保留；新页面只调用新 action。旧 action 内部可复用域模块，但输出适配层由 lead 在 facade 处理，避免旧客户端/旧测试断裂。
5. 新 action 统一走 `admin-core.paged()` 与 `admin-core.auditEvent()`；旧 action 逐步迁移到同一审计，但不同时改响应形状。
6. 迁移顺序：先补 `admin-modules/index.js` 注册表 → 旧 21 个 action 回归 → 新读 action → 新写 action → 新前端页面 → 最后切换菜单。

---

## 4. 菜单/路由蓝图

### 4.1 建议分组

> 现有 7 个路由路径保留；新增页面独立组件，不再把所有模式塞进 `AdminView.vue`。图标名以现有 KOI 图标集为准，未确认的图标在实现时替换为现有集合内名称。

| 分组 | 路由 | 页面文件（现有/计划） | API 动作 | 图标建议 | 责任边界 |
|---|---|---|---|---|---|
| 总览 | `/overview` | `Overview.vue`（现有）、`Dashboard.vue`（现有，未提交） | `stats`、`dashboard`（后端已实现，未注册） | `koi-home` | W1 负责指标/待办/趋势；不重做旧 `stats` |
| 用户与安全 | `/users`、`/bans` | `UsersView.vue`、`BansView.vue`（计划；现有薄壳 `Users.vue`/`Bans.vue`） | `users-v2`、`user-detail-v2`、`user-note-save`；`bans-v2`、`ban-v2`、`unban-v2` | `koi-users`、`koi-shield-search` | W2 用户/身份；W3 封禁/指纹；IP 黑名单不挂菜单 |
| 社区内容 | `/content`、`/chat/groups`、`/chat/messages`、`/shared-plans` | `Content.vue`（旧）、`Chat.vue`（现有，未提交）、`SharedPlans.vue`（现有，未提交）；`ContentView.vue`（计划） | `content-list/detail/context`、`content-moderate`；`chat-*`；`shared-plans*`、`shared-plan-moderate`、`shared-plan-comment-moderate` | `koi-document`、`koi-chat-dot-round`、`koi-message`、`koi-share` | W4 内容（排除机场评论）；W5 聊天；W10 分享方案 |
| 机场 | `/airports`、`/airport-reviews` | `Airports.vue`（现有，W6 扩展）、`AirportReviewsView.vue`（计划） | `airports-v2`、`airport-detail`、`airport-save/copy/order/approve/votes-set`、`airport-soft-delete/restore`；`airport-comments-v2`、`airport-comment-detail/history`、`airport-comment-visibility-v2` | `koi-signpost`、`koi-message-like` | W6 目录/排序/链接权威；W7 评价/可见性；`comments(kind=airport)` 只归 W7 |
| 软件推荐/修正 | `/recommended-apps`、`/recommend-suggestions`、`/corrections` | `Recommendations.vue`、`Fixes.vue`（现有，未提交） | `recommend-catalog/save/delete`、`recommend-suggestions/detail/review`；`fixes-description/level/packages/level-ballots`、`fix-review` | `koi-star`、`koi-shopping-bag`、`koi-edit-pen` | W8 目录/建议；W9 描述/级别/包修正 |
| 赞助 | `/sponsors`、`/sponsor-entries` | `SponsorsView.vue`、`SponsorEntriesView.vue`（计划） | `sponsor-claims-v2/detail/review-v2/reopen`、`sponsor-entries/entry-detail/entry-update` | `koi-dollar-square`、`koi-medal` | W11 申报/榜单；支付信息脱敏 |
| 积分/兑换 | `/points/accounts`、`/points/offers`、`/points/orders` | `Points.vue`（现有，未提交，内含账户/账本/签到/商品/订单/码池） | `points-accounts/ledger/checkins`、`points-adjust`；`points-offers/offer-save/toggle`；`points-orders/order-update`；`points-codes/import/void` | `koi-coin`、`koi-goods`、`koi-tickets` | W12 账本/商品/订单/码池；明文码不落列表/审计 |
| 系统评价/诊断 | `/hyperos/catalog`、`/hyperos/reviews`、`/hyperos/subscriptions`、`/diagnostics/reports` | `HyperOS.vue`、`Diagnostics.vue`（现有，未提交） | `hyperos-releases/devices/metadata`、`hyperos-reviews/review-moderate`、`hyperos-topics/subscriptions`；`diagnostics-list/summary/detail/note-save` | `koi-cpu`、`koi-chat-line-square`、`koi-bell`、`koi-warning` | W13 HyperOS；W14 诊断；无独立反馈表，Bug 反馈走群聊 |
| 系统与审计 | `/system/admins`、`/system/audit`、`/system/tools`；`/system/config` 条件挂载 | `Audit.vue`、`System.vue`（现有，未提交）；`AdminsView.vue`、`ToolsView.vue`（计划） | `access-list/roles/create/revoke/role-set`、`audit-log/detail/stats`、`tools-*`；`system-config*`、`release-info`、`config-inventory` | `koi-user`、`koi-list`、`koi-suitcase`、`koi-setting` | W16 凭据/角色；W17 审计；W18 工具；W15 配置仅在消费契约落地后挂载 |

> 4.1 是信息架构建议；当前 `staticRouter.ts` 已采用 4.2 的扁平路由（如 `/chat`、`/recommendations`、`/fixes`、`/points`、`/hyperos`、`/diagnostics`、`/system`、`/access`、`/tools`）。最终菜单分组与路由名由 lead/W19 统一，域 owner 只提交页面。

### 4.2 `staticRouter.ts` 现有路由与新路由映射

当前 `staticRouter.ts`（`edge-pages/admin-app/src/routers/modules/staticRouter.ts:28-56`，未提交）：

| 路由 | name | 组件 | 菜单标题 | W |
|---|---|---|---|---|
| `/dashboard` | `dashboardPage` | `Dashboard.vue` | 运营概览 | W1 |
| `/users` | `usersPage` | `Users.vue`（旧薄壳） | 用户管理 | W2 |
| `/bans` | `bansPage` | `Bans.vue`（旧薄壳） | 封禁管理 | W3 |
| `/content` | `contentPage` | `Content.vue`（旧薄壳） | 内容审核 | W4 |
| `/shared-plans` | `sharedPlansPage` | `SharedPlans.vue` | 分享方案 | W10 |
| `/chat` | `chatPage` | `Chat.vue` | 群聊管理 | W5 |
| `/airports` | `airportsPage` | `Airports.vue` | 机场管理 | W6 |
| `/airport-reviews` | `airportReviewsPage` | `AirportReviews.vue`（旧薄壳） | 机场评价 | W7 |
| `/recommendations` | `recommendationsPage` | `Recommendations.vue` | 推荐目录与申请 | W8 |
| `/fixes` | `fixesPage` | `Fixes.vue` | 社区修正审核 | W9 |
| `/sponsors` | `sponsorsPage` | `Sponsors.vue`（旧薄壳） | 赞助审核 | W11 |
| `/points` | `pointsPage` | `Points.vue` | 积分与兑换 | W12 |
| `/hyperos` | `hyperosPage` | `HyperOS.vue` | HyperOS 管理 | W13 |
| `/diagnostics` | `diagnosticsPage` | `Diagnostics.vue` | 诊断工作台 | W14 |
| `/audit` | `auditPage` | `Audit.vue` | 审计日志 | W17 |
| `/system` | `systemPage` | `System.vue` | 系统配置 | W15 |
| `/access` | `accessPage` | `Access.vue` | 管理员权限 | W16 |
| `/tools` | `toolsPage` | `Tools.vue` | 导出与运营工具 | W18 |
| `/overview` | `overviewPage` | `Overview.vue`（旧） | 旧版数据概览 | W1/旧版 |

- 默认入口已从 `/overview` 改为 `/dashboard`；`/overview` 保留为旧版数据概览。
- 兜底路由 `/:pathMatch(.*)*` 重定向 `/dashboard`。
- 4.1 的 9 组菜单是信息架构建议；当前 `staticRouter.ts` 仍是**扁平路由**，菜单分组需 W19 决定是否改嵌套或独立菜单树。
- 旧薄壳（`Users.vue`/`Bans.vue`/`Content.vue`/`AirportReviews.vue`/`Sponsors.vue`）仍指向 `AdminView.vue`；新页面（`Access.vue`、`Tools.vue` 等）已独立。`AdminsView.vue` 未生成，当前 `/access` 使用 `Access.vue`。

### 4.3 路由/菜单实现注意

- 当前是扁平子路由；`AdminView.vue` 用 `mode` 渲染多个域。新页面独立后，`AdminView.vue` 只保留兼容薄壳，由 lead 决定何时下线。
- 侧栏菜单过滤只过滤顶层、`useLayoutTabs` 只遍历顶层 affix、`SearchMenu` 递归规则不一致的问题见 `session-tasks/lead-UniCanta后台W0盘点与分工.md:106-112`；W19 统一决定“扁平路由 + 独立菜单树”或“嵌套路由 + pass-through”，域 owner 不并行改 `staticRouter.ts`。
- 所有菜单必须有图标、对应页面与 route；没有数据契约的 `/system/config` 不挂菜单。

---

## 5. 文件所有权与并行分工

### 5.1 lead 独占的高冲突文件

| 文件 | 现状/风险 | 归属 |
|---|---|---|
| `edge/src/admin-console.js` | 旧 21 action + 鉴权 + 限速 + 审计 + facade；当前已 import 不存在的模块 | lead 独占 |
| `edge/src/admin-core.js` | 角色/分页/审计/动作白名单；所有域共用 | lead 独占 |
| `edge/src/admin-console.test.js` | 迁移加载器只覆盖 `<=0069`、`0100–0105`、`0110`；漏 `0070–0099`、`0106+` | lead 独占 |
| `edge-pages/admin-app/src/api/admin.ts` | axios client、拦截器、旧类型/方法集中 | lead 独占 |
| `edge-pages/admin-app/src/routers/modules/staticRouter.ts` | 所有路由/菜单集中 | lead 独占 |
| `edge-pages/admin-app/src/views/admin/AdminView.vue` | 旧多模式页面 | lead 独占 |
| `edge/migrations/0110_admin_management.sql` | 本波全部辅助表/索引集中；已被当前工作区引用 | lead 独占 |
| `edge/src/admin-modules/index.js` | 新模块注册表（当前缺失） | lead 维护/合并；各域只提交自己的模块文件 |

### 5.2 W0–W19 文件所有权与依赖

> 后端模块路径为计划路径 `edge/src/admin-modules/<domain>.js`；前端 API 路径为计划路径 `edge-pages/admin-app/src/api/admin/<domain>.ts`；前端页面路径为 `edge-pages/admin-app/src/views/admin/<Page>.vue`。各域只改自己列出的文件；共享文件只由 lead 修改。

| W | 后端模块（独占） | 前端页面/API（独占） | 依赖 | 合并顺序 |
|---|---|---|---|---|
| W0 | 无（仅文档 `docs/admin-full-management-w0.md`） | 无 | — | 0 |
| W1 | `dashboard.js`（已存在，未提交） | `Dashboard.vue`（已存在，未提交）、`api/admin/dashboard.ts`（计划） | W0、各域读 API | 6 |
| W2 | `users.js`（已存在，未提交；含 `users-v2`/`user-detail-v2`/`user-note-save`） | `UsersView.vue`（计划）、`api/admin/users.ts`（计划） | W0、W16、W17 | 3 |
| W3 | `users.js`（已存在，未提交；含 `bans-v2`/`ban-v2`/`unban-v2`） | `BansView.vue`（计划）、`api/admin/bans.ts`（计划） | W0、W16、W17 | 3 |
| W4 | `content.js`（已存在，未提交；含 `content-list`/`detail`/`context`） | `ContentView.vue`（计划）、`api/admin/content.ts`（计划） | W0、W17、W19 | 3 |
| W5 | `chat.js`（已存在，未提交） | `Chat.vue`（已存在，未提交）、`api/admin/chat.ts`（计划） | W0、聊天数据源核对、W16、W17 | 5 |
| W6 | `airports.js`（已存在，未提交） | `Airports.vue`（现有扩展）、`api/admin/airports.ts`（计划） | W0、目录权威决策、W17 | 3 |
| W7 | `airport-reviews.js`（已存在，未提交） | `AirportReviewsView.vue`（计划）、`api/admin/airport-reviews.ts`（计划） | W0、W6、W17 | 4 |
| W8 | `recommend.js`（已存在，未提交） | `Recommendations.vue`（已存在，未提交）、`api/admin/recommended.ts`（计划） | W0、W17、W19 | 5 |
| W9 | `fixes.js`（已存在，未提交） | `Fixes.vue`（已存在，未提交）、`api/admin/fixes.ts`（计划） | W0、W17 | 5 |
| W10 | `content.js`（已存在，未提交；含 `shared-plan-*`） | `SharedPlans.vue`（已存在，未提交）、`api/admin/shared-plans.ts`（计划） | W0、W4、W17 | 5 |
| W11 | `sponsors.js`（已存在，未提交） | `Sponsors.vue`（旧页面）、`SponsorEntriesView.vue`（计划）、`api/admin/sponsors.ts`（计划） | W0、W17 | 3 |
| W12 | `points.js`（已存在，未提交） | `Points.vue`（已存在，未提交）、`api/admin/points.ts`（计划） | W0、数据域核对、W16、W17 | 5 |
| W13 | `hyperos.js`（已存在，未提交） | `HyperOS.vue`（已存在，未提交）、`api/admin/hyperos.ts`（计划） | W0、W17 | 3 |
| W14 | `diagnostics.js`（已存在，未提交） | `Diagnostics.vue`（已存在，未提交）、`api/admin/diagnostics.ts`（计划） | W0、W16、W17 | 3 |
| W15 | `config.js`（已存在，未提交） | `System.vue`（已存在，未提交，含配置/发布信息）、`api/admin/system-config.ts`（计划） | W0、配置消费契约、W16、W17 | 7 |
| W16 | `access.js`（已存在，未提交） | `Access.vue`（已存在，未提交）、`api/admin/access.ts`（计划）；登录页/认证 store 由 W16 负责 | W0 | 1 |
| W17 | `audit.js`（已存在，未提交） | `Audit.vue`（已存在，未提交）、`api/admin/audit.ts`（计划） | W0、W16 | 2 |
| W18 | `tools.js`（缺失） | `Tools.vue`（已存在，未提交）、`api/admin/tools.ts`（计划） | 各域 API、W16、W17 | 6 |
| W19 | 无后端模块 | `AdminWorkbench.vue`（已存在，未提交）；其余共享表格/筛选/分页/空态/错误态组件、菜单/路由建议、`api/admin/client.ts`（计划） | W0、所有页面 | 8 |

### 5.3 模块拆分建议

- `edge/src/admin-modules/index.js`：聚合导出 `adminModules` Map；由 lead 维护，合并各域模块时只改这一处。
- `edge/src/admin-modules/shared.js`：如需域内共享 helper，仅放无状态纯函数；通用 helper 已在 `admin-core.js`，避免重复。
- 前端 `edge-pages/admin-app/src/api/admin/client.ts`：axios 实例、token header、401 跳登录、错误拦截；`api/admin.ts` 保留旧导出兼容。
- 前端共享组件（W19）：`AdminWorkbench.vue` 已出现（未提交，通用列表/分页/筛选/详情/动作执行）；`AdminTable.vue`、`AdminToolbar.vue`、`AdminPagination.vue`、`AdminConfirm.vue`、`AdminEmpty.vue`、`AdminError.vue` 仍为计划；各域页面只组合，不各自复制。

### 5.4 并行波次与合并顺序

1. **波次 0（当前）**：W0 文档；lead 补齐 `admin-modules/index.js`（或回退 import），确保旧 21 action 回归通过。
2. **波次 1（基础）**：W16 管理员角色/凭据 → W17 审计查询/事件统一。两者合并后再合并依赖角色/审计的域。
3. **波次 2（只读 + 低风险写）**：W2、W3、W4、W6、W7、W11、W13、W14 可并行；各域只写自己的模块/页面/API 文件。
4. **波次 3（数据域扩展）**：W5、W8、W9、W10、W12；W1 初版。
5. **波次 4**：W18 导出/批处理/质量工具；W1 最终版。
6. **波次 5**：W15 仅在配置消费契约拍板后；W19 统一菜单/路由/共享组件/最终验收。
7. **最终合并**：lead 统一改 `admin-console.js`、`admin-core.js`、`admin.ts`、`staticRouter.ts`、`AdminView.vue`、`0110`，并跑相关测试。

---

## 6. W1–W19 逐项结论表

| W | 状态 | 数据依据 | 缺口 | 验收要点 |
|---|---|---|---|---|
| W1 运营仪表盘 | 本次已实现（后端模块） | `dashboard.js`、`Dashboard.vue`、`api/admin.ts` 的 `DashboardData` 已存在（未提交）；`stats` 16 张表 | 模块未注册（`index.js` 缺失）；前端路由未挂；旧 `stats` 每表 `LIMIT 10000`；趋势/待办口径需验收 | 标注统计上限与生成时间；`null`/0/未加载分开；卡片可跳转；不把截断 count 当精确总数；`dashboard` 返回结构与 `DashboardData` 对齐 |
| W2 用户/身份 | 本次已实现（后端模块） | `users.js`（`users-v2`/`user-detail-v2`/`user-note-save`）、`identity_*`、`admin_user_notes`；旧 `users`/`user-detail` | 前端 `UsersView.vue` 与路由缺失；模块未注册；无分页 UI/组合筛选/排序；详情聚合与内容/评价关联需验收 | 列表可翻页、条件变化重置页码；详情 ID 直达；凭据只展示前缀；资料修改有校验/审计；空态/不存在态清楚 |
| W3 封禁/安全 | 本次已实现（后端模块） | `users.js`（`bans-v2`/`ban-v2`/`unban-v2`）、`identity_ban`、`identity_ban_fingerprint`；旧 `bans/ban/unban` | 前端 `BansView.vue` 与路由缺失；模块未注册；指纹单独新增/原因修改/历史需验收；无 IP 黑名单（不适用） | 用户/设备/token 三路径封禁解封测试；不返回明文 token/device_key；解封幂等；审计记录对象类别/理由 |
| W4 社区内容 | 本次已实现（后端模块） | `content.js`（`content-list`/`detail`/`context`）、`comments`、`community_posts`、`post_comments`、`plans`、`shared_plan_comments` + snapshot/overlay；旧 `content/content-moderate` | 前端 `ContentView.vue` 与路由缺失；模块未注册；筛选/分页/详情/批量/举报队列需验收；`comments` 含机场评论 | 本地与 shadow 来源都正确；隐藏/恢复对用户端生效；机场评论排除/跳转 W7；每个 domain 有测试 |
| W5 群聊/消息 | 本次已实现（后端模块） | `chat.js`（群组/成员/消息/群更新/成员移除恢复）、`conversations`（dm/group）、`conversation_members`、`messages`、`message_hidden`、`admin_chat_member_removals`；`Chat.vue` | 模块未注册；前端路由未挂；线上 `CHAT_ENABLED`/部署状态未核实；群创建保持禁用；消息正文检索/最小暴露需验收 | 私聊/群聊区分；`removed` 全局撤回与 `message_hidden` 私有掩码不混用；成员移除/恢复/群更新有确认/审计；线上状态记录 |
| W6 机场目录 | 本次已实现（后端模块） | `airports.js`（`airports-v2`/`airport-detail`/`airport-comments-v2`/`airport-comment-detail`）、`Airports.vue`、旧 `airport-save/copy/order/approve/votes-set`、`catalog.json` | 模块未注册；`airport-soft-delete`/`airport-restore` 未实现；D1 与 catalog 邀请链接权威冲突；排序被 `agrees DESC` 优先；无邀请链接审核约束只在 0105/前端 | 排序语义明确；修改邀请链接后后台/客户端一致；无邀请链接规则服务端生效或明确覆盖；软删除不丢评价/投票/收藏；分页/筛选真实作用于服务端 |
| W7 机场评价 | 本次已实现（后端模块） | `airport-reviews.js`（`airport-comment-visibility-v2`/`airport-comment-history`）、`AirportReviews.vue`（旧薄壳）、`comments(kind=airport)`、`airport_comment_hidden_overlay`、`airport_ratings` | 模块未注册；`airport-review-airports-v2` 未实现；前端新页面/类别筛选/分页/详情未落地；与 W4 边界未落地 | 仅作者可见端到端成立；恢复后公开；类别筛选含停用/目录缺失机场；100 条以上可翻页；状态文案区分公开/仅作者/隐藏/软删 |
| W8 推荐目录/申请 | 本次已实现（后端模块） | `recommend.js`、`Recommendations.vue`、`recommended_apps_catalog`、`recommend_suggestions/votes/snapshot`、`admin_recommend_reviews` | 模块未注册；前端路由未挂；payload schema/版本并发与外部 workflow 同步需端到端验证 | 目录编辑后客户端在线/离线读一致；提议审核/驳回/合并状态流完整；别名/搜索词/URL/图标校验；审计保留来源/理由 |
| W9 修正/投票 | 本次已实现（后端模块） | `fixes.js`、`Fixes.vue`、`description_fixes`、`level_fixes/ballots`、`package_additions` + snapshot/visible、`admin_fix_reviews` | 模块未注册；前端路由未挂；`unknown` 展示与审核后用户端刷新需验收 | 每类修正沿现有状态机读写；保持结算规则/投票明细；`unknown` 不进分母；审核后用户端当前值/历史正确 |
| W10 分享方案 | 本次已实现（后端模块） | `content.js`（`shared-plans*`）、`SharedPlans.vue`、`shared_plans`、`shared_plan_votes`、`shared_plan_comments`、`admin_shared_plan_moderation`；读侧隐藏过滤已加（未提交） | 模块未注册；前端路由未挂；分享方案列表/详情/下架/评论完整管理需验收 | 列表/详情/评论与客户端一致；隐藏/恢复不串改票数；私有收藏不泄露；作者/管理员可见性符合规则 |
| W11 赞助 | 本次已实现（后端模块） | `sponsors.js`、`sponsor_claims`、`sponsor_entries`、snapshot/overlay、`admin_sponsor_claim_events`；旧 `Sponsors.vue` | 模块未注册；前端新榜单页/路由缺失；`reviewer` 旧路径仍固定 `admin`；支付信息脱敏与历史展示需验收 | 重复核对不重复创建 entry；并发返回 409；上榜/更正/撤销可追踪；测试样本不误计；支付信息脱敏 |
| W12 积分/兑换 | 本次已实现（后端模块） | `points.js`、`Points.vue`、`points_ledger/checkins`、`point_offers/codes/orders`、`admin_point_code_voids`、`admin_idempotency`；读侧作废码过滤已加（未提交） | 模块未注册；前端路由未挂；管理员调账幂等/码池明文策略需端到端验收 | 余额 `sum(delta)` 可解释；调账原子/幂等/限额/审计；作废码不可兑换且库存同步；明文 code 不进列表/日志/导出 |
| W13 HyperOS | 本次已实现（后端模块） | `hyperos.js`、`HyperOS.vue`、`hyperos_releases/devices/metadata`、`hyperos_reviews`、`hyperos_subscriptions/topics`、`admin_hyperos_review_moderation`；读侧隐藏过滤已加（未提交） | 模块未注册；前端路由未挂；通知发送入口缺失；订阅邮箱需脱敏 | 管理变更后目录 API/客户端一致；评价隐藏/恢复可追溯；订阅偏好/通知有数据边界；无内容话题表不造专题页 |
| W14 诊断/遥测 | 本次已实现（后端模块） | `diagnostics.js`、`Diagnostics.vue`、`update_reports`、`crash_reports`、`tweak_reports`、`operation_failures`、`telemetry_*`、`battery_reports`、`admin_diagnostic_notes` | 模块未注册；前端路由未挂；聚类/导出/脱敏策略需验收 | 按版本/机型/系统/阶段/结果筛选；原始堆栈/设备标识最小暴露；状态/备注变更审计；空数据与接口故障分开 |
| W15 系统配置/发布 | 待数据设计 | `config.js`、`System.vue`、`admin_system_configs/versions`、`release-info`；发布 JSON 由 `pages.yml` 生成 | 管理端已有读写，但配置表未被客户端消费；无配置 schema/消费方契约；模块未注册；前端路由未挂 | 配置 UI 与 App/下载站真实消费源一致；无消费源不挂菜单；不读写 secrets；发布信息只读 |
| W16 管理员凭据/角色 | 本次已实现（后端模块） | `access.js`、`Access.vue`、`admin_credential`、`admin_credential_roles`、`admin-core.js` 角色判定；现有 `check` | 模块未注册；无会话过期；角色缺失回退 `superadmin`；`Access.vue` 权限/安全审计需验收 | 每个受保护 API 服务端角色校验；无 token/吊销/无权限测试完整；token 只在创建时产生且不保存/回显；`admin-me` 返回角色 |
| W17 审计日志 | 本次已实现（后端模块） | `audit.js`、`Audit.vue`、`admin_audit_log`、`admin_audit_events`、`admin-core.auditEvent` | 模块未注册；前端路由未挂；旧动作 actor 固定 `admin`、role 空；`ban/unban` 未写事件；审计失败 best-effort | 关键写动作都有事件；按操作人/动作/域/目标/时间查询分页；记录不含 token/指纹全值/兑换码；旧记录显示 legacy admin |
| W18 导出/批处理 | 缺失待实现 | `Tools.vue`（已存在，未提交）；`admin-core.js:102-112` 已有 CSV 转义 helper；各域列表 API | 后端 `tools.js` 缺失，`tools-export`/`tools-batch-preview`/`tools-batch`/`tools-quality`/`tools-quality-fix` 未实现；导出权限/脱敏/行数限制/审计未落地 | 导出按筛选结果准确；CSV 公式注入处理；敏感列默认排除；批量逐项结果；质量检查默认只读 |
| W19 全局 UX/导航 | 部分具备 | 现有 KOI/V2 风格、7 个路由、`AdminView` 多模式；`AdminWorkbench.vue`（未提交）；`utils/index.ts`、`useLayoutTabs.ts`、`SearchMenu.vue` | `AdminWorkbench.vue` 之外共享组件仍缺失；菜单递归过滤不一致；无前端测试；窄屏未验收；新路由未追加 | 所有路由直达/刷新/后退正常；无孤儿菜单/空页；桌面/窄屏验收；键盘/焦点/可读标签；Tab/筛选状态保留 |

### 6.1 不适用：UniCanta 无该业务域

- Tubu 的路线图、搭子、拼车、司机、住宿、商业领队、徒币、徒步考试：UniCanta 无对应表/API/客户端页面，统一标“不适用：UniCanta 无该业务域”，不建占位菜单。
- IP 黑名单：全仓 `edge/src/*.js`、`edge/migrations/*.sql` 未发现 `ip_black`/`ip_ban`/`blacklist`/黑名单表或运行时读取；现有 `write_throttle` 只按 IP 摘要做限速，不是黑名单。结论：**不造 IP 黑名单页面**。证据：`admin-console.js:505-517`、`0021_ban_fingerprint.sql:29-44`。
- 独立用户反馈表：`edge/migrations/*.sql` 未发现 feedback 表；Bug 反馈走聊天群（`conversations.id=18`，见仓库 AGENTS.md 第 13 节）。W14 只做诊断/遥测，不建空反馈页。
- 菜单管理：当前菜单是静态路由，无动态菜单表需求；不照搬 Tubu 菜单管理。
- 小程序配置：UniCanta 无该对象；W15 只按真实配置源设计。

---

## 7. 风险与未完成项

> 每条按“当前数据 → 目标契约 → 兼容/迁移 → 回滚 → 验收”给出。

### R1 当前工作区 `admin-modules/index.js` 缺失导致管理入口加载失败

- 当前数据：`edge/src/admin-console.js:27` 已 `import { adminModules } from "./admin-modules/index.js"`；`edge/src/admin-modules/` 已有 `access.js`、`airports.js`、`airport-reviews.js`、`audit.js`、`chat.js`、`config.js`、`content.js`、`dashboard.js`、`diagnostics.js`、`fixes.js`、`hyperos.js`、`points.js`、`recommend.js`、`sponsors.js`、`users.js` 15 个文件，但 `index.js` 尚未生成。
- 目标契约：`admin-modules/index.js` 导出 `adminModules` Map，注册各域 action；未实现动作保持 404；旧 21 action 回归通过。
- 兼容/迁移：lead 创建 `index.js`，从 15 个模块导入 `actions` 并合并；后续域模块按同样方式追加；或临时撤回该 import。无 D1 迁移。
- 回滚：恢复 `admin-console.js` 旧版本，移除新 import 与角色分支。
- 验收：`admin-console.test.js` 旧 21 action 全绿；加载入口无模块解析错误；新动作在模块注册后才可见。

### R2 机场目录 D1 与 `site/airports/catalog.json` 邀请链接权威冲突

- 当前数据：D1 `airport_entries.url`（后台编辑写入）与 `site/airports/catalog.json` 的 `signupUrl` 双源；后台列表优先 catalog（`Airports.vue:207-214`），编辑保存又写 D1（`admin-console.js:926-957`）；`0104` 只做一次性修正。
- 目标契约：定义唯一权威源与冲突优先级；后台修改持久化到权威源，并由同步流程投影到另一侧；客户端读取顺序明确；冲突/缺项有提示。
- 兼容/迁移：保留 `0104` 数据；新增 `signup_url` 来源标记/同步字段（如需）；catalog 同步 workflow 读 D1 或后台只读 catalog，二者选一；不覆盖已有 D1 邀请链接。
- 回滚：保留 `airport_entries` 修改前快照/备份；回滚 workflow 到旧同步逻辑；0104 不删除。
- 验收：修改邀请链接后后台列表与客户端详情在约定缓存刷新内一致；目录缺项/同名冲突/原 URL fallback 有测试；后台保存不互相覆盖。

### R3 软删除策略未统一

- 当前数据：机场无软删除；分享方案用 `admin_shared_plan_moderation`；分享评论用 `hidden` 列；内容用 `content_deletions`/overlay；HyperOS 评价用 `admin_hyperos_review_moderation`；聊天消息用 `removed`。
- 目标契约：每个域明确“隐藏/软删/物理删”的语义、可恢复性、客户端读侧过滤、计数影响与审计；默认不物理删除真实条目。
- 兼容/迁移：复用 0110 辅助表与现有 overlay；新增域模块写动作；读侧过滤（当前工作区已加三处，未提交）需与模块同批合并。
- 回滚：删除对应 overlay/辅助表行即可恢复；保留原始业务行。
- 验收：隐藏后用户端不可见、恢复后可见；计数正确；不丢评价/投票/收藏关系；审计含前后状态。

### R4 配置表未被客户端消费

- 当前数据：`admin_system_configs`/`admin_system_config_versions` 由 0110 新建；`edge/src` 无读取方；客户端/下载页读静态 JSON 与 GitHub Releases。
- 目标契约：先定义配置 key/schema/版本/发布/回滚/消费方；无消费方前不挂 `/system/config` 菜单，只读 `release-info` 可先做。
- 兼容/迁移：新增配置保持现有静态发布链路；需要消费时由客户端版本协商；配置值不含密钥。
- 回滚：配置发布保留版本表；回滚到上一版本；未消费前可移除菜单。
- 验收：配置 UI 修改能在真实消费方读到；版本/回滚有审计；无消费源的项明确标“待数据设计”。

### R5 HyperOS 评价隐藏读侧已接入，后台写入口已实现但未注册

- 当前数据：`edge/src/hyperos-reviews.js:30-38` 已过滤 `admin_hyperos_review_moderation.hidden=1`（未提交）；`0110` 建表；`admin-modules/hyperos.js` 已实现 `hyperos-review-moderate`，但 `admin-modules/index.js` 缺失，动作未注册。
- 目标契约：后台 `hyperos-review-moderate` 写 `admin_hyperos_review_moderation`，带 reason/actor/role/审计；列表/详情/恢复一致；用户端读侧过滤生效。
- 兼容/迁移：0110 幂等建表；旧评价默认不隐藏；补 `index.js` 注册后合并读侧过滤与迁移。
- 回滚：删除对应 moderation 行；回滚读侧 SQL。
- 验收：隐藏后 GET `/api/v1/hyperos-reviews` 不返回；恢复后返回；审计记录；计数/通知不受影响。

### R6 分享方案隐藏读侧已接入，后台写入口已实现但未注册

- 当前数据：`edge/src/shared-plan-write.js:174-178` 已过滤 `admin_shared_plan_moderation.hidden=1`（未提交）；`0110` 建表；`admin-modules/content.js` 已实现 `shared-plan-moderate`/`shared-plan-comment-moderate`，但 `admin-modules/index.js` 缺失，动作未注册。
- 目标契约：后台 `shared-plan-moderate` 写表；列表/详情/评论/投票计数尊重隐藏；恢复可逆；审计。
- 兼容/迁移：0110 幂等；旧方案默认公开；补 `index.js` 注册后合并读侧过滤与写模块。
- 回滚：删除 moderation 行；回滚 SQL。
- 验收：隐藏后用户端列表/详情不返回；恢复后返回；票数/评论不串改；审计含理由。

### R7 积分作废码过滤已接入，后台作废入口已实现但未注册

- 当前数据：`edge/src/points-write.js:185-245` 已在库存同步、`has_pool`、领码 SQL 排除 `admin_point_code_voids`（未提交）；`0110` 建表；`edge/src/admin-modules/points.js` 已实现 `points-codes-void`，但 `admin-modules/index.js` 缺失，动作未注册。
- 目标契约：后台 `points-codes-void` 写作废记录；库存/可兑性/领码一致；已领取的码不受影响；审计；列表不返回明文码。
- 兼容/迁移：0110 幂等；作废表只追加；先补 `index.js` 注册，再合并读侧过滤与写模块。
- 回滚：删除作废记录（需确认该码未发放）；回滚 SQL。
- 验收：作废码不可再兑换；库存减少；已有订单/已领取码不受影响；审计不含 code 明文。

### R8 统计上限与精度

- 当前数据：`stats` 每表 `SELECT count(*) FROM (SELECT 1 FROM table LIMIT 10000)`，只覆盖 16 张表；`generated_at` 有；无趋势。
- 目标契约：`dashboard` 明确每个指标的 cap/口径/更新时间；大表 count 可返回 `null` 或估算；缺失表不显示假 0。
- 兼容/迁移：保留旧 `stats`；新 `dashboard` 独立 action；必要时为计数加索引/汇总表。
- 回滚：新 action 可下线，旧 `stats` 继续。
- 验收：截断值标注；`null`/0/未加载三态；卡片跳转；统计口径可复算。

### R9 审计一致性与旧记录

- 当前数据：旧 `audit()` 写 `admin_audit_log` + `admin_audit_events`（actor `admin`、role 空）；`banUser`/`unban` 只写旧表；审计失败被吞；旧表无 actor/result。
- 目标契约：所有写动作统一 `auditEvent`，带 actor/role/result/before/after/reason；批量逐项；旧记录展示 legacy admin；审计失败策略明确（告警/补偿/响应标记）。
- 兼容/迁移：0110 已建事件表；旧表保留；旧记录按 `created_at` 回填 actor=`legacy admin`（可选）。
- 回滚：事件表可停写，旧表保留；不影响业务数据。
- 验收：关键写动作逐个验证有事件；`ban/unban` 也写事件；审计无敏感值；查询分页稳定。

### R10 角色回退与凭据管理缺失

- 当前数据：`admin_credential` 只有摘要/标签/吊销时间；`admin_credential_roles` 0110 新建；`roleForHash()` 表/行缺失返回 `superadmin`；无会话过期；无凭据管理 UI/API。
- 目标契约：W16 提供凭据标签/创建/吊销/角色设置；角色表初始化后角色查询失败 fail-closed；`admin-me` 返回角色；每个写 action 服务端校验。
- 兼容/迁移：现有环境摘要 token 兼容为 `superadmin`；按摘要写入角色行；逐步收紧。
- 回滚：保留旧 `admin_credential` 路径；角色表可停用，回退到兼容模式。
- 验收：无 token/吊销/过期/无权限测试完整；token 不落库/不回显；角色变更审计。

### R11 聊天语义与线上切流未确认

- 当前数据：`0089_chat.sql` 建 D1 聊天表；`chat-route.js`/`chat-group.js` 实现 `/api/v1/chat`；`chat-read.js` 过滤 `removed=0` 与 `message_hidden`；`group_create` 明确禁用（`chat-group.js:154-158`）；线上 `CHAT_ENABLED`/Pages/Worker 部署状态未核实。
- 目标契约：W5 先核实线上切流与数据量；后台群列表/详情/成员/公告/邀请/消息上下文；`removed` 全局撤回与 `message_hidden` 私有掩码分别处理；成员移除/恢复写 0110 快照表；所有写动作审计。
- 兼容/迁移：保持客户端 `removed` 语义；成员移除先写快照表，恢复按快照回填；群创建保持禁用。
- 回滚：移除后台写模块，保留现有只读/消息 `removed` 切换；恢复成员按快照表。
- 验收：私聊/群聊严格区分；消息动作保持会话/成员/未读/图片；成员移除/恢复/群更新有确认/审计；线上部署状态记录。

### R12 测试迁移加载器覆盖不足

- 当前数据：`edge/src/admin-console.test.js:23-28` 只加载 `<=0069`、`0100–0105`、`0110`；漏 `0070–0099`、`0106+`。
- 目标契约：测试加载全部迁移或按域显式清单；0110 与各域迁移参与测试；CI 幂等重放通过。
- 兼容/迁移：lead 改加载器；域测试按需加载自己的迁移；不删除旧测试。
- 回滚：恢复显式清单。
- 验收：`admin-console.test.js` 能创建 0089/0091/0110 等表；新增域测试在干净 SQLite 上通过。

### R13 管理员调账幂等索引的 ref 语义

- 当前数据：`0110_admin_management.sql:127-128` 建 `UNIQUE INDEX points_ledger_admin_ref_idx ON points_ledger(ref) WHERE reason='admin_adjust'`；`points_ledger.ref` 默认空串；管理员调账模块未实现。
- 目标契约：每次调账使用唯一 `ref`（如 `admin:<request_id>`），重复请求返回同一结果；空 ref 不插入；`admin_idempotency` 记录请求结果。
- 兼容/迁移：0110 幂等；域模块生成 request_id；必要时在写前校验。
- 回滚：删除唯一索引需新迁移（避免直接改 0110）；保留账本行。
- 验收：重复提交不重复扣/加；并发唯一冲突返回 409 或幂等结果；审计含原因/前后余额。

### R14 订阅邮箱与诊断原文的敏感数据

- 当前数据：`hyperos_subscriptions.email`、`codenames`、`notified`；`hyperos_subscription_topics` 偏好；`crash_reports.stack`、`tweak_reports.diagnostics/output`、`operation_failures.message/reason`、`battery_reports.user_id/nickname`。
- 目标契约：后台列表默认脱敏邮箱/设备标识/堆栈摘要；详情按角色最小暴露；导出默认排除敏感列；访问写审计。
- 兼容/迁移：保持原始上报表；只在管理读接口做投影/掩码；通知发送需预览/受众确认。
- 回滚：关闭对应详情/导出入口；原始数据保留。
- 验收：列表/详情/导出无完整邮箱/堆栈原文；角色无权时 403；审计记录敏感读取。

### R15 菜单/路由递归与共享组件缺失

- 当前数据：`staticRouter.ts` 扁平 7 路由；`utils/index.ts:175-185` 只过滤顶层；`useLayoutTabs.ts:48-61` 只遍历顶层 affix；`SearchMenu.vue:107` 递归规则不一致；无共享表格/分页组件。
- 目标契约：W19 统一菜单树/路由策略；共享组件覆盖列表工具栏/分页/空态/错误态/确认框；所有新路由有图标/页面。
- 兼容/迁移：保留旧 7 路由；新路由追加；`AdminView.vue` 兼容薄壳保留到页面迁移完成。
- 回滚：路由改动集中在 lead，可回退 `staticRouter.ts`。
- 验收：路由直达/刷新/后退正常；无孤儿菜单；窄屏/键盘/读屏验收。

---

## 8. 未确认项

1. 线上 D1 是否已应用 `0110_admin_management.sql` 及 0070–0109 迁移；本文只核对了仓库迁移文件。
2. 线上 `CHAT_ENABLED`、Pages Functions 与 Worker 的实际部署/切流状态；旧 `edge/COVERAGE.md`/`edge/ADMIN.md` 与当前代码冲突，未作为结论依据。
3. `edge/src/admin-modules/` 当前已有 15 个模块（`access.js`、`airports.js`、`airport-reviews.js`、`audit.js`、`chat.js`、`config.js`、`content.js`、`dashboard.js`、`diagnostics.js`、`fixes.js`、`hyperos.js`、`points.js`、`recommend.js`、`sponsors.js`、`users.js`），`index.js` 缺失；其余域模块（工具）尚未生成。模块归属与最终合并以 lead 为准。
4. `admin-core.js` 中计划动作是否全部保留；本文按当前白名单记录，最终以 lead 合并为准。
5. `backend_watchdog_state`（0105）的实际读取方与用途。
6. `site/latest.json`、`site/development.json` 的线上当前内容；仓库内无文件，只有 `pages.yml` 生成逻辑。
7. 线上各表实际行数、统计截断影响、索引/查询性能；未查询线上 D1。
8. `admin_credential_roles` 是否已有线上数据；角色回退 `superadmin` 是否已被使用。

---

## 9. W0 验收清单

- [x] 已盘点 7 个菜单/路由、21 个旧 action、现有页面与 API 对照。
- [x] 已按业务域列出 D1 表/快照、权威写入、读接口、后台现状、客户端消费、敏感字段与 W 编号。
- [x] 已明确已有能力不重做项与本次扩展新增动作（15 个模块已实现，其余标注计划）。
- [x] 已给出统一 API 契约：POST/action、token、角色、分页、筛选、排序、错误、审计、限速、fail-closed、旧接口兼容。
- [x] 已给出 9 组菜单/路由蓝图与 `staticRouter.ts` 映射。
- [x] 已给出 W0–W19 文件所有权、依赖与合并顺序，高冲突文件归 lead。
- [x] 已给出 W1–W19 状态/数据依据/缺口/验收要点。
- [x] 已标注不适用域（IP 黑名单、独立反馈表、Tubu 业务）与未确认项。
- [x] 已列出真实缺口与“当前数据 → 目标契约 → 兼容/迁移 → 回滚 → 验收”建议。

W0 文档状态：**已完成并由 lead 验收**。以下为 2026-12-26 后续实现、线上部署与风险状态的权威更新；与上文“当前工作区/未提交/缺失 index”等初始快照描述冲突时，以本节为准。

## 10. 后续实现与验收更新（2026-12-26）

### 10.1 实现与运行证据

- `edge/src/admin-modules/index.js` 已建立并聚合 16 个域模块；管理入口 `admin-console.js` 注册 93 个模块动作，同时保留旧 action 兼容。服务端角色判定覆盖 read/write 分域。
- 后台菜单/页面已落地，路由包括 `/dashboard`、`/users`、`/bans`、`/content`、`/shared-plans`、`/chat`、`/airports`、`/airport-reviews`、`/recommendations`、`/fixes`、`/sponsors`、`/points`、`/hyperos`、`/diagnostics`、`/audit`、`/system`、`/access`、`/tools`；`/overview` 转向 `/dashboard`，不作为重复菜单项。
- 迁移 `0110_admin_management.sql` 与 `0111_recommended_catalog_versions.sql` 已部署到线上 D1；后者在 run `51819962114` 确认 `applied and recorded`。
- 最终验证：Edge D1 Test `51819962062` success；Pages 部署 `51819962154` success；Development APK `51819962039` success；Push Build `51819962193` success；Edge live smoke `51820010953` success。页面入口 `https://unicanta-edge.pages.dev/admin.html` 返回 200；新管理动作未经凭据返回 401（鉴权正常）。
- 最终相关提交：`5d4471680`、`71f858d20`、`c3f3205c0`、`86bb28fe6`、`f10895b08`、`946e3c2a8`、`3eea9fa23`。

### 10.2 W6 机场链接权威规则

- **权威源**：`airport_entries.url` 的 D1 管理值；`site/airports/catalog.json.signupUrl` 作为缺少 D1 邀请链接时的兼容 fallback，不再无条件覆盖 D1。
- **冲突优先级**：D1 `url` 含邀请特征（`code=` / `aff=` / `invite=` / `invite_code=` / `/i/` / `/r/`）→ D1 优先；否则使用同名 catalog `signupUrl`；仍无 catalog 值才使用 D1 `url`。
- **写入/客户端**：后台编辑继续写 D1；机场后台列表、注册链接筛选、客户端 `AirportDetailScreen` 使用同一优先级。客户端在线读到 D1 邀请链接后即优先显示，catalog 只保留旧数据/离线兼容；没有后台写 Git 仓库 JSON 的能力。
- **回滚/校验**：D1 行保留旧值与 `admin_audit_events` 前后摘要，可通过再次编辑恢复；Kotlin 单测 `AirportSignupPreferenceTest` 覆盖 D1 邀请链接优先、catalog fallback、空值，W6 变更随 CI 编译/测试验证。
- **软删除**：迁移 `0112_airport_admin_archive.sql` 新增 `airport_admin_archive` overlay，`airport_entries_visible` 排除归档条目；后台 `/airports` 提供归档列表、带理由归档与恢复。机场原行、评价、投票、收藏均保留，不做物理删除；恢复只将 overlay 状态置回公开。

### 10.3 W15 配置消费规则

- 真正被客户端在线优先消费的服务端配置源 `recommended_apps_catalog` 现支持保存/删除、追加版本快照、历史分页与回滚；`0111_recommended_catalog_versions.sql` 已部署，版本回滚会生成新版本而不覆盖旧历史。
- 站点 `latest.json` / `development.json` 只读展示，仍由发布工作流生成；后台不触发发布、不写 secrets。
- `admin_system_configs` 是通用新配置契约，尚无客户端消费方。System 页面明确标为“草稿/客户端未消费”，不暴露发布/撤回开关；需后续明确 key/schema/消费方后再挂实际发布能力。

### 10.4 W1–W19 最终状态口径

- W1–W5、W7–W14、W16–W18：代码、自动化测试与部署已通过，状态为**待人工逐页/窄屏验收**。
- W6：邀请链接权威冲突已按 10.2 收敛；0112 overlay 归档/恢复已实现并保留所有关联数据；自动化通过，待人工验收。
- W15：真实消费源 `recommended_apps_catalog` 已有版本历史/回滚（0111）；通用配置草稿未被客户端消费，UI 不提供发布/撤回开关，需后续定义消费契约。
- W19：路由/页面已部署；人工桌面与窄屏走查仍待完成。


