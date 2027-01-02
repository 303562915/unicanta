# 回滚手册（边缘写侧）

> 历史迁移阶段记录：当前客户端已经移除 Supabase 回退，关闭 Cloudflare 写入只会使相应请求失败或保留缓存。本文旧客户端行为表不再作为当前验收依据；现行接口与运维入口见 [README.md](README.md)。

> 目标：任何一个域出问题时，**不改客户端、不发版**就能把它单独关掉，并知道哪些数据留在哪里。
> 这份文件是"验收要求里的『回滚』那一项"的落地物，不是事后补的说明。

## 1. 一条环境变量关掉一个域

`edge/wrangler.jsonc` 的 `vars` 里加（或在 Cloudflare 面板上改）：

```jsonc
"EDGE_WRITE_KILL": "points,airport"   // 或 "all"
```

改完重新部署 Worker + Pages。命中的域当场返回：

```json
{ "error": "write_disabled", "domain": "points" }
```

`503`，`Cache-Control: no-store`。

**口径（已用测试钉住，见 `edge/src/index.test.js` 的 `远端总闸 EDGE_WRITE_KILL`）**：

- 只拦**写**：`GET` / `HEAD` 一律不走闸。`all` 也只关写侧 —— 全站一起关等于所有人白屏。
- 域名单接受逗号或空格分隔，大小写不敏感；空串/空白 = 没配闸。
- 关掉之后那一域回到**上线前**的表现：边缘 503 → 客户端回落 Supabase（那边 402，也就是看不见新内容，
  但**不会写坏数据**）。

### 域名清单

| 域名 | 路由 | 表 / 迁移 | 关掉之后客户端会怎样 |
|---|---|---|---|
| `identity` | `POST /identity-bind`、`/identity-resolve` | `0005` `0008` `0021` | 拿不到号 → 所有写口 401 → 全面回落 Supabase |
| `comments` | `POST/DELETE /comments`、`POST /comments/like` | `0001` `0007` `0009` | 评论读了本地缓存、写全部失败 |
| `votes` | `/plan-votes`、`/package-votes`、`/description-fixes/vote`、`/recommendations/vote` | `0010` | 投票点了没反应（原来是 402，一样） |
| `posts` | `/posts`、`/post-comments`、`/post-boosts`、`/sponsor-entries` | `0011` | 发帖/回帖/顶帖全失败 |
| `levelfix` | `/level-fixes/vote`、`/level-fix-ballots`、`/package-addition-votes` | `0013` | 级别修正与缺包投票失败 |
| `content` | `/package-additions`、`/stamps`、`/plan-submits`、`/upload-challenge` | `0014` | 上报缺包/印章/上传方案失败 |
| `airport` | `/airport-*`、`/crowd-airport*` | `0016` | 机场加条目/投票/评分/订阅/众筹全失败 |
| `account` | `/user-login`、`/profile-name`、`/ban-status` | `0017` | 改名/机型上报失败；封禁查询回落到本机旧档案 |
| `points` | `/point*`、`/points-*` | `0020` | 兑换中心全失败（含签到） |
| `telemetry` | `/update-reports` | `0012` | 更新失败上报失败（不影响用户操作） |

读侧（13 个快照域、`/inbox*`、`/titles*`、`/comments` 的 GET）**不在闸的范围内**：它们只读，
出问题的表现是"内容旧"，不是"数据坏"，关掉它们只会让页面变白。

## 2. 客户端侧的开关（需要发版，所以只作兜底）

| 常量 | 位置 | 关掉的效果 |
|---|---|---|
| `EDGE_WRITE_ENABLED` | `data/community/EdgeWrite.kt` | 所有写口不再先试边缘 |
| `EDGE_TELEMETRY_ENABLED` | `util/Telemetry.kt` | 更新遥测不上报 |
| `*_SNAPSHOT_READ_ENABLED`（九个） | `data/community/CommentEdgeRead.kt` | 各域读侧不再走边缘快照 |

客户端每处边缘调用都是「**失败就原样落回原来的 Supabase RPC**」，所以服务端关掉一个域不需要客户端配合。

## 3. 数据在哪、谁权威

- **写侧权威在 D1**：`comments` / `comment_local_writes`（本地评论的审计）、`plan_votes` / `package_votes` /
  `description_fix_votes` / `recommend_votes`、`community_posts` / `post_comments` / `post_boosts` /
  `sponsor_entries`、`level_fix_votes` / `level_fix_ballots` / `package_addition_votes`、
  `plans` / `package_additions` / `package_stamps` / `upload_nonce`、`airport_*` / `crowd_airport*`、
  `points_ledger` / `points_checkins` / `point_offers` / `point_offer_codes`、`identity_*`。
