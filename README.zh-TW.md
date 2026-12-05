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
| 遙測後端 | 上游伺服器 | 自建 Supabase 專案，或 `server/node` 單檔案自託管 |
| 卸載建議 | 通用 debloat 清單 | 按 **品牌 / 機型 / ROM 版本** 判定的安全規則 |
| 救磚訊號 | 無 | 新增 `restored` 事件（build 未變卻被裝回 = 人工救磚），單獨計入評分 |
| 批次卸載 | 直接執行 | 大批次前彈出警告，列出「上一批之後新裝的套件」 |
| 社群方案 | 無 | 上傳 / 閱讀 / 按讚 / 留言，依安裝身分去重 |
| ROM 適配 | 部分 ROM 讀不到套件清單 | HyperOS / MIUI 隱藏套件清單的兜底與授權入口 |

---

## 主要改動

### 1. 自建遙測後端

用戶端 `util/Telemetry.kt` 只認四個 RPC，所以換後端只是換兩個常數：

| RPC | 請求 | 回傳 |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`，一次性、10 分鐘有效 |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | 每個套件的全域聚合 |
| `package_scores_for` | `{p_rom, p_rom_version}` | 指定 ROM（`-1` = 家族級）的聚合 |

伺服器端兩種實作，協定完全一致。公開倉庫裡只發布自託管版本；**託管資料庫那一側（schema、遷移、
評分 fixture 與部署說明）不隨倉庫發布**，只保留在作者本機。

- **單檔案自託管**：`server/node/server.mjs`，內建 SQLite（`node:sqlite`，不編譯原生模組），
  `node server.mjs` 就能啟動，環境變數 `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`。

用戶端預設指向自建專案。建置只在 **GitHub Actions** 裡進行，每次 push 自動觸發
（測試 → Debug APK → Release APK，見 `.github/workflows/build.yml`）；**本機不編譯**，
需要切換遙測後端時在 Actions 裡透過 `-Pcanta.telemetry.baseUrl` /
`-Pcanta.telemetry.apiKey` 傳入即可。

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
測試性上傳會被標記，不進正常排名。這些物件由伺服器端資料庫提供，其 schema 不隨公開倉庫發布。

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
- **不在本機編譯**：`build.yml` 在**每次 push** 時自動建置——測試 → Debug APK →
  Release APK（設定了簽章金鑰才跑），產物與測試報告以 artifact 保留；
- `fork-ci.yml` 在**每個分支**上跑通用測試並產出 debug APK，支援 `workflow_dispatch`
  時覆寫遙測端點與 key（`telemetry_base_url` / `telemetry_api_key`）。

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

**不在本機編譯**：所有編譯都發生在 GitHub Actions 裡，**每次 push 自動觸發**
（`push` 到任何分支，含 `workflow_dispatch` 手動觸發）。

見 [`.github/workflows/build.yml`](.github/workflows/build.yml)，一次完整建置包含：

1. **測試**：`:composeApp:desktopTest`，失敗即阻斷後面的建置；
2. **Debug APK**：`:androidApp:assembleDebug`，產物與 SHA-256 上傳為 artifact；
3. **Release APK**：`:androidApp:assembleRelease`（R8 壓縮），僅當倉庫設定了簽章金鑰
   `CANTA_KEYSTORE_BASE64`（另需 `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`）時執行，
   未設定則該工作自動跳過，測試與 Debug APK 照常產出。**master 推送時這個 job 不跑**：
   同一次 push 裡 `development-release.yml` 已經產出簽章 APK，再編一遍只是白白燒 runner；
   手動 `workflow_dispatch` 時仍然會跑。

要臨時指向別的遙測後端，用 `fork-ci.yml` 的 `telemetry_base_url` / `telemetry_api_key`
兩個 dispatch 輸入（`build.yml` 沒有這組輸入）。本機不需要準備 JDK 或 Gradle 快取。

## 本機回歸

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

涵蓋：正常寫入、challenge 重放被拒、竄改 payload → PoW 失敗、非法事件類型、
五種 verdict、ROM 版本級與家族級查詢、`purge_raw_events`。

託管資料庫那一側的遷移測試（PGlite + 遷移 + 方案/留言斷言）在本機進行，不隨倉庫發布。

## 隱私

- 只存 `brand` / ROM 家族 / ROM 主版本 / SDK，以及事件類型與批次桶；
- 機型、build 號、fingerprint、安裝 ID **一律不上傳**；
- 原始事件 35 天後由 `purge_raw_events()` 丟棄，只留聚合；
- 原始表開了 RLS 且**沒有任何 policy**：anon 只能呼叫 RPC，直讀表拿不到資料；
  內部函式不從 `anon` / `authenticated` 開放。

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
