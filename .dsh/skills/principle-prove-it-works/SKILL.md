---
name: principle-prove-it-works
description: "准备声明功能或修复完成"
disable-model-invocation: true
---
# principle-prove-it-works · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

检查修改后的实际对象与用户路径，对照行为契约逐条配证据。源码阅读、APK 编译、旧 SHA 的绿灯不等于运行时证明；注明无法观察的范围。

## 上游方法（仅在以上项目条件内适用）

# Prove It Works

Verify every output by checking the real thing directly: run the feature, read the actual value, inspect the diff. Proxies (file mtimes, self-reports, cached output, "it compiles") do not count. When a check fails, suspect the observation method before the system.

Script the check when you can. A deterministic script that reruns the comparison beats a one-time look. Keep its output where the human can see it, without publishing it.
