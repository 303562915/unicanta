---
name: principle-redesign-from-first-principles
description: "重复补丁表明原有职责划分已阻碍目标"
disable-model-invocation: true
---
# principle-redesign-from-first-principles · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

重新表述用户目标与现有约束，从状态和边界设计最小终态。对照真实调用面决定是局部重排还是全域改造，默认不触及任务外模块。

## 上游方法（仅在以上项目条件内适用）

# Redesign From First Principles

When integrating a change, don't bolt it onto the existing design. Redesign as if the requirement had been a foundational assumption from the start.

- Read all affected files and understand the current design
- Ask: "if we were writing this from scratch with this new requirement, what would we build?"
- Propagate the change through every reference: types, docs, examples, rationale sections
- Think about the whole redesign, then deliver it incrementally

This is the method for preserving option value when integrating changes into an existing design.
