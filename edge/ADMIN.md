# 边缘版管理后台（Cloudflare Pages Functions）

Supabase 数据面 402 后，原 `site/admin.html` 直连的 `admin_*` RPC 全部不可用。边缘版把管理操作
搬到 D1（`env.DB`），控制台页面改由 Cloudflare Pages 同域提供：

- 控制台：`https://unicanta-edge.pages.dev/admin.html`（`/admin` 302 到它）
- 接口：`POST https://unicanta-edge.pages.dev/api/v1/admin/<action>`
- `site/admin.html` 只保留跳转到 Pages 地址，不再包含任何 Supabase 地址 / anon key / RPC。

## 接口映射

| 原 Supabase RPC | 边缘 action | 覆盖情况 |
|---|---|---|
| `admin_check` | `check` | ✅ 验当前 token |
| `admin_users` | `users` | ✅ 名字 / id 搜索；token 明文前缀不可搜（D1 只有 HMAC 指纹） |
| `admin_user_detail` | `user-detail` | ✅ 资料 / 机型 / 属地 / 设备键前 16 位 / 指纹前缀 / 封禁状态；**不含 token 明文、设备键明文、群列表** |
| `admin_bans` | `bans` | ✅ `identity_ban` + `identity_ban_fingerprint`（用户 / token 指纹 / 设备指纹） |
| `admin_ban` | `ban` | ✅ 写 `identity_ban` + 该用户 token/device 的 `identity_ban_fingerprint`；保留 principal 以便审计/解封，不硬删用户 |
| `admin_unban` | `unban` | ✅ `p_ban_id` 接受 `user:<id>` / `fp:<64hex>`，也接受纯数字用户 id |
| `admin_groups` | — | ❌ 聊天域未迁入 D1（见 `COVERAGE.md` 第 1 节） |
| `admin_messages` | — | ❌ 同上 |
| `admin_remove_message` | — | ❌ 同上 |

新增（原控制台没有的常用能力）：

| action | 作用 |
|---|---|
| `stats` | 各表计数（每表最多数 10000 行，避免大表 `count(*)` 烧 D1 配额）；`uncovered` 字段列出未覆盖的 admin RPC |
| `content` | 内容列表/搜索：`domain = comments / posts / post_comments / plans / shared_plan_comments`（含隐藏/影子内容） |
| `content-moderate` | 隐藏 / 恢复：`{domain, id, hidden}`；评论用 `deleted_at`（本地）或 `comment_hidden_overlay`（影子），帖子/回帖/方案用 `content_deletions` 墓碑，分享方案评论用 `hidden` 列 |

所有 action 都只接受 `POST`，请求体是 JSON；写操作结果写入 `admin_audit_log`（不记 token / 摘要）。

## 鉴权

- token 从 `X-Admin-Token` 头（或 `Authorization: Bearer`）读取；`check` 及所有 action 也兼容 body 的
  `p_admin_token` / `token`，方便 curl。
- 服务端只比较 `SHA-256(token)`：
  - 候选来源一：Pages 环境变量/secret `ADMIN_TOKEN_SHA256`（逗号或空白分隔的 64 位小写 hex；只放摘要，不放明文）；
  - 候选来源二：D1 `admin_credential.token_sha256`（未吊销的行；由导入脚本写入摘要）。
- 两处都没有可用摘要时返回 `503 {"error":"admin_not_configured"}`，**没有默认值、不会退化放行**。
- 比较：一次加载全部候选，对每个候选做 64 字节逐字符异或累积，不提前 return；token 长度限制 8..512。
- 限速复用 `write_throttle`（60 秒固定窗口，key 是 IP 的 SHA-256 摘要，不存原始 IP）：
  - `admin_api`：240 次/分钟/IP；
  - `admin_auth_fail`：失败 10 次/分钟/IP，超出返回 429。
- 本模块没有 `console.*`，错误只返回通用错误码；响应头统一 `Cache-Control: no-store`、
  `X-Content-Type-Options: nosniff`、`Referrer-Policy: no-referrer`。

## 启用步骤

1. **应用迁移 0069**（`edge/migrations/0069_admin_console.sql`）：建 `admin_credential` 与
   `admin_audit_log`。按现有 D1 迁移流程执行（`edge/scripts/apply-d1-migrations.mjs` 或
   `wrangler d1 execute unicanta-edge --remote --file ...`），只读验证前不要做任何写操作。
2. **配置管理员凭据**（二选一，值都不要写进仓库/日志）：
   - 方式 A（推荐，复用 Supabase 现有管理 token）：在能读 `SUPABASE.local.md` / 环境变量的机器上执行
     ```powershell
     $env:SUPABASE_ACCESS_TOKEN = '...'      # 不打印
     $env:CLOUDFLARE_D1_TOKEN = '...'        # 需要 D1 Edit
     node edge/scripts/import-admin-credentials.mjs            # 默认 dry-run，只打印计数
     node edge/scripts/import-admin-credentials.mjs --apply    # 幂等写 D1 admin_credential（只存 SHA-256）
     ```
     脚本只输出 `source_rows / usable / changed / unchanged / failed` 计数，不输出 secret、摘要或行内容。
   - 方式 B：把现有管理 token 的 SHA-256 十六进制摘要配成 Pages secret `ADMIN_TOKEN_SHA256`：
     ```powershell
     cd edge-pages
     npx wrangler pages secret put ADMIN_TOKEN_SHA256
     ```
3. **部署 Pages**：按仓库现有流程（`.github/workflows/edge-pages-deploy.yml` 在 push 改
   `edge-pages/**` 或 `edge/src/**` 时部署，或手工 `wrangler pages deploy`）。本次工作未触发 GA。
4. 打开 `https://unicanta-edge.pages.dev/admin.html` 输入原管理 token 登录。旧
   `site/admin.html` 地址会跳转过去。

如果 `ADMIN_TOKEN_SHA256` 没配、D1 里也没有 `admin_credential` 行，登录会得到
`503 admin_not_configured`——这是预期的精确阻塞，需要配置上述 secret 或导入脚本。

## 未覆盖 / 剩余风险

- 群列表、群消息、撤/恢复群消息（`admin_groups` / `admin_messages` / `admin_remove_message`）：D1 没有
  `conversations` / `messages` 表，聊天域不在边缘；控制台明确显示未覆盖。
- 用户详情不显示 token / 完整设备键：D1 设计上只存 HMAC 指纹与设备键前 16 位。
- 封号不硬删 principal、不移出群（群不在 D1）；解封只清 D1 的封禁行，不会恢复 Supabase 侧旧封禁行。
- `ban` 只会封禁 D1 `identity_credential_fingerprint` 里已关联的 token / device 指纹；只在 Supabase
  存在、从未导入 D1 的凭据指纹不会出现在边缘，需依赖导入流程先补齐。
- 管理员摘要若来自弱 token，D1 泄漏后可离线猜测；现有管理 token 是高熵随机串，保持强度即可。
- 内容搜索是 `LIKE '%q%'`，大表上可能扫行；已限制 `limit <= 100`、`offset <= 10000`，并建议只在
  故障/审核场景使用。
