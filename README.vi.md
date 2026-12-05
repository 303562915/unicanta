<div align="center">

# Canta · unicanta

**Gỡ ứng dụng hệ thống mà không cần root**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | **Tiếng Việt** | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Dựa trên dự án thượng nguồn Canta, được cấp quyền qua [Shizuku](https://shizuku.rikka.app/),
tên gói `io.github.a303562915.unicanta`, mật danh nội bộ **unicanta**.

</div>

---

## Bản fork này làm gì

Canta thượng nguồn là «chọn ứng dụng → bấm thùng rác → gỡ cài đặt». Nhánh này bổ sung thêm ba việc **trước và sau khi
gỡ**: biết mình đang xoá cái gì (quy tắc thiết bị + phương án cộng đồng), phát hiện khi gỡ sai (tín hiệu cứu máy +
hàng rào gỡ hàng loạt), và **không phụ thuộc máy chủ thượng nguồn** (backend telemetry tự dựng, có thể tự lưu trữ hoàn
toàn ngoại tuyến).

| Hạng mục | Thượng nguồn | Bản fork này |
|---|---|---|
| Ngôn ngữ giao diện | chủ yếu tiếng Anh | dịch toàn bộ sang tiếng Trung, tên ứng dụng và mục cài đặt đều bằng tiếng Trung |
| ID ứng dụng | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Backend telemetry | máy chủ thượng nguồn | dự án Supabase tự dựng, hoặc `server/node` một tệp tự lưu trữ |
| Gợi ý gỡ cài đặt | danh sách debloat chung | quy tắc an toàn theo **hãng / model / phiên bản ROM** |
| Tín hiệu cứu máy | không có | sự kiện `restored` mới (build không đổi mà vẫn được cài lại = cứu máy thủ công), tính riêng vào điểm |
| Gỡ hàng loạt | thực thi trực tiếp | cảnh báo trước lô lớn, liệt kê «các gói mới cài sau lô trước» |
| Phương án cộng đồng | không có | đăng / đọc / thích / bình luận, khử trùng theo danh tính cài đặt |
| Thích ứng ROM | một số ROM không đọc được danh sách gói | phương án dự phòng và lối cấp quyền cho danh sách gói ẩn của HyperOS / MIUI |

---

## Thay đổi chính

### 1. Backend telemetry tự dựng

Client `util/Telemetry.kt` chỉ dùng bốn RPC, nên đổi backend chỉ là đổi hai hằng số:

| RPC | Yêu cầu | Trả về |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, dùng một lần, hiệu lực 10 phút |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | tổng hợp toàn cục cho từng gói |
| `package_scores_for` | `{p_rom, p_rom_version}` | tổng hợp của ROM chỉ định (`-1` = cấp họ) |

Hai cách hiện thực phía máy chủ, giao thức hoàn toàn giống nhau. Kho công khai chỉ phát hành bản tự lưu trữ;
**phần cơ sở dữ liệu được lưu trữ (schema, migration, fixture chấm điểm và hướng dẫn triển khai) không phát hành kèm
kho**, chỉ giữ trên máy tác giả.

- **Tự lưu trữ một tệp**: `server/node/server.mjs`, SQLite tích hợp (`node:sqlite`, không biên dịch module native), chỉ
  cần `node server.mjs`, biến môi trường `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`.

Client mặc định trỏ về dự án tự dựng. Việc build chỉ diễn ra trong **GitHub Actions**, tự động kích hoạt mỗi lần push
(kiểm thử → Debug APK → Release APK, xem `.github/workflows/build.yml`); **không biên dịch cục bộ**, khi cần đổi backend
telemetry chỉ cần truyền `-Pcanta.telemetry.baseUrl` / `-Pcanta.telemetry.apiKey` trong Actions.

**Proof of Work khớp với client `util/Pow.kt`**, máy chủ không cần tin dữ liệu client báo lên:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Gửi lại cùng một challenge sẽ bị từ chối; payload bị sửa thì kiểm tra PoW thất bại.

### 2. Sự kiện `restored` và hàng rào gỡ hàng loạt

Loại sự kiện: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` là mới trong bản fork này: gói được cài lại khi số build không đổi, chỉ có thể do người làm — đây là nguồn dữ
liệu duy nhất cho «lô gỡ này đã cứu máy» và cũng là tín hiệu có trọng số cao nhất khi chấm điểm.

Hành vi giao diện đi kèm: khi lô gỡ quá lớn sẽ hiện `UnsafeSelectionDialog` trước; các gói mới xuất hiện sau lô trước
được nêu tên; những lô đã từng được cứu hiện riêng trong danh sách (`RestoreSuspectsDialog`).

Ngưỡng chấm điểm (do dự án này tự định, thượng nguồn không công bố):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Trang an toàn thiết bị và quy tắc gỡ cài đặt

`util/SafetyRules.kt` nâng «gói này có xoá được không» từ phán đoán theo tên gói lên **phán đoán theo thiết bị**: quy
tắc lấy từ `files/safety_rules.json`, khớp theo `brand / model / rom / romVersion`, cho ra ba mức
`SAFE` / `RISKY` / `CRITICAL`. Hồ sơ thiết bị (kể cả fingerprint) chỉ dùng trên máy và **không tải lên** — đúng thứ mà
telemetry cam kết không gửi.

`SafetyRulesScreen` có hai tab: tình trạng khớp của quy tắc trên máy + lối vào phương án cộng đồng.

### 4. Phương án cộng đồng

`data/community/PlanRepository.kt`: phương án = một lô gói mà một chiếc điện thoại đã gỡ, và đã được một lần khởi động
lại xác nhận. Hỗ trợ đăng, đọc đầy đủ, thích, bình luận; mỗi lần cài đặt có danh tính riêng, chỉ người đăng mới xoá được
phương án của mình; bản đăng thử nghiệm sẽ bị đánh dấu và không vào bảng xếp hạng thường. Những đối tượng này do cơ sở
dữ liệu phía máy chủ cung cấp, schema của nó không phát hành kèm kho công khai.

### 5. Tái cấu trúc giao diện

- Thanh dưới dạng viên nang nổi `FloatingPillBar`: góc bo mờ, biểu tượng trên chữ dưới, bốn lối vào luôn có nhãn tiếng
  Trung;
- tab đầu tiên đổi thành **bảng xếp hạng gỡ cài đặt theo lượt thích**;
- dòng danh sách dày hơn, trạng thái chọn là viên nang rộng hơn;
- **trang thủ thuật hệ thống** (`TweaksScreen` + `util/RomTweaks.kt`): sắp theo năm nhóm
  Xiaomi / OPPO / vivo / Huawei / Samsung, nhóm của máy đang dùng đứng đầu, tiêu đề ghi thẳng «dùng được trên máy này»
  thay vì tên hãng kèm dòng «hệ thống của bạn»; chỉ có năm nhóm này, không có «khác» và «chung»; trong nhóm là các chức
  năng bấm được — khôi phục mọi ứng dụng đã gỡ, bấm một lần sẽ hiện nhắc nhở xác nhận cài lại bao nhiêu, rồi khôi phục
  từng cái, kèm lệnh tương đương `pm install-existing`;
- trang chi tiết phương án, hộp thoại đăng, danh sách bình luận.

### 6. Thích ứng ROM và quyền

- `hasInstalledAppsPermission()` chuyển sang dùng tường minh `packageManager.checkPermission(...)`, nếu không trên một số
  ROM truy vấn quyền luôn trả `false`;
- yêu cầu `com.android.permission.GET_INSTALLED_APPS` khi chạy;
- ưu tiên đọc danh sách gói từ runtime đặc quyền, khi không đọc được thì hiện hộp thoại hướng dẫn bật công tắc «danh sách
  gói» của ROM (HyperOS / MIUI);
- lối cấp quyền đó luôn hiện trên giao diện, không bị chôn trong phần cài đặt.

### 7. Build và CI

- `applicationId` riêng, release bật nén R8 và bổ sung các quy tắc keep còn thiếu;
- thêm timeout khi tải Gradle wrapper, tránh CI treo ở bước kéo distribution;
- **không biên dịch cục bộ**: `build.yml` build **mỗi lần push** — kiểm thử → Debug APK → Release APK (chỉ chạy khi đã
  cấu hình khoá ký), sản phẩm và báo cáo kiểm thử giữ lại dưới dạng artifact;
- `fork-ci.yml` chạy kiểm thử chung trên **mọi nhánh** và tạo debug APK, khi `workflow_dispatch` có thể ghi đè endpoint
  và key telemetry (`telemetry_base_url` / `telemetry_api_key`).

---

## Cài đặt

Giống thượng nguồn: cần Shizuku (Android 16 nên dùng [bản fork](https://github.com/thedjchi/Shizuku)).

1. Cài và kích hoạt [Shizuku](https://shizuku.rikka.app/guide/setup/);
2. Cài APK build từ kho này — vào thẳng [trang tải](https://303562915.github.io/unicanta/) hoặc
   [Releases](https://github.com/303562915/unicanta/releases) lấy bản đã ký, không cần tự biên dịch;
3. Chọn ứng dụng → bấm thùng rác.

> [!Warning]
> **Tuyên bố miễn trừ**: dùng với rủi ro của bạn. Gỡ **ứng dụng quan trọng** sẽ gây bootloop, chỉ còn cách khôi phục cài
> đặt gốc. Một số ứng dụng oplus được biết là từ chối gỡ, xem issue #338 của thượng nguồn.

## Build

**Không biên dịch cục bộ**: mọi bản build đều diễn ra trong GitHub Actions, **tự động kích hoạt mỗi lần push**
(`push` lên bất kỳ nhánh nào, kể cả kích hoạt thủ công `workflow_dispatch`).

Xem [`.github/workflows/build.yml`](.github/workflows/build.yml); một lần build đầy đủ gồm:

1. **Kiểm thử**: `:composeApp:desktopTest`, thất bại là chặn các bước build sau;
2. **Debug APK**: `:androidApp:assembleDebug`, sản phẩm và SHA-256 tải lên làm artifact;
3. **Release APK**: `:androidApp:assembleRelease` (nén R8), chỉ chạy khi kho đã cấu hình khoá ký `CANTA_KEYSTORE_BASE64`
   (cần thêm `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`); chưa cấu hình thì job tự bỏ qua, kiểm thử và Debug APK
   vẫn ra bình thường. **Khi push lên master job này không chạy**: trong cùng lần push, `development-release.yml` đã tạo
   APK đã ký, build thêm chỉ tốn runner; khi `workflow_dispatch` thủ công thì vẫn chạy.

Muốn tạm trỏ sang backend telemetry khác, dùng hai input dispatch `telemetry_base_url` / `telemetry_api_key` của
`fork-ci.yml` (`build.yml` không có nhóm input này). Cục bộ không cần chuẩn bị JDK hay cache Gradle.

## Kiểm thử hồi quy cục bộ

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Bao phủ: ghi bình thường, gửi lại challenge bị từ chối, payload bị sửa → PoW thất bại, loại sự kiện không hợp lệ, năm
verdict, truy vấn cấp phiên bản ROM và cấp họ, `purge_raw_events`.

Kiểm thử migration phía cơ sở dữ liệu được lưu trữ (PGlite + migration + assert phương án/bình luận) chạy cục bộ, không
phát hành kèm kho.

## Quyền riêng tư

- Chỉ lưu `brand` / họ ROM / phiên bản chính của ROM / SDK, cùng loại sự kiện và bucket theo lô;
- model, số build, fingerprint, ID cài đặt **tuyệt đối không tải lên**;
- sự kiện thô bị `purge_raw_events()` xoá sau 35 ngày, chỉ giữ dữ liệu tổng hợp;
- bảng thô bật RLS và **không có policy nào**: anon chỉ gọi được RPC, đọc trực tiếp bảng không lấy được dữ liệu; các hàm
  nội bộ không mở cho `anon` / `authenticated`.

## Thư mục

| Đường dẫn | Nội dung |
|---|---|
| `composeApp/` | UI và logic nghiệp vụ dùng chung (Compose Multiplatform) |
| `androidApp/` | vỏ Android, manifest, biểu tượng |
| `desktopApp/` `webApp/` | vỏ desktop và web |
| `server/node/` | backend tự lưu trữ một tệp + kiểm thử e2e |
| `docs/` | trang tài liệu VitePress |
| `packages/` | các gói hỗ trợ theo nền tảng |

## Việc còn tồn

- Bản fork này chưa ký và phân phối release; `build.yml` đã hỗ trợ tạo Release APK sau khi cấu hình secrets như
  `CANTA_KEYSTORE_BASE64`, chưa cấu hình thì tự bỏ qua job đó.

## Ghi nhận

- **Canta**: nền tảng của dự án này;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): nguồn danh sách debloat và khuyến nghị an toàn;
  > Client **không** kết nối trực tiếp tới thượng nguồn: `bloat-list-sync.yml` đồng bộ hàng tuần `uad_lists.json` của
  > thượng nguồn về `site/bloat/bloat_list.json` trong kho này (kèm `_sync_meta.json` ghi commit thượng nguồn), ứng dụng
  > mặc định đọc bản sao tự lưu trữ này.
  > Ý kiến phản đối phân mức không vào thượng nguồn và cũng không vào cơ sở dữ liệu, mà đi qua
  > `site/bloat/level_fixes.json` của kho này: ai muốn đổi thì mở issue theo
  > `.github/ISSUE_TEMPLATE/level-correction.md`, người bảo trì gắn nhãn `level-fix-confirm`,
  > `bloat-corrections.yml` kiểm tra rồi hợp nhất vào tệp đó, trong một tuần mọi điện thoại tự áp dụng, không cần phát
  > hành bản mới.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- Biểu tượng từ [icon kitchen](https://icon.kitchen).

Vân tay chứng chỉ SHA-256 của gói phát hành thượng nguồn (dùng để kiểm tra gói **thượng nguồn**, không phải sản phẩm
build của bản fork này):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Ảnh chụp màn hình

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Màn hình chính | Tìm kiếm | Gỡ cài đặt |

Ảnh chụp lấy từ bản thượng nguồn; giao diện bản fork này đã đổi sang thanh dưới viên nang và nhãn tiếng Trung.
