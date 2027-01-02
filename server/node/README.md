# 独立 SQLite 遥测后端（历史协议参考）

`server.mjs` 一个文件 + 内置 SQLite（`node:sqlite`，无需编译原生模块），保留原遥测协议供独立部署参考。当前 App 使用 `edge/` 中的 Cloudflare `/api/v1/telemetry-*` 接口，不直接连接这个服务。

此独立服务的接口：

```
POST /rest/v1/rpc/challenge          {}                        -> {challenge, sig}
POST /rest/v1/rpc/record             {payload, challenge, sig, x} -> {ok, accepted}
POST /rest/v1/rpc/package_scores     {}                        -> [...]
POST /rest/v1/rpc/package_scores_for {p_rom, p_rom_version}    -> [...]
```

PoW 与客户端 `util/Pow.kt` 一致：`sha256(challenge + ":" + hex(sha256(payload)) + ":" + x)` 前 8 字节大端
小于 `floor(2^64 / (10000 * 事件数))`。

## 跑起来

```bash
cd server/node
PORT=8787 DB_PATH=/tmp/telemetry.db node server.mjs
```

环境变量：`PORT`（默认 8787）、`DB_PATH`（默认同目录 `telemetry.db`）、`RETENTION_DAYS`（默认 35）、`POW_K`（默认 10000）。

## 测试

```bash
cd server/node
node test/e2e.test.mjs     # 真 HTTP + 真 PoW
```

覆盖：正常批次、challenge 重放、篡改 payload、非法事件类型、伪造 sig、五种 verdict、
ROM 版本/家族/未知 ROM 查询、保留期清理。当前结果：**ALL PASS**。

## 与当前 App 的关系

旧的遥测 URL / API key 构建参数已移除。当前 App 的遥测入口在
`composeApp/src/commonMain/kotlin/io/github/samolego/canta/util/Telemetry.kt`，后端在 `edge/`。
所有 App 构建与验证交给 GitHub Actions；此目录不提供当前 App 的构建入口。
