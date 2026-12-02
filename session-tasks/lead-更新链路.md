# 会话档案：lead · 更新链路（本地优先加载 / 一份实现 / 进度与 toast）

> 只有本会话写这份档案；指定代理只读、只在「跟进记录」里追加。

## 会话标识

| 项 | 值 |
|---|---|
| 会话 ID | 当前 GUI 会话（`lead`，见 DSH 运行上下文） |
| 会话名 / 角色 | `lead` · 主智能体 |
| 负责 agent | `lead`（子代理 `ci-watch*` 只读盯 CI） |
| 开始时间 | `2026-11-24 14:00` |
| 最近更新 | `2026-11-24 16:50` |

## 任务清单

| 编号 | 任务 | 状态 | 验收标准 | 验收结论 | 证据 |
|---|---|---|---|---|---|
| T1 | 应用列表加载改用更新卡片那根进度条（`FlProgressBar`） | 已完成 | 列表「正在加载特殊标志 / 正在加载应用列表」不再转圈，与关于页同一根；关于页也复用同一组件 | 通过 | `0fc3fc4`，run [45338107160](https://github.com/303562915/unicanta/actions/runs/45338107160) debug 通过 |
| T2 | 标注（bloat）列表本地优先、一天最多核对一次 | 已完成 | `local()` 不联网先答；`refresh()` 当天已核对不联网；失败不记账；用例覆盖 | 通过 | `b1db739` + 修 `Clock` 的 `f16f3a0`；`BloatRepositoryTest` 11 例全过，run [45341241616](https://github.com/303562915/unicanta/actions/runs/45341241616) |
| T3 | 更新链路只留一份实现，自动下载也走关于页进度条 | 已完成 | 启动自动下载时关于页同样有进度条；关于页不再自己发请求；两条路共用一份状态 | 通过 | `6662c3a` + 修可见性的 `1240702`；run [45346899317](https://github.com/303562915/unicanta/actions/runs/45346899317) head `d89a93c` debug 通过 |
| T4 | 安装进度出百分比；安装结果只留 toast | 已完成 | ① 卡片那一行安装时显示「正在安装 x… NN%」，进度条随阶段推进；② 四条通道全拒不再弹 pm 原文弹窗，只 toast 一句人话；③ 自动安装被跳过的提示改 toast | 通过 | `a95cbe5`（漏了 `about_installing_progress` 的 import，被 `dae57d0` 补上）；run [45358611277](https://github.com/303562915/unicanta/actions/runs/45358611277) head `c4ba7f1` debug 通过 |
| T5 | 开发版发布时把 APK 同步传图床（`unicanta/apk`），钉钉与官方群通知带图床直链 | 已完成 | ① `development-release.yml` 发布成功后上传 `dist/*.apk` 到图床 `unicanta/apk`；② 钉钉那条消息多一行「APK 直链（图床）」；③ 灰测群公告先给图床直链、再给 GitHub 备用直链；④ 图床失败不阻断发布，只留 warning | 通过 | `3d345ac`（图床直链被 secret 过滤丢掉）+ `15b77f0`（改传文件名、通知侧拼直链）；run [45371888658](https://github.com/303562915/unicanta/actions/runs/45371988658) debug 通过，dev run [45371988831](https://github.com/303562915/unicanta/actions/runs/45371988831) 群/钉钉均拿到 `dev-4.3.5-b374-r1.apk` |
| T6 | 图床旧 APK 自动删、图床也有一个能直接下最新版的下载页 | 已完成 | ① APK 以 `unicanta/apk/latest-<构建号>.apk` 上传，上传后回读比对 sha256；② 核对通过后删掉更早的 `latest-<旧构建号>.apk`，图床只留最新一份；③ `development.json` 的 `file_bed` 指向该文件名，页面在图床域名下主按钮走它；④ 图床下载页 `unicanta/download/index.html` 可访问 | 通过 | `e58c7e0`（改名 + 校验 + 清理）、`a826115`（pages summary 引用了已删变量导致整步失败）、`bb355a5`（pages 的 mirror 不再覆盖 `file_bed`，由并行会话提交）；run [45386104214](https://github.com/303562915/unicanta/actions/runs/45386104214) debug 通过；实测 `latest-386.apk` 200 / 11,802,805B / sha256 与 `SHA256SUMS-386.txt` 一致，`latest-384/383` 均 404；图床与 gh-pages 的 `development.json` 都是 build 386 / `file_bed=...latest-386.apk` |

| T6 | 顶部"提示科学上网"横幅要在**检测确认之后**才出现 | 已完成 | ① 单次请求失败只算「可疑」，界面不显示；② 主界面确认探测连着两次（间隔 1s）都没答上来才置 `networkTrouble`、横幅才出现；③ 上传预检不再顺带点亮横幅 | 通过 | `0b5f0a6`，run [45386104214](https://github.com/303562915/unicanta/actions/runs/45386104214) debug 通过（Tests + Debug APK success，app-debug 28,298,014 bytes） |
| T7 | 「下载了却不自动装」：Shizuku 未就绪不再被判成「这版装不上」 | 已完成 | ① `installUpdate` 返回 `InstallAttempt(failure, retryable)`；② 只有 `INSTALL_FAILED_*` / 包名不符才写 `skippedAutoInstallVersion` + 交给系统安装器；③ 环境没就绪按 `NOT_READY` 上报、20s 后自试最多 2 次；④ `ShizukuShell.run` 有超时（默认 30s，`pm install` 180s），不再永久停在「正在安装 90%」；⑤ root 门槛改 `rootMayBeAvailable()`，root 路线先 `cp` 到 `/data/local/tmp` 再 `pm install` | 通过 | `7aa5a09`（用户截图型号 `23113RKC6C`，`update_reports` 里 dev 430 装了 22 次全部 handoff）；本提交的 `unbindUserService` 缺 `remove` 参数由 `66dfebb` 修掉；`3d8b5c7` 的 run [45450772134](https://github.com/303562915/unicanta/actions/runs/45450772134) debug 通过（Tests 1m56s + Debug APK 4m24s，`app-debug` 28,466,036 B） |
| T8 | 「Shizuku 没有响应」真因：同一用户服务挂了两条 `ServiceConnection` | 已完成 | ① 全进程只留 `ShizukuShell.shared(context)`；② 绑不上的原话进 `TweakRun.output` → `refusalText` → `update_reports.detail` + `about_install_failed` toast（只取第一行） | 通过 | `2d3fc0b` + `860ed62`（companion 不能 private，`2d3fc0b` 那次 dispatch 45522345068 就红在 `Cannot access 'companion object'`）；run [45523301480](https://github.com/303562915/unicanta/actions/runs/45523301480) debug 通过（Tests + Debug APK + Release APK 全 success，`app-debug` 28,507,970 B）；dev 通道已发 **build 456**（`🧪 Development APK` run 45523185577 head `860ed62` success），用户机型 `23113RKC6C` 08:53 的旧记录：`NOT_READY`、117s、三条通道「没有响应」、`root：这台手机没有 su` |
| T9 | 顶栏常驻更新进度 + 通道失败改 toast | 已完成 | ① `UpdateProgress`（internal object，`active: Item?` = 阶段+版本+比例）由 `UpdateCenter.state` 的 setter 同步；② `FlTopBar` 在顶栏下面画「正在下载/正在安装 <版本> · NN%」+ `FlProgressBar`，主界面与二级页都带上；③ `installUpdateLocked` 每条通道被拒时弹 toast（`withContext(Dispatchers.Main)`）；④ 比例沿用 `shownPercent()`，量不出长度画不确定进度条 | 通过 | `bcc7c70` + `278c458`（后者修 `ba438bd` 留下的 `StoreScreen.kt:271` 可空 `error` 编译错）；run [45538605546](https://github.com/303562915/unicanta/actions/runs/45538605546) debug 通过（Tests + Debug APK + Release APK 全 success，`app-debug` 29,041,317 B）；dev 通道已发 **build 460**（`🧪 Development APK` run 45538591307 head `278c458` success） |

## 跟进记录（追加，不改旧行）

| 时间 | 指定代理下发的指令 | 本会话回复 | 下一步 |
|---|---|---|---|
| 2026-11-24 16:33 | （用户直接指令）安装进度要百分比、安装只要 toast、问是否已推送 | 已在 `a95cbe5` 落地，正在等 CI debug | 等 `ci-watch-6` 回报 |
| 2026-11-24 16:50 | —（本会话自建档，此前无指定代理指令） | 补建档案 | 无 |
| 2026-11-24 18:05 | （用户直接指令）开发版 APK 也要传图床，链接同时发钉钉和我们官群；图床上要放项目名目录下新建的 apk 目录 | 已改 3 个 workflow 并推送 `3d345ac`，派 `ci-watch` 盯 CI | 等 `ci-watch` 回报 imagebed/钉钉/群三个结果 |
| 2026-11-24 19:15 | （用户直接指令）图床上的旧 APK 自动删掉；图床也要有一个像 GitHub Pages 那样能直接下最新版的页面 | 图床 APK 改固定名 `latest.apk` + `overwrite=1`（覆盖即替换旧包），图床下载页（`unicanta/download/index.html`）在图床域名下改用 `file_bed` 当主下载；顺带清了历史残留包 | 等 `ci-watch3` 回报 `f6a7d8c` 的 dev/pages 两个 run |
| 2026-11-24 19:40 | （用户直接指令）「提示科学上网那个上面顶部的那个东西，我们要在检测后才能显示吧，没检测它就显示了」 | `BackendHealth` 拆成两级：`suspicion`（任何请求失败，界面不显示）+ `networkTrouble`（确认探测连两次失败才置）；`isReachable()` 不再自己写 BackendHealth（上传预检不再点亮横幅）；`CantaApp` 探测循环改成先确认再显示 | 推送后派 `ci-watch` 盯 debug |
| 2026-11-25 01:15 | （用户直接指令）「老是出现这样，下载了，不自动装的情况」+ 关于页截图（正在安装 4.3.5 dev 430 …90%，下面横幅「上次自动安装没成功」） | 截图 OCR 出关键行；查 `update_reports` 定位到机型 `23113RKC6C`：dev 430 下载 22 次、install 0 次成功、3 次 handoff 全因「Shizuku 没有响应」+「推送到 /data/local/tmp 失败（偏移 0）」；全库 14 天内 261 次安装里 251 次死在偏移 0、257 次 handoff、install/ok 0 行。按三条真因改（T7），推 `7aa5a09` | 等 `ci-watch-7` 回报 debug |
| 2026-11-25 01:52 | —（CI 结论） | `ci-watch-8` 回报：`3d8b5c7` 的 `🏗️ Push Build` run 45450772134 **debug 通过**（Tests + Debug APK success，`app-debug` 28,466,036 B）。T7 收口 | 等用户的 dev 43x 装上去验真机（旧版 dev 428 里的安装逻辑还是坏的，得手动装一次） |

## 卡点

- 需要用户拍板：用户说「还能看到 print 不是 toast」，本会话按「安装失败弹窗 = 打印」处理掉了；若他看到的是别处（例如日志页里的行），需要他说一句在哪看到的。
- 外部依赖：`a95cbe5` 的 CI debug 结论（子代理 `ci-watch-6`）。

## 归档

- 归档条件：本档案所有任务 `已完成` + 验收结论全部通过。
- 归档动作：只有指定代理可以 `move` 到 `session-tasks/archive/` 并在 `README.md` 标 `archived`。
