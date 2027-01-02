<div align="center">

# Canta · unicanta

**免 root 卸载系统应用 / Uninstall pre-installed apps without root**

**简体中文** | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

基于上游 Canta 项目，由 [Shizuku](https://shizuku.rikka.app/) 授权，
包名 `io.github.a303562915.unicanta`，内部代号 **unicanta**。

</div>

---

## 这个 fork 做了什么

上游 Canta 是「选择应用 → 点垃圾桶 → 卸载」。本分支在此基础上补齐了**卸载前后**的三件事：
知道自己删的是什么（设备规则 + 社区方案）、删错了能看出来（救砖信号 + 批量护栏）、
以及**不依赖上游服务器**（自建遥测后端，可完全离线自托管）。

| 方向 | 上游 | 本 fork |
|---|---|---|
| 界面语言 | 英文为主 | 中文全量翻译，应用名与设置项都是中文 |
| 应用 ID | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| 遥测后端 | 上游服务器 | Cloudflare Workers + D1；`server/node` 保留为独立参考实现 |
| 卸载建议 | 通用 debloat 列表 | 按 **品牌 / 机型 / ROM 版本** 判定的安全规则 |
| 救砖信号 | 无 | 新增 `restored` 事件（build 未变却被装回 = 人工救砖），单独计入判分 |
| 批量卸载 | 直接执行 | 大批量前弹告警，列出「上一批之后新装的包」 |
| 社区方案 | 无 | 上传 / 阅读 / 点赞 / 评论，按安装身份去重 |
| ROM 适配 | 部分 ROM 读不到包列表 | HyperOS / MIUI 隐藏包列表的兜底与授权入口 |

---

## 主要改动

### 1. Cloudflare 遥测

客户端（`util/Telemetry.kt`）把可选的应用包分析发送到本项目的 Cloudflare 服务。Worker 源码和 D1 迁移公开在 [`edge/`](edge/)。

| 接口 | 用途 |
|---|---|
| `POST /api/v1/telemetry-challenges` | 签发一次性的工作量证明挑战 |
| `POST /api/v1/telemetry-events` | 校验并接收匿名应用包事件 |
| `GET /api/v1/package-scores` | 从 D1 读取全局聚合的应用包评分 |

按 ROM 区分的评分也会使用公开的离线快照。客户端不再提供旧数据库端点或 API key 构建参数；构建与验证统一在 GitHub Actions 运行。

[`server/node/`](server/node/) 保留为原遥测协议的独立 SQLite 实现，供单独部署时参考；当前应用使用上面的 Cloudflare 接口。

**Proof of Work 与客户端 `util/Pow.kt` 一致**，服务端不需要信任客户端上报：

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

同一条 challenge 重放会被拒，payload 被篡改则 PoW 校验失败。

### 2. `restored` 事件与批量卸载护栏

事件类型：`uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**。

`restored` 是本 fork 新增的：包在 build 号未变的情况下又被装回，只可能是人手动的——
它是「这批卸载救过砖」的唯一数据来源，也是判分里权重最高的信号。

配套的界面行为：卸载批次过大时先弹 `UnsafeSelectionDialog`；上一批之后新出现的包会被点名，
救回过的批次在列表里单独浮出（`RestoreSuspectsDialog`）。

判分阈值（本项目自定，上游未公开）：

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. 设备安全页与卸载规则

`util/SafetyRules.kt` 把「这个包能不能删」从包名判断升级为**设备判断**：
规则来自 `files/safety_rules.json`，按 `brand / model / rom / romVersion` 匹配，
产出 `SAFE` / `RISKY` / `CRITICAL` 三档。设备画像（含 fingerprint）只在本机使用，
**不上传**——这正是遥测承诺不发的东西。

`SafetyRulesScreen` 两个页签：本机规则的命中情况 + 社区方案入口。

### 4. 社区方案

`data/community/PlanRepository.kt`：方案 = 一台手机删掉的一批包，且已被一次重启验证。
支持上传、完整阅读、点赞、评论；每次安装有独立身份，只有上传者本人能删自己的方案；
测试性上传会被标记，不进正常排名。社区内容由 Cloudflare D1 提供，公开 schema 见 [`edge/migrations/`](edge/migrations/)，访问规则见 [`edge/src/`](edge/src/)。

### 5. 界面重构

- 浮动胶囊底栏 `FloatingPillBar`：磨砂圆角、图标在上文字在下，四个入口常驻中文标签；
- 首个页签改成**按点赞驱动的卸载排行**；
- 列表行更密，选中态是更宽的胶囊；
- **系统技巧页**（`TweaksScreen` + `util/RomTweaks.kt`）：按 小米 / OPPO / vivo / 华为 / 三星 五组排序，
  本机所在组排最前，标题直接写「本机可用」而不是厂商名加一行「你的系统」；只有这五组、没有「其他」和「通用」；组里放的是能点的功能——
  恢复所有已卸载的应用，点一下先弹提醒确认要装回几个，再逐个恢复，并附等价的 `pm install-existing` 命令；
- 方案详情页、上传对话框、评论列表。

### 6. ROM 与权限适配

- `hasInstalledAppsPermission()` 改为显式走 `packageManager.checkPermission(...)`，
  否则部分 ROM 上权限查询永远返回 `false`；
- 运行时请求 `com.android.permission.GET_INSTALLED_APPS`；
- 优先从特权运行时读包列表，读不到时弹对话框引导开启 ROM 的「包列表」开关（HyperOS / MIUI）；
- 该授权入口在界面上常驻，不会被埋进设置里。

### 7. 构建与 CI

- 自有 `applicationId`，release 开 R8 压缩并补齐缺失的 keep 规则；
- Gradle wrapper 下载加超时，避免 CI 卡死在拉 distribution；
- `pull_request_build.yml` — 为 PR 检查共享测试以及 Android、桌面和 WASM 构建。
- `build.yml` — 为 `master` 上的改动运行测试并生成 Debug APK。
- `development-release.yml` — push 到 `master` 后发布持续更新的签名 `dev` 开发版。
- `release.yml` — 通过 `v*` tag 或手动触发发布签名稳定版、校验和与来源证明。

---

## 安装

与上游一致：需要 Shizuku（Android 16 建议用 [fork 版](https://github.com/thedjchi/Shizuku)）。

1. 安装并激活 [Shizuku](https://shizuku.rikka.app/guide/setup/)；
2. 安装本仓库构建出的 APK —— 直接去 [下载页](https://303562915.github.io/unicanta/) 或
   [Releases](https://github.com/303562915/unicanta/releases) 取签名包，不需要自己编；
3. 选择应用 → 点垃圾桶。

> [!Warning]
> **免责声明**：使用风险自负。卸载**关键应用**会导致 bootloop，只能恢复出厂设置。
> 部分 oplus 应用已知拒绝卸载，见上游跟踪 issue #338。

## 构建

**不在本地构建**：所有构建与验证都在 GitHub Actions 运行，无需在本地准备 JDK 或 Gradle 缓存。

- `pull_request_build.yml` — 为 PR 检查共享测试以及 Android、桌面和 WASM 构建。
- `build.yml` — 为 `master` 上的改动运行测试并生成 Debug APK。
- `development-release.yml` — push 到 `master` 后发布持续更新的签名 `dev` 开发版。
- `release.yml` — 通过 `v*` tag 或手动触发发布签名稳定版、校验和与来源证明。

## 本地回归

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

覆盖：正常写入、challenge 重放被拒、篡改 payload → PoW 失败、非法事件类型、
五种 verdict、ROM 版本级与家族级查询、`purge_raw_events`。

## 隐私

- 只存 `brand` / ROM 家族 / ROM 主版本 / SDK，以及事件类型与批次桶；
- 机型、build 号、指纹、安装 ID **一律不上传**；
- 原始事件 35 天后由 `purge_raw_events()` 丢弃，只留聚合；
- 当前 Cloudflare 读写与身份校验见 [`edge/`](edge/) 源码。公开接口提供公开内容与聚合数据，完整说明见[隐私政策](privacy_policy.md)。

## 目录

| 路径 | 内容 |
|---|---|
| `composeApp/` | 共享 UI 与业务逻辑（Compose Multiplatform） |
| `androidApp/` | Android 壳、清单、图标 |
| `desktopApp/` `webApp/` | 桌面与 web 壳 |
| `server/node/` | 单文件自托管后端 + e2e 测试 |
| `docs/` | VitePress 文档站 |
| `packages/` | 平台相关辅助包 |

## 已知待办

- 本 fork 未做 release 签名与分发；`build.yml` 已支持配置 `CANTA_KEYSTORE_BASE64` 等
  secrets 后产出 Release APK，未配置时自动跳过该任务。

## 致谢

- **Canta**：本项目的基础；
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/)：debloat 列表与安全建议来源；
  > 客户端**不直接**连上游：`bloat-list-sync.yml` 每周把上游 `uad_lists.json` 同步到本仓库
  > `site/bloat/bloat_list.json`（附带 `_sync_meta.json` 记上游 commit），应用默认读这份自己托管的副本。
  > 分等级的异议不进上游、也不进数据库，走本仓库的 `site/bloat/level_fixes.json`：
  > 谁要改就按 `.github/ISSUE_TEMPLATE/level-correction.md` 提一张 issue，维护者打 `level-fix-confirm`
  > 标签，`bloat-corrections.yml` 核对后合并进那份文件，一周内所有手机自动生效，不需要发版。
- [@RikkaApps](https://github.com/RikkaApps)：Shizuku；
- 图标来自 [icon kitchen](https://icon.kitchen)。

上游发行包的 SHA-256 证书指纹（用于校验**上游**发行包，非本 fork 构建产物）：

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## 截图

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| 主界面 | 搜索 | 卸载 |

截图取自上游版本，本 fork 的界面已改为胶囊底栏与中文标签。

---

[![Star History Chart](https://api.star-history.com/svg?repos=303562915/unicanta&type=Date)](https://star-history.com/#303562915/unicanta&Date)
