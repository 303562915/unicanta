# UniCanta · Autopilot-full

这是本仓库实现类任务的默认交付流程，覆盖代码、UI、资源、测试和工作流修复。用户要求解决问题、完成改动即进入该流程，无需重复要求提交或合并；只读分析、仅方案、仅预览、仅本地和用户明确暂停的任务除外。“继续”沿用原范围和已有证据。主 Agent 对各 PR 的复核、GA、串行合并、开发版实际发布负责。

## 0. 开始前的门槛

默认交付目标不等于权限。严格遵守用户限定及宿主对提交、推送、合并和发布的要求。若缺权限，停在相应步骤，报告未完成及恢复条件。只交 PR 时不执行合并。单个 UI 改动也由主控跨工作树保留 DSH_WORKFLOW.md 的四阶段清单。

1. 复述本轮**明确纳入**自动范围的任务；未列入的 PR 和用户亲自保留的工作不动。主 Agent 先用 GitHub API 确认仓库 `allow_auto_merge=true`，并确认 `master` ruleset/branch protection 有 `pull_request` gate、必需 CI 检查及 bypass actor 白名单。缺配置时进入挂起态并报告精确缺项，不能自行更改仓库设置或绕过保护来启动合并。
2. 工作树含用户未提交改动、来源不清，或 PR 混入范围外差异时：停止该工作树操作。把自动任务迁入独立 worktree / 分支。不得 `git clean`、stash、覆盖或把现有修改一起推入 PR。
3. 已存在则复用符合本轮授权的开放 PR，不重复创建；对每个任务记录 `owner + 独立分支 + PR + base SHA`。一般小项目一次开最多 3 个 PR；彼此依赖、改到同文件或同一协议的任务串行。失败/外部不确定时禁止扩大队列。
4. 新代码 PR 目标必须是 `master`，保持 Ready for review。禁止 stacked PR、直接写 master、force push。合入 master 一律 squash。仅为同步过期基线，可在任务分支合入已核实的 origin/master，不重写已推送历史；同步后核对相对新基线的写集、重跑 CI 和审核。禁止改签名 workflow、保护规则、required check 或 bypass scope；只有用户明确把其中具体项加入范围，才能另行研究。

## 1. 依赖图和负责人

先把总体目标拆成用户能独立接受或拒绝的行为切片，标明输入、应保持行为、验收断言、预计文件集、先行依赖和角色。共享改动面的 PR 串行，不仅因为两个 Agent 都“能做”就并行。

每个 owner brief 指定：任务目标、base SHA、唯一写集、允许边界、绝不触碰的文件、验收场景、检查方式、需要的证据、基线及交付格式。缺省只拥有该任务的分支和指定写集。reviewer 只读，不能修改代码或认可自己写的提交。主 Agent 做契约澄清、跨 PR 冲突检查、最终验收与 merge-ready 判定。

要求使用 DSH `subagent` 进行分工；准确记录每个 worker 报告的 head SHA。worker 独立结果只在其修改与对应 SHA 对齐时有效；worker 崩溃后启用新 owner，brief 里附已有 PR、当前 SHA、证据及未解决项。

## 2. Owner 的交付步骤

每个 owner 只操作自己的 PR。工作树内完成预览或静态验证后，执行 [任务提交器](../scripts/submit-task.ps1)，不要把建 PR 留给下一次对话。使用启动目录下的脚本，文件清单来自人工或主控核准的任务范围，不能从全部未提交改动自动推导。先检查差异和计划；只有明确获准提交、推送和创建 PR，且当前检查通过，才能加 `-Apply`。示例为 PowerShell，`$files` 是逐文件相对路径数组。

```powershell
$submit = Join-Path $launcher '.dsh/skills/poteto-mode/scripts/submit-task.ps1'
$task = @{ Worktree=$tree; Branch=$branch; ExpectedHead=$reviewedLocalHead; Files=$files; Title=$title; Why=$why; Verification=$verification }
& $submit @task                  # DRY_RUN：只检查本地计划
# 满足上述权限、范围和预检条件后执行；启动独立监控者接收新 SHA
& $submit @task -Apply           # AWAITING_CI_AND_REVIEW 不是合并成功
```

提交器仅适用于从当前 master 新开的干净基线，或本地 HEAD 与同仓库 ready PR 一致且包含最新基线的增量修复。它承接下列第 2–3 步，不会批准或合并。若中断，先查交付状态：已有本地提交只续推、已有远端分支只补 PR、已开 PR 只续查 CI；不得重复提交或强推。


