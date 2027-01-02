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
| Telemetri arka ucu | upstream sunucusu | kendi Supabase projesi veya tek dosyalık `server/node` ile kendi barındırma |
| Kaldırma önerisi | genel debloat listesi | **marka / model / ROM sürümü**ne göre belirlenen güvenlik kuralları |
| Kurtarma sinyali | yok | yeni `restored` olayı (build değişmediği hâlde geri kuruldu = elle kurtarma), ayrı puanlanır |
| Toplu kaldırma | doğrudan yürütür | büyük partilerden önce uyarı gösterir, "önceki partiden sonra yeni kurulan paketler"i listeler |
| Topluluk planları | yok | yükle / oku / beğen / yorum yap, kurulum kimliğine göre tekilleştirilir |
| ROM uyumu | bazı ROM'larda paket listesi okunamaz | HyperOS / MIUI'nin gizlediği paket listesi için yedek yol ve yetkilendirme girişi |

---

## Başlıca değişiklikler

### 1. Kendi telemetri arka ucu

İstemci `util/Telemetry.kt` yalnızca dört RPC tanır, bu yüzden arka ucu değiştirmek iki sabiti değiştirmekten ibarettir:

| RPC | İstek | Yanıt |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, tek kullanımlık, 10 dakika geçerli |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | her paket için küresel toplam |
| `package_scores_for` | `{p_rom, p_rom_version}` | belirtilen ROM'un toplamı (`-1` = aile düzeyi) |

Sunucu tarafında iki uygulama var, protokol tamamen aynı. Genel depoda yalnızca kendi barındırma sürümü
yayımlanır; **barındırılan veritabanı tarafı (şema, geçişler, puanlama fixture'ları ve dağıtım notları)
depo ile birlikte yayımlanmaz**, yalnızca yazarın makinesinde kalır.

- **Tek dosyalık kendi barındırma**: `server/node/server.mjs`, gömülü SQLite (`node:sqlite`, yerel modül derlemez),
  `node server.mjs` ile ayağa kalkar, ortam değişkenleri `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`.

İstemci varsayılan olarak kendi projesini gösterir. Derleme yalnızca **GitHub Actions** içinde yapılır, her push otomatik tetikler
(test → Debug APK → Release APK, bkz. `.github/workflows/build.yml`); **yerelde derleme yok**,
telemetri arka ucunu değiştirmek istediğinizde Actions içinde `-Pcanta.telemetry.baseUrl` /
`-Pcanta.telemetry.apiKey` ile geçersiniz.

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
test amaçlı yüklemeler işaretlenir ve normal sıralamaya girmez. Bu nesneleri sunucu veritabanı sağlar, şeması genel depo ile yayımlanmaz.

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
- **Yerelde derleme yok**: `build.yml` **her push**'ta otomatik derler — test → Debug APK →
  Release APK (imza anahtarı tanımlıysa çalışır), çıktılar ve test raporları artifact olarak saklanır;
- `fork-ci.yml` **her dalda** genel testleri çalıştırır ve debug APK üretir, `workflow_dispatch`
  sırasında telemetri uç noktası ve key'ini geçersiz kılmayı destekler (`telemetry_base_url` / `telemetry_api_key`).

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

**Yerelde derleme yok**: tüm derlemeler GitHub Actions içinde olur, **her push otomatik tetikler**
(herhangi bir dala `push`, `workflow_dispatch` ile elle tetikleme dahil).

Bkz. [`.github/workflows/build.yml`](.github/workflows/build.yml), tam bir derleme şunları içerir:

1. **Test**: `:composeApp:desktopTest`, başarısız olursa sonraki derlemeleri engeller;
2. **Debug APK**: `:androidApp:assembleDebug`, çıktı ve SHA-256 artifact olarak yüklenir;
3. **Release APK**: `:androidApp:assembleRelease` (R8 küçültme), yalnızca depoda imza anahtarı
   `CANTA_KEYSTORE_BASE64` (ayrıca `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`) tanımlıysa çalışır,
   tanımlı değilse bu iş otomatik atlanır, test ve Debug APK normal şekilde üretilir. **master'a push'ta bu job çalışmaz**:
   aynı push'ta `development-release.yml` zaten imzalı APK üretmiştir, bir daha derlemek runner'ı boşa yakar;
   elle `workflow_dispatch` sırasında yine çalışır.

Geçici olarak başka bir telemetri arka ucunu göstermek için `fork-ci.yml`'nin `telemetry_base_url` / `telemetry_api_key`
iki dispatch girdisini kullanın (`build.yml`'de bu girdi grubu yok). Yerelde JDK veya Gradle önbelleği hazırlamanız gerekmez.

## Yerel regresyon

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Kapsam: normal yazma, challenge tekrarının reddedilmesi, payload kurcalama → PoW başarısızlığı, geçersiz olay türü,
beş verdict, ROM sürüm düzeyi ve aile düzeyi sorgular, `purge_raw_events`.

Barındırılan veritabanı tarafındaki geçiş testleri (PGlite + geçişler + plan/yorum doğrulamaları) yerelde yapılır, depo ile yayımlanmaz.

## Gizlilik

- Yalnızca `brand` / ROM ailesi / ROM ana sürümü / SDK, ayrıca olay türü ve parti kovası saklanır;
- Model, build numarası, fingerprint, kurulum kimliği **hiçbir zaman yüklenmez**;
- Ham olaylar 35 gün sonra `purge_raw_events()` ile silinir, yalnızca toplamlar kalır;
- Ham tablolarda RLS açık ve **hiçbir policy yok**: anon yalnızca RPC çağırabilir, tabloyu doğrudan okumak veri getirmez;
  iç işlevler `anon` / `authenticated` için açılmaz.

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
