---
name: principle-foundational-thinking
description: "新增跨文件状态或领域接口"
disable-model-invocation: true
---
# principle-foundational-thinking · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

先定唯一状态所有者、数据形状和读写时序，再定调用边界。明确并发写者；隔离新契约与脚手架，别猜下游字段。

## 上游方法（仅在以上项目条件内适用）

# Foundational Thinking

Get the data shape right before writing logic. Define core types early, trace every access pattern, and choose structures that match the dominant paths. DRY the structure, not every line.

Before sharing state between actors, ask what happens if another actor modifies it concurrently. If the answer is not "nothing", isolate.

Scaffold first. Whatever helps every later phase (CI, tests, shared types) goes first, after removing dead code. Keep changes small and single-purpose.
