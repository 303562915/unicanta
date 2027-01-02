---
name: principle-type-system-discipline
description: "Kotlin 或 TypeScript 状态跨模块流动"
disable-model-invocation: true
---
# principle-type-system-discipline · UniCanta

仅限当前请求。遵守 DSH_WORKFLOW.md；不本地构建，未经明确要求不提交、推送或发布。

用 sealed/domain type 明确可选与失败状态，边界解析不可信输入，穷尽匹配变体。遵循该模块现有风格与序列化约束；不机械套语言专属技巧。

## 上游方法（仅在以上项目条件内适用）

# Type System Discipline

Make the compiler reject impossible states, mismatched primitives, and unhandled variants.

- **Brand semantic primitives.** If two arguments share a primitive type but mean different things, give each its own type. Validate once at creation.
- **External data is untyped until parsed.** JSON, RPC payloads, CLI args, config, environment variables, and database rows go through a parse function at the boundary that returns the typed model.
- **Derive types from authoritative schemas.** When a schema file owns a shape, derive the type from it instead of hand-rolling a parallel one.

For TypeScript syntax, see the **typescript-best-practices** skill.
