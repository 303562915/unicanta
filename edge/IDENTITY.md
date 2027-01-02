# 身份私有半区（Cloudflare 侧）

> 历史设计档案：下文记录迁移早期的影子阶段。当前身份读写由 Cloudflare 承担，旧库导入与同步脚本已移除；现行入口见 [README.md](README.md) 和 `src/identity.js`。不要按下文恢复旧同步流程。

这是 `edge/` 里的身份影子实现：让老用户在 Cloudflare 侧**能被认出来**，同时不让凭据的明文进入
D1、日志或任何响应体。它**不是**身份迁移的完成态，也**不参与**任何线上读写路径。

- 设计来源：`session-tasks/identity-migration-design.md`（只读设计，已核过 Supabase 源码）。
- 本轮落地：`migrations/0005_identity_private.sql`、`src/identity.js`、`src/identity.test.js`、
  `src/index.js` 的两条内部路由。
- 不动的：`server/**`（Supabase 迁移一行未改）、`composeApp/**`（客户端另有人做）、任何现有
  公开快照路由的行为。

## 1. 存了什么

| 表 | 列 | 说明 |
|---|---|---|
| `identity_principal` | `user_id` TEXT PK、`display_name`、`created_at`、`last_seen_at` | 可公开展示的字段。影子期 `user_id` 由 token 指纹派生，不是 Supabase 的号段；将来真导入时原样写入 `canta_users.id`，不重新编号 |
| `identity_credential_fingerprint` | `fingerprint` TEXT PK、`user_id`、`kind`、`created_at`、`last_seen_at` | 唯一接触凭据的表，而接触方式只有 HMAC-SHA-256 指纹。`kind ∈ {token, device_key, recovery}`，CHECK 约束 |
| `identity_ban` | `user_id` TEXT PK、`reason`、`created_at` | 只记「谁、为什么」。封禁**手法**（token / device_key）留在 Supabase `private.canta_bans`，不进这张表 |

三张表全部 `STRICT`，每条 CHECK 都对应一条外部约束：指纹必须是 64 位小写 hex、`user_id` 必须是
数字且 ≤20 位、时间戳必须是 `toISOString()` 形态、`kind` 是三选一。索引只建一个
`identity_credential_user_idx(user_id, kind)`，对应「这个身份有哪些凭据」这一种查法；按指纹查走主键。

迁移**不写任何行**：三张表初始为空，没有影子身份存在。

## 2. 为什么 D1 里没有明文

- 进来的只有请求体内存里的那一个值。`hmacFingerprint(secret, kind, value)` 用
  `crypto.subtle` 做 HMAC-SHA-256，返回 64 位小写 hex；`value` 先 trim 再按 kind 限长
  （token 120、device_key 128、recovery 200），与 Supabase 存进去时的
  `left(p_token,120)` / `left(btrim(p_device_key),128)` 对齐 —— 否则同一个凭据在两边会算成两个身份。
- `kind` 参与 HMAC 的报文（`"<kind>\u0000<value>"`），所以同一个字符串当 token 用和当 device_key
  用会得到两个无关的指纹，不存在跨 kind 撞键。
- 裸 SHA-256 不用：token 虽然是随机的，但一个可离线枚举的 hash 仍然是可关联凭据；HMAC 的密钥只在
  Worker 内存里。
- 没有 `FOREIGN KEY`：D1/SQLite 的外键要每条连接开启，写上去只会在一种环境生效。顺序改由代码保证
  （先 principal 再指纹行），孤儿 principal 无害 —— 没有指纹行就没人能解析到它。
- 响应体只有 `{userId, displayName, source, via}`。没有 token、没有 device_key、没有指纹、没有 hash。
  D1 异常一律吞掉回 `503 bind_failed`，因为异常文本可能带 SQL 和绑定值。

## 3. 密钥：`IDENTITY_HMAC_SECRET`

在 Cloudflare 侧用 wrangler 配，值不进仓库、不进文档、不进日志：

```
cd edge
npx wrangler secret put IDENTITY_HMAC_SECRET
```

