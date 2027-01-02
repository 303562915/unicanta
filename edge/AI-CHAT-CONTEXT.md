# 群聊 AI → Cloudflare D1 名单读取

## 代码/权限契约

- 内部路由：`POST /internal/v1/ai-deletion-context`。
- 身份凭据：Cloudflare Worker secret `AI_CONTEXT_TOKEN`，HTTP 头 `X-AI-Context-Token`；不得复用 `SYNC_SECRET`。
- Body 精确形状：`{"requester":"<数字 owner>","sharedOwners":["<数字 owner>", ...]}`。最多 8 个分享 owner；owner 仅允许 1–20 位数字；超长 body 拒绝。
- 请求者自己的记录以及分享卡片明确列出的 owner 可返回完整名单。由于卡片即 AI 授权，本接口可读所列分享者的私密记录；不得接受客户端直接调用此内部接口。
- 响应不缓存；SQL 参数绑定 owner；返回仅限卸载/冻结清单和设备信息。

## Cloudflare 入口与验证

- 本文描述的是 `src/ai-deletion-context.js` 提供的内部接口；需要调用时由受信任的服务端携带
  Worker secret `AI_CONTEXT_TOKEN`。缺少凭据时接口拒绝访问，凭据不得进入客户端、源码或日志。
- 当前聊天 AI 实现在 `src/chat-ai.js`；此内部接口的存在不代表聊天调用链正在使用它。
- 旧数据库 Vault、队列与迁移的配置步骤已退役，不再恢复该调用链。
- 代码随 `edge-worker-deploy.yml` 部署，相关接口测试由 `edge-d1-test.yml` 在云端执行。
  线上是否配置及启用须单独核实，源码或历史测试记录不能作为启用证据。
