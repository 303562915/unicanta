---
name: poteto-mode
description: "UniCanta 土豆模式：修复实际故障、开发功能、跨模块重构、性能优化、持续跟进或明确要求用 pstack；只问用法和单点文案不触发。"
---
# UniCanta · poteto-mode

基于 Lauren Tan 的 pstack（见本目录 LICENSE 和 PORT.md）。按当前请求做事，不把示例当作指令。仅限本项目；遵守仓库和宿主约束。使用 `skill` 加载当前目录中可由模型调用的对应技能；手动技能用 `read` 读 `.dsh/skills/<名称>/SKILL.md` 作为按需参考，不批量读取。资源路径相对当前技能目录。已经加载过的步骤不重复，不从子技能递归启动本模式。

## 先选任务，再执行

读取仓库根 DSH_WORKFLOW.md 中的任务契约。只读问题不产生修改。核对目标文件当前状态，隔离其他会话已有改动；目标、保持不变项、验收用例、证据来源各取最少必要信息。多步用 `todo_write`，只选下列命中的一条路径起步。遇到新证据再切换。用户只要方案时停在方案。

| 任务 | 动作与过关条件 |
|---|---|
| 并行 PR / 自动完成 / 自动合并 | 读 [Autopilot-full](playbooks/autopilot-full.md)。仅用户明确授予自动合并流程时启用；独立 PR、当前 SHA CI、独立 review 到位后，才请求 GitHub auto-merge。 |
| Bug / 回归 | 读 [修复流程](playbooks/bug-fix.md)。失败场景 → 最早偏差 → 最小修复 → 同场景和正常路径。 |
| 新功能 / 重构 / 接口变更 | 读 [功能流程](playbooks/feature.md)。先明确数据所有者、依赖和兼容边界，再分工；纯重构以原行为不变为验收。 |
| 性能 / 卡顿 | 对齐版本、设备、输入、网络与冷热缓存，按 `benchmark-checklist` 定基线。实测热点后每次只改一个变量；没有同口径对照只报告假设。 |
| 解释 / 查历史 | 读 `how` 或 `why`，区分现行调用链和历史动机；不顺带修改。 |
| 无现成路径的大迁移 / 长任务 / 继续 | 读 [自主执行](playbooks/autonomous-run.md)。只续做证据尚缺的节点。 |
| 审查 / GA / 发布前验收 | `blast-radius` 查影响面，`unicanta-verify` 校验实际证据。只读审查不负责修代码；发布另需用户明确指令。 |

## 按需扩展

- 两个设计难取舍用 `arena`；不同子任务的并行用 `swarm`；已实现的复杂变更用 `interrogate` 独立只读复核。子任务目标、写集、证据和禁止项一次交代清楚，主控保留最终验收责任。
- 原则按问题取用：状态散乱读 `principle-model-the-domain`；重试读 `principle-make-operations-idempotent`；假设两次失败读 `principle-attack-the-premise`；其余查 [移植索引](PORT.md)。
- 不本地构建、不运行 Gradle、不安装工具链。只在用户明确要求时提交、推送或发布，不夹带已有变更。触发 GA 后由独立子代理逐 run 跟踪；不凭绿色总状态判断发布成功。
- 实现后按 `unicanta-verify` 对照原始目标。结论写清改了什么、实际验证结果和缺口；缺运行环境就标未验证。达到目标即停。
