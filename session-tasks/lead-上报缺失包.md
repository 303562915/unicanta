# 会话档案：lead · 上报总库里没有的包

## 会话标识

| 项 | 值 |
|---|---|
| 会话 ID | lead（本会话） |
| 会话名 / 角色 | lead / 执行会话 |
| 负责 agent | lead |
| 开始时间 | 2026-11-29 21:03 |
| 最近更新 | 2026-11-29 21:40 |

## 任务清单

| 编号 | 任务 | 状态 | 验收标准 | 验收结论 | 证据 |
|---|---|---|---|---|---|
| T1 | 后端：`package_additions` 表 + add/vote/get/pending/mark_published RPC | 已完成 | pglite 跑通「提交→3 票通过→pending→下发→不再返回」 | 通过 | `server/test/package_additions.test.mjs` 全绿（17 项）；迁移已推到线上库：2 表 / public 5 函数 / private 3 函数 / anon 有 write 无 pending；空跑非法入参全返回 null，`package_additions` 0 行 |
| T2 | 工作流：票够的新包合并进 `site/bloat/level_fixes.json` 并标记 published | 已完成 | 模拟运行能写出一条 community 条目、版本号 +1、published 只含该 id | 通过 | 本地模拟输出 `entry/source=community`、`version 5`、`ids [7]` |
| T3 | 客户端：应用列表空搜索结果提供「在总库里查看 / 上报到总库」 | 已完成 | 代码落地；上报走 `package_addition_add`，成功/失败都有提示 | 待 CI 编译验证 | 提交 `3728554a`；`AppList.kt` / `PackageReportDialog.kt` / `PackageAdditions.kt` |
| T4 | 客户端：修正表里有、名单里没有的包也能画出来（下发之后查得到） | 已完成 | `withOverrides` 会新增这一类条目 | 待 CI 编译验证 | `BloatOverrides.extrasMissingFrom` + `withOverrides`；提交 `3728554a` |
| T5 | 入口从「搜不到」挪到应用详情页；门槛 3 票 → 1 票；补「认同/不认同」UI | 已完成 | 本机有 + 库里没有时详情页出现卡片；提交即 applied；别人能在卡片上投票 | 后端经 pglite 验证（`needed=1`、一票即 applied、票数可改）；客户端待 CI | 迁移 `20261129235500`（已推线上）；`PackageLibraryCard.kt`；提交 `615fe8e7` |

## 跟进记录（追加，不改旧行）

| 时间 | 指定代理下发的指令 | 本会话回复 | 下一步 |
|---|---|---|---|
| 2026-11-29 21:03 | （用户直接要求）加一个让用户上传总库里没有的包、进入总库的通道 | 已实现后端 + 工作流 + 客户端入口 | 推送后等开发版；迁移需手工推（AGENTS 第 10 节） |

## 卡点

- 需要用户拍板：无（迁移 `20261129200000_package_additions.sql` 已于 2026-11-29 推到线上库并验证）。
- 外部依赖（等 CI / 等机型复现 / 等数据）：客户端改动没有本地构建，只能等 Actions 编译结论。

## 归档

- 归档条件：本档案所有任务 `已完成` + 验收结论全部通过。
- 归档动作：**只有指定代理**可把本文件 `move` 到 `session-tasks/archive/` 并在 `README.md` 标 `archived`。
- 当前状态：`进行中`
