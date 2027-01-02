<div align="center">

# Canta · unicanta

**Uninstall pre-installed apps without root**

[简体中文](README.zh-CN.md) | **English** | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Based on the upstream Canta project, powered by
[Shizuku](https://shizuku.rikka.app/). Application id `io.github.a303562915.unicanta`,
internal codename **unicanta**.

</div>

---

## What this fork changes

Upstream Canta is "pick an app → hit the trash icon → uninstall". This fork fills in what
happens **before and after** that: know what you are about to remove (device rules +
community plans), notice when a removal went wrong (rescue signal + batch guard),
and run **without upstream's servers** (this project's Cloudflare service handles optional telemetry and community features).

| Area | Upstream | This fork |
|---|---|---|
| UI language | mostly English | full Chinese translation, Chinese app name and settings |
| Application id | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Telemetry backend | upstream server | Cloudflare Workers + D1 |
| Uninstall advice | generic debloat list | safety rules keyed by **brand / model / ROM version** |
| Rescue signal | none | new `restored` event (same build, reinstalled = manual rescue), scored separately |
| Batch uninstall | runs directly | warning before large batches, names packages added since the last batch |
| Community plans | none | upload / read / like / comment, deduplicated by install identity |
| ROM support | some ROMs hide the package list | fallback plus an always-reachable permission entry for HyperOS / MIUI |

---

## The changes in detail

### 1. Cloudflare telemetry

The client (`util/Telemetry.kt`) sends optional package analytics to this project's Cloudflare
service. The Worker source and D1 migrations are published under [`edge/`](edge/).

| Route | Purpose |
|---|---|
| `POST /api/v1/telemetry-challenges` | Issue a single-use proof-of-work challenge |
| `POST /api/v1/telemetry-events` | Validate and accept anonymous package events |
| `GET /api/v1/package-scores` | Read global aggregate package scores from D1 |

ROM-specific scores also use the public offline snapshots. The client has no legacy database
endpoint or API-key build setting. Builds and validation run in GitHub Actions.

**Proof of work matches the client's `util/Pow.kt`**, so the server never has to trust a client:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
accept when sha256(prefix), first 8 bytes big-endian, < floor(2^64 / (10000 * event_count))
```

Replaying a challenge is rejected; a tampered payload fails the PoW check.

### 2. The `restored` event and the batch guard

Event kinds: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` is new here: a package came back while its build number did not change, which only
happens when a human reinstalls it. It is the only source of "this batch rescued a bricked phone",
and the strongest signal in scoring.

Around it: `UnsafeSelectionDialog` warns before oversized batches, packages that appeared after
the previous batch are called out by name, and rescued batches surface separately
(`RestoreSuspectsDialog`).

Scoring thresholds (ours, upstream never published any):

```
uninstalls < 5                               -> INSUFFICIENT
restored / uninstalls >= 15%                 -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% and the above <= 2%          -> SAFE
otherwise                                    -> UNCLEAR
```

### 3. Device safety page and uninstall rules

`util/SafetyRules.kt` turns "may I remove this?" from a package-name lookup into a **device**
decision: rules ship in `files/safety_rules.json`, matched on `brand / model / rom / romVersion`,
yielding `SAFE` / `RISKY` / `CRITICAL`. Rule matching runs locally. Optional package analytics
uses a coarse device context; community, identity and diagnostic features have separate data
flows described in the [privacy policy](privacy_policy.md).

`SafetyRulesScreen` has two tabs: which rules hit on this device, and the community plan entry point.

### 4. Community plans

`data/community/PlanRepository.kt`: a plan is the set of packages one phone removed, confirmed by
a reboot. Upload, read in full, like, comment. Each install has its own identity; only the uploader
may delete a plan; test uploads are flagged and kept out of the ranking. The current APIs and D1
migrations are maintained under [`edge/`](edge/).

### 5. UI rework

- `FloatingPillBar`: frosted, rounded, icon-over-label, four entries with permanent Chinese labels;
- the first tab is now an uninstall ranking driven by likes;
- denser list rows, wider selected pill;
- a **system tweaks page** (`TweaksScreen` + `util/RomTweaks.kt`) grouped as 小米 / OPPO / vivo / 华为 / 三星,
  this phone's own group first and marked, with no "other" and no "general" group; each card is a tappable
  feature — restore every uninstalled app, which asks how many will come back first, then restores them one
  by one, with the equivalent `pm install-existing` command shown alongside;
- plan detail screen, upload dialog, comment list.

### 6. ROM and permission handling

- `hasInstalledAppsPermission()` now goes through `packageManager.checkPermission(...)` explicitly —
  on some ROMs the old check never returned `true`;
