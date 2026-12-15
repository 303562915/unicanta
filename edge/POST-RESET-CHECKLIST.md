# 额度重置后的验收清单

> 只在一个场景下用：D1 免费额度把 `exceeded daily row read limit` 打成常态之后，**UTC 零点**额度重置，
> 需要把积压的迁移与「从没在真 D1 上跑过」的写侧一次性验掉。
> 上一次这种窗口是 2026-12-16 00:00 UTC（北京 08:00），积压 `0012`–`0030` 共 19 份迁移。

按顺序做，**每一步都有「预期」和「不对时怎么办」**。不要跳步：后一步的结论依赖前一步。

---

## 0. **不要先探额度** —— 直接把迁移打出去

2026-12-16 实测：这个 gate 在重置边缘是「**放一次、再拒**」。一条
`select count(*) from d1_migrations` 过去了（`rows_read = 11`），紧接着的
`select name from d1_migrations` 又被 `code 7500` 拒掉。

所以**别拿探针去测额度** —— 探针本身就在烧那点预算，而预算正是迁移要用的。
正确做法：跳过探针，直接做第 1 步；迁移 run 的日志会告诉你额度回来了没有
（成功还是那句 `D1 free-tier daily read limit is exhausted`）。

**知道这件事之前**，那次探针唯一的收获是读到了线上状态：`d1_migrations` 里当时有 **11 份**，
即 `0012`–`0030` 共 19 份未落库。这个数字已经记在任务书里，不用再读一次。

**如果非要确认**，就读那一个值，别连读第二条：

```powershell
$tok = (Get-Content session-tasks/.cf-d1-token.local -Raw).Trim()
$acct = 'b26f72da84a182f2702ae1e1b175c467'
$db = '3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b'
Invoke-RestMethod -Uri "https://api.cloudflare.com/client/v4/accounts/$acct/d1/database/$db/query" `
  -Method Post -Headers @{ Authorization = "Bearer $tok"; 'Content-Type' = 'application/json' } `
  -Body '{"sql":"select count(*) as n from d1_migrations"}' -Proxy $env:HTTPS_PROXY | ConvertTo-Json -Depth 5
```

`n` 是 11 就说明还没落库；`n` 是 30 就说明已经补完了。

### 0.1 怎么判断额度回没回来（不花本地预算）

**dispatch 一次 `🧱 Edge D1 migrate`，看结论**：

| 结论 | 含义 |
|---|---|
| `failure` + `::error::D1 额度耗尽，迁移未应用` | 还没回来。**这就是它的正常形状**，2026-12-15 23:33Z 实测过一次 |
| `success` + 日志里有 `pending: …` / `applied and recorded` | 回来了，而且迁移已经打上去了 |

这条比本地探针好：不占额度、有审计记录、成功的话顺便就把活干了。

## 1. 让迁移落到真 D1

优先让 CI 做（它有幂等台账，只打没打过的）：

```powershell
gh workflow run edge-d1-migrate.yml
```

等它跑完，然后：

```powershell
gh run list --workflow edge-d1-migrate.yml --limit 1 --json databaseId,conclusion --jq '.[0]'
gh run view <databaseId> --log | Select-String -Pattern 'FAILED|pending|applied'
```

**预期**：`conclusion: success` 且日志里没有 `FAILED` 行。

**红在哪一句怎么办**：先看 `edge/ROLLBACK.md` 第 4 节的「可逆性」表 ——
- 纯加法迁移（`0001`/`0002`/`0005`–`0014`/`0016`–`0021`/`0023`/`0024`/`0026`–`0029`）失败只是「少一张表」，修好再跑即可；
- 重建型（`0003`/`0015`/`0022`/`0025`/`0030`）失败要按它们各自的头注释恢复（旧表还在 `*_v2` 里）。

## 2. 迁移真的到位了吗（对象数）

```powershell
gh workflow run edge-d1-test.yml   # 它的 schema 断言会列出 91 个对象
```

**预期**：`schema objects present (91); readiness rows: 0`，没有 `missing D1 objects`。

## 3. 只读验收（自动，别手敲）

`🩻 Edge live smoke` 会在迁移成功后自动跑（也可以 `gh workflow run edge-live-smoke.yml`）。

**预期**：`# 结果：N/N 通过，0 失败，0 撞额度`，其中 N 现在是 23。
之前的常态是 `1/19 通过、15 撞额度` —— 如果还是那样，说明第 0 步没真过。

## 4. 写侧验收（**这一份只有人工能跑**）

```powershell
node edge/scripts/verify-edge-live.mjs --write
```

它会在线上真的写探针行（内容一律带 `__probe` 前缀），跑完**打印清理用的 SQL**。

**预期**：约 55 条断言全 PASS。重点看这几条（它们以前从没在真 D1 上跑过）：

| 断言 | 它证明什么 |
|---|---|
| `comments.add` → 立刻可读 | 0009 的并集视图在真 D1 上成立 |
| `给刚提交的条目投票` | 0023 + `vote-write` 的本地基线 |
| `identity-code 找回同一个号` | 0026 指纹与收养链路 |
| `deletion-sync` / `deletion-get` | 0028 + 0030 的 CHECK（`json_array_length`） |
| `crash-reports（匿名）` | 0027 不碰任何凭据 |
| `profile-avatar` / `profile-bio` / `follow` | 0024 |
| `shared-plans*` | 0029 |

**不对时**：脚本会把失败项逐条列出来，且**不会**把额度问题算成失败（归 `QUOTA`）。

## 5. 清掉探针行

脚本末尾打印的那段 SQL 逐条打到 D1（`delete from comments where body like '__probe%'` 等）。

**为什么必须做**：探针行会进并集视图，别人看社区时会看到一堆 `__probe` 内容。

## 6. 收尾

```powershell
gh release view dev --json name    # 确认用户能装到含最新客户端的那一版
git fetch origin master; git rev-list --left-right --count HEAD...origin/master   # 应为 0 0
```

然后更新 `session-tasks/nonchat-cloudflare-master-plan.md` 记下「真 D1 第一次全绿」的时间点与对象数。

---

## 一句话总结

**第 0 步过不去，后面全是白费**，而这个 gate 连 `CREATE TABLE` 都拒 —— 别用「换个库预演」绕它
（2026-12-16 试过，空库一样被拒，见任务书第十六波）。
