---
name: principle-make-operations-idempotent
description: "生命周期、同步、迁移、重试可能重复执行"
disable-model-invocation: true
---
# principle-make-operations-idempotent · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

定义部分完成、重试及并发时的结果；相同输入无重复副作用，并用重复执行场景检查。幂等性不扩大写权限或操作目标。

## 上游方法（仅在以上项目条件内适用）

# Make Operations Idempotent

Design every state-changing operation to converge to the correct state however many times it runs and wherever the previous run stopped.

Derive each step from the state that exists, not from what the previous run meant to do. Read the current state, compare it to the goal, and apply only the difference.

Anything a run leaves behind (a lock, a temporary file, a half-written record, a claimed job) must be recognizable as stale by the next run, by evidence that holds wherever the previous run could have stopped. Write to a temporary path and rename it into place.

The test: what happens if this runs twice? What if the previous run crashed at every possible point? If the answer depends on what was left behind, add a reconciliation step.
