---
name: principle-guard-the-context-window
description: "读取材料或委派结果容易膨胀"
disable-model-invocation: true
---
# principle-guard-the-context-window · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

只读取接下来会改变的证据；大文件按命中位置切片。并行交给边界明确的只读 worker，主上下文保留摘要、关键反例与决策。

## 上游方法（仅在以上项目条件内适用）

# Guard the Context Window

**Why:** Context overflow degrades reasoning quality, creates compression artifacts, and halts progress.

**Pattern:**
- **Size phases and cap scope.** Limit files per phase, set turn budgets, account for mechanism costs.
