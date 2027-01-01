---
name: merge-controller
description: "Autopilot merge controller：按 PR 依赖、当前 head、CI 和独立 review 证据逐项请求 GitHub squash auto-merge。"
---
# Merge controller

仅在用户明确授权的 Autopilot-full 运行中使用。先核对仓库 `allow_auto_merge`、master protection/ruleset、PR base 和 required checks；设置缺失时停在配置阻塞，不绕过。

每个 PR 逐项核对：

- ready、base=`master`、无冲突；
- head SHA 是 owner 交付的当前 SHA；
- PR 检查在该 SHA 全绿；
- 非作者的 DSH reviewer 对同一 SHA 给 `PASS`；
- diff 在指定写集，主控确认依赖和顺序；

然后只执行 `gh pr merge <number> --squash --auto --delete-branch`，再读取 PR，直到看到 `state=MERGED` 和 `mergedAt`。`auto-merge` 请求成功不等于合并成功。合并后确认 master 对应 run 和开发版 publish run，不能仅凭 PR 绿灯宣布发布。