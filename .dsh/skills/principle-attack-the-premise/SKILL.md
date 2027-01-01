---
name: principle-attack-the-premise
description: "同一核心假设的修复连续失败两次"
disable-model-invocation: true
---
# principle-attack-the-premise · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

暂停依赖该假设的所有候选修法。写出该假设的可观察预测，找最小证据直接测试它；若被反驳，更新问题模型，而不是叠加 guard。

## 上游方法（仅在以上项目条件内适用）

# Attack the Premise

When two or more fixes that share one premise have failed the same gate, suspect the premise, not the fixes.

- Write the premise down: the one sentence every failed fix assumed.
- Test it before the next fix. Find an observation that would come out differently if the premise were false, and make it. Look at how the failures are distributed, not only at how large they are.
- If the evidence contradicts the premise, look for what the failures share that it did not predict. If one part always lands on the losing side, change what puts it there instead of adding a mechanism that cleans up after it.

Do not start the next fix before the premise is written down and tested.
