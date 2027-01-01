---
name: architect
description: "UniCanta 跨模块设计、接口契约或状态归属决策"
---
# architect · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

在 Compose → Repository → Edge/D1 的实际链路中只追相关层。列出一个正常和一个失败调用样例，比较两种数据形状的状态所有者、默认值、旧客户端、并发与改动范围。给出签名、取舍和可证伪的检查；仅要求设计时止于此。

## 上游方法（仅在以上项目条件内适用）

# Architect

Before writing code, trace every system the change touches, then sketch two different shapes for it (types, signatures, module boundaries) and pick the one where each piece of state has one owner, each task has one way to do it, and callers need to know least. Redesign instead of patching if workarounds repeat.

For a large or contested design, run the **arena** skill instead of sketching alone.
