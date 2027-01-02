# Cloudflare 后端

`edge/` 是 UniCanta 的 Cloudflare Worker，`edge-pages/` 为同一套处理函数提供 Pages 文件路由。两者使用同一个 D1 数据库；聊天实时连接绑定 Worker 的 `ChatRoom` Durable Object。当前运行路径不再连接 Supabase，也不需要其访问凭据。

## 运行入口

- `src/index.js`：Worker 的 HTTP 路由与定时任务入口。身份、社区内容、投票、积分、赞助、遥测、更新诊断和管理功能均读写 D1。
- `../edge-pages/functions/api/`：Pages API 包装，复用 `src/` 中的业务处理函数；路由对应关系由 `../edge-pages/check-routes.mjs` 在云端验证。
- `src/chat-route.js`、`src/chat-read.js`、`src/chat-write.js`、`src/chat-room.js`：D1 聊天存储与 Durable Object 实时广播。Worker 和 Pages 的 `CHAT_ENABLED` 控制聊天服务；关闭时明确返回 503。
- Worker 定时任务：过期举报清理、官方群消息维护、HyperOS 目录与订阅通知、号卡监控和收藏通知。快照维护由下面的独立工作流负责。

`EDGE_WRITE_KILL` 可按域暂停写入，例如 `comments,points` 或 `all`；被暂停的写请求返回 `503 write_disabled`。身份与内容的读口继续使用各自的校验和就绪门槛。

## 机场资格与个人邀请

`POST /api/v1/research-access` 及 `/apply` 保持 `{status}` 契约。封禁优先；人工通过、三个不同上海签到日、当前总积分余额至少 30、成功兑换个人邀请码，四项任一满足即为 `approved`。总余额使用 `points_ledger` 所有来源的 `sum(delta)`，包含消费；签到天数读取账本并兼容旧时间戳。自动资格优先于待审或驳回；待审记录自动晋升时同次写入清除应用清单，并复核申请 id、当前 token 归属和封禁状态。写入总闸暂停时只返回计算资格，恢复后再清理待审记录。

未合格账号可主动申请；`/apply` 必须有 `user_email_accounts` 中通过验证码绑定的邮箱，否则返回 `409 verified_email_required`。旧 `user_emails` 通知地址不能代替验证。客户端可使用现有 `GET /api/v1/profile-email` 的 `loginEnabled` 与 `loginEmail` 判定绑定状态。清单仍需明确 `consent:true`，只保留已告知用户的包名与应用名；应用列表最多 5000 条，实际流式请求体最多 1 MiB。

- `POST /api/v1/research-access/invite`，请求 `{}`：返回 `{code,invite_count,reward_points,ambassador_threshold,redeemed,can_invite}`。`reward_points=50`、`ambassador_threshold=5` 由服务端返回。只有当前通过内在资格且未被封禁的账号能幂等生成随机 32 位 base64url 个人码；普通未合格账号仍能读取自己的统计，`code=null`、`can_invite=false`。
- `POST /api/v1/research-access/redeem`，请求 `{code}`：成功返回 `{status:"approved"}`，受邀者无需先合格或申请。邀请码去除首尾空白、区分大小写；拒绝自邀、无效码、当前不合格或被封禁的邀请人。每个账号终生仅绑定一个邀请人：相同码重试幂等，换码返回 `409 already_redeemed`。
- 迁移 `0149_research_referrals.sql` 用唯一受邀账号和单条 INSERT 触发器原子提交绑定、邀请人 `research_invite` 的 +50 总积分流水，以及五位独立受邀者时永久授予 `promotion_ambassador_l1`。任何奖励或称号写入失败都会撤销整次绑定；既有更高称号与媒体推广作品审核规则保持有效。

邀请与兑换请求最多 4 KiB 实际流式字节，三个写动作分别按账号及 IP 限制为每分钟 6 次，并在写入内复核 token 归属与全账号已知凭据封禁。Worker 与 Pages 复用同一处理函数和 `airport` 写入总闸；所有响应禁止缓存。资格判定与机场公开展示开关分别维护，公开展示本身不赋予发码权。

`GET /api/v1/research-access/config` 返回严格布尔 `{restricted}`；缺少或未发布配置时为 `false`，已发布值损坏时返回 503。后台申请页的「限制普通访问」关闭时正常开放，打开时要求上述任一资格，未开通者仍可兑换邀请码或主动申请。system/superadmin 可用 `research-entry-config-save` 保存并发布，其他管理员只读。配置使用 `admin_system_configs` 的 `research_access` 与版本/审计机制，通用发布及历史回滚同样校验值。客户端首次默认关闭，成功联网更新并持久保存；离线保留最近成功值。身份被明确拒绝（401/403）时清除该账号缓存资格，临时网络或服务故障保留已知结果。