- `com.android.permission.GET_INSTALLED_APPS` is requested at runtime;
- packages are read from the privileged runtime first; when that fails, a dialog asks the user to
  enable the ROM's package-list switch (HyperOS / MIUI);
- that entry point stays reachable in the UI instead of being buried in settings.

### 7. Build and CI

- own `applicationId`, R8 enabled for release with the missing keep rules added;
- a timeout on the Gradle wrapper download so CI cannot hang on the distribution fetch;
- `pull_request_build.yml` checks shared JVM tests and the Android APK build for PRs;
- `build.yml` checks merged changes on `master`, and `development-release.yml` publishes the
  rolling development APK. Build and release results are available in [GitHub Actions](https://github.com/303562915/unicanta/actions).

---

## Install

Same requirements as upstream: Shizuku (Android 16 may need the
[forked build](https://github.com/thedjchi/Shizuku)).

1. Install and activate [Shizuku](https://shizuku.rikka.app/guide/setup/);
2. Install an APK built from this repository — grab the signed build from the
   [download page](https://303562915.github.io/unicanta/) or
   [Releases](https://github.com/303562915/unicanta/releases), no local build needed;
3. Pick an app → hit the trash icon.

> [!Warning]
> **DISCLAIMER:** use at your own risk. Uninstalling **critical apps** causes a bootloop that only a
> factory reset fixes. Some oplus apps are known to refuse uninstallation, see the
> upstream tracking issue #338.

## Build

There is **no local build**. This fork has no Android SDK wired up, and `gradlew` is not
executable on purpose — every build runs in GitHub Actions:

- `build.yml` — tests, debug APK, and a signed release APK when the signing secrets are set
  (skipped on `master`, where `development-release.yml` produces the same signed APK)
- `release.yml` — signed release + checksums + attestation, on a `v*` tag or manual dispatch
- `development-release.yml` — the rolling signed `dev` pre-release

Modules: `composeApp` / `androidApp` / `webApp` / `packages` / `helper` /
`hiddenApiStubs` (see `settings.gradle.kts`).

## Verification

GitHub Actions runs the client tests and builds through `pull_request_build.yml`, and the
Cloudflare backend tests through `edge-d1-test.yml`. See [`edge/README.md`](edge/README.md) for
the current backend layout and operations.

## Privacy

The current service uses Cloudflare Workers and D1. Its API handlers and data-access rules are
published under [`edge/`](edge/). See the [privacy policy](privacy_policy.md) for the data used by
telemetry and community features.

## Layout

Current official builds and releases target Android (`androidApp/`) only. `webApp/` retains
the historical Kotlin/Wasm browser UI source, which uses WebUSB and ADB to manage a
USB-connected Android device. This browser implementation is not currently maintained or
released. The APK download page and public data snapshots live under `site/`.

| Path | Contents |
|---|---|
| `composeApp/` | shared UI and business logic (Compose Multiplatform) |
| `androidApp/` | Android shell, manifest, icons |
| `webApp/` | historical Kotlin/Wasm browser source; not currently maintained or released |
| `edge/` `edge-pages/` | Cloudflare Worker, D1 API and Pages routes |
| `docs/` | VitePress documentation site |
| `packages/` | platform helper packages |

## Distribution

- `release.yml` publishes signed APKs: push a `v*` tag (or dispatch it with `keep_draft=true`
  to get a draft first). Checksums and a build provenance attestation ship with the assets.
- `development-release.yml` publishes a signed rolling build to the `dev` pre-release on every
  push to `master`; `pages.yml` then refreshes <https://303562915.github.io/unicanta/>.

## Credits

- **Canta**: the base project;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): debloat list and safety recommendations;
  > The app does **not** talk to the upstream repository directly: `bloat-list-sync.yml` mirrors upstream's
  > `uad_lists.json` into this repository at `site/bloat/bloat_list.json` weekly (with `_sync_meta.json`
  > recording the upstream commit), and the app reads that copy by default. Level objections go to
  > `site/bloat/level_fixes.json` in this repository — neither upstream's file nor a database: open the
  > level-correction issue form, a maintainer confirms it, `bloat-corrections.yml` merges it, and every
  > phone picks it up within a week without a release.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- icon from [icon kitchen](https://icon.kitchen).

SHA-256 certificate fingerprint of **upstream** release APKs (not of this fork's builds):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Screenshots

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Main screen | Search | Uninstall |

These screenshots are from the upstream version. This fork now ships a frosted pill-shaped bottom bar with permanent Chinese labels.

---

[![Star History Chart](https://api.star-history.com/svg?repos=303562915/unicanta&type=Date)](https://star-history.com/#303562915/unicanta&Date)

