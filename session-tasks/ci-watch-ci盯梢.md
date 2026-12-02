# 会话档案：ci-watch · 只读 CI 盯梢（build.yml debug 判定）

> 复制本文件 → 改名 `session-tasks/<会话ID>-<简述>.md`。
> **只有本会话自己写这份档案**；指定代理只读、只在「跟进记录」里追加，不改任务状态。

## 会话标识

| 项 | 值 |
|---|---|
| 会话 ID | `ci-watch`（父会话 `lead`） |
| 会话名 / 角色 | ci-watch · **只读 CI 监视子智能体**（不改代码、不提交、不推送、不跑本地构建） |
| 负责 agent | `ci-watch` |
| 开始时间 | `2026-11-24 15:45` |
| 最近更新 | `2026-11-25 09:05` |

节拍：本会话每 10 分钟自查一次档案状态（收到指定代理指令时立即回填）。

## 任务清单

状态只填四个值：`待办` / `进行中` / `已完成` / `未完成（原因）`。
写「已完成」必须同时有验收标准对上 + 证据（提交号 / run id / 命令输出）。

判定口径（固定）：`build.yml` 的 🧪 Tests → 🤖 Debug APK（assembleDebug）必须全部 `success`，且 `app-debug` artifact 存在；release/pages/docs 不算 debug 报错。
盯梢口径（2026-11-24 起）：**只盯 master 当前 HEAD 那一轮**，被新推送取代的 run 直接记 `cancelled`，不追。

| 编号 | 任务 | 状态 | 验收标准 | 验收结论 | 证据 |
|---|---|---|---|---|---|
| T1 | 判定 `12a3ec3` 推送的 debug 构建 | 已完成 | Tests + Debug APK 全 success 且 `app-debug` 存在 | 通过 | run `45350598631`：🧪 Tests success、🤖 Debug APK success、📦 Release APK skipped；artifacts `app-debug` 28,252,300 B、`test-reports` 253,219 B。dev：`45350598925` success。原派的 `8e94963`（`45350275190`/`45350275238`）被后推 `692433f`/`12a3ec3` 取代，均 cancelled，无 app-debug |
| T2 | 判定 master 当前 HEAD `c23ee5a` 这一轮 debug 构建（原目标 `6a3f50d` → `9cae749` 均被取代） | 已完成 | Tests + Debug APK 全 success 且 `app-debug` 存在 | 通过 | run `45352433940`：🧪 Tests success、🤖 Debug APK success、📦 Release APK skipped；artifacts `app-debug` 28,253,080 B、`test-reports` 252,817 B。dev：`45352434079` success（Build and publish signed development APK success，两个 📣 通知 job 也 success）。被取代的：`6a3f50d` `45351604480` cancelled、`d478913` `45351965029` cancelled、`9cae749` `45352274937` cancelled，均无 app-debug |
| T3 | 补建本档案（第 14.1 节新增硬规则） | 已完成 | `session-tasks/ci-watch-ci盯梢.md` 存在且模板字段填满 | 通过 | 本文件（依 `session-tasks/_TEMPLATE.md`） |
| T4 | 判定 master 当前 HEAD `e441532` 这一轮 debug 构建（派单目标 `dde23d3` 被 16:20 的 `e441532` 取代） | 已完成 | Tests + Debug APK 全 success 且 `app-debug` 存在 | 通过 | run `45355242701`：🧪 Tests success、🤖 Debug APK success、📦 Release APK skipped；artifacts `app-debug` 28,253,389 B、`test-reports` 252,364 B。dev：`45355242764` success（🧪 Development APK + 两个 📣 通知 job 全 success）。被取代的 `dde23d3` `45355117824` cancelled（Tests/Debug APK/Release APK 全 cancelled，无 app-debug）。旁证：`443c1d8` 的 🗄️ Apply SQL file `45355000969` failure = `ERROR: 42883: function public.post_comment_add(bigint, unknown×5) does not exist`（`curl: 22` 400），属 SQL 自测，非 debug 构建 |
| T5 | 判定 `b47bd89`（分享文案带机型）的 debug 构建 | 已完成 | Tests + Debug APK 全 success 且 `app-debug` 存在 | 通过 | run `45519319467`：🧪 Tests success（`> Task :composeApp:desktopTest` → `BUILD SUCCESSFUL in 1m 40s`，含新增 `theMessageCarriesTheDeviceThePlanWasProvenOn`、`aBlankDeviceLeavesNoDanglingSeparator`）、🤖 Debug APK success、📦 Release APK skipped；artifacts `app-debug` 28,486,716 B、`test-reports` 267,982 B。dev：`45519316731` success。`fork-ci` `45519316687` 全 job skipped（master 预期） |
| T6 | 判定 `2dfce80`（写帖子一键插入方案分享）的 debug 构建 | 已完成 | Tests + Debug APK 全 success 且 `app-debug` 存在 | 通过（改判当前 HEAD `6b51ced`） | `2dfce80` 自己的 `45520933584` 被 `9c17d67`/`6b51ced` 连推取代而 **cancelled**：🧪 Tests success（2m26s）、🤖 Debug APK 11s 被 cancel（注解 `Canceling since a higher priority waiting request for push-build-refs/heads/master-push exists`）、📦 Release APK skipped，artifacts 只有 `test-reports`（268,179 B）、**无 app-debug**；非代码报错。当前 HEAD `6b51ced`（含 `2dfce80` 代码）run `45521340033`：🧪 Tests success、🤖 Debug APK success、📦 Release APK skipped；artifacts `app-debug` 28,497,787 B、`test-reports` 268,769 B。dev：`45520933580` success、`45521340105` success |

