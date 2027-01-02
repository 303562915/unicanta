# 群聊 AI → Cloudflare D1 名单读取

## 代码/权限契约

- 内部路由：`POST /internal/v1/ai-deletion-context`。
- 身份凭据：Cloudflare Worker secret `AI_CONTEXT_TOKEN`，HTTP 头 `X-AI-Context-Token`；不得复用 `SYNC_SECRET`。
- Body 精确形状：`{"requester":"<数字 owner>","sharedOwners":["<数字 owner>", ...]}`。最多 8 个分享 owner；owner 仅允许 1–20 位数字；超长 body 拒绝。
- 请求者自己的记录以及分享卡片明确列出的 owner 可返回完整名单。由于卡片即 AI 授权，本接口可读所列分享者的私密记录；不得接受客户端直接调用此内部接口。
- 响应不缓存；SQL 参数绑定 owner；返回仅限卸载/冻结清单和设备信息。

## 服务端配置要求

1. 使用密码管理器生成至少 32 字节随机值，部署为 Worker secret `AI_CONTEXT_TOKEN`。
2. Supabase Vault 新建 `ai_context_token`，值与 Worker secret 完全一致。
3. Supabase Vault 新建 `ai_context_url`，值为
   `https://unicanta-edge.303562915.workers.dev/internal/v1/ai-deletion-context`。
4. 应用本地迁移 `server/supabase/migrations/20261217160000_chat_ai_cf_context.sql`。迁移是本地文件，按根 `AGENTS.md` §10 通过 Management API 手工推送；先备份被替换函数定义并核对 `ai_jobs` 字段。
5. 迁移草稿的目标设计是由 `ai_queue` 提交 CF 查询请求并保存 `context_request_id`，后续 `ai_poll` 读取 `net._http_response` 并再提交模型请求；但草稿尚未经 SQL 语法和并发验证，不能视为可应用版本。
6. Worker 未部署或密钥未配之前，生产 AI 仍使用当前线上逻辑；禁止应用未验证迁移。

## 当前状态

- `src/ai-deletion-context.js`、Worker route 与 Vitest 覆盖已在本地。
- 定向测试：`node_modules/.bin/vitest.cmd run src/ai-deletion-context.test.js src/index.test.js`（44 tests passed）。
- SQL 草稿曾用本地 `server/node_modules/@electric-sql/pglite` 在空 schema + stub 依赖上编译函数定义成功；这只验证 SQL/PLpgSQL 解析和对象引用，不验证线上 schema 约束、pg_net 执行或并发事务。
- 线上尚未配置 `AI_CONTEXT_TOKEN` / `ai_context_token` / `ai_context_url`，Worker 未部署，Supabase 迁移未应用。未完成这些步骤之前，本功能未生效。
- 凭据不写进本文档、仓库、命令行参数或日志。