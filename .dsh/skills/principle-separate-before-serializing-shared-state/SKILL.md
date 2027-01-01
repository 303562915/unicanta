---
name: principle-separate-before-serializing-shared-state
description: "并发 Agent 或进程会写相同资源"
disable-model-invocation: true
---
# principle-separate-before-serializing-shared-state · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

先按文件、数据键或独立 worktree 分开写集，分配唯一所有者。只有业务本身要求同一顺序时才集中串行化；最终由主控整合并核对共享接口。

## 上游方法（仅在以上项目条件内适用）

# Separate Before Serializing Shared State

When concurrent actors might write the same file, branch, key, or object, first ask whether they need one shared object or are publishing independent facts. Default to giving each actor its own file, key, branch, or state directory, and merge only where the state is read. Two workers writing their own field into one `state.json` is still shared mutation.

Only when one shared write target is a real invariant, serialize access structurally (a lockfile, a single writer, sequential phases, compare-and-swap). Instructions are not concurrency control, and "we need a lock" is a smell to check first.
