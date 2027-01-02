# 边缘版管理后台（Cloudflare Pages Functions）

管理后台使用 Cloudflare Pages Functions 与 D1（`env.DB`）。

- 控制台：`https://unicanta-edge.pages.dev/admin.html`
- 接口：`POST https://unicanta-edge.pages.dev/api/v1/admin/<action>`
- 实现入口：`src/admin-console.js`；各业务模块注册于 `src/admin-modules/index.js`。
- `site/admin.html` 只负责跳转到 Pages 控制台。

## 管理能力

| 业务 | 入口示例 |
|---|---|
| 登录、用户与封禁 | `check`、`users`、`user-detail`、`bans`、`ban`、`unban` |
| 内容审核 | `content`、`content-moderate`，以及评论举报、Bug 反馈模块 |
| 群与消息 | `chat-groups`、`chat-messages`、`chat-message-moderate`、`chat-member-remove` |
| 机场与赞助 | `airports`、`airport-save`、`sponsor-claims`、`sponsor-claim-review` |
| 其他业务 | 推荐、修正、积分、诊断、配置与审计模块，完整 action 以注册表为准 |

所有 action 只接受 `POST`，请求体为 JSON。角色权限由 `src/admin-core.js` 定义；
写操作通过相应模块记入 `admin_audit_log`。

## 鉴权与凭据

- token 从 `X-Admin-Token` 或 `Authorization: Bearer` 读取；也兼容 JSON 中的
  `p_admin_token` / `token`。
- 服务端以 `SHA-256(token)` 比较候选摘要。摘要来自 Pages secret `ADMIN_TOKEN_SHA256`
  或 D1 `admin_credential.token_sha256` 中未吊销的行；沿用已配置的凭据即可。
- 两处都没有可用摘要时返回 `503 admin_not_configured`，没有默认 token。
- 凭据与摘要均不得写进源码、文档或日志。新增或轮换凭据属于独立的管理操作。
- API 按 IP 摘要限速，登录失败另有限速桶；响应使用 `Cache-Control: no-store`。

## 部署与验证

1. D1 schema 以 `edge/migrations/` 为准，通过 `edge-d1-migrate.yml` 管理迁移。
2. `edge-pages-deploy.yml` 在合并涉及 `edge-pages/**` 或 `edge/src/**` 的改动后部署 Pages，
   部署前验证路由、import 和后台构建。
3. `edge-d1-test.yml` 执行后台与其他 Cloudflare 模块的云端测试。
4. 登录后按角色检查需要的管理页面，写操作同时核对审计记录。构建通过不等于业务操作已验收。

旧数据库的管理员导入脚本与配置步骤已移除；后台运行和部署只依赖 Cloudflare。
