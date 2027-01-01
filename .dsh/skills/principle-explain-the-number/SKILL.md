---
name: principle-explain-the-number
description: "报告延迟、通过率、流量或性能数字"
disable-model-invocation: true
---
# principle-explain-the-number · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

先写可被反驳的定量结论，标数据来源、单位、输入规模、样本数、环境、误差和实际瓶颈。查明被计量的工作真的发生；无法区分代码变化与缓存/环境因素时报告不确定，不把单次观察说成因果。

## 上游方法（仅在以上项目条件内适用）

# Explain the Number

- **Write the decision before you run.** Name the result that would change it, and the noise floor. Stop when the run-to-run spread is larger than the effect.
- **Ask "why not double?"** Name the resource or code path that bounds the result, from a profile or counters taken during a run. A guess from reading the code is not a limiter.
- **List what else the number could be measuring** (errors, skipped or cached work, code that never ran, an untuned side, noise, a piece too small to matter) and rule out each one with evidence.
- **Keep the run count, the spread, and the limiter with the number.**

For a performance number, run the [benchmark-checklist](../benchmark-checklist/SKILL.md) skill. For an eval result, ask whether every run did the task, whether the gap holds across trials and models, and whether the scenario matters.
