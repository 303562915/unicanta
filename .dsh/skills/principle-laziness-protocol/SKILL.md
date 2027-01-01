---
name: principle-laziness-protocol
description: "改动可能引入多层抽象或扩大 diff"
disable-model-invocation: true
---
# principle-laziness-protocol · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

比较现有路径和一个最小替代。删除无实际调用者的枝节，不添加为未来场景预设的接口。验证无需为了简洁牺牲兼容契约。

## 上游方法（仅在以上项目条件内适用）

# Laziness Protocol

- **Consolidate decisions.** Do not repeat the same choice in several places. Put it behind one source of truth and pass the result as a simple flag.
- **Minimize the diff.** Make the smallest change that solves the problem. Fewer lines beat "elegant" boilerplate.