- **读侧权威仍是 Supabase**：那 13 张 `*_snapshot` 投影是从 Supabase 灌进来的，D1 里是副本。
  边缘的读 = 投影 ∪ 本地写入（`*_visible` 视图），所以**写了立刻能读回**。
- **同时存在于两边的那部分**（历史上 Supabase 也写过的行）**不会自动回流**：Supabase 数据面 402 期间
  边缘的写入只进 D1。Supabase 恢复后要不要回灌是独立决定，见第 5 节。

## 4. 迁移的可逆性

| 迁移 | 可逆性 | 不逆的代价 |
|---|---|---|
| `0001` `0002` `0005` `0007`–`0014` `0016`–`0021` | **纯加法**（`CREATE TABLE/INDEX IF NOT EXISTS`、`CREATE VIEW`） | 不用逆：多出来的表不影响任何人 |
| `0003` `0015` `0022` | 用了 `DROP` + `RENAME` 重建 | **旧的丢了就回不去**；回滚只能靠那一代的数据重新灌 |
| `0004` | `ALTER TABLE ADD COLUMN`（一次性，CI 重放时跳过） | 同上，加列本身无害 |
| `0009` | `DROP VIEW` + `CREATE VIEW` | 视图可随时重建，无数据损失 |

`0022` 之后的规矩：**要加列就走"建新表 → 复制 → 丢旧表 → 改名"**，因为 SQLite 没有
`ADD COLUMN IF NOT EXISTS`，而 CI 会把每份迁移重放一遍（`0004` 是唯一被豁免的一次性迁移）。

## 5. 全部关掉（最后手段）

1. `EDGE_WRITE_KILL=all` → 所有写口 503，读口照常（社区还是能看，只是不能写）。
2. 要连读也停：把 `site/db/*.json` 与 13 个快照域的路由摘掉会麻烦得多 —— 实际上**不建议**：
   快照读只读投影，出问题的概率最低，关它只会让社区整页空白。
3. 真要回到"纯 Supabase"：客户端设 `EDGE_WRITE_ENABLED=false` 并发版。**这是唯一需要发版的动作**，
   所以它排在最后。

## 6. 出问题时的检查顺序

1. `GET /health` —— Worker 活着吗。
2. `GET /api/v1/plans?limit=1` —— 503 且带 `retryAfter` 之类的话看是不是 D1 额度
   （`Your account has exceeded D1's free tier daily row read limit`，UTC 零点重置）。
3. `🩻 Edge live smoke` 的最近一次 run —— 它会给出「读侧 14 个端点 + 身份 + 隐私」那张表，
   并区分 `QUOTA`（额度）与真失败。
4. `🧬 Real SQLite write path` —— 真实引擎上 82 条断言，证明 SQL/约束/视图本身没坏。
5. 到这一步还定位不到，就用 `EDGE_WRITE_KILL` 关掉可疑的那个域，把影响面缩到最小，再慢慢查。

---

## 5. 线上验证记录（2026-12-16 实测）

总闸**在线上真的验过一次**，不是只有单测：

```powershell
cd edge
# 1) 只关 sharedplans 这个域（挑一个当时没有真实写入的域，窗口约 60 秒）
npx wrangler deploy --config wrangler.jsonc --var EDGE_WRITE_KILL:sharedplans

# 2) 验：写被挡、读照旧、健康检查正常
curl -s -x $env:HTTPS_PROXY -X POST https://unicanta-edge.303562915.workers.dev/api/v1/shared-plans/add `
  -H 'Content-Type: application/json' -d '{"p_title":"x","p_apps":[]}'
# → {"error":"write_disabled","domain":"sharedplans"}     （503）
curl -s -x $env:HTTPS_PROXY -X POST .../api/v1/shared-plans -d '{}'
# → []                                                      （读口不受影响）

# 3) 撤掉（用回配置里的 vars，别再带 --var）
npx wrangler deploy --config wrangler.jsonc
# → 写口恢复成正常的 401 identity_required / 200
```

三条要记住：

1. **`--var` 只在这一次部署生效**，撤回必须用「不带 `--var` 的配置部署」，不是「填个空值」。
2. 总闸只挡**非 GET/HEAD**：读口一律放行（全站一起关 = 所有人白屏）。
3. 挑域时挑当下没有真实写入的（这次选了 `sharedplans`，刚上线、还没有真实用户内容），
   把窗口压到一分钟内。
