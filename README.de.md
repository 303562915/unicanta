<div align="center">

# Canta · unicanta

**System-Apps ohne Root deinstallieren**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | **Deutsch** | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Basiert auf dem Upstream-Projekt Canta, autorisiert über [Shizuku](https://shizuku.rikka.app/),
Paketname `io.github.a303562915.unicanta`, interne Codename **unicanta**.

</div>

---

## Was dieser Fork macht

Upstream Canta ist „App auswählen → Papierkorb antippen → deinstallieren“. Dieser Branch ergänzt darauf die drei Dinge **vor und nach dem Deinstallieren**:
zu wissen, was man löscht (Geräteregeln + Community-Pläne), Fehlgriffe zu erkennen (Rettungssignale + Batch-Schutz) und
**nicht vom Upstream-Server abhängig** zu sein (eigenes Telemetrie-Backend, vollständig offline selbst hostbar).

| Bereich | Upstream | Dieser Fork |
|---|---|---|
| UI-Sprache | überwiegend Englisch | vollständige chinesische Übersetzung, App-Namen und Einstellungen auf Chinesisch |
| App-ID | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Telemetrie-Backend | Upstream-Server | eigenes Supabase-Projekt oder `server/node` als selbst gehostete Einzeldatei |
| Deinstallations-Empfehlungen | allgemeine Debloat-Listen | Sicherheitsregeln nach **Marke / Modell / ROM-Version** |
| Rettungssignal | keins | neues `restored`-Event (Build unverändert, aber wieder installiert = manuelle Rettung), fließt separat in die Bewertung ein |
| Massen-Deinstallation | direkt ausgeführt | Warnung vor großen Mengen mit Auflistung der „seit dem letzten Batch neu installierten Pakete“ |
| Community-Pläne | keins | Hochladen / Lesen / Liken / Kommentieren, dedupliziert nach Installationsidentität |
| ROM-Anpassung | manche ROMs liefern keine Paketliste | Fallback und Autorisierungseinstieg für die versteckte Paketliste von HyperOS / MIUI |

---

## Wesentliche Änderungen

### 1. Eigenes Telemetrie-Backend

Der Client `util/Telemetry.kt` kennt nur vier RPC, ein Backend-Wechsel ist daher nur ein Wechsel von zwei Konstanten:

| RPC | Anfrage | Rückgabe |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, einmalig, 10 Minuten gültig |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | globale Aggregation je Paket |
| `package_scores_for` | `{p_rom, p_rom_version}` | Aggregation der angegebenen ROM (`-1` = Familienebene) |

Zwei Server-Implementierungen, identisches Protokoll. Im öffentlichen Repository wird nur die selbst hostbare Variante
veröffentlicht; **die gehostete Datenbankseite (Schema, Migrationen, Bewertungs-Fixtures und Deployment-Doku) wird nicht
mit dem Repository veröffentlicht**, sondern bleibt ausschließlich lokal beim Autor.

- **Self-hosted als Einzeldatei**: `server/node/server.mjs`, integriertes SQLite (`node:sqlite`, keine Kompilierung
  nativer Module), startet mit `node server.mjs`, Umgebungsvariablen `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`.

Der Client zeigt standardmäßig auf das eigene Projekt. Gebaut wird ausschließlich in **GitHub Actions**, automatisch bei
jedem Push (Test → Debug APK → Release APK, siehe `.github/workflows/build.yml`); **lokal wird nicht kompiliert**.
Soll das Telemetrie-Backend gewechselt werden, genügt in Actions das Übergeben von `-Pcanta.telemetry.baseUrl` /
`-Pcanta.telemetry.apiKey`.

**Proof of Work stimmt mit dem Client `util/Pow.kt` überein**, der Server muss den Angaben des Clients nicht vertrauen:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Eine erneut eingereichte challenge wird abgelehnt; bei manipuliertem payload schlägt die PoW-Prüfung fehl.

### 2. `restored`-Event und Schutz bei Massen-Deinstallation

Event-Typen: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` ist neu in diesem Fork: Wird ein Paket bei unveränderter Build-Nummer erneut installiert, kann das nur von Hand
geschehen — es ist die einzige Datenquelle für „dieser Deinstallations-Batch hat ein Bricking verhindert“ und zugleich das
Signal mit dem höchsten Gewicht in der Bewertung.

Passendes UI-Verhalten: Bei zu großem Deinstallations-Batch erscheint zuerst `UnsafeSelectionDialog`; Pakete, die seit dem
letzten Batch neu aufgetaucht sind, werden namentlich genannt; bereits gerettete Batches werden in der Liste separat
hervorgehoben (`RestoreSuspectsDialog`).

Bewertungsschwellen (projektspezifisch, Upstream veröffentlicht sie nicht):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Gerätesicherheitsseite und Deinstallationsregeln

`util/SafetyRules.kt` hebt „darf dieses Paket gelöscht werden“ von einer Prüfung des Paketnamens auf eine
**Geräteprüfung** an: Regeln stammen aus `files/safety_rules.json`, werden nach `brand / model / rom / romVersion`
abgeglichen und liefern drei Stufen `SAFE` / `RISKY` / `CRITICAL`. Das Geräteprofil (inkl. fingerprint) wird nur lokal
verwendet und **nicht hochgeladen** — genau das, was die Telemetrie verspricht, nicht zu senden.

`SafetyRulesScreen` hat zwei Tabs: Treffer der lokalen Regeln + Einstieg in die Community-Pläne.

### 4. Community-Pläne

`data/community/PlanRepository.kt`: Ein Plan = eine Paketmenge, die ein Telefon deinstalliert hat und die durch einen
Neustart bestätigt wurde. Unterstützt Hochladen, vollständiges Lesen, Liken, Kommentieren; jede Installation hat eine
eigene Identität, nur der Hochladende selbst kann seinen Plan löschen; Test-Uploads werden markiert und gehen nicht in das
normale Ranking ein. Diese Objekte kommen aus der Server-Datenbank, deren Schema nicht mit dem öffentlichen Repository
veröffentlicht wird.

### 5. UI-Umbau

- Schwebende Kapsel-Navigationsleiste `FloatingPillBar`: gebürstete abgerundete Ecken, Icon oben und Text unten, vier
  Einstiege mit dauerhaft chinesischen Labels;
- Der erste Tab ist jetzt eine **von Likes gesteuerte Deinstallations-Rangliste**;
- dichtere Listenzeilen, Auswahlzustand als breitere Kapsel;
- **System-Tricks-Seite** (`TweaksScreen` + `util/RomTweaks.kt`): gruppiert nach Xiaomi / OPPO / vivo / Huawei / Samsung,
  die eigene Gruppe steht oben, der Titel lautet direkt „auf diesem Gerät verfügbar“ statt Herstellername plus Zeile
  „Ihr System“; nur diese fünf Gruppen, kein „Andere“ und kein „Allgemein“; in den Gruppen stehen klickbare Funktionen —
  alle deinstallierten Apps wiederherstellen, ein Tipp zeigt zuerst einen Hinweis zur Bestätigung, wie viele wieder
  installiert werden, dann wird einzeln wiederhergestellt, mit dem äquivalenten Befehl `pm install-existing`;
- Plandetailseite, Upload-Dialog, Kommentarliste.

### 6. ROM- und Berechtigungsanpassung

- `hasInstalledAppsPermission()` verwendet jetzt explizit `packageManager.checkPermission(...)`, sonst liefert die
  Berechtigungsabfrage auf manchen ROMs dauerhaft `false`;
- zur Laufzeit wird `com.android.permission.GET_INSTALLED_APPS` angefragt;
- die Paketliste wird bevorzugt über die privilegierte Laufzeit gelesen; ist das nicht möglich, erscheint ein Dialog, der
  zum Aktivieren des Schalters „Paketliste“ der ROM führt (HyperOS / MIUI);
- dieser Autorisierungseinstieg ist dauerhaft in der UI sichtbar und nicht in den Einstellungen versteckt.

### 7. Build und CI

- eigene `applicationId`, Release mit R8-Kompression und ergänzten fehlenden Keep-Regeln;
- Timeout beim Download des Gradle wrapper, damit CI nicht beim Laden der Distribution hängen bleibt;
- **kein lokales Kompilieren**: `build.yml` baut **bei jedem Push** automatisch — Test → Debug APK →
  Release APK (nur mit konfiguriertem Signaturschlüssel), Artefakte und Testberichte bleiben als artifact erhalten;
- `fork-ci.yml` führt die allgemeinen Tests auf **jedem Branch** aus und erzeugt ein debug APK; bei `workflow_dispatch`
  lassen sich Telemetrie-Endpunkt und Key überschreiben (`telemetry_base_url` / `telemetry_api_key`).

---

## Installation

Wie Upstream: Shizuku erforderlich (für Android 16 wird der [Fork](https://github.com/thedjchi/Shizuku) empfohlen).

1. [Shizuku](https://shizuku.rikka.app/guide/setup/) installieren und aktivieren;
2. das in diesem Repository gebaute APK installieren — einfach auf der
   [Download-Seite](https://303562915.github.io/unicanta/) oder bei
   [Releases](https://github.com/303562915/unicanta/releases) das signierte Paket holen, Selbstbau ist nicht nötig;
3. App auswählen → Papierkorb antippen.

> [!Warning]
> **Haftungsausschluss**: Nutzung auf eigene Gefahr. Das Deinstallieren **kritischer Apps** führt zu einem Bootloop,
> aus dem nur ein Werksreset hilft. Bei einigen oplus-Apps ist die Verweigerung der Deinstallation bekannt, siehe
> Upstream-Issue #338.

## Build

**Kein lokales Kompilieren**: Alle Builds laufen in GitHub Actions und werden **bei jedem Push automatisch ausgelöst**
(`push` auf einen beliebigen Branch, einschließlich manuellem Auslösen per `workflow_dispatch`).

Siehe [`.github/workflows/build.yml`](.github/workflows/build.yml); ein vollständiger Build umfasst:

1. **Test**: `:composeApp:desktopTest`, ein Fehlschlag blockiert die folgenden Builds;
2. **Debug APK**: `:androidApp:assembleDebug`, Artefakt und SHA-256 werden als artifact hochgeladen;
3. **Release APK**: `:androidApp:assembleRelease` (R8-Kompression), wird nur ausgeführt, wenn im Repository der
   Signaturschlüssel `CANTA_KEYSTORE_BASE64` (zusätzlich `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`) konfiguriert
   ist; ohne Konfiguration wird der Job automatisch übersprungen, Test und Debug APK entstehen wie gewohnt. **Bei einem
   Push auf master läuft dieser Job nicht**: Im selben Push erzeugt `development-release.yml` bereits ein signiertes APK,
   ein zweiter Build würde nur Runner verbrennen; bei manuellem `workflow_dispatch` läuft er weiterhin.

Soll vorübergehend ein anderes Telemetrie-Backend angesprochen werden, dienen die beiden Dispatch-Eingaben
`telemetry_base_url` / `telemetry_api_key` von `fork-ci.yml` (`build.yml` hat diese Eingaben nicht). Lokal sind weder JDK
noch Gradle-Cache vorzubereiten.

## Lokale Regression

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Abgedeckt: normales Schreiben, abgelehnte challenge-Wiederverwendung, manipulierter payload → PoW-Fehler, ungültiger
Event-Typ, die fünf verdict, Abfragen auf ROM-Versionsebene und Familienebene, `purge_raw_events`.

Die Migrationstests der gehosteten Datenbankseite (PGlite + Migrationen + Plan-/Kommentar-Assertions) laufen lokal und
werden nicht mit dem Repository veröffentlicht.

## Datenschutz

- gespeichert werden nur `brand` / ROM-Familie / ROM-Hauptversion / SDK sowie Event-Typ und Batch-Bucket;
- Modell, Build-Nummer, Fingerprint und Installations-ID werden **grundsätzlich nicht hochgeladen**;
- Rohereignisse werden nach 35 Tagen von `purge_raw_events()` verworfen, nur Aggregationen bleiben;
- die Rohtabelle hat RLS aktiv und **keine einzige policy**: anon kann nur RPC aufrufen, direktes Lesen der Tabelle liefert
  keine Daten; interne Funktionen werden nicht für `anon` / `authenticated` geöffnet.

## Verzeichnisse

| Pfad | Inhalt |
|---|---|
| `composeApp/` | gemeinsame UI und Geschäftslogik (Compose Multiplatform) |
| `androidApp/` | Android-Hülle, Manifest, Icon |
| `desktopApp/` `webApp/` | Desktop- und Web-Hülle |
| `server/node/` | selbst gehostetes Einzeldatei-Backend + e2e-Test |
| `docs/` | VitePress-Dokumentationsseite |
| `packages/` | plattformspezifische Hilfspakete |

## Bekannte To-dos

- Dieser Fork hat keine Release-Signierung und -Verteilung; `build.yml` unterstützt nach dem Konfigurieren von Secrets wie
  `CANTA_KEYSTORE_BASE64` die Ausgabe eines Release APK und überspringt den Job sonst automatisch.

## Danksagung

- **Canta**: die Grundlage dieses Projekts;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): Quelle der Debloat-Listen und Sicherheitsempfehlungen;
  > Der Client verbindet sich **nicht direkt** mit Upstream: `bloat-list-sync.yml` synchronisiert wöchentlich die
  > Upstream-`uad_lists.json` in dieses Repository nach `site/bloat/bloat_list.json` (mit `_sync_meta.json`, das den
  > Upstream-Commit festhält); die App liest standardmäßig diese selbst gehostete Kopie.
  > Abweichungen bei der Einstufung gehen weder an Upstream noch in die Datenbank, sondern laufen über
  > `site/bloat/level_fixes.json` dieses Repositories:
  > Wer etwas ändern will, eröffnet nach `.github/ISSUE_TEMPLATE/level-correction.md` ein Issue, ein Maintainer setzt das
  > Label `level-fix-confirm`, `bloat-corrections.yml` prüft und führt es in diese Datei zusammen — innerhalb einer Woche
  > wirkt es auf allen Telefonen, ohne neues Release.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- Icons von [icon kitchen](https://icon.kitchen).

Die SHA-256-Zertifikatsfingerabdrücke der Upstream-Releasepakete (zur Prüfung des **Upstream**-Releasepakets, nicht der
Build-Artefakte dieses Forks):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Screenshots

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Hauptansicht | Suche | Deinstallation |

Die Screenshots stammen aus der Upstream-Version; die UI dieses Forks nutzt inzwischen die Kapsel-Navigationsleiste und
chinesische Labels.
