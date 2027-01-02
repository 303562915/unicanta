---
title: 号卡与宽带私域商品同步
---

# 号卡与宽带私域商品同步

## 概览

应用内「关于 → 流量卡」页面的商品和提醒，使用代理后台登录后的私域数据。GitHub Actions 每 10 分钟执行一次同步；不会依赖用户电脑常开。

链路如下：

1. [haoka-private-sync.yml](https://github.com/303562915/unicanta/blob/master/.github/workflows/haoka-private-sync.yml) 调用赞大爷免费代理接口，分批检查代理是否能访问 172 的验证码和商品 API；选择成功的国内代理。
2. 同步脚本请求验证码图片，通过 OCR.Space 识别；用 GitHub Secrets 中保存的后台账号、密码登录。
3. 使用后台会话请求 `api/Products/Query`，按 `OnShop=true` 与 `IsKuan=0/1` 分别抓在售号卡、宽带；再请求 `api/Products/NewProduct` 取得后台最新新品列表。
4. 同步脚本将完整快照发到 Pages Function `/api/v1/haoka-sync`。Worker 校验 `HAOKA_SYNC_SECRET` 后写入 D1，并对比上次完整快照。
5. Worker 更新上新 / 下架事件、最新新品缓存；按用户关注设置发邮件。
6. App 的「关于 → 流量卡」顶部「上新 / 下架」按钮进入记录页：显示后台最新新品和快照变化。商品卡片可打开详情并跳转办理链接。

相关实现：

- [同步工作流](https://github.com/303562915/unicanta/blob/master/.github/workflows/haoka-private-sync.yml)
- [代理筛选脚本](https://github.com/303562915/unicanta/blob/master/edge/scripts/pick-haoka-proxy.mjs)
- [私域登录、验证码与商品接口](https://github.com/303562915/unicanta/blob/master/edge/src/haoka-private.js)
- [快照差异与定时入口](https://github.com/303562915/unicanta/blob/master/edge/src/haoka-catalog.js)
- [受共享密钥保护的同步入口](https://github.com/303562915/unicanta/blob/master/edge/src/haoka-sync.js)
- [D1 私域会话表迁移](https://github.com/303562915/unicanta/blob/master/edge/migrations/0116_haoka_private_auth.sql)
- [D1 最新新品缓存迁移](https://github.com/303562915/unicanta/blob/master/edge/migrations/0117_haoka_private_recent.sql)
- [订阅、提醒和更新记录接口](https://github.com/303562915/unicanta/blob/master/edge/src/haoka-watches.js)
- [独立网页接口、邮箱订阅与佣金展示](https://github.com/303562915/unicanta/blob/master/edge/src/haoka-web.js)
- [独立私域卡网页](https://github.com/303562915/unicanta/blob/master/site/haoka/index.html)
- [独立网页订阅表迁移](https://github.com/303562915/unicanta/blob/master/edge/migrations/0137_haoka_web_watch.sql)
- [客户端商品列表与详情](https://github.com/303562915/unicanta/blob/master/composeApp/src/commonMain/kotlin/io/github/samolego/canta/ui/screen/HaokaScreen.kt)
- [客户端上新 / 下架页面](https://github.com/303562915/unicanta/blob/master/composeApp/src/commonMain/kotlin/io/github/samolego/canta/ui/screen/HaokaUpdatesScreen.kt)

## 工作流与频率

- **运行节奏**：GitHub Actions cron `*/10 * * * *`，即每 10 分钟；也可在 Actions 页面手动运行 `Haoka private sync`。
- **代理选择**：每轮从赞大爷或公开国内代理列表分批探测。候选代理必须能取验证码，并能请求商品接口（无会话时返回 401 也代表 API 网络可达）。本轮会保留多个可用代理，单个请求失败时自动切换。
- **后台会话**：同步脚本会尝试读取本地临时会话缓存；GitHub Actions 是无持久文件的一次性 runner，因此没有缓存时重新取验证码、登录。会话 JWT 不写进日志。
- **商品完整性**：两种商品各分页抓取；接口计数变动、页缺失、重复 ID 导致数量不一致或请求失败都会让本轮失败，D1 保留旧快照，不生成整批下架。
- **第一次成功同步**：只写基线，不制造历史上新 / 下架事件。之后仅在完整快照成功时，对比前后在售商品 ID 集合生成变化记录。
- **两种上新信息（不是重复规则）**：
  1. **后台最新新品**：读取后台 `NewProduct` 接口，页面展示接口当前返回的最多 9 条。新出现在该列表的商品会生成一条上架事件并参与邮件提醒；商品从该列表消失，不等于下架，也不会单独生成下架事件。
  2. **上架 / 下架变化记录**：比较相邻两次完整的在售号卡、宽带快照。新 ID 记为上架，旧 ID 消失记为下架；首轮基线不产生事件。邮件提醒按用户关注范围同时检查快照变化和 `NewProduct` 新出现商品，同一商品在同一轮只生成一次事件。
- **页面详情**：更新卡片按商品 ID 再请求详情，显示主图、价格、流量/通话、运营商和详情说明；已下架时办理按钮关闭。

## 订阅邮件

用户在「流量卡」页：

- 点铃铛关注号卡或宽带类别；
- 点商品卡片的星标关注单个商品；
- 在「我的 → 编辑资料」绑定邮箱后，打开邮件提醒开关；
- 可点「发送测试邮件」。

关注数据按应用身份保存。Worker 只读取账号资料里已绑定邮箱，不接收客户端自填收件邮箱。邮件只在完整快照或后台最新新品出现关注范围变化后发送，成功后推进该用户的通知游标；失败时保留游标供下一次重试。

## 独立网页

独立页面地址（图床）：`https://cloudflare-imgbed-erh.pages.dev/file/unicanta/haoka/index.html`。

- 邮箱登录入口放在「邮件提醒」弹窗里，登录邮箱同时作为邮件提醒接收邮箱；登录后可选择号卡上新 / 号卡下架 / 宽带上新 / 宽带下架，订阅保存到 `haoka_web_watch_subscriptions` 和 `haoka_web_watch_categories`。通知选项会写入浏览器 `localStorage`，修改后自动保存到服务端。
- 佣金只在登录邮箱为 `123456@qq.com` 时由 `/api/v1/haoka-web?email=...` 返回；未登录或登录其他邮箱时接口不返回佣金字段。邮箱登录状态保存在浏览器 `localStorage`，页面提供退出按钮。
- 页面使用与 App 一致的浅色 Material 主题（浅灰背景、白色卡片、蓝色主按钮），不再使用黑色主题。
- 网页数据接口 `/api/v1/haoka-web` 返回当前在售商品、最新新品、上架 / 下架记录，以及给代理看的佣金字段（`sPrice`、`sPriceRead`、`backMoneyType`、`maxMoney`）。佣金大于 50 元时网页按 65% 展示，剩余 35% 归平台；不超过 50 元原样展示。
- 同步脚本还会读取公开店铺列表，补全与 App 相同的价格、流量、通话、标签、销量和办理链接；商品主图通过国内代理下载后转存到图床 `unicanta/haoka-products`，网页优先使用图床地址。
- 佣金只在独立网页展示；App 的商品和提醒接口不展示佣金，也不修改 App 客户端代码。
- 网页订阅与 App 订阅共用同一组商品变化事件；邮件带签名退订链接，可通过 `/api/v1/haoka-web-watch` 退订。

## GitHub Secrets

以下值在 GitHub 仓库 **Settings → Secrets and variables → Actions → Secrets** 设置；部署工作流将需要的值同步为 Worker secret。文档、源码和 Actions 日志都不放真实值。

- `HAOKA_USER`：后台登录账号。
- `HAOKA_PASSWORD`：后台登录密码。
- `OCR_SPACE_API_KEY`：OCR.Space API key；公共测试 key 有调用限制，长期使用建议换为自己的 key。
- `ZDOPEN_APP_ID`、`ZDOPEN_AKEY`：赞大爷代理接口凭据。
- `HAOKA_SYNC_SECRET`：同步脚本到 Worker 的共享密钥；两侧需一致。

更新 `HAOKA_SYNC_SECRET` 后，要重新运行 `🚀 Deploy edge worker`，随后 `Haoka private sync` 才能成功推送快照。更新 `HAOKA_USER`、`HAOKA_PASSWORD`、`OCR_SPACE_API_KEY`、`ZDOPEN_APP_ID` 或 `ZDOPEN_AKEY` 后，重新运行 `Haoka private sync` 即可；这些值由 GitHub Actions 同步步骤运行时读取，不需要为它们单独重新部署 Worker。

## 排障

| 现象 | 检查方向 |
|---|---|
| `Pick domestic proxy` 失败 | 赞大爷无代理返回、代理不可连或代理服务凭据失效；重新手动触发工作流。 |
| `haoka_ocr_http_429` / `haoka_captcha_ocr_failed` | OCR key 限流或图像识别失败；配置个人 OCR.Space key 后重跑。失败轮不会更新商品快照。 |
| `haoka_private_login_rejected` | 登录账号、密码或验证码错误；看工作流失败阶段，不输出账号密码或验证码。 |
| `haoka_private_network` | 当前候选代理访问后台失败；重新运行工作流会重新选择代理。 |
| `haoka_sync_failed:401` | 检查 Worker 的 `HAOKA_SYNC_SECRET` 与 GitHub secret 是否匹配，然后重新部署 Worker。 |
| 页面有新品但变化记录为空 | 新品接口列表和快照差异不同：最新列表会立刻显示；变化历史要对比上一次完整快照。首次基线不会生成历史事件。 |
| 邮件未收到 | 检查用户是否绑定邮箱、是否开了邮件提醒，以及 `FOXMAIL_USER` / `FOXMAIL_AUTH_CODE` Worker secrets；再看下一轮同步结果。 |

## 运行边界

- 同步由 GitHub Actions runner 执行；正常运行不依赖开发者 Windows 电脑开机或保持登录。本机调试脚本只是排查工具，云端工作流成功后不需要本机定时任务。
- 172 后台只接受国内网络访问；GitHub Actions 的同步步骤通过赞大爷提供的国内 HTTP/SOCKS 代理访问后台。
- 代理是短效公共代理，速度和存活时间会变化；工作流每轮都会重新筛选，某一轮没有可用代理时保留旧数据，之后定时任务再试。
- OCR.Space 免费测试 key 可能限流；需要长期稳定时换成自有 API key。
- 号卡/宽带变化记录来自每 10 分钟一次的定时快照，实际可见时间受 Actions 排队、后台和代理可用性影响；不是平台实时推送。
- “已从在售列表消失”表示两次完整私域快照间该商品不再出现在后台在售列表，不代表平台提供了精确下架时间。