## 跟进记录（追加，不改旧行）

| 时间 | 指定代理下发的指令 | 本会话回复 | 下一步 |
|---|---|---|---|
| 2026-11-24 15:45 | 判定 `8e94963`（`45350275190` / `45350275238`）的 debug 构建，三行回报 + dev 一行 | 该提交两轮 run 均被后推取代而 cancelled（非失败），改判当前 HEAD `12a3ec3` → 通过 | 无 |
| 2026-11-24 15:55 | 再盯一轮：目标 `6a3f50d`（`45351604480` / `45351604564`），判据同前 | master 连推，`6a3f50d`、`d478913` 两轮 build.yml 均 cancelled | 转盯当前 HEAD |
| 2026-11-24 16:04 | ①先补档案（第 14.1 节）②只盯当前 HEAD `9cae749`（`45352274937` / `45352275609`）；被取代的 run 记 cancelled 不追 | T3 建档完成（本文件）；T2 转入盯 `9cae749` | 等 `45352274937` 结束 → 取 jobs + `app-debug` artifact → 三行回报 + dev 一行 |
| 2026-11-24 16:20 | 盯 `dde23d3`（`45355117824` / `45355117809`）；档案保持 active、每轮追加 T4/T5…；顺带看 `443c1d8` 的 SQL 自测失败细节 | T4 以当前 HEAD `e441532` 判定 → 通过（`45355242701` + `app-debug` 28,253,389 B）；dev `45355242764` success；`dde23d3` 被取代记 cancelled；`45355000969` 报错为 `42883 function public.post_comment_add(bigint, unknown×5) does not exist` | 无（本轮回报后停，等下一轮指令） |
| 2026-11-25 08:38 | 盯 `b47bd89`（`45519319467` / `45519316731`）的 debug，重点看 `ShareCode.kt` / `CantaApp.kt` / `ShareCodeTest.kt` | T5 通过：`45519319467` 🧪 Tests success、🤖 Debug APK success、📦 Release APK skipped，`app-debug` 28,486,716 B；`> Task :composeApp:desktopTest` … `BUILD SUCCESSFUL in 1m 40s`（新增 ShareCode 两个测试随 commonTest 通过）；dev `45519316731` success | 无 |
| 2026-11-25 09:05 | 盯 `2dfce80`（`45520933584` / `45520933580`）的 debug，重点看 `PostsSection.kt` / `CantaApp.kt` 新增代码 | T6 判定：`2dfce80` 自己的 build.yml `45520933584` 被随后 `9c17d67`/`6b51ced` 连推取代 → cancelled（🧪 Tests success；🤖 Debug APK 11s 即被 cancel，注解「Canceling since a higher priority waiting request for push-build-refs/heads/master-push exists」；无 app-debug，非代码报错）；按只盯当前 HEAD 口径改判 `6b51ced` 的 `45521340033` → 🧪 Tests / 🤖 Debug APK 全 success + `app-debug` 28,497,787 B，**通过**。dev：`2dfce80` 的 `45520933580` success、`6b51ced` 的 `45521340105` success | 无（等下一轮指令） |

## 卡点

- 需要用户拍板：无
- 外部依赖（等 CI / 等机型复现 / 等数据）：无。`2dfce80` 自己的 build.yml 被后推取代（cancelled，非失败），改判当前 HEAD `6b51ced` 的 `45521340033` 全绿；两次 dev release（`45520933580`、`45521340105`）均 success

## 归档

- 归档条件：本档案所有任务 `已完成` + 验收结论全部通过。
- 归档动作：**只有指定代理**可把本文件 `move` 到 `session-tasks/archive/` 并在 `README.md` 标 `archived`。
- 当前状态：`进行中`（未满足归档条件前不得移动/删除本文件）
