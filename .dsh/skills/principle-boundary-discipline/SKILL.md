---
name: principle-boundary-discipline
description: "添加外部输入、错误处理或框架适配"
disable-model-invocation: true
---
# principle-boundary-discipline · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

在 UI、JSON、网络、文件和 RPC 边界做解析与校验，内部使用明确域类型；业务逻辑保持纯净。每个保护条件说明它承接的合法状态及失败表现。

## 上游方法（仅在以上项目条件内适用）

# Boundary Discipline

Validate, narrow types, and handle errors where data crosses a system boundary (CLI args, config files, external APIs, network). Inside, trust the types: no re-validation and no redundant nil checks. Parse raw data into domain types at the boundary, and keep transport and framework types out of the public surface. Business logic lives in pure functions with no framework dependencies. The shell that calls them is thin.

Two tests. Is this data crossing a boundary right now? If not, the validation is redundant. Can this be a pure function the shell just calls? If yes, extract it.
