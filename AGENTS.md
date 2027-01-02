# AGENTS.md — 开发任务默认交付到开发版：独立任务分支 → PR → GA 与独立审核 → 主控合并 → 核实发布。严禁直推 `master`。

**默认自动交付（2027-01-01 用户明确委托）**：每次完成用户要求的仓库修改，除非当次指定仅本地或暂不发布，自动提交并推送独立任务分支、开 PR 到 `master`，由非实现者独立审核当前 SHA，核验 PR 构建、审核回执和所有必需检查通过后 squash 合并。禁止直推 `master`。跟踪相关 GA，核实受影响服务实际部署及开发版发布；未上线明确报告卡点，不把本地修改或合并当成上线。只读、纯数据库数据操作不触发代码部署；稳定版另行确认。

**开始就列全交付步骤。** 修 Bug、改 UI、改单行文案都按 `DSH_WORKFLOW.md` 执行。预览图、本地改动、已提交、已开 PR 或构建通过都只是中间结果。不要等到用户追问才检查是否交付。

**先隔离，再修改。** 核对分支和写集；新任务从最新 `origin/master` 建独立 worktree，续做复用本任务分支。记录启动目录，向子 Agent 传递交付目标和权限边界。工作树不继承未提交规则；若缺少技能，按启动目录的流程交接，不复制到业务分支，不照旧示例直推。

**服从用户限制和宿主权限。** 分析、方案、仅预览、仅本地、纯数据任务不触发远端交付；只要 PR 就止于 PR。提交、推送、合并须有相应明确授权，已获自动交付授权的范围内无需逐步确认。项目规则本身不授予权限。不得擅改保护、凭据、生产数据或发布稳定版。

**交付前必查。** 从启动目录运行 `pwsh -File .dsh/skills/poteto-mode/scripts/delivery-status.ps1 -Worktree <任务目录>`，按结果推进。主控按当前 SHA 核验独立审查、必需检查、实际合并和开发版发布。基线过期重验；监控中断按 run ID 接手。遇到权限或外部阻塞，报告未完成阶段、分支、证据和下一步，禁止把预览或排队当成完成。

**下文如有冲突，以顶部交付规则为准。** 构建限制见第 0 节，分支交付示例见第 3 节。

用户说不认识的快捷词（如 `ga`）时，见**第 8 节**：先按词表理解，猜错就把词和含义登记进去。

> **数据源路由（先看这里）**：按业务分库，别按关键词往旧迁移里找。
>
> | 业务 | 数据源 / 入口 |
> |---|---|
> | 赞助申报、审核、上墙、赞助榜明细 | **Cloudflare D1**：`sponsor_claims` / `sponsor_entries`，查询走 `cloudflare-d1-ops.yml` 的 `query`（database id `3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b`），见第 20 节 |
> | `server/supabase/migrations` 里的 `sponsor_*` | 历史补录/旧实现，不再作为审核与赞助明细的来源 |
> | D1 本地入口 | 先读 `git rev-parse --path-format=absolute --git-common-dir` 返回目录下的 `unicanta-d1.local.md`（若存在）。优先用 `CLOUDFLARE_D1_TOKEN`，备选 `CLOUDFLARE_API_TOKEN`，二选一。GitHub Secrets 不等于本地环境变量；只记名称，不落明文。 |
> | 加入机场（2027-01-01 用户确认） | 默认同时写 Cloudflare D1 `airport_entries`、在线价目 `site/airports/catalog.json` 和内置价目 `composeApp/src/commonMain/composeResources/files/airports_catalog.json`。先查重，已有则更新；邀请链接填 D1 `url` 和两份目录的 `signupUrl`。回读核对，分别报告入库与发布状态。 |
> | Supabase API / 迁移 / 旧表 | 查 `SUPABASE.local.md`，见第 10 节 |
>
> 遇到「赞助 / 审核 / 打赏 / 申报」先默认为 CF D1，不要先查 Supabase。

---

## 0. 铁律：只改代码，构建全部交给 GitHub Actions

本仓库只通过 GitHub Actions 构建。所有修改遵守首行分支规则，子 Agent 不单独合并或发布。

**每次触发 GitHub Actions（GA）后都必须派子智能体监控**，包括推送、手动触发和修复后再次触发。异常要排查并修复，修完再次触发 GA，再由子智能体验证；确认成功才算完成。具体流程见第 3.1 节。

> **先分辨是「改代码/版本」还是「只改数据库数据」**：只改数据（补录赞助、刷票、改行等，不涉及任何代码或 schema 文件）→ 直接写库并回读确认即可，**不要**提交、推送、触发或监控 GA；代码、schema（DDL）及版本修改按顶部的任务分支与 PR 流程交付。

**绝对不做：**

- 不跑 `./gradlew` / `gradle` / `sh gradlew`，任何 task 都不跑（包括 `--version`、`tasks`、`help`、`test`、`assemble*`）。
- 不安装任何工具链：JDK、Android SDK / build-tools / NDK / platform-tools、Kotlin、Node.js、npm / pnpm / yarn、Docker、Gradle 发行版、KVM 之类。
- 不 `apt install` / `brew install` / `sdkmanager` / `mise` / `asdf` / `nix` / `pip install` 去补齐构建依赖。
- 不改 `ANDROID_HOME` / `ANDROID_SDK_ROOT` / `JAVA_HOME`，不往 shell profile、`.env`、`local.properties` 里塞 SDK 路径来"让构建能跑"。
- 不下载 Gradle wrapper 分发包、不预热 `~/.gradle` 缓存。
- 不用"本地跑一下看看能不能编译"当作验证手段。验证手段只有一个：看云端 run 的结论。

**允许做：**

- 读 / 写 / grep 仓库里的源码、资源、文档、`.github/workflows/*.yml`。
- `git status` / `add` / `commit` / `push` / `log` / `diff` / `fetch` / `pull`（见第 3 节）。
- `gh` 查 run、看日志、下 artifact（见第 4、5 节）。
- 如果需要理解某个编译错误，读云端日志，而不是重建本地环境。

**DSH Autopilot**：开发任务默认按 `DSH_WORKFLOW.md` 路由到 `.dsh/skills/poteto-mode/playbooks/autopilot-full.md`。Autopilot 只操作范围明确的独立 PR：独立 owner + 不同写集，PR 指向 `master`，PR workflow 当前 head 绿灯、另一 Agent 对同一 SHA 审核通过后才请求 GitHub squash auto-merge。无用户列明的范围不批量处理；不开直推主分支，不动用户未提交工作，不改权限/保护设置来绕过门槛。feature branch 只跑 PR 检查；合并后的 master 才触发开发版发布，需另核对应 run。

> 环境事实：`gradlew` 无可执行位，且 `ANDROID_HOME` 为空、没有 Android SDK。这是**设计状态**，不是待修的 bug。别去"修复"它。
> 早前笔记里的 `/sdcard/...` 是那台**安卓设备**上的路径（FUSE 挂载）；当前检出在 Windows 上，路径见第 1 节。

---

## 1. 仓库与身份

| 项    | 值                                                                                                                                                                                                                                  |
| ---- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 本地路径 | 当前检出：`G:\trae\respositories\unicanta`                                                                                                                                                                                              |
| 远程   | `origin` → `https://github.com/303562915/unicanta.git`（**canonical**，2026-11-22 用 `gh api` 核过）。若 `git remote -v` 显示 `Canta.git`，那是旧名，GitHub 目前会重定向，但别依赖它：`git remote set-url origin https://github.com/303562915/unicanta.git` 改回来 |
| 默认分支 | `master`                                                                                                                                                                                                                           |
| 构建身份 | `gh` 已登录 `303562915`（scopes: repo, workflow, read:org, gist）                                                                                                                                                                       |

Gradle 模块：`:composeApp`（共享 UI/逻辑）、`:androidApp`、`:desktopApp`、`:webApp`（wasmJs）、`:packages`、`:helper`、`:hiddenApiStubs`。
版本号在 `gradle.properties`（当前 `version_code=239` / `version_name=4.3.0`）；发版前以文件为准，别抄这里的数字。

### Supabase 本地入口

涉及 Supabase API、数据库访问或迁移时，先查阅仓库根目录的 `SUPABASE.local.md`。该文档仅保留在本地，已由 `.gitignore` 排除；其他检出中缺少该文件是正常的。操作所需凭据从环境变量或密钥管理器获取，避免写入文档、源码或日志。

> 赞助业务不在这里：赞助申报、审核、榜单的数据源是 **Cloudflare D1**，见第 20 节。

---

## 2. 工作流清单（唯一的构建入口）

全部在 `.github/workflows/` 下。

