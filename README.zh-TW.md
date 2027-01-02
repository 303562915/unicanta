<div align="center">

# Canta · unicanta

**免 root 卸載系統應用程式**

[简体中文](README.zh-CN.md) | [English](README.md) | **繁體中文** | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

基於上游 Canta 專案，由 [Shizuku](https://shizuku.rikka.app/) 授權，
套件名稱 `io.github.a303562915.unicanta`，內部代號 **unicanta**。

</div>

---

## 這個 fork 做了什麼

上游 Canta 是「選擇應用程式 → 點垃圾桶 → 卸載」。本分支在此基礎上補齊了**卸載前後**的三件事：
知道自己刪的是什麼（裝置規則 + 社群方案）、刪錯了能看出來（救磚訊號 + 批次護欄）、
以及**不依賴上游伺服器**（自建遙測後端，可完全離線自託管）。

| 方向 | 上游 | 本 fork |
|---|---|---|
| 介面語言 | 英文為主 | 中文全量翻譯，應用程式名稱與設定項目都是中文 |
| 應用程式 ID | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| 遙測後端 | 上游伺服器 | Cloudflare Workers + D1；`server/node` 保留為獨立參考實作 |
| 卸載建議 | 通用 debloat 清單 | 按 **品牌 / 機型 / ROM 版本** 判定的安全規則 |
| 救磚訊號 | 無 | 新增 `restored` 事件（build 未變卻被裝回 = 人工救磚），單獨計入評分 |
| 批次卸載 | 直接執行 | 大批次前彈出警告，列出「上一批之後新裝的套件」 |
| 社群方案 | 無 | 上傳 / 閱讀 / 按讚 / 留言，依安裝身分去重 |
| ROM 適配 | 部分 ROM 讀不到套件清單 | HyperOS / MIUI 隱藏套件清單的兜底與授權入口 |

---

## 主要改動

### 1. Cloudflare 遙測

用戶端（`util/Telemetry.kt`）將選用的應用程式套件分析傳送到本專案的 Cloudflare 服務。Worker 原始碼與 D1 遷移公開於 [`edge/`](edge/)。

| 介面 | 用途 |
|---|---|
| `POST /api/v1/telemetry-challenges` | 簽發一次性的工作量證明挑戰 |
| `POST /api/v1/telemetry-events` | 驗證並接收匿名應用程式套件事件 |
| `GET /api/v1/package-scores` | 從 D1 讀取全域彙總的應用程式套件評分 |

按 ROM 區分的評分也會使用公開的離線快照。用戶端不再提供舊資料庫端點或 API key 建置參數；建置與驗證統一在 GitHub Actions 執行。

[`server/node/`](server/node/) 保留為原遙測協定的獨立 SQLite 實作，供個別部署時參考；目前應用程式使用上面的 Cloudflare 介面。

**Proof of Work 與用戶端 `util/Pow.kt` 一致**，伺服器端不需要信任用戶端上報：

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

同一條 challenge 重放會被拒絕，payload 被竄改則 PoW 校驗失敗。

### 2. `restored` 事件與批次卸載護欄

事件類型：`uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**。

`restored` 是本 fork 新增的：套件在 build 號未變的情況下又被裝回，只可能是人手動做的——
它是「這批卸載救過磚」的唯一資料來源，也是評分裡權重最高的訊號。

配套的介面行為：卸載批次過大時先彈出 `UnsafeSelectionDialog`；上一批之後新出現的套件會被點名，
救回過的批次在清單裡單獨浮出（`RestoreSuspectsDialog`）。

評分閾值（本專案自訂，上游未公開）：

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. 裝置安全頁與卸載規則

`util/SafetyRules.kt` 把「這個套件能不能刪」從套件名稱判斷升級為**裝置判斷**：
規則來自 `files/safety_rules.json`，按 `brand / model / rom / romVersion` 匹配，
產出 `SAFE` / `RISKY` / `CRITICAL` 三檔。裝置畫像（含 fingerprint）只在本機使用，
**不上傳**——這正是遙測承諾不發的東西。

`SafetyRulesScreen` 兩個頁籤：本機規則的命中情況 + 社群方案入口。

### 4. 社群方案

`data/community/PlanRepository.kt`：方案 = 一台手機刪掉的一批套件，且已被一次重新開機驗證。
支援上傳、完整閱讀、按讚、留言；每次安裝有獨立身分，只有上傳者本人能刪自己的方案；
測試性上傳會被標記，不進正常排名。社群內容由 Cloudflare D1 提供，公開 schema 見 [`edge/migrations/`](edge/migrations/)，存取規則見 [`edge/src/`](edge/src/)。

### 5. 介面重構

- 浮動膠囊底欄 `FloatingPillBar`：磨砂圓角、圖示在上文字在下，四個入口常駐中文標籤；
- 首個頁籤改成**按讚驅動的卸載排行**；
- 清單列更密，選取狀態是更寬的膠囊；
- **系統技巧頁**（`TweaksScreen` + `util/RomTweaks.kt`）：按 小米 / OPPO / vivo / 華為 / 三星 五組排序，
  本機所在組排最前，標題直接寫「本機可用」而不是廠商名加一行「你的系統」；只有這五組、沒有「其他」和「通用」；組裡放的是能點的功能——
  恢復所有已卸載的應用程式，點一下先彈提醒確認要裝回幾個，再逐個恢復，並附等價的 `pm install-existing` 命令；
- 方案詳情頁、上傳對話框、留言清單。

### 6. ROM 與權限適配

- `hasInstalledAppsPermission()` 改為明確走 `packageManager.checkPermission(...)`，
  否則部分 ROM 上權限查詢永遠回傳 `false`；
- 執行時請求 `com.android.permission.GET_INSTALLED_APPS`；
- 優先從特權執行時讀取套件清單，讀不到時彈出對話框引導開啟 ROM 的「套件清單」開關（HyperOS / MIUI）；
- 該授權入口在介面上常駐，不會被埋進設定裡。

### 7. 建置與 CI

- 自有 `applicationId`，release 開 R8 壓縮並補齊缺失的 keep 規則；
- Gradle wrapper 下載加逾時，避免 CI 卡死在拉 distribution；
- `pull_request_build.yml` — 為 PR 檢查共用測試及 Android、桌面與 WASM 建置。
- `build.yml` — 為 `master` 上的變更執行測試並產生 Debug APK。
- `development-release.yml` — push 到 `master` 後發布持續更新的簽章 `dev` 開發版。
- `release.yml` — 透過 `v*` tag 或手動觸發發布簽章穩定版、校驗和與來源證明。

---

## 安裝

與上游一致：需要 Shizuku（Android 16 建議用 [fork 版](https://github.com/thedjchi/Shizuku)）。

1. 安裝並啟用 [Shizuku](https://shizuku.rikka.app/guide/setup/)；
2. 安裝本倉庫建置出的 APK —— 直接去 [下載頁](https://303562915.github.io/unicanta/) 或
   [Releases](https://github.com/303562915/unicanta/releases) 取簽章包，不需要自己編譯；
3. 選擇應用程式 → 點垃圾桶。

> [!Warning]
> **免責聲明**：使用風險自負。卸載**關鍵應用程式**會導致 bootloop，只能恢復出廠設定。
> 部分 oplus 應用程式已知拒絕卸載，見上游追蹤 issue #338。

## 建置

**不在本機建置**：所有建置與驗證都在 GitHub Actions 執行，無須在本機準備 JDK 或 Gradle 快取。

- `pull_request_build.yml` — 為 PR 檢查共用測試及 Android、桌面與 WASM 建置。
- `build.yml` — 為 `master` 上的變更執行測試並產生 Debug APK。
- `development-release.yml` — push 到 `master` 後發布持續更新的簽章 `dev` 開發版。
- `release.yml` — 透過 `v*` tag 或手動觸發發布簽章穩定版、校驗和與來源證明。

## 本機回歸

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

涵蓋：正常寫入、challenge 重放被拒、竄改 payload → PoW 失敗、非法事件類型、
五種 verdict、ROM 版本級與家族級查詢、`purge_raw_events`。

## 隱私

- 只存 `brand` / ROM 家族 / ROM 主版本 / SDK，以及事件類型與批次桶；
- 機型、build 號、fingerprint、安裝 ID **一律不上傳**；
- 原始事件 35 天後由 `purge_raw_events()` 丟棄，只留聚合；
- 目前 Cloudflare 讀寫與身分驗證見 [`edge/`](edge/) 原始碼。公開介面提供公開內容與彙總資料，完整說明見[隱私政策](privacy_policy.md)。

## 目錄

| 路徑 | 內容 |
|---|---|
| `composeApp/` | 共享 UI 與業務邏輯（Compose Multiplatform） |
| `androidApp/` | Android 殼、清單、圖示 |
| `desktopApp/` `webApp/` | 桌面與 web 殼 |
| `server/node/` | 單檔案自託管後端 + e2e 測試 |
| `docs/` | VitePress 文件站 |
| `packages/` | 平台相關輔助套件 |

## 已知待辦

- 本 fork 未做 release 簽章與發佈；`build.yml` 已支援設定 `CANTA_KEYSTORE_BASE64` 等
  secrets 後產出 Release APK，未設定時自動跳過該工作。

## 致謝

- **Canta**：本專案的基礎；
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/)：debloat 清單與安全建議來源；
  > 用戶端**不直接**連上游：`bloat-list-sync.yml` 每週把上游 `uad_lists.json` 同步到本倉庫
  > `site/bloat/bloat_list.json`（附帶 `_sync_meta.json` 記錄上游 commit），應用程式預設讀這份自己託管的副本。
  > 分等級的異議不進上游、也不進資料庫，走本倉庫的 `site/bloat/level_fixes.json`：
  > 誰要改就按 `.github/ISSUE_TEMPLATE/level-correction.md` 提一張 issue，維護者打 `level-fix-confirm`
  > 標籤，`bloat-corrections.yml` 核對後合併進那份檔案，一週內所有手機自動生效，不需要發版。
- [@RikkaApps](https://github.com/RikkaApps)：Shizuku；
- 圖示來自 [icon kitchen](https://icon.kitchen)。

上游發行包的 SHA-256 憑證指紋（用於校驗**上游**發行包，非本 fork 建置產物）：

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## 截圖

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| 主介面 | 搜尋 | 卸載 |

截圖取自上游版本，本 fork 的介面已改為膠囊底欄與中文標籤。
