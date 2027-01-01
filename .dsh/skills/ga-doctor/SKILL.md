---
name: ga-doctor
description: "Autopilot GA doctor：按当前提交 SHA 读取 GitHub Actions 失败日志，定位根因并把修复交回对应 PR。"
---
# GA doctor

只处理一个 run、一个 PR 和一个 head SHA。先读 `unicanta-verify`；不在本机跑 Gradle、不安装工具链、不把旧 run 当证据。

- 用 `gh run view <id> --log-failed` 读失败步骤，核对 workflow、branch 和 SHA。
- 分清代码错误、测试错误、工作流错误、取消/过期 run 和外部平台故障。取消不算通过，也不自动重复无变化的 run。
- 代码修复只写对应 owner branch；workflow 修复单独列出影响面，不顺手改变保护或权限。
- 修复后报告新 commit、run ID/URL 和结论。连续同因两轮失败停下并给恢复条件。