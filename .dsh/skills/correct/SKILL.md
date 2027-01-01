---
name: correct
description: "把反复出现的错误改成可执行检查"
disable-model-invocation: true
---
# correct · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

确认至少一个真实失败样本与一个合理反例。依次考虑架构、类型、静态规则、行为测试，最后才补短说明。用原错误验证能抓住问题，用正例验证不会误阻。不能实测时标明草案。