1. 基于已约定的 `origin/master` commit SHA 开隔离 branch/worktree，并保持工作区只包含本任务 diff。
2. 锁定文件内容与数据契约。完成后检查改动和必需本地静态步骤，使用 conventional commit。提交到自己的同名远端 feature branch；禁止写 master 和修改 PR 以外的 branch。
3. 创建 ready PR 到 `master`，PR 描述简要写 `Why`、`What changed`、`Scope`、`Verification`。记录 PR number 和 head SHA。
4. 运行本仓库现有 `Pull Request Check`，由 GA 检查 `:packages:desktopTest`、`:composeApp:desktopTest` 和 Android debug APK。只维护安卓应用；两项 `desktopTest` 是共享 JVM 单元测试，必须保留，不构建 Desktop 应用或 WASM 浏览器应用。feature branch push 不额外触发 push build；PR 检查不可缺失。监控并回报该 SHA 的 workflow/run/job 链接。不得在本机跑 Gradle。
5. 如该 SHA 有失败，读取该 run 的失败日志，比较 base 与 head，修根因并仅更新自身 PR 分支。每次 push 后用新 head SHA 重新验证；旧 head 的绿灯不代替。失败两轮且是同一原因时停止循环，给出反证与恢复条件。
6. 先等 `Pull Request Check` 的共享 JVM 测试、Android APK 与汇总检查成功，**不等待尚缺回执的 Guard 成功**。仅 `Awaiting controller receipt` 是预期等待；其余失败按日志处理。独立 reviewer 必须不是本次实现者，只读核查契约、实际 diff、兼容性、异常路径和当前 CI，直接向主控返回 `PASS <完整 SHA> <证据>` 或 `ISSUES`。head 或基线改变时旧结论失效。
7. 主控确认 PASS、写集、依赖顺序和当前 head/base 后，按 `merge-controller` 技能记录回执，重跑本 PR 当前 SHA 的 Guard。待两项 required checks 均成功，确认无冲突或阻塞讨论后，才请求绑定该完整 SHA 的 squash auto-merge。GitHub 可能立即合并，也可能排队；以 `MERGED` 和 `mergedAt` 为准。清理分支须等对应开发版发布成功。
8. 支持自动合并的 GitHub 设置未开、PR gate 缺失、approval 等待或 API 拒绝时停止，并报告所需操作；不得用普通 `gh pr merge --squash` 绕过保护门槛。

## 3. 主控整合、审查和冲突处理

开启审核门控前，主控再次读每个已纳入 PR 的 diff 和 API 状态，确认：base=`master`、head 是 owner 实际报告 SHA、files 在唯一写集内、PR CI 在该 SHA 全绿、独立 reviewer 结论在该 SHA 仍有效。PR gate 是最终客观 gate，但不能替代独立 review 证据。

PR 并行完成后先检查它们是否互相影响共享调用者、类型、schema、资源或 workflow。不同文件不自动代表可无序合并。按依赖顺序串行设置 auto-merge；只有上一 PR 已 merged、下一 PR 的 head/base 仍有效且当前 PR 检查通过，才为下一项启动合并。发生冲突或 trunk 修改到相同接口时，暂停该 owner，让 owner 在自己的 branch 处理；用新 SHA 重新跑检查、重新独立 review。base 变化导致 GitHub 更新 PR merge SHA 时，以 GitHub 对最新 PR 检查的结论为准。

主控不得自行运行一个会合并未经检查 PR 的 shell 大循环。对每个 PR 单独设置 auto-merge、观察实际状态并继续到下一项。停止条件是逐项满足约定交付目标（默认含实际开发版发布）或各自给出明确阻塞；收到用户暂停后不继续写入。

## 4. 恢复与结果

每轮在本地现有任务台账或本轮报告中记录 PR、owner、head SHA、CI run、reviewer verdict、auto-merge 是否已设置、最终 state 和下一步。只记可审计结果，不收录凭据。

只按 GitHub 实际 `mergedAt` 报告 PR 合并成功。PR 合并后 root master 构建由 `development-release.yml` 自动触发；默认核实该 workflow 的 run 来自合并 SHA 或包含它的后继 master SHA，查看 `Publish rolling prerelease` 实际成功并核对对应 APK。若后继提交触及本次文件，另核实变更未被撤销。仅 `build.yml` 或 PR workflow 绿灯不代表 `dev` 发布成功。

交付逐 PR 报告：合并 / 失败 / 等待、链接、最终 SHA、检查结果、独立审查结果、以及项目发布 run 状态。存在失败或人工设置门槛时，将剩余部分报告为未完成，禁止降低验收标准。
