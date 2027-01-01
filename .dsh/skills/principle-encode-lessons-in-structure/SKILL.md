---
name: principle-encode-lessons-in-structure
description: "同一规则被重复提醒或真实错误反复出现"
disable-model-invocation: true
---
# principle-encode-lessons-in-structure · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

从真实失败样本着手，优先用数据结构/类型、静态检查或回归测试表达规则，最后才补短文档。用失败样本证明检查能拦，正常样本证明不会误报。

## 上游方法（仅在以上项目条件内适用）

# Encode Lessons in Structure

If the lesson needs judgment and cannot be encoded, make the instruction more prominent and add an example of the failure mode.

**Corollary:** If the fix is structural, only use the structural fix. The instruction is the symptom.
