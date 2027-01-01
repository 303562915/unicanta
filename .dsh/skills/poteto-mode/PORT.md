# UniCanta · pstack / DSH 对照表

[Lauren Tan · 上游版本 6806285baa693aa11896f68bdb1b9d12d54ff779](https://github.com/cursor/plugins/tree/6806285baa693aa11896f68bdb1b9d12d54ff779/pstack) · [MIT 许可](LICENSE)。

以当前项目为作用域。55 项来自上游，另有 [unicanta-verify](../unicanta-verify/SKILL.md) 用于项目验收。下表「目录」项支持模型调用；「手动」项保留用户调用，或按链接用 read 查阅，不常驻模型目录。上游 Cursor 工具未引入；Autopilot 已按 DSH 工具、UniCanta PR 检查及发布约束适配。

示例：用土豆模式排查推荐页离线变空，保留投票与分享，给出验证证据。

当前项目的用户视角功能地图见 [`../../feature-map.md`](../../feature-map.md)，用于测试入口、状态和易混淆边界的查阅；它是按当前源码维护的项目文档，不是上游 pstack 的自动化配置。

| 技能 | 调用 | 移植方式 | 用途 |
|---|---|---|---|
| [poteto-mode](../poteto-mode/SKILL.md) | 目录 | 改写 | 总入口：按需选路由与验收 |
| [poteto-help](../poteto-help/SKILL.md) | 目录 | 改写 | 仅在询问 UniCanta 土豆模式、选技能或 pstack 用法时使用 |
| [setup-pstack](../setup-pstack/SKILL.md) | 手动 | 改写 | 检查本项目 DSH 技能安装和可用能力 |
| [architect](../architect/SKILL.md) | 目录 | 原文适配 | UniCanta 跨模块设计、接口契约或状态归属决策 |
| [arena](../arena/SKILL.md) | 目录 | 改写 | 明确要求比较两个候选方案、原型择优时使用 |
| [swarm](../swarm/SKILL.md) | 目录 | 改写 | UniCanta 确有独立写集的并行分工、跨层覆盖或用户明确要求 swarm |
| [interrogate](../interrogate/SKILL.md) | 目录 | 改写 | UniCanta 复杂改动的独立只读复核，或明确要求反向审查设计 |
| [tdd](../tdd/SKILL.md) | 目录 | 原文适配 | UniCanta 要求测试先行、补回归用例或已存在低成本测试入口的 Bug |
| [benchmark-checklist](../benchmark-checklist/SKILL.md) | 目录 | 原文适配 | UniCanta 真实性能测量、评估提速或性能回退数字 |
| [blast-radius](../blast-radius/SKILL.md) | 目录 | 原文适配 | UniCanta 分析变更影响面、隐含依赖与旧功能回归风险 |
| [figure-it-out](../figure-it-out/SKILL.md) | 目录 | 改写 | UniCanta 无现成流程的大型迁移或多阶段自主任务 |
| [typescript-best-practices](../typescript-best-practices/SKILL.md) | 目录 | 原文适配 | 编辑或审查 UniCanta 管理端 TypeScript / TSX 类型与接口 |
| [how](../how/SKILL.md) | 手动 | 改写 | 只读解释当前调用链和模块归属 |
| [why](../why/SKILL.md) | 手动 | 改写 | 查设计动机或回归时间线 |
| [teach](../teach/SKILL.md) | 手动 | 改写 | 讲透一个子系统 |
| [recall](../recall/SKILL.md) | 手动 | 改写 | 恢复项目上下文 |
| [ketchup](../ketchup/SKILL.md) | 手动 | 改写 | 概括用户上次消息后的进展 |
| [bro](../bro/SKILL.md) | 手动 | 改写 | 把上一条回复说成人话 |
| [in-your-own-words](../in-your-own-words/SKILL.md) | 手动 | 改写 | 复述目标检查理解 |
| [sharpen](../sharpen/SKILL.md) | 手动 | 改写 | 让任务提示更精确 |
| [reframe](../reframe/SKILL.md) | 手动 | 改写 | 找出需求的工程术语与替代解释 |
| [reflect](../reflect/SKILL.md) | 手动 | 改写 | 从当前任务沉淀经验 |
| [automate-me](../automate-me/SKILL.md) | 手动 | 改写 | 按用户明确要求把工作偏好做成项目技能 |
| [correct](../correct/SKILL.md) | 手动 | 改写 | 把反复出现的错误改成可执行检查 |
| [no-prose](../no-prose/SKILL.md) | 手动 | 改写 | 审查过长的 Agent 说明 |
| [no-comments](../no-comments/SKILL.md) | 手动 | 改写 | 审查注释和可编码约束 |
| [show-me-your-work](../show-me-your-work/SKILL.md) | 手动 | 改写 | 记录多阶段任务的决定与证据 |
| [create-verification-skill](../create-verification-skill/SKILL.md) | 手动 | 改写 | 按要求创建项目行为验收技能 |
| [maintain-verification-skill](../maintain-verification-skill/SKILL.md) | 手动 | 改写 | 核对验收技能与当前应用的偏差 |
| [technical-writing](../technical-writing/SKILL.md) | 手动 | 改写 | 组织中文技术文档与变更说明 |
| [unslop](../unslop/SKILL.md) | 手动 | 改写 | 精简表述并保留技术证据 |
| [principle-attack-the-premise](../principle-attack-the-premise/SKILL.md) | 手动 | 原文适配 | 同一核心假设的修复连续失败两次 |
| [principle-boundary-discipline](../principle-boundary-discipline/SKILL.md) | 手动 | 原文适配 | 添加外部输入、错误处理或框架适配 |
| [principle-build-the-lever](../principle-build-the-lever/SKILL.md) | 手动 | 改写 | 重复操作或验证方式脆弱、难复用 |
| [principle-encode-lessons-in-structure](../principle-encode-lessons-in-structure/SKILL.md) | 手动 | 原文适配 | 同一规则被重复提醒或真实错误反复出现 |
| [principle-exhaust-the-design-space](../principle-exhaust-the-design-space/SKILL.md) | 手动 | 原文适配 | 新颖交互或架构有多个合理候选 |
| [principle-experience-first](../principle-experience-first/SKILL.md) | 手动 | 原文适配 | 实现便利与用户操作体验冲突 |
| [principle-explain-the-number](../principle-explain-the-number/SKILL.md) | 手动 | 原文适配 | 报告延迟、通过率、流量或性能数字 |
| [principle-fix-root-causes](../principle-fix-root-causes/SKILL.md) | 手动 | 原文适配 | 排查用户可见故障与回归 |
| [principle-foundational-thinking](../principle-foundational-thinking/SKILL.md) | 手动 | 原文适配 | 新增跨文件状态或领域接口 |
| [principle-guard-the-context-window](../principle-guard-the-context-window/SKILL.md) | 手动 | 原文适配 | 读取材料或委派结果容易膨胀 |
| [principle-laziness-protocol](../principle-laziness-protocol/SKILL.md) | 手动 | 原文适配 | 改动可能引入多层抽象或扩大 diff |
| [principle-make-operations-idempotent](../principle-make-operations-idempotent/SKILL.md) | 手动 | 原文适配 | 生命周期、同步、迁移、重试可能重复执行 |
| [principle-migrate-callers-then-delete-legacy-apis](../principle-migrate-callers-then-delete-legacy-apis/SKILL.md) | 手动 | 改写 | 内部接口发生已获准的破坏性调整 |
| [principle-minimize-reader-load](../principle-minimize-reader-load/SKILL.md) | 手动 | 原文适配 | 调用链难懂、状态散落多处 |
| [principle-model-the-domain](../principle-model-the-domain/SKILL.md) | 手动 | 原文适配 | 状态分支多、非法组合容易出现 |
| [principle-never-block-on-the-human](../principle-never-block-on-the-human/SKILL.md) | 手动 | 改写 | 下一步是可逆并且授权明确的本地工作 |
| [principle-outcome-oriented-execution](../principle-outcome-oriented-execution/SKILL.md) | 手动 | 改写 | 多个阶段完成同一迁移或目标架构 |
| [principle-prove-it-works](../principle-prove-it-works/SKILL.md) | 手动 | 原文适配 | 准备声明功能或修复完成 |
| [principle-redesign-from-first-principles](../principle-redesign-from-first-principles/SKILL.md) | 手动 | 原文适配 | 重复补丁表明原有职责划分已阻碍目标 |
| [principle-separate-before-serializing-shared-state](../principle-separate-before-serializing-shared-state/SKILL.md) | 手动 | 原文适配 | 并发 Agent 或进程会写相同资源 |
| [principle-sequence-verifiable-units](../principle-sequence-verifiable-units/SKILL.md) | 手动 | 原文适配 | 多步骤修改及 CI 依赖长 |
| [principle-subtract-before-you-add](../principle-subtract-before-you-add/SKILL.md) | 手动 | 改写 | 新增配置、文档、状态或兼容层 |
| [principle-test-behavior-not-implementation](../principle-test-behavior-not-implementation/SKILL.md) | 手动 | 原文适配 | 新增或保留一个回归测试 |
| [principle-type-system-discipline](../principle-type-system-discipline/SKILL.md) | 手动 | 原文适配 | Kotlin 或 TypeScript 状态跨模块流动 |

## UniCanta Autopilot 角色技能

- [`pr-owner`](../pr-owner/SKILL.md)：单 PR owner，隔离写集、开 ready PR、逐 SHA 处理 CI。
- [`pr-reviewer`](../pr-reviewer/SKILL.md)：非作者只读审查当前 head，输出 PASS/ISSUES。
- [`ga-doctor`](../ga-doctor/SKILL.md)：读取当前 run 失败日志并把根因修回 owner branch。
- [`merge-controller`](../merge-controller/SKILL.md)：按当前 head、CI、review 和保护规则请求 squash auto-merge。
- [`agent-supervisor`](../agent-supervisor/SKILL.md)：维护 owner/PR/SHA/run/verdict 状态和交接。

## 未启用的 5 项

- `ketchup-video`：依赖视频渲染工具，使用文字版 ketchup。
- `make-bot-ui`：外部机器人与 Webhook 不属于项目开发流程。
- `create-formal-verification-skill`：未配置形式化验证工具链。
- `maintain-formal-verification-skill`：未启用形式验证模型维护。
- `statechart`：上游依赖 TLC / Lean 及额外脚本。