- 至少 32 字符（与 `SYNC_SECRET` 同一条底线：短 key 等于可猜的 key）。
- **缺失就整体 503 `identity_not_configured`**，两条身份路由一律不落库、不返回值。没有「退化成空密钥」
  或「退化成明文比对」的分支：空密钥算出的指纹谁都能算，比不可用更糟。
- 轮换 = 换 key 后**所有指纹失效**（历史行无法再匹配新 key）。真做轮换时正确顺序是：先双 key 验证，
  再重算全部指纹，最后撤旧 key。本轮没有做双 key。

## 4. 两条路由

都是 `/internal/v1/*`，与 `comment-events` 完全同一套门：`SYNC_SECRET`（≥32）+ `X-Comment-Sync-Secret`
头，constant-time 比较。公开的 `/api/v1/*` 下**没有**任何身份信息。

### `POST /internal/v1/identity-bind`

请求体（只从 body 取，不看 query）：

```json
{ "token": "<32 hex>", "deviceKey": "<客户端算出的稳定 hash，可省略>" }
```

| 情况 | 行为 | 状态码 |
|---|---|---|
| 没有 `IDENTITY_HMAC_SECRET` | 不做任何事 | `503 identity_not_configured` |
| 服务密钥不对 | — | `401 unauthorized` |
| `token` trim 后 < 8 | 与 Supabase 同一条线 | `400 token_too_short` |
| 设备键已绑定 | **已有 token 赢**：返回它的 `userId`，本次 token 不落库（等同 Supabase 让调用方丢弃新 token） | `200`，`via: "device"` |
| 设备键是新的 | 绑定到当前 token 的指纹，再按指纹派生 `userId` | `200`，`via: "device"` |
| 不带 deviceKey | 只按 token 认（web 端没有稳定设备值） | `200`，`via: "token"` |
| 派生的 `userId` 已被另一个 token 占着 | 不合并两个人，拒绝 | `409 identity_conflict` |

响应：

```json
{ "userId": "281474976710655", "displayName": "", "source": "cloudflare", "via": "device" }
```

`source: "cloudflare"` 是给客户端看的标记：这是影子身份，Supabase 还不知道它。

### `GET|POST /internal/v1/identity-resolve`

凭据走头：`Authorization: Bearer <token>`，或 `X-Canta-Token`。答 `{userId, displayName, source}`
或 `404 identity_not_found`。`resolveIdentity()` 这个函数对「认不出来」返回 `null` 而不是抛错 ——
和 `private.identity_of` 的「查不到就说不知道」一致；只有密钥不可用才抛 `identity_not_configured`。

## 5. 幂等怎么保证

| 操作 | 机制 |
|---|---|
| `hmacFingerprint` | 纯函数：同一 `(secret, kind, value)` 永远同一串 hex |
| `resolveIdentity` | 只读，无副作用 |
| `identity-bind` | 主键 + `ON CONFLICT(fingerprint) DO NOTHING`，写完再回读赢家。重复调用只刷新 `last_seen_at`，不产生第二行；设备键竞争时两边回读到同一个赢家 |

`identity-bind` 的实际写序（竞争安全的理由）：

1. 设备指纹已存在 → 直接返回它的 `user_id`（新 token 不写）。
2. 不存在 → 先用**派生 id** 抢占设备指纹行，然后立刻回读。若回读到的 `user_id` 不是自己，说明另一台
   机器先到，返回它的 id，并且**不写**本次 token 的指纹 —— 输家不能留下一个指向幽灵用户的 token。
3. 只有抢到设备行（或压根没有设备键）才写 principal + token 指纹（一个 D1 batch），再回读确认。

## 6. 与 Supabase 的逐条对应

