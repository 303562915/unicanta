---
name: principle-migrate-callers-then-delete-legacy-apis
description: "内部接口发生已获准的破坏性调整"
disable-model-invocation: true
---
# principle-migrate-callers-then-delete-legacy-apis · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

先找到本次目标范围内全部调用者与版本兼容面，统一迁移并验证，再移除仅限内部且确认可删的旧接口。公网 API、RPC、真实客户端兼容未确认时不得删除。
