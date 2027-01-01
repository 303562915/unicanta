---
name: principle-model-the-domain
description: "状态分支多、非法组合容易出现"
disable-model-invocation: true
---
# principle-model-the-domain · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

把正常、加载、空结果、缺缓存、失败与 stale data 建成明确变体。资源所有者、时钟及缓存版本只有一个权威来源；新状态建立前核对所有消费者。

## 上游方法（仅在以上项目条件内适用）

# Model the Domain

Encode the domain in a data structure instead of scattering it across conditionals. The right structure makes invalid states unrepresentable and deletes branches.

Reach for a state machine instead of scattered booleans or phase checks, a typed model instead of loose parameters, a map, registry, or discriminated union instead of branching spread across files, a reducer instead of ad hoc mutations, and an index, queue, or normalized collection where the access pattern calls for it.

Do not force it. Keep boring code when the shape is clear, local, and unlikely to grow, and distrust an abstraction that adds indirection without removing branches or invalid states.

The sign that you skipped this: a feature that grows an if/else chain by one more branch, or a second boolean that must stay in sync with the first.