| Supabase | Cloudflare | 差异 |
|---|---|---|
| `identity_bind(p_token,p_device_key)`，设备键命中则已有 token 赢 | 同一语义（第 5 节写序 1） | CF 不返回 token；客户端拿不到「旧 token」，只能拿 `userId` |
| `identity_bind` 新建行、分配自增 id | 按 token 指纹派生 `userId` | **不新编号、不改 Supabase 的 id**；17/18 位数字，落在 Supabase 号段之上 |
| 设备键作为 lookup key | `kind='device_key'` 的指纹 | 客户端本来就存 hash，这里再 HMAC 一次 |
| `private.identity_of(token)` 认不出返回 null | `resolveIdentity` 返回 null | 一致；只有密钥缺失才抛错（Supabase 无此情形） |
| token 存明文、`left(token,120)` | 只存指纹，同样截 120 后再 hash | CF 侧无法反推 token |
| `private.identity_codes` 存 bcrypt(code) | 本轮**不导**；`kind='recovery'` 只预留 | 恢复码仍走 Supabase，仅由 Supabase 校验 |
| `private.canta_bans`（token/device_key/user_id + 唯一索引） | `identity_ban(user_id, reason)` | 只搬「谁被封」，不搬封禁手法 |
| `public.banned_identities()` 只出 `{id,reason,at}` | 同形（`user_id, reason, created_at`） | 本轮没有公开路由 |

## 7. 当前边界：绝不参与任何读写路径

- 没有客户端接线：`composeApp/**` 没改，App 仍然只跟 Supabase 说话。
- 没有公开读路由：`/api/v1/*` 里没有身份端点，`readSnapshot` / `readComments` 不碰这三张表。
- cron `scheduled()` 不调用身份代码。
- 表初始为空，导入脚本不存在 —— 线上真实身份一条都没有进 CF。
- 两条路由即使被调用，也只是写影子表；Supabase 一行不变。

## 8. 验证

- `src/identity.test.js`（CI `npm test`）：FakeD1 契约测试。缺密钥 503、短 token 400、同设备键第二个
  token 返回第一个 `userId`、同 token 两次同 `userId` 且只有一行、绑定的 SQL 参数里不含原始
  token/deviceKey（只出现两串 64 位 hex）、响应体不含凭据、`resolveIdentity` 未命中返回 null、
  派生 id 冲突 409、D1 失败不回声。
- `.github/workflows/edge-d1-test.yml`：`migrations/0005` 随整套迁移应用两次（幂等），然后断言三张表
  起始为空、且 `STRICT`/`CHECK` 真的拒掉大写指纹、未知 `kind`、非数字 `user_id`。
- 本机没有任何 npm 依赖（`edge/node_modules` 只有缓存），不在本地安装；单元测试与真实 D1 校验都在 CI 跑。

## 9. 距离真正切换还差什么

1. **客户端接线**：App 把 `identity_bind` 的调用点指向 CF 之前，必须先确认 CF 侧已有这个 token 的指纹映射，
   否则会拿到一个 Supabase 不认识的影子号。顺序只能是：先导入，再灰度量读，最后才切写。
2. **存量导入**：需要真实 `canta_users.id` / `canta_device_keys` 与 HMAC 密钥，在一个受控 job 里算指纹。
   这次明确不做（要真实数据，另开一轮）。导入后 `deriveUserId` 退场，`user_id` 改为原 id。
3. **恢复码**：`private.identity_codes` 的 bcrypt 验证留在 Supabase。CF 侧要接管，得先有一个私有的、
   不出 D1 明文的校验路径（KMS/vault），`kind='recovery'` 只是预留位。
4. **封禁生效**：`identity_ban` 目前只是数据。要真拦，得让 bind/resolve 读它并 deny-wins（任何一侧
   有 active ban 就拒绝），同时公开名单仍只出 `{id, reason, at}`。
5. **双写观察**：客户端同时打 Supabase 与 CF，比对同一 token 在两侧得到的 `userId` 是否恒定；不一致
   就是导入遗漏，必须停下来查，不能靠「以 CF 为准」掩盖。
6. **回滚**：回滚只切流量/feature flag，回到 Supabase 的 `identity_bind` / `identity_of`。**不清 D1** ——
   影子表是重放和事后核对的唯一凭据。
