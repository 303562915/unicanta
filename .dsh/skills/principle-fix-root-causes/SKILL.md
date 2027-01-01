---
name: principle-fix-root-causes
description: "排查用户可见故障与回归"
disable-model-invocation: true
---
# principle-fix-root-causes · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

沿调用链找第一次偏离合法状态的边界，用最小反例验证机制，再修状态生产者。重试或默认值只有在本来就是合法状态时才是修复。

## 上游方法（仅在以上项目条件内适用）

# Fix Root Causes

Fix the fault, not the place where it surfaced. The root cause is the first place the system did something it should not do, or failed to handle a state it should handle.

- Reproduce first. Ask "why" until the answer is a wrong decision in the code. When stuck, instrument and read the actual state.
- Ask whether the state that triggered the symptom is legitimate. If it is, handle it where the code broke. If it should never exist, a check there hides the bug, so find what produced it. Guards, retries, swallowed errors, clamped values, and discarded state are the usual ways to hide a bug.
- Fix the pattern, not the instance. Find every place with the same fault.
- If the deciding fact took a deep dig, propose the cheap, always-on signal that would have shown it at first look.
