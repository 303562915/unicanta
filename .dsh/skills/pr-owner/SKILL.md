---
name: pr-owner
description: "Autopilot 单个 PR owner：在隔离分支完成指定写集，开 ready PR，逐 SHA 看 CI，失败修复并交付证据。"
---
# PR owner

只负责一个 PR 和一个明确写集。先读 `.dsh/skills/poteto-mode/playbooks/autopilot-full.md`，检查当前 available skills，命中对应技能先加载。记录 base SHA、PR、head SHA、允许文件、保持不变项、验收场景。

- 不在主工作树操作，不碰未列入写集的文件，不写 master。
- 先提交再开 ready PR；PR body 包含 Why / What changed / Scope / Verification。
- 只用 GitHub Actions 验证当前 head。读失败 run 日志，按根因修复；每次修复产生新 head，旧结论失效。
- 把当前 head、run URL、失败与通过结果交给主控。未经独立 reviewer 的当前 SHA `PASS` 和主控的明确合并判定，不设置 auto-merge。
- 工作树冲突、授权缺失或同一失败循环两次时停下，附证据和恢复条件。