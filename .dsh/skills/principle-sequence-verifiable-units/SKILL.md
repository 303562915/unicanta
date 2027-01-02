---
name: principle-sequence-verifiable-units
description: "多步骤修改及 CI 依赖长"
disable-model-invocation: true
---
# principle-sequence-verifiable-units · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

按依赖拆成最小可检查单元，确定每个单元的输入、完成信号和阻塞条件。逐步复核当前基线之后再继续；小单元不代表每步都创建提交或推送。

## 上游方法（仅在以上项目条件内适用）

# Sequence work into verifiable units

Order work as small units that each end in a state you can check, and do not advance until the current one is green.

In a sweep, migration, or run of similar edits, each unit is a bracket: known-good state, one change, run the check, proceed. Run the per-unit check even when a tool does the edits.

Deliver in the order that proves the work: the failing test first, then the fix. The subtraction before the reshape. The baseline before the treatment. Verify each unit on its own.