| 文件 | 触发 | 干什么 | 产物 artifact |
|---|---|---|---|
| `development-release.yml` 🧪 Development APK | `push` 到 `master` | 构建签名 APK 并发布滚动开发版 | GitHub prerelease `dev` |
| `build.yml` 🏗️ Push Build | `push` 至 master、`workflow_dispatch` | 测试 → debug APK → release APK（有签名 secret 才做；**master 上跳过**，签名 APK 由 dev release 出，避免同一份编译两次） | `test-reports`、`app-debug`（master 上无 `app-release`） |
| `fork-ci.yml` 🔧 Fork CI | 非 master 分支：fork 推送或手动触发，本仓库分支推送跳过 jobs | 先跑 `composeApp/util` 测试，再全量 desktopTest，然后 debug + minified release | `test-reports`、`app-debug`、`app-release` |
| `autopilot-pr-guard.yml` | PR → master；主控登记独立 PASS 后重跑当前 Guard | 核对 PR 状态、head/base、仓库 owner 回执与构建 run | `Autopilot PR Gate` |
| `pull_request_build.yml` 🔍 PR Check | `pull_request` → `master`（opened / synchronize / reopened） | `:packages:desktopTest` + `:composeApp:desktopTest`，再 assembleDebug、desktopJar、wasm 分发 | `app-debug` |
| `release.yml` 📦🚀 | `push: tags: v*`、`workflow_dispatch` | 签名 release APK → 校验和 → attestation → 建 GitHub release（tag push 直接发布；dispatch 传 `keep_draft=true` 才是 draft） | 上传到 release（tag 用推上来的 `v*` tag 名，dispatch 时才用 `v$version_name`） |
| `docs.yml` | `push` 到 `master` 且改 `docs/**`、`release: published`、`workflow_dispatch` | 用最新 `v*` tag 的源码编 WASM，**只验证文档站能构建**（不部署，Pages 归 `pages.yml`） | `docs-site` |
| `pages.yml` 🌐 Deploy download page | `push` 改 `site/**` 或本文件、`release: published`、`workflow_run`（🧪 Development APK 成功）、`workflow_dispatch` | 把 `site/` + `latest.json` + `development.json` 推到 `gh-pages` 分支 | GitHub Pages：<https://303562915.github.io/unicanta/> |
| `apk-handoff.yml` 📤 APK Handoff | 仅 `workflow_dispatch`（`run_id`，`tag` 必须以 `ci-` 开头） | 把某个 run 的 `app-debug` 复制成预发布资产，不构建任何东西 | release 资产 |
| `daily-device-report.yml` 📊 Daily device report | 定时 + `workflow_dispatch` | 钉钉日报（读 `canta_users`；识别率口径见第 9 节）；也被 `pages.yml` 在部署完成后 `workflow_call` 调来发「已发布」通知（带本次更新内容） | — |
| `group-release-notice.yml` 📣 Group release notice | 仅 `workflow_call`（**只被 `pages.yml` 调**） | 下载页部署完成后用 `sender='ai'`（群聊AI）在内测灰度群插一条公告：版本、提交、本次更新、下载页、APK 直链、校验和；同时推 `last_message_at` | — |
| `bug-inbox.yml` 🐞 Bug inbox | `workflow_dispatch`（`conversation_id` / `limit` / `since_id`） | 读 Bug 反馈群的消息（JSON 打日志 + run summary），供 AI 整理问题；见第 13 节 | — |
| `bootstrap-bug-group.yml` 🐞 | `workflow_dispatch` | 一次性/幂等：建「UniCanta Bug 反馈」群并生成邀请码（已跑过，重复跑只会把群号与邀请码再打一遍） | — |
| `db-backup.yml` 🗃️ Community DB backup | 每小时 17 分（UTC，兜底）+ `workflow_dispatch`；真实节奏由外部 cron 打 dispatch（2026-12-02 实测 `gh run list`：**每 2 分钟一次**，`ops/cron-job-org-db-backup.json` 里那份“每天 05:00”已过期）。**但真查库不是 2 分钟**：2026-12-07 加的最小间隔守卫（`⏱️ 最小间隔守卫`）认「最近一轮 Dump 真的 success」的时间，不到 8 分钟就整轮跳过、连 checkout 都不跑——原因是每趟全量导出实测 avg 22 s / max 64 s，每 2 分钟一趟会把 426 MB 免费实例的 CPU 吃满，聊天写入排队（客户端现象就是「发消息转半天」） | 把**用户贡献的社区内容**（**八张表**：方案/票/评论/推荐条目/两项修正/**机场列表与众筹**）导出成 JSON 提交进仓库、给客户端发一份快照，**并镜像到图床**；**内容没变不提交、不镜像**；见**第 16 节**，机场两张的隐私口径见 16.3 | `db-backup`（14 天）+ 仓库里的 `ops/db-backup/`、`site/db/*.json` + 图床 `unicanta/db/` |
| `airport-catalog-sync.yml` ✈️ Airport catalog sync | 每天 UTC 03:23（北京 11:23）+ `workflow_dispatch` | 抓机场价目目录写 `site/airports/catalog.json`，**内容变了才提交**，但**每天都传一次图床**；客户端读序见 16.5 | — |
| `retention-cleanup.yml` 🧹 Release and deployment retention | 每天 UTC 03:00 + `workflow_dispatch` | 仅保留最新正式版、`dev` 开发版和最新成功 GitHub Pages 部署；保留 Git tags、活跃部署和进行中的部署 | — |
| `crowdin_escapes.yml` 🧹 | `push` 到 `l10n_master` | 清 Crowdin 转义后自动提交推送 | — |

> 数据库那一侧（`server/supabase/**`、`server/test/**`、`server/README.md`）
> **只留在本地**，已在 `.gitignore` 里排除，不进公开仓库；迁移与查库在本地做，凭据见 `SUPABASE.local.md`。
> **推迁移没有 CI，唯一路径是手工走 Management API，步骤见第 10 节。**
> 本地备份在 `backups/db-local-only/`。**钉钉日报 `daily-device-report.yml` 照旧留在仓库里跑，不要删。**

关键 task（云端跑的，你**不要**在本地跑）：
`:composeApp:desktopTest`、`:packages:desktopTest`、`:androidApp:assembleDebug`、`:androidApp:assembleRelease`、`:desktopApp:desktopJar`、`:webApp:wasmJsBrowserDistribution`。

产物落点：`androidApp/build/outputs/apk/{debug,release}/`（含 `SHA256SUMS.txt`）。

### 2.1 更新通道与发版节奏（默认策略，不用再问）

**默认：更新最快的是开发版。** 用户说"推个更新""让用户装上最新的"这类默认诉求，一律走开发版
（`development-release.yml` → prerelease `dev`）：PR 合入 `master` 后自动构建，不升版本号、不打 tag、不发稳定版。

**开发版成功发布后清理已合并分支。** 当本次 `development-release.yml` 成功并完成 `dev` 开发版更新后，删除 GitHub 上已合并进 `master` 的远程分支，避免已完成分支长期堆积。只删确认已合并的分支；保留 `master`、未合并分支和仍在使用的分支。该清理是开发版发布后的明确例外：需要等到这次开发版 workflow 结果已知成功后再执行，不要把未成功或尚未完成的发布当作清理条件。

> **客户端默认更新通道 = 稳定版**（`CantaSettings.updateChannelFlow` 的 `ifBlank` 默认值），
> **「自动下载更新包」跟着通道走：稳定版开、开发版关**（切换通道时自动重设，用户之后可手拨，
> 见 `CantaSettings.autoInstallUpdatesFlow` / `setUpdateChannel`）；自动下载安装在两条通道都生效。
> 用户在关于页选过的通道另有一份副本写在公共目录 `Download/Canta/canta-update-channel.txt`
> （`CantaPlatform.savedUpdateChannel` / `saveUpdateChannel`），清应用数据后按那份恢复，不会掉回默认通道。
> 上面"发版节奏"讲的是**你往哪个通道发**，这里是**客户端默认跟哪个通道**，两者别混。

**稳定版：默认每个自然日（Asia/Shanghai）最多发一个。只有用户明确要求，才可在同一天加发稳定版。** 发版前先查发布记录：

```bash
gh api repos/303562915/unicanta/releases \
  --jq '.[] | select(.prerelease==false and .draft==false) | [.tag_name, .published_at] | @tsv'
```

按 `published_at` 换算到上海时间，只统计已发布的正式版（`prerelease=false` 且 `draft=false`）。

- 当天**还没发过**稳定版：按本次发版要求发布一个。每日上限不是自动发版指令。
- 当天**已经发过**稳定版：默认只更新开发版。仅当用户明确要求再发稳定版时，才按本次要求加发；未指定数量时只加发一个。普通「推个更新」、版本号变更或之前的发版要求都不算新的加发指令。

每次发布前确认版本号递增、标签未占用且没有同版本发布正在进行，再执行 `gh workflow run release.yml`（仅预演时传 `-f keep_draft=true`）。发布后记录上海日期和版本号。
稳定版发布后 `pages.yml` / `docs.yml` 会随 `release: published` 触发，这是预期行为，不用手动补。

**连续 push 会让开发版一次都发不出来（2026-12-15 实测）。** `development-release.yml` 用固定 group
`development-release-master` + `cancel-in-progress: false`，实际语义是：①还在**排队**的 run 会被下一次 push
直接顶掉并标 `cancelled`（一个 job 都没起）；②**已经在跑**的 run 会跑完，但它前面那道
`Skip publication if this is no longer master HEAD` 已经为假，于是 `Publish rolling prerelease` /
`Prune old development APKs` / `Mirror APK to the image bed` 全部 **skipped**。净效果：多人/多会话每隔
一两分钟推一次时，**编译验证一直有，发布一次都没有**（`dev` 停在旧 build_number 上，用户拿不到新包）。
所以：要真的让用户装上，先让其它会话停手，等某一轮跑到 HEAD 且发布步骤真的执行；自己还有未提交的改动，
就排在它发布成功之后再推，别去顶那一轮。

---

## 3. 标准工作流：推送、监控、修复与复验

```bash
# 在本任务的独立工作树中执行；仅用于已明确要求提交和推送的任务。
branch=$(git branch --show-current) || exit 1
case "$branch" in ''|master) echo '请先切换至独立任务分支'; exit 1 ;; esac
git status --short
# 核对分支、暂存区及文件归属；将占位符替换为本任务的实际文件。
git add -- '<本任务文件>' && git diff --cached --check && git diff --cached --stat
# 确认暂存区只有本任务的改动后再执行：
git commit -m 'fix: <简述修复>' && git push -u origin "HEAD:refs/heads/$branch"
```

创建或复用目标为 `master` 的 ready PR。`Pull Request Check` 通过后独立审查，主控按 `merge-controller` 记录回执并重跑当前 Guard。只有获准合并且两个 required checks 均通过后才按审核 SHA 请求 squash auto-merge。合并后跟踪 `build.yml` 与 `development-release.yml`，确认 `Publish rolling prerelease` 实际成功。缺少工作流或审核证据时报告阻塞，禁止改为直推。

约定：

- 一次 push 只带一个有意义的改动，方便对照日志定位。
- 提交信息写"修了什么"而不是"改了哪些文件"；这个仓库的历史是「先连续几次 CI 失败、再一次性修好」的节奏，保持同样的可读性。
- 不要为了让 CI 变绿去删测试、跳过测试、加 `|| true`、加 `continue-on-error`、把 `needs` 去掉。要修的是代码。
- 不要 `git push --force`，不要 rebase 掉已推送的历史，不要直接改 `master` 上别人刚推的提交。

### 3.1 每次触发 GA 后：子智能体监控并闭环修复

**触发 GA → 子智能体监控 → 异常则修复并重新触发 → 再监控，确认成功后汇报。**

- 每次触发 GA 后，确保本次操作涉及的每个 run 都有子智能体负责监控。优先按 run ID 跟踪；尚无 ID 时，按工作流、分支、提交 SHA、触发事件和时间定位，只跟踪本次 run。
- 等待 run 完成并检查结论。运行成功则向主智能体回报 run ID、链接和结论；主智能体汇总后结束。
- 运行异常时，子智能体读取失败日志、定位原因并修复职责范围内的问题；主智能体审查修复，提交并推送或按原方式重新触发 GA，并安排子智能体继续跟踪新 run。直到成功；遇到外部故障、权限等实际卡点时，汇报证据和未通过状态，不盲推、不绕过检查。
- 排队或运行中的 run 使用等待/观察，不要重复触发相同工作流；取消或不可判定时明确回报状态与原因，不伪报成功。
- 不在本地执行构建；保持第 0 节所列本地构建禁令。

---

## 4. 取结果 / 取 APK

```bash
gh run list --limit 10
gh run watch <run-id> --exit-status          # 阻塞到结束，失败返回非零
gh run view <run-id> --log-failed            # 只看失败的步骤日志
gh run download <run-id> -n app-debug -D artifacts
```

- 下载后看 `artifacts/app-debug/SHA256SUMS.txt` 与 `*.apk`。
- 发布稳定版：按**第 2.1 节**核对当日记录与用户要求。默认每天最多一个，仅用户明确要求时可同日加发。
- 需要只跑构建不跑其它：`gh workflow run build.yml`（`workflow_dispatch` 手动触发）。

---

## 5. 排查失败：只读日志

1. `gh run view <run-id> --log-failed` 拿到报错段。
2. 按报错定位源码，改，回到第 3 节。
3. 如果错误来自 `composeApp` 的 Compose Multiplatform API 变动（这个仓库近期在跟 compose 1.12 的 API 移除，比如 `toPx()`、`ColorScheme.shadow`、`MinLensWidth` 的类型），优先按新 API 改写调用点，不要降级依赖版本去绕。
4. **不要**因为"想看完整堆栈"就在本地跑一次构建。

---

## 6. 已知问题与坑（改动前先看）

下面第 1–5 条是历史上记在这里的坑，**现在都已经在仓库里修好**，留作对照：再看到别处的旧笔记说"会失败"，以这里的现状为准。

1. **重复构建（已修）**：`fork-ci.yml` 的 job 带 `if: github.ref != 'refs/heads/master'`，master 推送只由 `build.yml` 跑一遍，不再双跑。
2. **`release.yml` 的 secret 名（已对齐）**：它现在读 `CANTA_KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`，与仓库已配置的 secrets 一致，发版不再因 keystore 为空而失败。
3. **数据库那一侧不进仓库（已迁出）**：`server/supabase/**`、`server/test/**`、`server/README.md`
   只留在本地并已 gitignore。`supabase_migrations.yml` **已经不存在了**（2026-11-22 核实：磁盘上没有、
   索引里也没有，只剩 `.gitignore` 里一条过时规则），所以任何"推送自动 `db push`"的说法都不成立；
   改 schema 只能手工推，步骤见**第 10 节**。
   **`daily-device-report.yml`（每日钉钉日报）不在此列，它留在仓库里正常跑。**
4. **action 版本（已统一）**：所有 workflow 都是 `actions/checkout@v4` + `actions/setup-java@v4` + `distribution: temurin`。
5. **`::set-output`（已移除）**：仓库里已无该写法，`VERSION_NAME` 走 `$GITHUB_ENV`。
6. **本地不可构建是刻意的**：没有 SDK、没有 `ANDROID_HOME`、`gradlew` 无执行位。别提交"修 gradlew 权限""加 local.properties""装 SDK"这类补丁。（旧笔记里的 `/sdcard` 挂载限制是**安卓设备**上的事，与当前 Windows 检出无关。）
7. `gradle.properties` 开了 `org.gradle.configuration-cache=true`，新增 Gradle 任务/插件若读取环境变量，需要在任务上声明输入，否则云端会因缓存命中而行为异常。
8. **新增字符串资源必须同时 import 生成的扩展属性**（2026-12-02 踩过，连红三次 CI）。Compose 资源生成的不是
   `Res.string.xxx` 的成员，而是 `internal val Res.string.xxx: StringResource` **扩展属性**（在
   `build/generated/compose/resourceGenerator/.../StringN.commonMain.kt`）。字符串加进
   `composeResources/values/strings.xml` 之后，用它的 `.kt` 文件顶部还要写
   `import io.github.samolego.canta.generated.resources.<key>`，否则编译器报 `Unresolved reference '<key>'`——
   而生成代码里其实已经有了，看起来像"资源没生成"，实际只是没 import。`LogsScreen.kt` 里
   `logs_filter_update` 那几行 import 就是这个原因，不是冗余。

---

## 7. 提交前自检清单

- [ ] 没有新增任何"本地构建脚本"、`local.properties`、SDK 路径、工具链安装步骤。
- [ ] 没有改 `gradlew` 权限位或 wrapper 分发地址。
- [ ] 没有删/跳过测试，没有 `|| true`。
- [ ] 如果改了 `.github/workflows/*.yml`，确认 YAML 可直接解析、`needs` 依赖的 job 名存在、artifact 名与第 2 节表格一致。
- [ ] 如果改了 `gradle.properties` 版本号，说明这是有意的发版动作。
- [ ] 推送后按第 3.1 节交由子智能体监控；交付时报告提交号、GA 链接和最终结论。

---

## 8. 用户快捷词：猜错就学，学完就记（强制）

用户会用他自己的**快捷词**说话。这些词在他这里有固定含义，但对你是陌生的。规则只有四条：

1. **优先按词表理解**。用户说出的词先查本节的表。表里有的，直接按表里的含义理解并动手，不要再问、不要再猜、不要往常见技术含义上套。
2. **猜错立刻纠正，不许含糊过去**。如果你猜了、猜错了、用户纠正了你，这一轮必须做到：承认理解偏了 → 按用户的解释重做 → **把词和含义写进下面的表**。不登记就当作这次纠正没发生。
3. **拿不准先猜，猜完必须落表**。不要因为不认识词就停下问"这是什么意思"；先按上下文猜一版执行，用户一纠正就回填词表。除非猜错会造成不可逆的破坏性操作（删数据、强推、发版），那种情况才先问一句。
4. **默认输入是语音转写来的，先按读音还原意图**。用户的消息常常是**语音识别转文字**后发出来的，中文尤其容易出同音错字、漏字、断句错，技术词也会被写歪（例：`ga` 被识别成「尬」、`刷票` 识别成「刷嫖」、`方案` 识别成「放案」、`部署` 识别成「布署」）。所以：
   - 先把句子在心里「念一遍」，想这句话说出来像什么，再对照词表和当前任务判断，**不要按字面死磕**。
   - **不因为错字就说看不懂、也不要让用户重发**。自己还原一版接着做；只有真歧义会让动作做错时才问一句「你是不是指 X」。
   - **错写不单独登记成新词**。词表记的是用户原意，语音转写造成的不同写法当作同一行的别名处理（写进备注）；反过来，用户投来的怪词先假设是转写误差，不要急着当新快捷词。
   - 涉及路径、包名、SQL、命令这类**必须逐字准确**的东西，别照抄用户口述的版本，用仓库里的真实文件/表名核对一遍再动手。

登记要求：

- 只记**用户实际用过的词**，不预填、不臆造同义词。
- 一行一个词，写成 `| 词 | 含义 | 首次确认时间 | 备注 |`。
- 含义写**用户的原话意思**，不要改写成你以为更标准的术语；必要时把用户原句摘进备注。
- 同一个词后来含义变了，保留旧行并加一行新的，标 `（含义已更新）`，不要静默覆盖。
- 一有纠正就在**同一轮**里改这个文件，不要攒到最后、不要"下次再说"。

### 8.1 词表

| 词 | 含义 | 首次确认时间 | 备注 |
|---|---|---|---|
| `ga` | GitHub Actions —— 工作流相关的所有事（改 `.github/workflows/*.yml`、查 run、看日志、下载 artifact、发版触发） | 2026-11-20 | 不是 Google Analytics，不是 general availability。见到 `ga` 先想到工作流 |
| `ga 开发版` / `最快推送` | 默认更新通道走开发版：由 GitHub Actions 的 `development-release.yml` 在 PR 合入 `master` 后自动出 prerelease `dev`，不等稳定版 | 2026-11-24 | 用户原话：「默认都是最快推送是更新的，ga 开发版」。配套节奏见第 2.1 节：稳定版默认每天最多一个，仅用户明确要求时可同日加发 |
| `action` / `actions` | 同上，GitHub Actions 工作流 | 2026-11-20 | 与 `ga` 同义 |
| `型号` / `机型显示不对` / `他那个vivo和三星` / `他展示的是这个型号` | 「选择机型」列表里的机型芯片显示的是**零售编号**（`SM-F9710`、`PHK110`、`V2337A`）而不是营销名（`Galaxy Z Fold8`、`一加 Ace 2`、`vivo X Fold3 Pro`） | 2026-11-21 | 用户原话：「它展示的是这个型号，对吗？」「我感觉不太对，只有小米才是正确的。和荣耀是正确的」→ 按第 9 节查 |
| `调用他们的日志` / `他们上传的日志` / `数据库里面他们上传的这个` | 后台数据库里 App 上传的机型/设备数据（`plans.market_name`、`plans.codename`、`canta_users.model`、`community_comments.device_model`），不是客户端日志文件 | 2026-11-21 | 用户原话：「你可以调用他们的日志让他们上传上来呀」「如果你这次解决不了，那你下次就去找这个文件，就找数据库里面他们上传的这个日志去分析他们手机是什么」 |
| `刷票` / `刷到45` / `刷到N` | 直接往 `recommend_suggestion_votes` 灌认同票，把某条推荐条目的 agree 数刷到指定值，再 `private.recommend_settle(url)` 让它 `applied`。**不是**把 `private.recommend_votes_needed()` 的门槛数字改小 | 2026-11-21 | 曾猜成「降门槛 50→45」被纠正 |
| `认同` / `认同票` | 推荐投票里的赞成票，即 `recommend_suggestion_votes.agree = true`；反义是「不认同」（`agree = false`） | 2026-11-21 | 同上，用户原话「把那个认同两个票给他刷到45」= 认同票数从 2 变成 45 |
| `影视星球` | 推荐条目 `recommend_suggestions.id = 1`：`name='影视星球'`、`url=https://github.com/303562915/tv`、`author='开发者'`（用户自己那个影视 App 仓库） | 2026-11-21 | 同上。刷票对象就是这一条 |
| `方案` / `方案详情` | 社区里用户提交的**精简方案**，即 `public.plans` 的一行（`plans.title` 是方案名）；「方案详情」= 该方案的详情页（`plan_get`） | 2026-11-21 | 用户原话：「方案详情里面有一个…再一次精简他这一个方案」 |
| `站` / `他现在的站只有两个` / `刷到83` | 方案详情里的**票数**，即 `plan_votes` 里该 `plan_id` 的行数（`plan_get().votes`）；「站只有两个」= 票数很少，「刷到83」= 直接插 votes 行把票数补到 83 | 2026-11-21 | 与「刷票」同义，对象是 `plans`/`plan_votes` |
| `再一次精简` | 某个用户方案的标题名（如 `plans.id=35`） | 2026-11-21 | 用户用方案标题指代该方案 |
| `修正历史` / `描述修正` | 应用详情页里「描述修正」的列表，即 `description_fixes_for(pkg)` 读的 `public.description_fixes` 行（带 `agrees`/`disagrees`/`applied`）；「拉到50」= 往 `description_fix_votes` 灌 `agree=true` 补到 50，「直接通过」= 调 `private.description_fix_settle(pkg)` 让 `applied=true` | 2026-11-21 | 用户原话：「把修正历史的有一条…你把他那个票给他拉到50，直接通过」 |
| `级别修正` / `这个投票` | 应用详情页并排两张卡里右边那张（`ui/screen/LevelFixScreen.kt`）：三个维度（级别 / 后果 / 系统应用）的投票页，读写 `public.level_fix_ballots`。用户说的「加个不知道」= 三个维度各多一项 `unknown`：不进百分比分母、不参与结算、不下发（见 `.github/sql/level_ballot_unknown.sql`） | 2026-11-29 | 用户原话：「级别修正 应用详情 这个投票的应该加个不知道 选项，不然人家选错了怎么办」 |
| `可以删` / `不可以删` | 应用详情页那个包级投票（`AppDetailScreen` 的 `VoteBlock`，读写 `public.package_votes`）。用户说的「再加个不知道」= 第三态 `PackageVerdict.UNKNOWN`：`can_remove` 存 null，不进 yes/no 任何比例（见 `.github/sql/package_vote_unknown.sql`） | 2026-11-29 | 用户原话：「应用详情呢 那个 可以删 不可以删 再加个不知道」。与「级别修正」的「不知道」是两套表、同一套规则 |
| `指定代理` / `你为指定代理agent` / `帮我管理这些回话` | 让当前会话当**多会话跟进者**：管共享台账 `session-tasks/`、给其他会话发任务、验收通过才允许归档，每 10 分钟汇报一次 | 2026-11-24 | 用户原话：「你为指定代理agent,帮我管理这些回话，你去跟进，大部分可以处理，每隔10分钟汇报情况给我」。完整流程见第 14 节。注意「回话」是语音转写的「会话」 |
| `默认是一开的` / `节拍`（含义已更新） | **反过来：默认不开节拍。** 每 10 分钟轮询查台账和 CI 太烧 token、太耗时间；改成事件驱动（CI 出错才介入、状态变了才汇报、用户问才给快照），只有用户明确要求才开定时汇报 | 2026-11-24 | 用户原话：「Action 给它关掉又这样感觉会不会浪费 token？如果出现错误，我们让你主代理去干活，行不行？或者你去分配一个子代理……不用每个任务都去监控，这样太耗时间」。已把第 14.6 整节改成事件驱动 |
| `新电话` / `开启新的电话` | 语音转写的**新会话**（不是打电话）；「新会话应该会建立他的这个文档」= 新会话开工要自动建 `session-tasks/` 档案 | 2026-11-24 | 用户原话：「如果我开启新的电话，他应该会建立他的这个文档吧」。已据此把第 14.1 改成硬规则 |
| `他这个` / `他那个` | 指代**上一轮提到的那款第三方软件/方案**，不是指人、不是指某台设备 | 2026-11-22 | 曾据「他这个不行吗」核实 Dhizuku 卸载能力，我先前结论错了 |
| `开源项目` / `关于页面的那个开源项目` | 关于页（`AboutScreen`）里那一行「开源项目」入口（原本 `about_source_repo` + `REPO_URL`）；用户要求把它改成「最新版本下载」，链接用 `https://303562915.github.io/unicanta/` | 2026-11-24 | 用户原话：「不是让你把关于页面的那个 开源项目 改为最新版本下载 https://303562915.github.io/unicanta/ 这个链接吗」。我先前误以为指的是「更新检查的数据来源」（改成了读站点 json），被这句纠正；现在那一行是 `about_latest_download` + `DOWNLOAD_PAGE_URL` |
| `print` / `打印` | 用户**看得见**的提示（toast）；不是 logcat / 控制台日志 | 2026-11-25 | 用户原话：「所有的那个print都给它改成toast」。理解为：该让用户知道的结果要弹 toast，而不是只写日志。技术日志（`LogUtils` / `PlatformLog`）不算 `print`，不用改 |
| `可卸可停的` / `可卸 / 可停标记` | 应用列表「已安装」那一格每行末尾两枚能力标记：卸载（`可卸`/`卸不了`/`卸?`）与停用（`可停`/`停不了`/`停?`），判断在 `capabilityOf`（`data/app/PackageCapability.kt`）。**出厂关**，开关在应用页右上角菜单里「日志」上面那一行 | 2026-11-30 | 用户原话：「这个可卸可停的 能不能默认不显示 搞个按钮开关在菜单那 就在日志那」。他要的是**预先判断**（这个包在当前通道下能不能卸/能不能停），不是再加一套权限说明卡 |
| `勾选` / `搞一个勾选，再选其他的` | 应用列表右上角的筛选菜单要**原版 Canta 那个形态**：第一行是「仅显示系统应用」的**勾选框**，下面才是「分类」展开列表（用户原话「是选系统应用还是用户应用」）。**不是**把"系统/全部"塞进按钮循环里去表达 | 2026-11-30 | 用户原话：「你不是应该搞一个勾选，再选其他的吗？是选系统应用还是用户应用那你如果搞不来的话，你还是按照原来的那种方法吧？」。我先前把系统/全部做成按钮的循环状态、菜单里没有勾选框，理解偏了；现在 `FiltersMenu.kt` 是「勾选框 + 分类子菜单」，顶栏按钮的四态循环保留 |

| `发帖` / `发帖必须要求` | 发帖必须要求：发帖人不要水帖，文字部分（正文）要大于 100 字符。已落地：后端 `post_add` 加 `char_length(btrim(body_text)) <= 100` 即拒、前端 `PostsSection.publish` 同样挡 | 2026-12-01 | 用户原话：「发帖必须要求 发帖人不要水贴文字部分要大于100字符」。只挡发帖，不挡回帖；存量短帖不动 |
| `搞个帖子` / `发那个影响指纹啥的` | 在社区发一篇「删了会导致功能受影响的应用清单」帖子：删掉这些系统应用会让功能失效（如 `com.tencent.soter.soterserver` → 微信指纹支付失效）。「影响指纹」= 影响指纹支付这类功能，**不是**设备指纹/账号指纹 | 2026-12-29 | 用户原话：「不是 我的意思是 发那个 影响指纹啥的 就是删除那些会导致影响功能 比如微信支付指纹 啥的」。曾误读成「AI 代发/设备指纹」并错发过一帖 `1798523086949386`（已删）；正确帖 `1798523730804482` |

| `科学` / `科学里面排第一` | 「推荐」页最前面那一组分类，即 `Recommendations.CATEGORIES` 的第一个键 `vpn`（界面叫「科学上网 / Proxy and VPN」）。「科学里面排第一」= 把条目插在 `recommended_apps.json` 里 `vpn` 组的最前面（`grouped()` 按数组顺序出组内顺序，DB 上榜的 pinned 永远排在 shipped 之后，所以必须改打包目录，光插库不够） | 2026-12-04 | 用户原话：「v3ray … 加入软件推荐 … 科学里面排第一」。同句里的「和雹」按语音转写处理，未确认指向 |

| `V3` / `v3ray 改名叫 V3` | 推荐页那条 `https://github.com/303562915/v3ray` 的**显示名**就叫 `V3`：`recommended_apps.json` 的 `name` 与 `mark` 都写 `V3`，`v3ray` 只留在 `id`/URL/仓库名里 | 2026-12-04 | 用户原话：「不是让你改名叫 V3 吗」。第一次交付填的是 `v3ray`，被纠正 |

| `V3 改成 v3ray`（含义已更新） | **推翻了 2026-12-04 那条**：推荐页那条 `https://github.com/303562915/v3ray` 的显示名要写 `v3ray`（小写，跟仓库名一致），不是 `V3`。`recommended_apps.json` 的 `name` = `v3ray`、`mark` = `v3`；数据库 `recommend_suggestions` 里那条（id 53）也一起改成了 `v3ray` | 2026-12-15 | 用户原话：「再把v3改成v3ray图标也要更新一下」。同句还要求换图标：v3ray 仓库 2026-12-11 换成了新鸟形 logo（`mipmap-xxxhdpi/ic_launcher*.png` 与 `fastlane/.../icon.png`），旧的 `ic_launcher-web.png` 还是 2023 年 v2rayNG 那张，别再拿它当图标源 |
| `分享方案` / `分享 方案 哪些软件 可以在数据库收入`（含义已更新） | **推荐页自己那条胶囊底栏的第三格**（不是主底栏！）：`RecommendationsScreen` 里 `TAB_SHARE = 2`，第一格目录、第二格投票、第三格分享。用户把自己这台手机**留着用**的软件勾成一份清单，存进 `public.shared_plans`（jsonb 清单 + 推荐票），别人能看、能点「推荐」。**不是**「方案」那一页（`plans` = 要卸掉什么）。表单是**从下往上滑的 ModalBottomSheet**，同一页「推荐一个应用」的表单也改成了底表 | 2026-12-15 | 第一版错放在主底栏（`Screen.Share` + `BarKey.SHARE`）被用户纠正，原话：「分享根本不是在这里，在软件推荐页面那个底栏啊，然后弹窗也是上弹出那种」。落地：`data/community/SharedPlans.kt`（模型 + Store，走 `CommunityRpc`）、`ui/screen/SharePlansScreen.kt`（`SharePlanSection` + `SharePlanSheet`）、迁移 `server/supabase/migrations/20261215160000_shared_plans.sql`（已手工推：`shared_plans` / `shared_plan_add` / `shared_plan_vote`）。主底栏与设置页槽位已还原 |
| `Stellar`（含义已更新，2026-12-19 拆分） | 推荐目录拆成两条：**Stellar** = `roro2239/Stellar`（基于 Shizuku 的深度定制特权 API 框架，`id=stellar`、包名 `roro.stellar.manager`）；**AppMarket** = `HSSkyBoy/AppMarket`（多源应用商店，`id=appmarket`）。旧条目把 Stellar 当成 AppMarket 的别名，已解除并在 `aliases` 中删掉 `Stellar`。客户端现在优先读 D1 的 `recommended_apps_catalog`（`/api/v1/recommended-apps`）并落盘缓存，随包 `recommended_apps.json` 只保留作种子与测试数据。 | 2026-12-19 | 用户原话：「为什么有appmarket app market不是另一个软件吗」「那你不得改吗」「优先肯定找cf数据库的」「当有网络的时候，他就去从数据库里面拿，当没有网络的时候，我们从已经缓存的里面去加载」。两条现在已在 D1 种子与客户端远端目录中分离。 |
| `雹` / `冰雹` | 冻结工具 **Hail**（`com.aistra.hail`，推荐目录 `id=hail`、分类 `system`）：用户按中文昵称叫它「雹」。「是不是没有雹这个软件的推荐」= 查 Hail 在不在推荐目录里 | 2026-12-05 | 用户原话：「帮我查一下是不是没有雹这个软件的推荐帮我加一下」。旁证：`ops/db-backup/comments.json` 里有用户写「我雹冻结」= 用 Hail 冻结。条目本来就在（系统分类第 4 条），缺的是**搜得到**：已给条目加 `aliases: ["雹","冰雹"]`，并让 `RecommendedApp.matches` 一并匹配 `aliases` |
| `啾咪`（语音转写误写） | 推荐软件 **揪咪**（`ybblab/Jiumi`，推荐条目 id=28）：显示名统一为「揪咪」 | 2026-12-17 | 用户原话：「推荐软件的，啾咪错了名字是揪咪」 |

> `ga` 默认指 GitHub Actions；上下文明显在谈别的（统计分析、灰度发布）时以当轮为准，判断依据写进备注。

---

## 9. 机型名显示：零售编号 vs 营销名

用户说的「型号不对」「怎么显示的是这个型号」，指的是**机型芯片标题显示零售编号而不是营销名**。链路如下，四层依次回退：

1. **UI**：`CatalogModel.label` / `Plan.deviceLabel` / `DeviceProfile.displayModel` 都是 `marketName.ifBlank { model }`
   （[DeviceCatalog.kt](composeApp/src/commonMain/kotlin/io/github/samolego/canta/data/community/DeviceCatalog.kt)）。
2. **后端** `plan_catalog()`：`plans.market_name` → `private.model_names`（评论区学到的名字）→
   `private.device_names`（人工/迁移种下的名字）→ 同 codename 的别的行借一个 → `''`
   （种子迁移 `20261121150000_device_name_seed.sql`，只在本地 `server/supabase/migrations/` 下）。
3. **上传**：`plans.market_name` 只有上传那台手机自己报才有，由 `marketNameOf(props)` 读系统属性
   （[DeviceContext.kt](composeApp/src/commonMain/kotlin/io/github/samolego/canta/util/DeviceContext.kt) 的 `MARKET_NAME_PROP_KEYS`）。
4. **各厂属性不同**：
   - 小米 / 荣耀：`ro.product.marketname` 有 → 正常，芯片显示名字。
   - vivo / iQOO：`ro.vivo.market.name`；OPPO / realme / 一加：`ro.oppo.market.name`、`ro.vendor.oplus.market.name`（中）、`ro.vendor.oplus.market.enname`（英）。这些键不读，上传就是空。
   - 三星 One UI：**没有名字属性**，机器里只有 `SM-xxxx`；只能靠查表。

**再遇到「某台机器显示编号」，按这个顺序处理**（不要先去翻客户端日志，那里没有）：

```sql
-- 1. 谁没有名字（凭据与连法见 SUPABASE.local.md + 第 10.1 节）
select brand, model, coalesce(codename,'') as codename, rom, rom_version, sdk
  from plans where coalesce(market_name,'') = '' order by brand, model;
```

2. 有 codename / 型号 → 查这台机器到底是什么（三星型号可查 `doc.samsungmobile.com/SM-XXXX`）。
3. 没属性可读的（三星这类）：往 `private.device_names` 插一行即可，**不用发版**：

```sql
insert into private.device_names (model, market_name, source)
values ('sm-xxxx', 'Galaxy ...', 'manual')
on conflict (model) do update set market_name = excluded.market_name, updated_at = now();
update plans p set market_name = d.market_name
  from private.device_names d
 where coalesce(p.market_name,'') = '' and lower(p.model) = d.model;
```

4. 属性名对不上（vivo/一加这类）：改 `MARKET_NAME_PROP_KEYS`，手机下次上传/评论就自带名字；
   已上传的旧行靠第 3 步补。
5. 验证：`select brand, model, market_name from plan_catalog() where model in (...);`

**日报「总人数 / 有型号」怎么读**：这两个数出自 `canta_users`，不是 `plans`。`canta_users.model`
以前只有打开「社区/安全规则」页触发 `user_login` 才写，所以 2026-11-21 实测 594 人里 549 人空
（92%），那个「有型号 45」= 打开过社区页的人数，**不是**识别率。从 `20261121160000_identity_bind_model.sql` 起 `identity_bind` 随身份一起收 `model`/`codename`，装机即上报（迁移只在本地）。识别率要看 `plans`：
`select count(distinct model) filter (where coalesce(market_name,'') <> '')::float / count(distinct model) from plans;`

---

## 10. 数据库迁移：没有 CI，只有手工一条路

`.github/workflows/supabase_migrations.yml` **不存在**（2026-11-22 核实：磁盘上没有、git 索引里也没有），
`server/supabase/**` 整个不进仓库。所以「推送迁移 → CI 自动 `db push`」这件事**从来没有发生，也不会发生**。
改 schema 的唯一路径是手工推，下面是实际用过、验证过的那一套。

### 10.1 连上去（本机没有 supabase CLI / psql / docker）

```powershell
$root = 'G:\trae\respositories\unicanta'
$txt  = Get-Content (Join-Path $root 'SUPABASE.local.md') -Raw
$pat  = [regex]::Match($txt,'sbp_[0-9a-f]+').Value
$ref  = [regex]::Match($txt,'Project Ref\s*\|\s*`([a-z0-9]+)`').Groups[1].Value
$h    = @{ Authorization = "Bearer $pat"; 'Content-Type' = 'application/json' }
function Q($sql) {
  $b = @{ query = $sql } | ConvertTo-Json -Compress
  Invoke-RestMethod -Uri "https://api.supabase.com/v1/projects/$ref/database/query" `
    -Method Post -Headers $h -Body $b -Proxy $env:HTTPS_PROXY
}
Q 'select 1 as ok'   # 先证明：地址通、token 对、代理没坏
```

`api.supabase.com` 必须走 `$env:HTTPS_PROXY`，否则报 SSL 握手失败。

**多语句是支持的，而且走隐式事务（2026-11-23 实测）**：把整段 SQL 拼成一条 `query` 发过去，Postgres 在
simple query protocol 下把它们当**一个隐式事务**执行——中途任一条报错则全部回滚。实测：发
`create table _atomic_probe; select 1/0;` 之后表不存在，证明原子。所以推迁移时**整包发一次**，
不要逐条发：逐条发会在 `drop function` 和 `create function` 之间留出空窗，那段时间线上调这个函数就是 404。
整包发没有空窗，也不可能留下半成品。

> 早前这一节写的是「一次请求只能带一条语句」，那是错的（从未验证过）。真正需要注意的是**拆语句用于核对**
> （看每条边界对不对），不是用于发送。

### 10.2 推一个迁移：七步，顺序不能换

1. **备份要被替换的东西**：函数就
   `Q "select pg_get_functiondef('public.xxx(sig)'::regprocedure) as d"`，写进
   `backups/db-local-only/<name>_before_<date>.sql`。
2. **数行数**：`Q 'select count(*) from public.<table>'`，把数字记下来。
3. **核对语句边界**：带 `$$ … $$` 的 `create or replace function` **不能按分号硬拆**。
   按顶层关键字切块（`create or replace function …` / `revoke …` / `do $$ … $$;`）**只是为了核对**
   每条边界对不对、有没有漏掉 `grant`、`$$` 是否配成对——**不是**为了逐条发送。
4. **整包发一次**（见 10.1）：把整个文件当一条 `query` 发过去。隐式事务保证要么全成、要么全回滚，
   中间没有 `drop → create` 的空窗。**不要逐条发**，那会把空窗留到线上。
5. **再数一遍行数**，必须和步骤 2 一样。不一样就是出事了，立刻用步骤 1 的备份回滚。
   `canta_users` 例外：它是真实装机表，会自己增长，要按 `created_at` 判断是注册还是迁移副作用。
6. **验定义真的换了**：`pg_get_functiondef(...)` 里能搜到新逻辑的关键字；或查
   `pg_proc` 的 `pg_get_function_identity_arguments` 看新参数在不在。
7. **空跑一次**：拿明显无效的入参调一次，确认走的是拒绝分支、不抛异常。
   注意有些函数对空参数是 `raise exception` 而不是返回 false（比如 `message_send` 的空正文），
   那也算走对了分支，但要看清异常是不是**你自己改出来的**。挑无副作用的入参（假号码 + 不存在的 id）。

### 10.3 不要做的事

- 不用 `delete` / `drop` 来「重置后重建」：`plans`、`community_comments`、`canta_users` 是真数据。
- 不把 `server/supabase/**` 加进仓库来「让 CI 推」——那是把 live 服务的 schema 公开。
  真要走那条路是独立决定，先算清代价：git 历史永久留痕，推上去撤不回来。
- `server/supabase/ops/` 里的脚本会删数据（`purge_plans` 清空全部方案与方案评论），
  只在明确要清空时手工跑。

### 10.4 写接口限速（2026-11-22 已上线）

`private.write_rate` + `private.throttle_write(bucket, max, window_seconds)`，按**来源 IP**
计数（`x-forwarded-for`，取不到就 `cf-connecting-ip`，都没有记成 `unknown`）。

九个写函数开头各多了一行 `perform private.throttle_write('<bucket>', <max>, 60)`：
`plan_submit` 5、`comment_add`/`comment_delete`/`description_fix_vote`/`recommend_suggestion_vote`
各 20、`plan_vote`/`package_vote` 各 30、`comment_like` 40、`inbox_seen_mark` 60（每分钟）。

要点：

- **按 IP 不按自报身份**：九个函数的身份全是客户端自报（`p_voter` / `p_owner` / `p_author_id`
  / `p_plan->>'owner'`），按自报值限速等于没限。
- **不改签名、不改返回、不改既有分支**，所以现有客户端一行不用动。
- **只管 RPC 层**：直接连库灌行（手动运维、`insert`）不受影响——那些没有 `request.headers`。
- 变量不能叫 `ip`：`private.write_rate` 有同名列，PL/pgSQL 报 42702 ambiguous。
- 改函数的做法：先用 `pg_get_functiondef` 取线上原文、插一行、再 `create or replace` 回去；
  原文备份在 `backups/db-local-only/functions-before-throttle/`。

### 10.5 身份 token 收口（2026-11-23 第一批已上线）

`20261123110000_identity_token_write.sql`：`private.identity_of(token)` + 17 个写函数（社交 14 + 方案/投票/评论 3）
末尾加 `p_token text default ''`，身份取 `coalesce(private.identity_of(p_token), 自报值)`。

- **必须是 drop 旧签名再建新的**，不能用 `create or replace`：多一个参数就是新重载，PostgREST 会报
  `Could not choose the best candidate function`。drop 带走 grant，末尾的 DO 块会重发 anon/authenticated。
- **灰度靠两件事撑着**：`p_token` 有默认值（老客户端不带也能调）、`identity_of` 查不到返回 **null 而不是抛错**
  （认不出来就退回自报）。**别把这两条改掉**，否则线上老客户端直接挂。
- **顺序固定：服务端先、客户端后**。客户端接线在 `CantaApp.kt` 的两个仓储构造（`identityToken = { DeviceIdentity.ensure(...) }`，
  提交 `7cc728c`）。反序会让新客户端在旧库上报 `function ... does not exist`。
- **还没收的**：`comment_like`、`package_vote`、`description_fix_add`、`description_fix_vote`、
  `recommend_suggestion_add`、`recommend_suggestion_vote` 六个仍信自报，配方同上。
- **还没做"强制"**：现在认不出仍退回自报。要收紧得等所有在线客户端都升级完之后单独一轮。
- 回滚材料：`backups/db-local-only/functions-before-identity-token/functions_before_20261123.sql`（17 个函数原文）。

### 10.6 封号 + 社区内容码住（2026-12-07 上线）

**一张表管两件事**：`private.canta_bans` 一行封一个目标，`token` / `device_key` / `user_id` 至少一个非空。

- 有 `token` / `device_key` → `identity_of` 抛 `account banned`、`identity_bind` 拒绝，那台机器停在 `BannedScreen`（离线生效）；
- 有 `user_id` → 社区侧把这个人写的评论与方案码住（只影响别人的界面，不删数据）。

**公开名单**：`public.banned_identities()`（anon 可调，`20261207010000_public_banned_identities.sql`）
只输出 `id / reason / at`，**不带 token 与 device_key**。客户端 `data/community/BannedUsers.kt` 启动拉一次、
缓存 10 分钟，`flow` 驱动重组；没拉到就继续用手上那份，不清空。

**客户端三处表现**（封了谁自动生效，不用逐页接线）：

| 位置 | 文件 | 表现 |
|---|---|---|
| 头像 | `ui/component/UserAvatar.kt` + `BannedMark.kt` | `PersonAvatar` 自己查名单 → 红圈 + 斜杠 + 角上「封」字章，全站头像一致 |
| 评论 | `ui/component/CommentThread.kt` | `CommentRow` / `MyCommentRow` 正文换灰条骨架 + 名字旁「已封」章，不给「展开」 |
| 方案 | `ui/screen/SafetyRulesScreen.kt`（`PlanCard`）、`PlanDetailScreen.kt` | 列表换骨架卡（不可点）；详情页整页只留封禁说明 |

**封一个人**（连库见 10.1；`device_key` 按 token 从 `canta_device_keys` 取，换 token 也绕不过）：

```sql
insert into private.canta_bans (token, device_key, user_id, name, reason)
select left(u.token,120), k.device_key, u.id, coalesce(u.name,''), '社区违规：…'
  from public.canta_users u
  left join public.canta_device_keys k on k.token = u.token
 where u.id = <ID>
   and not exists (select 1 from private.canta_bans b where b.user_id = <ID>);
notify pgrst, 'reload schema';
```

**解封**：`delete from private.canta_bans where user_id = <ID>;` → 客户端下次启动清掉本机档案，名单里也不再码住。

坑：`canta_bans_user_idx` 是**普通**索引，不能建唯一索引——线上已有同一 `user_id` 的两行（换过 token 记了两次），
名单那边用 `distinct on (user_id)` 去重。

---

## 11. dependabot 告警：先分级，再动手

2026-11-22 的教训：`ws` 那条 high 告警（dev server 的传递依赖）花了 5 轮交互、4 次 CI
才关掉，而当天的真问题（删评论越权，能删别人的评论）只用了两三步。**严重度标签不等于优先级，
要按"有没有进用户的运行路径"分级。**

### 11.1 三类，处理强度完全不同

| 类 | 判断 | 处理 |
|---|---|---|
| **进运行路径** | `composeApp` 的 `wasmJsMain` npm 依赖（`@yume-chan/*`）、`androidMain`/`commonMain` 的库、`helper` | 认真修，带验证 |
| **只在构建/dev 工具链** | `ws`、webpack 那层、yarn 自己、`kotlin-js-store/**` 里的锁 | **一步升得上就升；升不动就记成已知项，不追** |
| **只在测试依赖** | `kotlin-test`、`ktor-client-mock`、pglite | 不管 |

判据一句话：**这个包会不会出现在用户手机或用户的浏览器里加载的产物中？** 不会，就当第二类。

### 11.2 第二类的成本上限（硬规则）

- 最多 **2 次 CI 试错**。第 3 次之前必须已经从文档/源码确认了 API 名，不能靠盲改试。
- 仍升不动 → 在本文档第 6 节加一行「已知项 + 为什么升不动 + 影响面」，**收工**。
- 不要为它建分支跑全量验证；本地读源码能确认的，不要推 CI 试。

### 11.3 `kotlin-js-store/wasm/yarn.lock` 的两条铁律

1. **不要手改**。`kotlinWasmStoreYarnLock` 会校验，改了必红：
   `Lock file was changed. Run the kotlinWasmUpgradeYarnLock task`。
2. 要抬版本只能：① 在 `composeApp/build.gradle.kts` 里加 yarn resolution，
   且必须挂 **wasm** 的扩展 —— `withType<...targets.wasm.yarn.WasmYarnPlugin>()` +
   `the<...targets.wasm.yarn.WasmYarnRootExtension>()`（挂 js 的 `YarnPlugin` 编译能过但**不生效**）；
   ② 跑 `wasm-lock-upgrade.yml` 拿到工具链重算的锁，下载后提交。
   注意 `settings.gradle.kts` 里 `rootProject` 是 `Settings` 不是 `Project`，那段写不进去。
3. 摘掉锁里某条再重算，只能用来**证明**范围不接受新版本，不是修法。

---

## 12. 应用更新：检查 → 下载 → 安装

入口是**「关于」页**（`AboutScreen`）的「检查更新」卡片 + `CantaApp.kt` 里的启动自动更新。改之前先读这一节。

### 12.1 文件与职责

- `ui/screen/AboutScreen.kt`：关于页更新卡片、下载/安装调用方、进度条与阶段文字。
- `ui/screen/UpdateChecker.kt`：查发布（API 失败退 release 页）、`UpdateState` 状态机、`downloadRelease*`。
- `core/CantaPlatform.kt`：`downloadUpdate` / `installUpdate(path, onStage)` / `requestInstall`、`InstallStage`。
- `androidMain/.../AndroidCantaPlatform.kt`：真下载（断点续传、重试）与 `pm install` 四条通道。
- `util/UpdateReport.kt` + `util/PackageTelemetry.recordUpdate`：上报载荷与发送入口。
- `server/supabase/migrations/20261124140000_update_reports.sql`：`update_reports` 表 + RPC + 视图（本地文件，手工推）。

### 12.2 文案与进度：百分号在代码里拼，安装只有阶段

Compose Multiplatform 的格式化**只认 `%N$s` / `%N$d`**（`replaceWithArgs` 正则 `%(\d+)\$[ds]`），
**不认 `%%`**——资源里写 `%1$d%%` 屏幕就是 `42%%`；`%1$02d` 这种补零也不认。所以 `about_downloading`
只写到 `%1$d`，**百分号在代码里拼**；任何新文案照此办理。

- **下载**：`UpdateState.Downloading(progress)`，0–100；`DOWNLOAD_PROGRESS_UNKNOWN(-1)` = 服务器没给
  `Content-Length`，画不确定进度条、不写数字。
- **安装**：`UpdateState.Installing(version, path, stage, percent)`。`pm install` 不报进度，只有
  `InstallStage.PUSHING`（base64 推到 `/data/local/tmp`）有真实百分比，其余是 `INSTALL_PROGRESS_UNKNOWN`
  + 阶段文字（`about_install_stage_*`）。加阶段：`InstallStage` 加枚举 → `installUpdateLocked` 里
  `onStage(...)` → `AboutScreen.installStageLabel` 加映射（`values/` 与 `values-zh-rCN/` 都要）。
- **顶栏常驻进度**：`ui/update/UpdateProgress.kt` 只存一份 `active: Item?`，`UpdateCenter.state` 的 setter
  每次赋值都 `UpdateProgress.sync(value)`（改状态只那一处，卡片与顶栏不会一个动一个不动）；`FlTopBar`
  读它画一行小字 + `FlProgressBar`，所有用 `FlTopBar` 的页面自动有（`ChatScreen` 自绘顶栏没有）。
- 该让用户知道的失败都要 toast（第 8 节 `print`）：`installUpdateLocked` 每条通道被拒时
  `LogUtils.w` + `toast("$channel 装不上：…")`（`toast()` 自带 `withContext(Dispatchers.Main)`）。

### 12.4 诊断上报：每一步结束写一行到 `update_reports`

每次检查/下载/安装结束都上报：`PackageTelemetry.recordUpdate(stage, outcome, channel, version, code,
reason, detail, progress, bytes, elapsedMs)` → `POST /rest/v1/rpc/update_report`；上报点在 `AboutScreen`
与 `CantaApp`。**不受「分享匿名卸载数据」开关控制**（只含应用版本、失败 code、阶段、机型、ROM，没有
token/账号/包列表），所以照发、别加 `analyticsEnabled` 判断。载荷 `v=1`，后端校验 stage/outcome 并截断
文本（reason 400 / detail 2000）；表只经 RPC 写（RLS 开、无 policy、`revoke all from anon/authenticated`）。

```sql
-- 连库见 10.1
select received_at, stage, outcome, code, model, rom, rom_version, sdk, canta_version, reason
  from update_reports where outcome='failed' order by received_at desc limit 50;
select * from update_failure_summary where outcome='failed' order by reports desc limit 50;
```

code：检查 `UpdateFailure`（RATE_LIMITED/TIMEOUT/NETWORK/SERVER/NO_RELEASE/MALFORMED）、下载
`UpdateDownloadFailure`（NETWORK/TIMEOUT/STORAGE/UNSUPPORTED/UNKNOWN）、安装 `REFUSED_ALL_ROUTES`
（`detail` 是四条通道各自的原文）、`NOT_READY`（运行时没就绪：没运行/没授权/没响应，等 20 s 重试、最多
2 次，**不算**这一版装不上）、`handoff`（交给系统安装器）。

**两个发作过的真因（2026-11-25 修，`InstallAttempt.retryable` 就是为它们分的）**：

1. 把「环境没就绪」当「这个包装不上」：旧逻辑任何失败都写 `skippedAutoInstallVersion` 并甩给系统安装器，
   启动时 Shizuku 还没起来就钉死一版。现在只有 `pm` 真拒绝（`INSTALL_FAILED_*`、包名不符）才兜底。
2. `binder.transact` 无超时：用户服务半死不活时永不返回，界面停在「正在安装…90%」。`ShizukuShell.run`
   现有 `timeoutMs`（默认 30 s，`pm install` 180 s）。
3. root 门槛用 `rootMayBeAvailable()`（Magisk/KernelSU 的 `su` 在文件系统上看不见），且 root 装不动时
   先 `cp` 到 `/data/local/tmp` 再 `pm install`（`pm` 读不了 FUSE 上的 `Android/data`）。

`NOT_READY` 里三条通道同时写「Shizuku 没有响应」= **用户服务绑不上**（`pingBinder()` 真、`getUid()!=-1`，
但 `bindUserService` 连不上），三个来源：同进程两个 `ShizukuShell`（已改成 `.shared(context)`）、
省电策略杀用户服务、管理器 < 13.1（没有 `bindUserService`）。原文写在 `TweakRun.output` →
`update_reports.detail`，所以看报告就能判是版本、权限还是进程起不来。

### 12.5 排查顺序 + 日志页「更新」筛选

1. 查 `update_reports` 同机型的 `stage`+`code`+`detail`：`check` + RATE_LIMITED/NETWORK/TIMEOUT → 代理/
   出口 IP，不是应用 bug；`download` + NETWORK/TIMEOUT 且进度很低 → 节点断流，`STORAGE` → 磁盘满；
   `install` + REFUSED_ALL_ROUTES → 读每通道原文（`INSTALL_FAILED_UPDATE_INCOMPATIBLE` = 签名不同，
   F-Droid 装的那个；`Shizuku 没在运行` = 运行时掉了）。
2. 版本没变却说没更新 → 看 `check/ok` 的 `version` 与 `skippedAutoInstallVersion`。
3. 手机上看整轮：日志统一 `LogUtils.UPDATE_TAG`，日志页 chip 选「更新」就是时间线（检查 → 下载 → 试通道 →
   哪条装上）；安装会换进程，故 `UpdateLogFile.android.kt` 追加到 `filesDir/update-log.txt`（> 256 KB 截到
   400 行），带 `·上次` 的条目来自它，展开复制即 `update_reports.detail`。

**红点（`updateDotVisible`）只能说当前通道的事**（2026-12-15 修，`a760e056`）：

- 唯一写入点是 `CantaApp.kt` 里那段 `LaunchedEffect(updateChannel, countTick)`，读下载页 JSON、比
  `isNewerThanInstalled()`、写内存 + 落盘。日志页里的一行 `红点：dev 4.3.48 (dev 1731) → 有更新/已是最新`
  就是它的结论（`UPDATE_TAG`）。
- **不要把 `autoInstallUpdates` 放回提前 return 的条件**。以前是 `if (updateChannel == null || autoInstallUpdates) return`，
  后果是「自动下载更新」开着时红点永不重算：在稳定通道亮过一次、落盘 `true` 之后，人切到开发版、甚至装上最新
  开发版，红点还原样亮着，重启也不掉 —— 用户原话「我选的开发版，还是有红点」。红点说的是「有没有比手上这份
  新的发布」，与谁去下无关。
- 通道切换（`settings.updateChannel`）会让这段 effect 重启；`AboutScreen` 那边同一时刻调
  `updateCenter.onChannelChanged()` 清下载状态，两件事互不替代。

### 12.6 安装通道顺序：Q+ 上 `pm` 读不了 FUSE（2026-11-28）

`pm install` 由 **system_server** 执行，Android 10 起 SELinux 禁它读 FUSE（`avc: denied … tclass=file`），
所以 `应用目录` / `下载目录` 两条在 Q+ 上**注定失败**。现在按能不能成排：① Q+ 先 `stageInDownloads`
取公共路径 + `installViaTmpCopy`（**一次 `cp`** 到 `/data/local/tmp` 再 `pm install`）；② 不行退
`installViaTmp`（base64 分块推送，慢但通）；③ 再不行 `tryChannel(quiet = true)` 试 FUSE 两条（只写日志
不弹 toast）；④ 全不成 → root → 系统安装器。Q 之前无 scoped storage，保持原顺序；一次成功时 `attempts`
为空，全程零红字。

### 12.7 图床（国内线路）：源顺序、上传、速度（2026-11-28）

- **客户端**：`UpdateRelease.mirrorUrl` 来自清单 `file_bed`；`downloadRoutes()` = 图床 → 清单 `file` →
  按 tag 拼的 GitHub（去重）。逐条试，404/连不上就换下一条，`onSource` 让界面标「国内镜像 / GitHub」；
  一个源一个 `.part` 名（`…-s1.apk`），**跨源不续传**。`UpdateState.Downloading` 带 `source` +
  `bytesPerSecond`（400 ms 采样，`formatDownloadSpeed`），显示 `国内镜像 · 正在下载… 45% · 2.4 MB/s`。
- **工作流**（地址 / Token / 根目录从 `ImageBed.kt` 常量 `sed`，不另抄）：`development-release.yml` 传
  `apk/latest-<构建号>.apk`（push master 且 `is_head`，只差快照 JSON 也算）；`release.yml` 传
  `apk/stable-<tag 去 v>.apk`（`keep_draft != true`）；`pages.yml` 不传 APK，只探测 + 镜像下载页与两份 json。
  两边都回读比对 sha256，不匹配只 warning（客户端回退 GitHub）。图上**留当前 + 上一代**、更老的删：
  旧清单指向的对象一删就 404 → 掉回 GitHub，国内那条极慢，正是「怎么比浏览器慢多了」的一半来源。
- **坑**：消费 `file_bed` 的代码 **4.3.15 才有**；4.3.14 及更早、以及「升到 4.3.15 的那一次」都仍走 GitHub。
  图床单流慢过浏览器是常态（浏览器走 HTTP/3 + 边缘缓存）；要上多连接分段，先拿到
  「app 0.x MB/s vs 浏览器 y MB/s」的对比再动。

---

## 13. Bug 反馈群：用户贴问题，AI 自己读、自己修

群：`conversations.id = 18`「UniCanta Bug 反馈」，邀请码 `ceaeb0a30182`，群主 `created_by = 10003`。
客户端里它在 `OfficialGroup.kt` 的 `OfficialGroups.entries` 第二项 —— 消息页最上面那一行，点一下
`group_invite_join`（幂等）就进群。灰度测试群是 `id = 12`，发版公告也发在那里（见第 2 节
`group-release-notice.yml`）。

**读群消息**（本机到 `api.supabase.com` 不通，所以一律走 CI）：

```bash
gh workflow run bug-inbox.yml -f conversation_id=18 -f limit=50      # 增量：再加 -f since_id=<上次最大 id>
sleep 20; gh run list --workflow bug-inbox.yml --limit 1 --json databaseId,status,conclusion --jq '.[0]'
gh run view <id> --log | sed -n '/--- json ---/,$p'                  # id / sender / sender_name / kind / created_at / body
```

**处理约定**：

1. 每条按「机型 + 系统版本 + 现象 + 复现步骤」归类；同一现象合并成一条，别按消息条数算 bug 数。
2. 能复现、能定位的改代码修（照第 3 节：改完走任务分支和 PR，主控按审核结果合并，由子智能体按第 3.1 节监控、修复并复验）。
3. 修完在群里回一句结论（`sender='ai'`、`sender_name='群聊AI'`，直接往 `public.messages` 插一行
   并推 `conversations.last_message_at`，写法与 `group-release-notice.yml` 里那段 SQL 一致）。
4. 修不了的（需要用户机型复现、缺日志）就在群里问，问清再动手；不要留一个"已处理"的假状态。

**建群/换群**：`bootstrap-bug-group.yml` 是幂等的（群名存在就只读回群号与邀请码），改名或重建时
改它里面那句 `title` 再跑一次，然后把新邀请码同步进 `OfficialGroups.entries`。

### 13.1 所有注册的人默认都在两个官方群里，且默认置顶（2026-11-24 上线）

- **存量**：`auto-join-official-groups.yml` 把 `canta_users` 每个身份都补进 `12`（灰度）和 `18`（Bug 反馈），
  `conversation_members.pinned_at = now()`。跑完实测：用户 2328 人，两群各 2328 成员、2328 置顶。
- **以后新人**：`canta_users` 上挂了 `AFTER INSERT` 触发器 `canta_users_auto_join` →
  `private.auto_join_official_groups()`，注册即入两群并置顶。整块吞异常，入群失败不会让注册失败。
  用触发器而不是改 `identity_bind`，是为了不动既有登录函数。
- 「置顶」就是 `conversation_members.pinned_at` 非空，`conversations_for` 的排序是
  `pinned desc, last_message_at desc`，所以客户端不用改。
- 再要加官方群：改 `auto-join-official-groups.yml` 里那两处 `values (12::bigint), (18::bigint)` 再跑一次。


---

## 14. 多会话任务管理：共享台账 + 指定代理跟进

多个会话并行干活时，谁在做什么、做完没做完、验收过了没，不靠人脑记，全部落到一个共享文档文件夹里。
文件夹叫 `session-tasks/`（仓库根，**不要**放进 `docs/`，那是文档站构建目录）。

```
session-tasks/
├── README.md                     # 总索引：一行一个会话，谁负责、几条任务、几条完成、归档没有
├── _TEMPLATE.md                  # 单会话档案模板，新会话复制一份改名用
├── <会话ID>-<简述>.md            # 每个会话一份自己的档案，只有它自己写自己的
└── archive/                      # 全部验收通过后，由指定代理把档案移到这里
```

### 14.1 每个会话维护自己的档案（强制）

- **开工第一动作（不是"迟早要做"，是"第一件事"）**：任何会话收到用户第一条指令，先 `ls session-tasks/`；
  没有自己那份档案就复制 `session-tasks/_TEMPLATE.md` → `session-tasks/<会话ID>-<简述>.md` 填满再干活。
  **没有档案就干活 = 违规**，指定代理一律按「未开工」处理，下发的第一句就是「先建档」。
  判据是文件名里含本会话 ID 或会话名（`lead`、`ci-watch` 这类 agent 名也算），不必逐字等于 session id。
- **档案按事件更新，不按节拍**：有状态变化（任务开始/完成/卡住、拿到 CI 结论）才写；收到指定代理指令时立刻回填。
  台账长期空着不行，但也不为了「证明在运行」每 10 分钟刷一行（见 14.6）。
- **只有这个会话自己写自己的档案**：任务状态、验收证据、卡点，都写在里面，别写进别人的档案。
- 指定代理只做三件事：读所有档案、维护 `README.md` 索引、给各会话发指令。**指定代理不改别人档案里的任务状态**。
- **指定代理兜底**：每轮汇报用 `list_agents` 对一遍「有会话没档案」，缺的立刻 `send_message` 要求补建；
  新会话第一次出现在 `list_agents` 里而台账没有它，这一条必须在当轮汇报里点出来。
- 台账默认只在本地维护，状态变更不逐次提交（避免每 10 分钟一次脏提交）；用户明确要求时才 `git add`。

档案必含字段（照模板填，不许空着）：

| 字段 | 内容 |
|---|---|
| 会话标识 | session id、会话名、负责 agent、开始时间、最近更新 |
| 任务清单 | 编号 / 任务 / 状态 / 验收标准 / 验收结论 / 证据 |
| 跟进记录 | 时间 / 指定代理下发的指令 / 本会话回复 / 下一步 |
| 卡点 | 需要用户拍板的事，写清楚等什么 |

状态只有四个值：`待办`、`进行中`、`已完成`、`未完成（附原因）`。没有"差不多"。

### 14.2 验收口径

写「已完成」必须同时满足四条，缺一条就写「未完成」：

1. 改动真的落地了（代码/文档/配置在仓库里，不是口头说改完）；
2. 按任务范围验收；默认开发交付须有 PR、当前 SHA 审核和检查、实际合并及开发版发布证据，明确仅本地等任务按指定范围验收；
3. 任务写下的验收标准逐条对得上；
4. 证据写进档案：提交号、`gh run` 链接或 run id、关键命令输出。

### 14.3 归档（= 删除权限）：只有指定代理，且必须全绿

- **只有指定代理可以归档/移走档案**。任何会话都不许自己删、自己挪自己的档案。
- 前置条件：该档案里**所有**任务 `已完成` 且验收结论全部通过。不是"大部分过了"。
- 删除按 A2 执行：**不做真删**，把档案 `move` 到 `session-tasks/archive/`，同时在 `README.md` 索引里标 `archived` + 日期。
- 没全绿 → 指定代理**不许归档**，必须继续向该会话的 agent 发任务（同机 `send_message`，跨机 `remote_send_message`），要求修改调整，直到全绿为止。

### 14.4 触发方式：用户开口指定

用户新开一个会话，说这类话：

> 你为指定代理 agent，帮我管理这些会话，你去跟进，大部分可以处理，每隔 10 分钟汇报情况给我

这一句就是开关。听到就**直接进入本流程**，不要反问细则：

1. 当前会话角色 = **指定代理**；其余会话 = **被跟进会话**。
2. 立刻 `list_agents`（跨机再 `remote_list_sessions`）把所有会话列出来，逐个建档案、写 `README.md` 索引。
3. **不建定时节拍**，按 14.6 的事件驱动走：GA 按第 3.1 节监控，会话状态变了才汇报，用户问才给快照。

### 14.5 指定代理的动作循环

1. **读**：扫一遍 `session-tasks/*.md`，只看状态、验收结论、卡点。
2. **挑**：把「待办 / 进行中 / 未完成」的会话挑出来。
3. **发指令**：每条指令说清三件事——要改什么、验收标准是什么、什么时候回。一次只发一件，别群发糊成一坨。
4. **自己能做的直接做**：台账维护、只读排查、查 CI、核对证据，这些指定代理自己处理，不推回用户。
5. **留痕**：在对应档案的「跟进记录」块里记一行（时间 / 指令 / 回复 / 下一步）。
6. **全绿收口**：所有档案都归档后，发最后一次总结，流程结束。

### 14.6 汇报节奏：事件驱动，不轮询（2026-11-24 修订）

**不要建每 10 分钟的定时汇报。** 那样每 10 分钟就要扫一遍台账 + 查一次 CI，token 全烧在「没变化」上，
用户明确否掉了这种做法（原话：「不用每个任务都去监控，这样太耗时间」「会不会浪费 token」）。

改为按事件触发：

- **GA 监控按第 3.1 节执行**：每次触发都由子智能体跟踪相关 run，异常则修复并再次触发、复验。主智能体不另设全库轮询或定时汇报。
- **会话有事件才汇报**：某会话任务从「进行中」变「已完成/未完成」、或提出卡点时，汇报一次。
  没有状态变化就不发消息。
- **用户问才汇报**：用户说「汇报一下」时，扫台账 + `list_agents` + CI，按下面的格式给一次完整快照。
- 真要开节拍（用户明确要求时才开）：`schedule_create` + `RRULE:FREQ=MINUTELY;INTERVAL=10`，
  并写明何时该关——不用的节拍必须 `schedule_edit` `active: false` 关掉。

被问到时的汇报格式（固定）：

```
[汇报] HH:MM 共 N 个会话
- 会话A：3/5 完成；未完成：xxx（等用户确认）；本轮已下发：改 yyy
- 会话B：5/5 完成，验收通过 → 已归档
卡点：需要你决定的 1 件（xxx）
```

### 14.7 边界

- 指定代理**不改**其他会话正在改的代码，避免并发覆盖；它只发指令 + 维护台账。
- 被跟进会话必须在**自己档案**里写证据，不写等于没做，指定代理按未完成处理。
- 台账不进 `docs/`，避免触发 `docs.yml` / `pages.yml` 的站点构建。

---

## 15. 后端容量：全站「一片空白」怎么看

**遇到「页面全空」，先在本地读备案文档，别先怀疑客户端：**
`ops-notes/backend-incident-2026-11-25.md`（**本地文件，已 gitignore，不在公开仓库里**；
换机器/新检出没有它是正常的）。根因、实测数据、验过的查询配方、备份纪律、时间线全在那里，本节只留速查。

### 15.1 一句话根因

2026-11-24/25 三次全站不可用的真因是**资源耗尽**，不是磁盘坏：

```
swap peaked at 557 MB on an instance with 426 MB of memory
burst balance reached 0%, I/O wait peaked at 118.6%
```

`shared_buffers 224MB` 塞不进 426 MB 内存 → swap（swap 就在数据盘上）→ checkpoint `write=` 从毫秒变
60–148 秒 → 查询超 8 秒 `statement timeout` → 连接占满 → PostgREST 对所有人 500/503/504。

**当时误判成盘坏**：SQL 日志只见 `write()` 卡住、`sync` 仅 3 ms —— 这形状也可能是 swap 拖累。
判别证据在 Dashboard **Observability → Compute**，不在 SQL 日志。
**小算力的 Disk IOPS 图只统计数据盘，swap 卡顿在图上可能正常**，要看 CPU iowait 与 memory/swap。

### 15.2 已改的免费参数（会影响将来判断基线）

| 参数 | 现在 |
|---|---|
| `shared_buffers` | **64MB**（线上 `GET /config/database/postgres` 实测；本文早前写的 96MB 已过期） |
| `max_connections` | **30**（原 60） |
| `checkpoint_timeout` | **15min**（原 5min） |
| `max_wal_size` | **2GB**（原 1GB） |
| `work_mem` | **4MB**（原 8MB；2026-12-10 压内存时降的，见下） |
| `idle_in_transaction_session_timeout` | **300s**（原 0 = 永不超时；卡死的事务会一直占着 backend 和内存） |

`work_mem` / `idle_in_transaction_session_timeout` 是走**库级 + 角色级**下发的，**没有重启实例**：

```sql
alter database postgres set work_mem = '4MB';
alter database postgres set idle_in_transaction_session_timeout = '300s';
alter role authenticator set work_mem = '4MB';   -- PostgREST 的登录角色，另有 anon / authenticated
```

原因：`ALTER SYSTEM` 在这台机器上被 supautils 拒（`permission denied to set parameter "maintenance_work_mem"`），
而 `PATCH /config/database/postgres` 会**重启实例**。库级 `ALTER DATABASE ... SET` 存在 catalog 里，
重启也不会丢，是这里唯一「不重启又能生效」的路。生效范围要记清：**只对该库的新连接**，
老连接要等它们自己重连（PostgREST 的 idle backend 可以直接 `pg_terminate_backend` 掉，它会自己连回来）。

改内存参数会**自动重启实例**（`FATAL: 57P03: shutting down` + `terminating connection due to administrator command`
属正常，别当成故障）。只走 `PATCH /v1/projects/{ref}/config/database/postgres`；
`bgwriter_*` / `checkpoint_completion_target` 改不了（`Unrecognized keys`），别浪费时间。

> **仍未根治**：参数压到 Free 档极限后，checkpoint `write=` 仍会回到 50 秒级。
> 真正的治本是**降请求量**（客户端侧，见 15.3）。

### 15.3 待办：客户端降请求量（根治项）

24h 实测 49.6 万请求 / 41.7 MB 出口（出口远低于 5GB 免费额度 → 瓶颈是次数不是流量）：

| 路径 | 次数/24h | 要做的事 |
|---|---|---|
| `HEAD /rpc/` | **105,330** | 后端探测 → 改「出错后才探」，别常驻 |
| `inbox_summary_kinds` | 44,941 | 轮询 30s → 60~90s |
| `inbox_seen_mark` | 40,932 | 每会话一次 → **合并批量** |
| `conversations_for` / `package_vote_counts` / `plans_for` / `recommend_suggestions` / `comments_for` | 2.4–3.6 万 | 一律轮询放慢 |

聊天已有 Realtime 广播（`ef2230d`），轮询只是兜底，可放很慢；**别**在 `onResume`/切 tab 重拉，先看缓存。
另需：`package_scores()`（194ms）、`plan_catalog()`（74ms）加热点结果缓存；前端加「后端忙」态而不是白页。

### 15.4 判定五步（顺序别乱）

1. Dashboard → Compute：Memory / Swap / CPU iowait —— swap 非零或 iowait 高 = 资源耗尽，不是代码。
2. `postgres_logs` 搜 `checkpoint complete` —— `write=` 两位数秒 = 盘/swap 拖累。
3. Management API 跑 `select 1` —— 超 8 秒 = 连接池被慢查询拖住。
4. `postgrest_logs` 按 `source='postgrest_logs'` 过滤 —— **有请求 + 5xx = 后端问题；没请求 = 客户端/链路**。
5. 本机连不上时走 CI：`gh workflow run supabase-log-probe.yml -f source=postgrest_logs -f minutes=15`。

**别**因为「页面空」先怀疑 `ScreenCache` / `AppListSnapshotStore`：它们只造成「先画旧数据再刷新」。

### 15.5 看门狗：留，但别指望它

`backend-watchdog.yml` 保留（断路器：挂了自动重启，把「4 小时白屏」压到「几分钟」）。
钉钉正文**必须**带关键词 `uni`（2026-12-06 起，机器人安全设置从 `rr` 改为 `uni`，webhook 也换了新的），
否则 `errcode 310000` 丢弃。`backend-watchdog.yml` 两条消息末尾、`daily-device-report.yml` 正文末尾各带一处。

但 GitHub 的 `schedule` 会**静默丢弃**——两次事故分别 5 小时和 20 小时零触发，而 `state` 一直 `active`。
真实触发靠**外部 cron 每 10–15 分钟**打 dispatch（`POST .../actions/workflows/backend-watchdog.yml/dispatches`，
body `{"ref":"master"}`，成功返回 204）。它**不解决根因**。

---

## 16. 社区数据库备份：定时进 GitHub + 客户端离线快照（2026-11-26 落地）

用户要求「把我们数据库方案定时上传到 GitHub，减小用户损失」。落地成 **`db-backup.yml`（🗃️ Community DB backup）**，
现在 GitHub 上已注册、状态 `active`。

**调度（多久同步一次，以文件为准）**：

- 仓库自带 `schedule: - cron: "17 * * * *"`（每小时 17 分，UTC）只作**兜底**——GitHub 的 schedule 会静默丢触发。
- **真实节奏由外部 cron 打 dispatch**，但**仓库里那份 `ops/cron-job-org-db-backup.json` 已经过期**
  （它写的是每天 05:00，线上早就不是这个频率了）。**以 Actions 的实跑记录为准**：
  `gh run list --workflow db-backup.yml --limit 12` —— 2026-12-02 实测是**每 2 分钟一次**
  （09:02 / 09:04 / 09:06 …，全是 `workflow_dispatch`）。要改频率只能去 cron-job.org 面板改，
  改完顺手更新那个 json。
- 所以**数据一变，最多两分钟就同步出去**；没变就什么都不写不传（见 16.0 与 16.5）。
- 不管多频繁，都必须配合下面的「内容没变不提交」——否则一天会堆一堆只改时间戳的 commit。

### 16.0 内容没变就不提交（2026-11-26 改）

判断只看**数据本身**：每张表各自的 sha256 指纹（对排序后的 JSON 算）拼成一串，和上一版 `_meta.json` 里记的那串比。
一样 → 这一步直接退出，**连 `_meta.json` 和 `LATEST.md` 都不写**，后面的客户端快照步骤也整个跳过（`if:` 挂在
`steps.content.outputs.changed`），提交步骤再挡一次。所以：

- 「今天没有新 commit」= **数据确实没变**，不是没跑。
- `LATEST.md` 里的「最近一次导出」= **最近一次内容真的变了**的时间点。
- 提交信息会带变化的那几张表（`（变化：plan_votes,comments）`），一眼能看出这轮动了什么。
- 第一次跑、或上一版 `_meta.json` 缺 `digests` 字段（老格式）→ 一律当作「变了」，保证第一次能落地。

**改这里前必须知道**：`site/db/plans.json` 那一步会**覆盖工作区里的文件**。如果内容没变仍让它跑，
`git add` 就会看到一个只差格式的脏文件，等于把「不提交」又绕开了。所以它的 `if:` 条件不是装饰。

### 16.1 它导出什么

只导**用户贡献的社区内容**，六个文件，一个表一个（diff 才读得懂）：

| 文件 | 表 | 内容 |
|---|---|---|
| `ops/db-backup/plans.json` | `plans` | 方案：标题、备注、包列表、机型、ROM/版本/build、sdk、owner（身份编号）、验证状态 |
| `ops/db-backup/plan_votes.json` | `plan_votes` | 方案点赞（`plan_id` + `voter` + 时间） |
| `ops/db-backup/comments.json` | `community_comments` | 评论：kind/target/parent、作者编号、机型、正文 |
| `ops/db-backup/recommendations.json` | `recommend_suggestions` | 推荐条 + 赞成/反对数 |
| `ops/db-backup/description_fixes.json` | `description_fixes` | 描述修正 + 赞成/反对数 |
| `ops/db-backup/level_fixes.json` | `level_fixes` | 档位修正提案 + 票数 |
| `ops/db-backup/airport_entries.json` | `airport_entries` | 社区机场条目：名字、类型、官网/订阅入口、介绍、作者编号、票数、评价、`approved`、详情六格；**订阅链接不导出** |
| `ops/db-backup/crowd_airports.json` | `crowd_airports` | 众筹机场条目：名字、人均价、目标人数、已凑人数、状态、周期、发车细节、群 id、作者编号 |

另有两份汇总：`ops/db-backup/_meta.json`（导出时间、project ref、各表条数、sha256 前 16 位指纹、上一版条数）、
`ops/db-backup/LATEST.md`（人看的清单：时间、条数、比上次多了多少）。

### 16.2 客户端读的那一份

`site/db/plans.json` —— **只含重启验证通过的方案**，列名与 `plans_for` / `plans_all` 的返回一致、点赞已算好、
按点赞排序。`pages.yml` 会把它随全站发到 gh-pages，所以两个地址都可用：

- `https://github.io/unicanta/db/plans.json`（Pages，国内 CDN，第二渠道）
- `https://raw.githubusercontent.com/303562915/unicanta/master/site/db/plans.json`（raw，第三渠道）
- `https://cloudflare-imgbed-erh.pages.dev/file/unicanta/db/plans.json`（**图床，第一渠道**，见 16.5）

客户端接线在 `PlanRepository`：`offlinePlans()` 按 **图床 → Pages → raw** 的顺序试（图床 6 秒超时、
GitHub 两个源 15 秒）、读到一次就缓存 30 秒；都读不到才走磁盘落盘 → APK 内置。
推荐条目（`offlineSuggestions()`）与包分数（`Telemetry.deviceScoresFromSnapshot()`）同一套顺序，
只是换成 `recommendations.json` / `package_scores.json`。
调用点两处——`plansAll()`（`lastFailureWasNetwork` 为真时退回快照）与 `plansFor()`（按型号 + ROM + 主版本本地筛）。
**兜底不改写 `lastError` / `lastFailureWasNetwork`**：后端挂了仍旧如实报"没通"，快照只负责"还有内容可看"。
写操作（上传/投票/评论）没有兜底，那本来就得连库。

**机场列表快照同一条路（2026-12-06 起）**：`site/db/airport_entries.json` / `crowd_airports.json`，客户端
`airports()` / `crowdAirports()` 后端没答时读：图床 → Pages → raw → 盘上那份（`AirportListCache`）→
随包 `files/airports_snapshot.json` / `crowd_airports_snapshot.json`。快照里不含订阅链接、动态票数 / 评分与「我投过什么」，
票数和「我投过什么」按身份从线上现发 / 客户端自己回答。**机场条目（社区分享）与机场价目（抓取目录）是两套数据**，别混。

### 16.3 隐私红线（改这个工作流前必读）

仓库是 **public**，所以：

1. **只按白名单导**：`canta_users`、`canta_device_keys`、`update_reports`、`operation_failures`、`inbox_seen`、
   `messages`、`point_*`、`private.*` 一律**不导**——里面是 token、IP、设备指纹、失败明细、私聊内容。
2. 方案 `owner` 与评论 `author` 是**身份编号**（`canta_users.id`），不是 `token`；token 在 `canta_users.token`，那张表永不导出。
   由于名字表不导出，离线快照里 `owner_name` 是空串，卡片只显示 `#10000` 这种编号——这是有意的取舍。
3. 新增一张表先想清楚"它能不能公开"，再决定要不要加进白名单。
4. 恢复是**手工**的（把 JSON 读回对应表），别在 CI 里写自动恢复。
5. `airport_entries.subscribe_url` 是用户订阅凭证，**永不导出**：静态快照只带公开内容（详情六格），
   动态票数 / 评分不进静态 JSON；订阅原文走 `airport_subscription` 按身份现发。`author_id` 同样是身份编号，与 `owner` 同口径。

### 16.4 排查

```bash
gh run list --workflow db-backup.yml --limit 3        # 最近几次
gh run view <id> --log-failed                         # 失败就看这条
```

- 常见失败：`SUPABASE_ACCESS_TOKEN` 失效、Management API 超时（第 15 节那套资源耗尽的余波）、
  某张表被改名/加列导致 SQL 报 `column ... does not exist`。
- 内容没变时它**不提交**（`git diff --cached --quiet` 直接退出），所以「今天没有新 commit」不等于「没跑」。
- Actions artifact `db-backup` 保留 14 天，仓库文件被改坏时可以从那儿捞回来。

### 16.5 图床是「国内第一渠道」：传什么、多久传一次（2026-12-02 加）

三个渠道，顺序固定：**图床 → GitHub → 本地**。

| 顺位 | 渠道 | 有什么 | 谁写 |
|---|---|---|---|
| ① | 图床 `unicanta/db` | 客户端快照（方案/推荐/包分数/机场列表与众筹）+ 完整存档 + 机场目录 | `db-backup.yml` / `airport-catalog-sync.yml` 的 🪞 步骤 |
| ② | GitHub | `site/db/*.json`、`ops/db-backup/*`、`site/airports/catalog.json` | 同两条工作流的提交步骤 |
| ③ | 本地 | 磁盘落盘那份 + APK 内置快照（`composeResources/files/*_snapshot.json`） | 客户端自己 |

**多久同步一次（照抄这张表，别再猜）**：

| 对象 | 频率 | 出处 |
|---|---|---|
| `unicanta/db/{plans,recommendations,package_scores}.json` + `unicanta/db/archive/*` | **跟着「内容变了」那一轮**（数据不变不传）；正常一天最多 1 次（05:00），另有 GitHub 每小时兜底 | `db-backup.yml` 的 `if: changed == 'true'` |
| `unicanta/db/airports.json` | **每天 1 次**（UTC 03:23 / 北京 11:23 抓完就传），不挂「内容变了」——第一份和被删掉的那份靠它补 | `airport-catalog-sync.yml` 的 🪞 步骤 |

要点：

- 地址 / Token / 根目录都从 `ImageBed.kt` 的常量 `sed` 出来，**不要在 workflow 里另抄一份**。
- 每个文件传完**回读比对 sha256**，对不上按失败算；失败只写 `::warning::`，**不让备份/同步那次提交变红**
  （图床是镜像，仓库那份才是权威）。
- 客户端读这些快照的顺序见 16.2：图床（6 秒超时）→ Pages（15 秒）→ raw（15 秒）→ 磁盘 → 随包。
  机场目录以前只读随包，现在也走这条路（`AirportCatalog.load()`），所以新机场/调价不用发版。
- 图床上传**立刻生效**；客户端优先读图床要**装了这一版之后**才生效，旧版仍读 GitHub。
- 存档（`unicanta/db/archive/`）是恢复用的完整备份，恢复仍是手工（见 16.3 第 4 条），别在 CI 里写自动恢复。

---

## 17. 封号：服务端拦 + 客户端离线拦（2026-12-03 落地）

**目标**：封了的那台机器，**断网也打不开**，打开就是「你已经被封号 / 解封联系 QQ 群 913795959」。

### 17.1 两层，各管一半

| 层 | 管什么 | 在哪 |
|---|---|---|
| 服务端 | 所有**写操作**（`identity_of` 见被封 token 直接抛 `account banned`）+ 登录/注册（`identity_bind` 拒绝） | `private.canta_bans`、`private.token_banned`、`private.device_key_banned` |
| 客户端 | **打不开**：启动时用本机档案比对 token / 设备指纹，命中就整页停在封禁页，**一个请求都不发** | `AppSettingsProto.banRecord`、`util/BanRecord.kt`、`ui/screen/BannedScreen.kt`、`ui/CantaApp.kt` 的闸门 |

客户端那份档案**不是**整张黑名单，只存**命中本机**的那一条（token、设备指纹、身份号、理由、时间）。
整张名单既没必要（别人的封号与本机无关）也不该下发。

### 17.2 档案怎么进来（只有两条路，都只写「命中本机」）

1. `public.ban_status(p_token, p_device_key)`：新的公开 RPC（`20261203004000_ban_status.sql`），
   不登录、不依赖身份，按 token / 设备指纹 / token 绑定的设备指纹任一命中就回那一行的理由与时间。
   `CantaApp` 每次启动（身份已知时）问一次：`banned` → 写档案；`false` → 清档案（＝解封）。
2. `identity_bind` 被拒、错误文本里有 `account banned`（`SettingsViewModel.rememberBanIfRefused`）：
   记下档案，再调 `ban_status` 补理由。

**铁律：`ban_status` 返回 null（断网 / 老后端没这个函数）时什么都不做**——本机已有档案继续生效，
绝不能把「没问到」当成「没封」。

### 17.3 封 / 解封怎么做（运维）

```sql
-- 封：至少给 token 或 device_key 之一；两个都给最稳（换号重装也拦得住）
insert into private.canta_bans (token, device_key, user_id, name, reason)
values ('<token>', '<device_key>', 17523, '<名字>', 'spam 劝退刷屏');

-- 解封：删掉那一行；客户端下一次联网启动会把本机档案清空
delete from private.canta_bans where id = <id>;

-- 自查（等价于客户端拿到的那一条）
select public.ban_status('<token>', '<device_key>');
```

`notify pgrst, 'reload schema'` 已在迁移里发过；只改数据不用重发。

### 17.4 不要做的事

- **不要**把整张 `private.canta_bans` 下发给客户端，也不要让 `ban_status` 接受空参数空答案之外的查询
  （它只回答「本机这一条」）。
- **不要**在 `ban_status` 里调用 `private.identity_of`：那条路径对封号者是抛错，而 `ban_status`
  必须是唯一一个「被封也答得出来」的函数。
- **不要**在客户端把档案失败当成「解封」：`decodeBan` 读不懂的 JSON 当「没被封」，但路由层（
  `ban_status` 的 null）必须保留档案——两者是不同的失败，别合并。
- 封禁页**代替**导航（不是盖在上面）：不许进去的应用，不该在底下继续轮询、上报、刷数据。
- 换机 / 恢复出厂会换 token 与设备指纹，这是设备指纹方案固有的边界（见 17.1 那一节的
  `20261201170000_canta_bans.sql` 注释）；要进一步封死得加 IP / 行为信号，不在当前范围。

## 18. 开发协作补充规则

> 本节补充通用协作原则；如与本文件第 0 节的仓库专属硬性限制冲突，以第 0 节为准（尤其本仓库禁止本地构建，验证/CI 按第 0、4、5 节执行）。

### 18.1 核心原则
- 新功能必须与已有功能共存，不允许新增功能导致旧功能丢失或退化。
- 优先增量修改，禁止无关重构。
- 不得擅自删除、覆盖或弱化已有功能。
- 始终以项目最新代码为基础开发。

### 18.2 多 Agent 协作
- 主控 Agent 负责分析需求、拆分任务、分配工作和最终整合。
- 开发 Agent 各自负责独立功能，明确修改范围。
- 测试 Agent 负责检查新功能和旧功能是否正常。
- 审查 Agent 负责检查代码冲突、意外删除和功能回退。
- 不同 Agent 尽量修改不同文件；同一文件不得无协调地并行修改。
- 所有 Agent 的成果必须经过主控统一审核后才能合并。

### 18.3 功能保护
- 修改代码前先了解现有实现和相关依赖。
- 保留已有接口、页面、配置、数据结构和业务逻辑。
- 如果必须修改旧功能，先分析影响并提供兼容方案。
- 不允许通过删除旧代码、跳过测试或使用 Mock 来解决问题。

### 18.4 测试要求
每次更新应检查：
- 新功能测试。
- 相关旧功能回归测试。
- 跨模块兼容性检查。
- 编译和静态检查。

测试失败必须修复或明确报告，不得谎称通过。所有检查必须遵守本仓库第 0 节的限制；不得因此在本地运行构建，构建交由 GitHub Actions。

### 18.5 Git 安全
- 修改前检查 Git 状态。
- 不得覆盖其他 Agent 或用户尚未提交的修改。
- 禁止未经授权执行强制回滚、清理或覆盖操作。
- 合并前检查完整代码差异。

### 18.6 最终交付
每次完成应报告：
- 新增和修改了什么。
- 修改了哪些文件。
- 旧功能是否受到影响。
- 测试是否通过。
- 是否存在未解决的问题。

**最终目标：持续增加功能，而不是每次更新都牺牲之前已经完成的功能。**

---

## 19. 澎湃 OS 更新监控与邮件提醒

- 监控地址（澎湃版本列表，Cron 直接 GET 即可）：`https://unicanta-edge.pages.dev/api/v1/hyperos-catalog?type=releases`
- 机型目录（含 codename）：`https://unicanta-edge.pages.dev/api/v1/hyperos-catalog?type=devices`
- 机型图片：Hub 按 codename 提供 `https://api.miuier.com/images/<codename>.png`（封面/详情优先用这个）；`site/db/device_images.json` 与本地裁图只作兜底。
- 邮件提醒：Worker 的 5 分钟定时任务在刷新目录后检查关注机型，有新版本才通过 QQ 邮箱 SMTP（`smtp.qq.com:465`）发邮件；SMTP 凭据只存 GitHub secrets（`FOXMAIL_USER` / `FOXMAIL_AUTH_CODE`）并同步为 Worker secret，绝不写进仓库或日志。
- 订阅数据表：`hyperos_subscriptions`（迁移 `edge/migrations/0076_hyperos_notifications.sql`），接口 `GET/POST /api/v1/hyperos-subscription`（按客户端身份 token 归属，Header `Authorization: Bearer <token>`）。

---

## 20. 赞助码回流、赞助申报与审核上榜（2026-12-18 落地，数据源：Cloudflare D1）

### 20.1 客户端行为

- 入口在关于页的赞助榜卡片「我也赞助」弹窗：显示微信/支付宝收款码。
- **只监听回调，不提示、不自动打开微信**：用户截图后自己切去微信扫码；截图回调仅静默标记（Android 14+ 的 `Activity.ScreenCaptureCallback`，权限 `DETECT_SCREEN_CAPTURE`，仅弹窗可见时注册）。不要加「已检测到截图」toast，也不要加「打开微信扫码」按钮或 `openSponsorWechat`。
- 用户从微信/其他应用回到本应用（弹窗仍开着）时弹出「是否已完成赞助」；确认后填写金额、榜单显示名称（可留空）、是否匿名，提交进入待核对。
- **ID 自动获取**：表单不传 ID；`SponsorStore.submitClaim` 只传 `amount` / `name` / `anonymous` 并带身份 token，后端用 `resolveIdentity` 取 `identity.userId` 写入 `sponsor_claims.owner`。榜单显示名称留空时，公开榜回退显示 `#<owner>`。
- 待核对记录不写入公开榜；只有管理员审核通过才写 `sponsor_entries`。

### 20.2 关键文件与接口

- 客户端：`composeApp/.../ui/screen/AboutScreen.kt`（`SponsorHowToDialog` / `SponsorReturnDialog` / `SponsorClaimDialog`）、`composeApp/.../data/community/SponsorStore.kt` 的 `submitClaim`、`core/CantaPlatform.kt`、`androidMain/.../AndroidCantaPlatform.kt`、`androidApp/.../MainActivity.kt`（`onPause` / `onResume` 回流回调）。
- 边缘写口：`edge/src/sponsor-claims.js`；路由 `/api/v1/sponsor-claims`（提交）与 `/api/v1/sponsor-claims/mine`（我的申报）；Pages 函数文件必须同时存在：`edge-pages/functions/api/v1/sponsor-claims.js`、`edge-pages/functions/api/v1/sponsor-claims/mine.js`。
- 管理后台：`edge/src/admin-console.js` 的 `sponsor-claims` / `sponsor-claim-review` 两个 action；页面 `edge-pages/public/admin.html` 的「赞助审核」页签。核对通过时填确认金额、到账时间，写入 `sponsor_entries`（`source='admin'`，`created_at` 用到账时间）；驳回只改 `sponsor_claims.status`。
- 数据表（**Cloudflare D1**）：`sponsor_claims`（迁移 `edge/migrations/0076_sponsor_claims.sql`）；公开榜仍读 `sponsor_entries` / `sponsor_entries_visible`。**不要查 Supabase**：`server/supabase/migrations` 里的 `sponsor_*` 是历史补录迁移，不代表现行审核落点。

### 20.3 生产数据怎么改 / 怎么查

- **先确认库**：赞助申报、审核、上墙只查 **Cloudflare D1**（`sponsor_claims` / `sponsor_entries`）；不要因为 grep 到 `server/supabase/migrations` 里的 `sponsor_*` 就改查 Supabase。
- **只改数据库数据不归属本节流程**（先看第 0 节）：补录赞助、刷票、改行这类纯数据操作直接写库并回读，不提交、不推送、不触发/监控 GA。
- 本机没有 Cloudflare 凭据；`cloudflare-d1-ops.yml` 的 `query` 只读，schema 迁移走 `edge/migrations/*.sql` 提交后由 `edge-d1-migrate.yml` 应用（或管理后台审核）；纯数据补录直接写库（D1 API / 管理后台），不要为数据补录提交迁移文件或推送。
- 查询示例（GitHub Actions 手动 dispatch `cloudflare-d1-ops.yml`，database id `3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b`）：
  `SELECT id, owner, claimed_amount, status, confirmed_amount, payment_time, sponsor_entry_id FROM sponsor_claims WHERE claimed_amount = 0.01 ORDER BY created_at DESC LIMIT 10`。
- 本地边缘测试：`cd edge && npx vitest run src/sponsor-claims.test.js src/admin-console.test.js src/index.test.js`。

### 20.4 已清理的 0.01 测试记录

- 测试申报：`id = 1797581058377105`、`owner = 10003`、`claimed_amount = 0.01`、`anonymous = 1`。
- 曾用 `edge/migrations/0079_sponsor_test_display.sql` 临时通过并上墙；随后用 `edge/migrations/0080_delete_sponsor_test.sql` 从 `sponsor_entries` 和 `sponsor_claims` 精确删除。
- 已核验：D1 中该 id 的 `sponsor_entries` 与 `sponsor_claims` 计数均为 0，公开接口 `/api/v1/sponsor-entries` 不再包含该 id。以后用户提到「0.01 赞助测试」就是这条已删除的测试，不要再恢复。
