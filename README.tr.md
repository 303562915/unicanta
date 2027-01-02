<div align="center">

# Canta · unicanta

**Root olmadan önceden yüklenmiş uygulamaları kaldırın**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | **Türkçe** | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Upstream Canta projesine dayanır, [Shizuku](https://shizuku.rikka.app/) tarafından yetkilendirilir;
paket adı `io.github.a303562915.unicanta`, dahili kod adı **unicanta**.

</div>

---

## Bu fork ne yaptı

Upstream Canta "uygulamayı seç → çöp kutusu simgesine bas → kaldır"dan ibarettir. Bu dal bunun üzerine
**kaldırma öncesi ve sonrası** üç şeyi tamamlar: neyi sildiğini bilmek (cihaz kuralları + topluluk planları),
yanlış silindiğinde fark etmek (kurtarma sinyali + toplu kaldırma koruması) ve
**upstream sunucularına bağımlı olmamak** (kendi telemetri arka ucu, tamamen çevrimdışı barındırılabilir).

| Alan | Upstream | Bu fork |
|---|---|---|
| Arayüz dili | ağırlıklı İngilizce | eksiksiz Çince çeviri, uygulama adları ve ayar öğeleri de Çince |
| Uygulama kimliği | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Telemetri arka ucu | upstream sunucusu | Cloudflare Workers + D1; `server/node` altında bağımsız başvuru uygulaması |
| Kaldırma önerisi | genel debloat listesi | **marka / model / ROM sürümü**ne göre belirlenen güvenlik kuralları |
| Kurtarma sinyali | yok | yeni `restored` olayı (build değişmediği hâlde geri kuruldu = elle kurtarma), ayrı puanlanır |
| Toplu kaldırma | doğrudan yürütür | büyük partilerden önce uyarı gösterir, "önceki partiden sonra yeni kurulan paketler"i listeler |
| Topluluk planları | yok | yükle / oku / beğen / yorum yap, kurulum kimliğine göre tekilleştirilir |
| ROM uyumu | bazı ROM'larda paket listesi okunamaz | HyperOS / MIUI'nin gizlediği paket listesi için yedek yol ve yetkilendirme girişi |

---

## Başlıca değişiklikler

### 1. Cloudflare telemetrisi

İstemci (`util/Telemetry.kt`), isteğe bağlı paket analizlerini bu projenin Cloudflare hizmetine gönderir. Worker kaynak kodu ve D1 geçişleri [`edge/`](edge/) altında yayımlanır.

| Yol | Amaç |
|---|---|
| `POST /api/v1/telemetry-challenges` | Tek kullanımlık Proof of Work sorgulaması üretmek |
| `POST /api/v1/telemetry-events` | Anonim paket olaylarını doğrulayıp kabul etmek |
| `GET /api/v1/package-scores` | D1 üzerinden paketlerin küresel toplu puanlarını okumak |

ROM'a özel puanlar, herkese açık çevrimdışı anlık görüntüleri de kullanır. İstemcide artık eski veritabanı uç noktası veya API anahtarı derleme ayarı yoktur. Derleme ve doğrulama GitHub Actions üzerinde yapılır.

[`server/node/`](server/node/), özgün telemetri protokolünün bağımsız SQLite uygulaması ve ayrı kurulumlar için başvuru olarak korunur; mevcut uygulama yukarıdaki Cloudflare yollarını kullanır.

**Proof of Work istemcideki `util/Pow.kt` ile aynıdır**, sunucunun istemcinin bildirdiğine güvenmesi gerekmez:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Aynı challenge'ın tekrar oynatılması reddedilir, payload kurcalanırsa PoW doğrulaması başarısız olur.

### 2. `restored` olayı ve toplu kaldırma koruması

Olay türleri: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` bu forkun eklediği olaydır: paket, build numarası değişmediği hâlde yeniden kurulmuşsa bunu ancak bir insan yapmış olabilir —
"bu parti kaldırma bir tuğlalaşmayı kurtardı"nın tek veri kaynağı odur ve puanlamada en yüksek ağırlıklı sinyaldir.

Eşlik eden arayüz davranışı: kaldırma partisi çok büyükse önce `UnsafeSelectionDialog` açılır; önceki partiden sonra yeni görünen paketler
tek tek adlandırılır, kurtarılmış partiler listede ayrıca öne çıkar (`RestoreSuspectsDialog`).

Puanlama eşikleri (bu projede tanımlı, upstream açıklamadı):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Cihaz güvenliği sayfası ve kaldırma kuralları

`util/SafetyRules.kt` "bu paket silinebilir mi" sorusunu paket adı kontrolünden **cihaz kontrolüne** yükseltir:
kurallar `files/safety_rules.json` dosyasından gelir, `brand / model / rom / romVersion` ile eşleşir ve
`SAFE` / `RISKY` / `CRITICAL` olmak üzere üç düzey üretir. Cihaz profili (fingerprint dahil) yalnızca bu cihazda kullanılır,
**yüklenmez** — telemetrinin göndermeyeceğini taahhüt ettiği şey tam olarak budur.

`SafetyRulesScreen` iki sekme: bu cihazdaki kuralların isabet durumu + topluluk planları girişi.

### 4. Topluluk planları

`data/community/PlanRepository.kt`: plan = bir telefonun sildiği paket partisi ve bunun bir yeniden başlatmayla doğrulanmış olması.
Yükleme, tam okuma, beğenme ve yorum yapma desteklenir; her kurulumun ayrı kimliği vardır, yalnızca yükleyen kendi planını silebilir;
test amaçlı yüklemeler işaretlenir ve normal sıralamaya girmez. Topluluk içeriğini Cloudflare D1 sağlar; herkese açık şema [`edge/migrations/`](edge/migrations/), erişim kuralları ise [`edge/src/`](edge/src/) altında bulunur.

### 5. Arayüz yenilemesi

- Yüzen kapsül alt çubuk `FloatingPillBar`: buzlu yuvarlak köşeler, simge üstte yazı altta, dört giriş sürekli Çince etiketli;
- İlk sekme **beğeniyle yönlendirilen kaldırma sıralaması** oldu;
- Liste satırları daha sık, seçim durumu daha geniş bir kapsül;
- **Sistem ipuçları sayfası** (`TweaksScreen` + `util/RomTweaks.kt`): Xiaomi / OPPO / vivo / Huawei / Samsung olmak üzere beş gruba göre sıralanır,
  cihazın bulunduğu grup en öne gelir, başlıkta üretici adı ve "sizin sisteminiz" satırı yerine doğrudan "bu cihazda kullanılabilir" yazar;
  yalnızca bu beş grup vardır, "diğer" ve "genel" yoktur; grupta tıklanabilir işlevler bulunur —
  kaldırılmış tüm uygulamaları geri yükle: tıklayınca önce kaç tanesinin kurulacağını onaylatan bir uyarı çıkar, sonra tek tek geri yükler ve eşdeğer `pm install-existing` komutunu da gösterir;
- Plan ayrıntı sayfası, yükleme iletişim kutusu, yorum listesi.

### 6. ROM ve izin uyumu

- `hasInstalledAppsPermission()` artık açıkça `packageManager.checkPermission(...)` üzerinden gider,
  aksi hâlde bazı ROM'larda izin sorgusu her zaman `false` döner;
- Çalışma zamanında `com.android.permission.GET_INSTALLED_APPS` istenir;
- Paket listesi öncelikle ayrıcalıklı çalışma zamanından okunur, okunamazsa ROM'un "paket listesi" anahtarını açmaya yönlendiren bir iletişim kutusu çıkar (HyperOS / MIUI);
- Bu yetkilendirme girişi arayüzde kalıcıdır, ayarların içine gömülmez.

### 7. Derleme ve CI

- Kendi `applicationId` değeri var, release'te R8 küçültme açık ve eksik keep kuralları tamamlandı;
- Gradle wrapper indirmesine zaman aşımı eklendi, CI'ın distribution çekerken takılmasını önler;
- `pull_request_build.yml` — PR'ler için ortak testleri ve Android, masaüstü ve WASM derlemelerini denetler.
- `build.yml` — `master` değişikliklerinin testlerini çalıştırır ve Debug APK üretir.
- `development-release.yml` — `master` dalına push yapıldığında sürekli güncellenen imzalı `dev` ön sürümünü yayımlar.
- `release.yml` — `v*` etiketi veya elle başlatma yoluyla imzalı kararlı sürümü, sağlama toplamlarını ve kaynak doğrulamasını yayımlar.

---

## Kurulum

Upstream ile aynı: Shizuku gerekir (Android 16 için [fork sürümü](https://github.com/thedjchi/Shizuku) önerilir).

1. [Shizuku](https://shizuku.rikka.app/guide/setup/) kurun ve etkinleştirin;
2. Bu deponun ürettiği APK'yı kurun — doğrudan [indirme sayfasına](https://303562915.github.io/unicanta/) veya
   [Releases](https://github.com/303562915/unicanta/releases) sayfasına gidip imzalı paketi alın, kendiniz derlemeniz gerekmez;
3. Uygulamayı seçin → çöp kutusu simgesine basın.

> [!Warning]
> **Sorumluluk reddi**: Kullanım riski size aittir. **Kritik uygulamaları** kaldırmak bootloop'a yol açar, tek çözüm fabrika ayarlarına dönmektir.
> Bazı oplus uygulamalarının kaldırmayı reddettiği biliniyor, bkz. upstream issue #338.

## Derleme

**Yerel derleme yoktur**: tüm derlemeler ve doğrulamalar GitHub Actions üzerinde yapılır. Yerelde JDK veya Gradle önbelleği hazırlamak gerekmez.

- `pull_request_build.yml` — PR'ler için ortak testleri ve Android, masaüstü ve WASM derlemelerini denetler.
- `build.yml` — `master` değişikliklerinin testlerini çalıştırır ve Debug APK üretir.
- `development-release.yml` — `master` dalına push yapıldığında sürekli güncellenen imzalı `dev` ön sürümünü yayımlar.
- `release.yml` — `v*` etiketi veya elle başlatma yoluyla imzalı kararlı sürümü, sağlama toplamlarını ve kaynak doğrulamasını yayımlar.

## Yerel regresyon

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Kapsam: normal yazma, challenge tekrarının reddedilmesi, payload kurcalama → PoW başarısızlığı, geçersiz olay türü,
beş verdict, ROM sürüm düzeyi ve aile düzeyi sorgular, `purge_raw_events`.

## Gizlilik

- Yalnızca `brand` / ROM ailesi / ROM ana sürümü / SDK, ayrıca olay türü ve parti kovası saklanır;
- Model, build numarası, fingerprint, kurulum kimliği **hiçbir zaman yüklenmez**;
- Ham olaylar 35 gün sonra `purge_raw_events()` ile silinir, yalnızca toplamlar kalır;
- Cloudflare üzerindeki güncel okuma, yazma ve kimlik doğrulama işlemleri için [`edge/`](edge/) kaynak koduna bakın. Herkese açık arayüzler, açık içerik ve toplu veriler sunar; ayrıntılar [gizlilik politikasındadır](privacy_policy.md).

## Dizin yapısı

| Yol | İçerik |
|---|---|
| `composeApp/` | paylaşılan UI ve iş mantığı (Compose Multiplatform) |
| `androidApp/` | Android kabuğu, manifest, simgeler |
| `desktopApp/` `webApp/` | masaüstü ve web kabuğu |
| `server/node/` | tek dosyalık kendi barındırılan arka uç + e2e testi |
| `docs/` | VitePress dokümantasyon sitesi |
| `packages/` | platforma özel yardımcı paketler |

## Bilinen yapılacaklar

- Bu fork release imzalama ve dağıtım yapmıyor; `build.yml`, `CANTA_KEYSTORE_BASE64` gibi
  secrets tanımlandığında Release APK üretmeyi destekliyor, tanımlı değilse bu iş otomatik atlanıyor.

## Teşekkürler

- **Canta**: bu projenin temeli;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): debloat listesi ve güvenlik önerilerinin kaynağı;
  > İstemci upstream'e **doğrudan** bağlanmaz: `bloat-list-sync.yml` her hafta upstream `uad_lists.json` dosyasını bu depodaki
  > `site/bloat/bloat_list.json` dosyasına eşitler (`_sync_meta.json` upstream commit'ini kaydeder), uygulama varsayılan olarak bu kendi barındırdığı kopyayı okur.
  > Düzey itirazları ne upstream'e ne veritabanına girer, bu depodaki `site/bloat/level_fixes.json` üzerinden yürür:
  > değiştirmek isteyen `.github/ISSUE_TEMPLATE/level-correction.md` şablonuna göre bir issue açar, bakımcı `level-fix-confirm`
  > etiketini basar, `bloat-corrections.yml` doğrulayıp o dosyaya birleştirir, bir hafta içinde tüm telefonlarda otomatik geçerli olur, sürüm çıkarmak gerekmez.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- Simgeler [icon kitchen](https://icon.kitchen) sitesinden.

Upstream sürüm paketinin SHA-256 sertifika parmak izi (**upstream** sürüm paketini doğrulamak için, bu forkun derleme çıktısı değil):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Ekran görüntüleri

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Ana ekran | Arama | Kaldırma |

Ekran görüntüleri upstream sürümünden alınmıştır; bu forkun arayüzü kapsül alt çubuk ve Çince etiketlere geçti.