迁移 `0150_research_notifications.sql` 在审核更新事务内将结果加入 `research_notification_outbox`；与应用清单删除同成同败。审核响应的 `notification:"queued"` 仅表示已排队。Worker 每五分钟处理最多 20 条，发送前重新确认当前申请及已验证邮箱，失效申请取消；租约防止并发重复领取，失败按 5 分钟递增、最多 60 分钟重试。不复制清单或邮箱进队列，邮件仅含结果与已删除清单提示。使用现有 `FOXMAIL_USER` / `FOXMAIL_AUTH_CODE`，缺少配置时保留队列；发送后进程中断可能导致至少一次投递的重复邮件。

发布必须先应用 0149 / 0150，再更新 Pages 与 Worker。部署 readiness 同时检查迁移记录、表、索引、触发器和所需列可查询，避免新处理器先于 schema 上线。

## D1 快照维护

`.github/workflows/edge-snapshot-refresh.yml` 使用 `scripts/refresh-snapshots.mjs`，与 `src/snapshot-refresh.js`、`src/snapshot-domains.js` 共用维护逻辑。所需凭据仅为 `CLOUDFLARE_D1_TOKEN`（兼容 `CLOUDFLARE_API_TOKEN`）；账户和数据库 ID 可以由对应的 Cloudflare 环境变量覆盖。

18 个公开域采用以下规则：

- 16 个内容域保留 D1 现有行，不覆盖内容、不删除行、不改分页键、不重写行的生成号。新内容由各 D1 写入口直接提供。
- `package_scores` 和 `package_scores_rom` 从 D1 的 `telemetry_events` 聚合，沿用既有历史评分保护：证据数量更少、时间更旧或风险判断更低时保留已导入基线；聚合未覆盖的基线包也保留。
- 所有域先规划，评分写入后回读行数；计数与规划一致才维护 `snapshot_metadata`。`--dry-run` 只规划，`--verify` 只核对行数和清单。
- `SNAPSHOT_REFRESH_FREEZE` 可暂停维护；`SNAPSHOT_REFRESH_ALLOW_EMPTY` 仅用于明确允许清空的评分聚合域。普通内容域始终保留原有行。

旧的远程 SQL 查询、outbox 同步、远端对账、身份镜像、后端看门狗与一次性导入脚本已移除。

## 配置与验证

D1 绑定名为 `DB`，数据库 ID 见 `wrangler.jsonc`；Pages 使用 `../edge-pages/wrangler.toml` 绑定同库与同一聊天 Durable Object。身份 HMAC、内部维护入口、邮件或外部服务所需的密钥在 Cloudflare/GitHub secret 中配置，不写进源码或日志。`IDENTITY_HMAC_SECRET` 用于身份指纹；`SYNC_SECRET` 仅保护仍保留的内部事件及就绪状态接口。

构建、测试和部署全部由 [GitHub Actions](https://github.com/303562915/unicanta/actions) 执行。Worker 与 Pages 的测试和部署流程由 `.github/workflows/` 中相应的 Cloudflare 工作流承担。

## 科研申请独立审核

`https://unicanta-edge.pages.dev/research-review#key=<专用密钥>` 是独立审核入口，打开后无需登录统一后台。链接的持有者只能查看待审核申请、查看单条应用清单以及通过或驳回；完整后台仍使用原有管理员认证。专用链接应按私密审核凭证保管，不放进公开源码、工单或日志。

专用密钥为 32 随机字节的 base64url 编码（无填充，共 43 字符）。仅将其 SHA-256 十六进制摘要配置为 GitHub secret `RESEARCH_REVIEW_KEY_SHA256`，由 Pages 和 Worker 各自的部署工作流同步；不要配置原文密钥。缺失或格式错误时接口拒绝服务。需要更换链接时生成新的随机值，更新摘要并重新部署两个入口；旧链接随之失效，不影响管理员凭据。

页面仅从 URL fragment 读取密钥，保留在内存，通过同源请求头 `X-Research-Review-Key` 发送。以下接口均为 `POST application/json`，响应禁止缓存，拒绝跨源调用：

| 路径 | 请求 | 返回 |
| --- | --- | --- |
| `/api/v1/research-review/list` | `{q?, limit?, offset?}` | `{items, total, limit, offset, has_more}`；列表不含应用清单 |
| `/api/v1/research-review/detail` | `{id}` | `{id, apps: [{name, packageName}]}`；仅限仍待审核的申请 |
| `/api/v1/research-review/review` | `{id, action: "approve"或"reject"}` | `{ok: true, id, status}` |

错误响应为 `{error: <错误码>}`；`401 unauthorized` 表示专用链接无效，`409 application_not_pending` 表示申请已处理或已重新申请，`429 rate_limited` 需稍后重试。审核复用后台的条件更新：只有待审核申请可以处理，状态更新与清除应用清单同时完成；审计仅记录科研审核身份、申请编号及状态，不记录密钥或应用清单。

## 历史兼容

D1 已应用迁移和现存数据中的 `source_system='supabase'`、`supabase:<id>`、旧身份别名等是历史来源或身份键。它们没有网络依赖，继续用于原内容的归属、去重、编辑与删除授权；不能通过替换字符串来移除。管理页面把这类内容显示为“历史导入”。

当前运行入口与维护方式以本文件、`src/index.js` 和现有工作流为准；已应用迁移保留历史来源标记。
