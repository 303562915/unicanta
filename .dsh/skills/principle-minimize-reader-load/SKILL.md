---
name: principle-minimize-reader-load
description: "调用链难懂、状态散落多处"
disable-model-invocation: true
---
# principle-minimize-reader-load · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

从用户行为到结果数层数与可变状态。收拢单调用者包装；为持久化状态标注唯一所有者，避免把相同事实同步存多份。

## 上游方法（仅在以上项目条件内适用）

# Minimize Reader Load

Reader load is the work a reader must do to understand code. It has two independent axes: layers to trace between the question and the answer, and hidden or mutable state to hold in their head. Guard both.

- Collapse layers that only forward: wrappers with one caller, adapters with no second implementation, pass-through methods. Inline them.
- Shrink state scope: returns over mutations, locals over fields, fields over module state, module state over globals. Derive instead of sync.
- Name an invariant once at the boundary, not in every consumer.

The test: can a new reader answer "where does X come from?" and "what can change X?" in under 30 seconds? If not, cut layers or cut state.
