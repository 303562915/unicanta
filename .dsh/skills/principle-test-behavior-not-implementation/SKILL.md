---
name: principle-test-behavior-not-implementation
description: "新增或保留一个回归测试"
disable-model-invocation: true
---
# principle-test-behavior-not-implementation · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

通过公开入口给出具体输入，用需求独立推导预期输出、错误与外部效果。反例应让测试失败，等价的内部重排不应导致失败；不要删测试以迁就错误实现。

## 上游方法（仅在以上项目条件内适用）

# Test Behavior, Not Implementation

A test is a claim about what users of the code can observe through its interface: return values, errors, state they can read back, and effects on outside systems. Private helpers, internal call order, and intermediate data are implementation.

Judge each test against two imagined edits:

- **Break the behavior** (a wrong value, a skipped or doubled effect). If the test still passes, it proves nothing. The usual causes are a loose assertion, an expected value computed by the code under test, and an assertion on data the test built itself.
- **Change the internals** and keep every observable result. If the test fails, it is pinned to the implementation.

Keep a test that catches the first edit and survives the second. Rewrite weak assertions; preserve regression coverage. Drive the code through its public interface with a concrete input, and derive the expected value from the requirement. What an external service receives is behavior. A call to an internal helper is not. Pair "this never happens" with a case where it does happen. Assert the error type that callers branch on, not the message.
