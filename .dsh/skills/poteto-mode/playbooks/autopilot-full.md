# UniCanta · Autopilot-full

这是用户明确要求后执行的自动交付流程，不由普通“继续”“做一下”或一般代码修改触发。目标是并行完成多个小 PR，让每项修改由独立验证者审查，经现有 GitHub Actions 检查后再 squash auto-merge。主 Agent 对所有 PR、验证和合并结果负责。

## 0. 开始前的门槛

1. 复述本轮**明确纳入**自动范围的任务；未列入的 PR 和用户亲自保留的工作不动。主 Agent 先用 GitHub API 确认仓库 `allow_auto_merge=true`，并确认 `master` ruleset/branch protection 有 `pull_request` gate、必需 CI 检查及 bypass actor 白名单。缺配置时进入挂起态并报告精确缺项，不能自行更改仓库设置或绕过保护来启动合并。
2. 工作树含用户未提交改动、来源不清，或 PR 混入范围外差异时：停止该工作树操作。把自动任务迁入独立 worktree / 分支。不得 `git clean`、stash、覆盖或把现有修改一起推入 PR。
3. 已存在则复用符合本轮授权的开放 PR，不重复创建；对每个任务记录 `owner + 独立分支 + PR + base SHA`。一般小项目一次开最多 3 个 PR；彼此依赖、改到同文件或同一协议的任务串行。失败/外部不确定时禁止扩大队列。
4. 新代码 PR 目标必须是 `master`，保持 Ready for review。禁止 stacked PR、直接写 master、force push 和合并提交；一律 squash。禁止改签名 workflow、保护规则、required check 或 bypass scope；只有用户明确把其中具体项加入范围，才能另行研究。

## 1. 依赖图和负责人

先把总体目标拆成用户能独立接受或拒绝的行为切片，标明输入、应保持行为、验收断言、预计文件集、先行依赖和角色。共享改动面的 PR 串行，不仅因为两个 Agent 都“能做”就并行。

每个 owner brief 指定：任务目标、base SHA、唯一写集、允许边界、绝不触碰的文件、验收场景、检查方式、需要的证据、基线及交付格式。缺省只拥有该任务的分支和指定写集。reviewer 只读，不能修改代码或认可自己写的提交。主 Agent 做契约澄清、跨 PR 冲突检查、最终验收与 merge-ready 判定。

要求使用 DSH `subagent` 进行分工；准确记录每个 worker 报告的 head SHA。worker 独立结果只在其修改与对应 SHA 对齐时有效；worker 崩溃后启用新 owner，brief 里附已有 PR、当前 SHA、证据及未解决项。

## 2. Owner 的交付步骤

每个 owner 只操作自己的 PR：

1. 基于已约定的 `origin/master` commit SHA 开隔离 branch/worktree，并保持工作区只包含本任务 diff。
2. 锁定文件内容与数据契约。完成后检查改动和必需本地静态步骤，使用 conventional commit。提交到自己的同名远端 feature branch；禁止写 master 和修改 PR 以外的 branch。
3. 创建 ready PR 到 `master`，PR 描述简要写 `Why`、`What changed`、`Scope`、`Verification`。记录 PR number 和 head SHA。
4. 运行本仓库现有 `Pull Request Check`，由 GA 检查 `:packages:desktopTest`、`:composeApp:desktopTest`、debug APK、desktopJar、WASM。feature branch push 不额外触发 push build；PR 检查不可缺失。监控并回报该 SHA 的 workflow/run/job 链接。不得在本机跑 Gradle。
5. 如该 SHA 有失败，读取该 run 的失败日志，比较 base 与 head，修根因并仅更新自身 PR 分支。每次 push 后用新 head SHA 重新验证；旧 head 的绿灯不代替。失败两轮且是同一原因时停止循环，给出反证与恢复条件。
6. 先等 `Pull Request Check` 三个平台和汇总检查成功，**不等待尚缺回执的 Guard 成功**。仅 `Awaiting controller receipt` 是预期等待；其余失败按日志处理。独立 reviewer 必须不是本次实现者，只读核查契约、实际 diff、兼容性、异常路径和当前 CI，直接向主控返回 `PASS <完整 SHA> <证据>` 或 `ISSUES`。head 或基线改变时旧结论失效。
7. 主控确认 PASS、写集、依赖顺序和当前 head/base 后，按 `merge-controller` 技能记录回执，重跑本 PR 当前 SHA 的 Guard。待两项 required checks 均成功，确认无冲突或阻塞讨论后，才请求绑定该完整 SHA 的 squash auto-merge。GitHub 可能立即合并，也可能排队；以 `MERGED` 和 `mergedAt` 为准。清理分支须等对应开发版发布成功。
8. 支持自动合并的 GitHub 设置未开、PR gate 缺失、approval 等待或 API 拒绝时停止，并报告所需操作；不得用普通 `gh pr merge --squash` 绕过保护门槛。

## 3. 主控整合、审查和冲突处理

开启审核门控前，主控再次读每个已纳入 PR 的 diff 和 API 状态，确认：base=`master`、head 是 owner 实际报告 SHA、files 在唯一写集内、PR CI 在该 SHA 全绿、独立 reviewer 结论在该 SHA 仍有效。PR gate 是最终客观 gate，但不能替代独立 review 证据。

PR 并行完成后先检查它们是否互相影响共享调用者、类型、schema、资源或 workflow。不同文件不自动代表可无序合并。按依赖顺序串行设置 auto-merge；只有上一 PR 已 merged、下一 PR 的 head/base 仍有效且当前 PR 检查通过，才为下一项启动合并。发生冲突或 trunk 修改到相同接口时，暂停该 owner，让 owner 在自己的 branch 处理；用新 SHA 重新跑检查、重新独立 review。base 变化导致 GitHub 更新 PR merge SHA 时，以 GitHub 对最新 PR 检查的结论为准。

主控不得自行运行一个会合并未经检查 PR 的 shell 大循环。对每个 PR 单独设置 auto-merge、观察实际状态并继续到下一项。停止条件是指定 PR 都合并或各自给出明确阻塞；收到用户暂停后不继续写入。

## 4. 恢复与结果

每轮在本地现有任务台账或本轮报告中记录 PR、owner、head SHA、CI run、reviewer verdict、auto-merge 是否已设置、最终 state 和下一步。只记可审计结果，不收录凭据。

只按 GitHub 实际 `mergedAt` 报告 PR 合并成功。PR 合并后 root master 构建由 `development-release.yml` 自动触发；要求最终发布时需再确认该 workflow 的具体 run 基于当前 master SHA，并查看 Publish rolling prerelease 是否成功执行。仅 `build.yml` 或 PR workflow 绿灯不代表 `dev` 发布成功。

交付逐 PR 报告：合并 / 失败 / 等待、链接、最终 SHA、检查结果、独立审查结果、以及项目发布 run 状态。存在失败或人工设置门槛时，将剩余部分报告为未完成，禁止降低验收标准。
