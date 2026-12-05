<div align="center">

# Canta · unicanta

**root 없이 시스템 앱 제거**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | **한국어** | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

업스트림 Canta 프로젝트를 기반으로 [Shizuku](https://shizuku.rikka.app/) 권한으로 동작합니다.
패키지 이름은 `io.github.a303562915.unicanta`, 내부 코드네임은 **unicanta** 입니다.

</div>

---

## 이 fork가 한 일

업스트림 Canta는 「앱 선택 → 휴지통 클릭 → 제거」뿐입니다. 이 브랜치는 그 위에 **제거 전후**의 세 가지를
채웠습니다. 무엇을 지우는지 알고(기기 규칙 + 커뮤니티 플랜), 잘못 지웠을 때 알아채고(벽돌화 시그널 +
대량 작업 가드), **업스트림 서버에 의존하지 않습니다**(자체 텔레메트리 백엔드, 완전 오프라인 자체 호스팅 가능).

| 항목 | 업스트림 | 이 fork |
|---|---|---|
| UI 언어 | 영어 중심 | 중국어 전체 번역, 앱 이름과 설정 항목까지 중국어 |
| 앱 ID | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| 텔레메트리 백엔드 | 업스트림 서버 | 자체 Supabase 프로젝트 또는 `server/node` 단일 파일 자체 호스팅 |
| 제거 권장 | 범용 debloat 목록 | **브랜드 / 기기 / ROM 버전**으로 판정하는 안전 규칙 |
| 벽돌화 시그널 | 없음 | `restored` 이벤트 신설 (build 번호가 그대로인데 다시 설치됨 = 수동 복구), 점수 판정에서 별도로 집계 |
| 일괄 제거 | 바로 실행 | 대량 작업 전에 경고를 띄우고 「이전 배치 이후 새로 설치된 패키지」를 나열 |
| 커뮤니티 플랜 | 없음 | 업로드 / 열람 / 좋아요 / 댓글, 설치 ID 기준 중복 제거 |
| ROM 대응 | 일부 ROM에서 패키지 목록을 읽을 수 없음 | HyperOS / MIUI가 패키지 목록을 숨길 때의 폴백과 권한 부여 진입점 |

---

## 주요 변경

### 1. 자체 텔레메트리 백엔드

클라이언트 `util/Telemetry.kt`는 RPC 4개만 사용하므로, 백엔드 교체는 상수 2개 교체로 끝납니다.

| RPC | 요청 | 응답 |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, 1회용, 10분 유효 |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | 패키지별 전역 집계 |
| `package_scores_for` | `{p_rom, p_rom_version}` | 지정 ROM(`-1` = 패밀리 단위) 집계 |

서버 구현은 두 가지이며 프로토콜은 완전히 같습니다. 공개 저장소에는 자체 호스팅 버전만 배포합니다.
**호스팅 데이터베이스 쪽(schema, 마이그레이션, 채점 fixture, 배포 설명)은 저장소에 포함하지 않고**
작성자 로컬에만 둡니다.

- **단일 파일 자체 호스팅**: `server/node/server.mjs`, SQLite 내장(`node:sqlite`, 네이티브 모듈 빌드 불필요),
  `node server.mjs` 로 바로 실행되며 환경 변수는 `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K` 입니다.

클라이언트 기본값은 자체 프로젝트를 가리킵니다. 빌드는 **GitHub Actions** 에서만 수행하고 push마다
자동으로 트리거됩니다(테스트 → Debug APK → Release APK, `.github/workflows/build.yml` 참고).
**로컬에서는 컴파일하지 않습니다.** 텔레메트리 백엔드를 바꾸려면 Actions에서
`-Pcanta.telemetry.baseUrl` / `-Pcanta.telemetry.apiKey` 로 넘기면 됩니다.

**Proof of Work는 클라이언트 `util/Pow.kt` 와 동일**하며, 서버는 클라이언트의 보고를 신뢰할 필요가 없습니다.

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

같은 challenge를 재사용하면 거부되고, payload가 변조되면 PoW 검증이 실패합니다.

### 2. `restored` 이벤트와 일괄 제거 가드

이벤트 유형: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` 는 이 fork에서 추가한 것입니다. build 번호가 그대로인데 패키지가 다시 설치되어 있다면 사람이
직접 한 것일 수밖에 없습니다. 「이번 제거 배치가 벽돌화를 구했다」는 유일한 데이터 원천이며, 점수 판정에서
가중치가 가장 높은 시그널입니다.

함께 바뀐 UI 동작: 제거 배치가 너무 크면 먼저 `UnsafeSelectionDialog` 를 띄웁니다. 이전 배치 이후 새로
나타난 패키지는 이름을 짚어 주고, 복구된 배치는 목록에서 따로 떠오릅니다(`RestoreSuspectsDialog`).

점수 판정 임계값(이 프로젝트 자체 기준, 업스트림은 비공개):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. 기기 안전 페이지와 제거 규칙

`util/SafetyRules.kt` 는 「이 패키지를 지워도 되는가」를 패키지 이름 판정에서 **기기 판정**으로 끌어올립니다.
규칙은 `files/safety_rules.json` 에 있고 `brand / model / rom / romVersion` 으로 매칭해
`SAFE` / `RISKY` / `CRITICAL` 세 단계를 냅니다. 기기 프로필(fingerprint 포함)은 기기 안에서만 쓰고
**업로드하지 않습니다**. 이것이 바로 텔레메트리가 보내지 않겠다고 약속한 것입니다.

`SafetyRulesScreen` 은 두 개의 탭: 이 기기 규칙의 적중 상황 + 커뮤니티 플랜 진입점.

### 4. 커뮤니티 플랜

`data/community/PlanRepository.kt`: 플랜 = 한 기기에서 지운 패키지 묶음이면서 재부팅 한 번으로 검증된 것.
업로드, 전체 열람, 좋아요, 댓글을 지원합니다. 설치마다 독립된 아이덴티티를 가지며 자기 플랜은 올린 사람만
지울 수 있습니다. 테스트성 업로드는 표시가 붙고 정상 순위에 들지 않습니다. 이 객체들은 서버 데이터베이스가
제공하며 그 schema는 공개 저장소에 포함되지 않습니다.

### 5. UI 개편

- 플로팅 캡슐 하단 바 `FloatingPillBar`: 반투명 둥근 모서리, 아이콘 위·글자 아래, 네 개 진입점은 항상 중국어 라벨;
- 첫 탭을 **좋아요 기반 제거 랭킹**으로 변경;
- 목록 행은 더 촘촘하게, 선택 상태는 더 넓은 캡슐;
- **시스템 팁 페이지**(`TweaksScreen` + `util/RomTweaks.kt`): 小米 / OPPO / vivo / 華為 / 三星 다섯 그룹으로
  정렬하고 이 기기가 속한 그룹을 맨 앞에 둡니다. 제목은 제조사 이름 + 「당신의 시스템」이 아니라
  「이 기기에서 사용 가능」으로 바로 씁니다. 그룹은 이 다섯 개뿐이고 「기타」「공통」은 없습니다. 그룹 안에는
  누를 수 있는 기능이 들어 있습니다. 제거한 앱 모두 복구 — 누르면 먼저 몇 개를 되돌릴지 확인을 띄우고,
  하나씩 복구하며 동등한 `pm install-existing` 명령도 함께 붙입니다;
- 플랜 상세 페이지, 업로드 대화상자, 댓글 목록.

### 6. ROM과 권한 대응

- `hasInstalledAppsPermission()` 을 명시적으로 `packageManager.checkPermission(...)` 을 거치도록 변경.
  그렇지 않으면 일부 ROM에서 권한 조회가 항상 `false` 를 반환합니다;
- 런타임에 `com.android.permission.GET_INSTALLED_APPS` 요청;
- 특권 런타임에서 패키지 목록을 읽는 것을 우선하고, 읽을 수 없으면 ROM의 「패키지 목록」 스위치
  (HyperOS / MIUI)를 켜도록 안내하는 대화상자를 띄웁니다;
- 이 권한 부여 진입점은 UI에 상시 두고 설정 안에 묻지 않습니다.

### 7. 빌드와 CI

- 자체 `applicationId`, release는 R8 축소를 켜고 빠진 keep 규칙을 보완;
- Gradle wrapper 다운로드에 타임아웃을 걸어 distribution을 받다 CI가 멈추는 것을 방지;
- **로컬에서 컴파일하지 않음**: `build.yml` 이 **push마다** 자동 빌드합니다. 테스트 → Debug APK →
  Release APK(서명 키가 설정된 경우에만 실행), 산출물과 테스트 보고서는 artifact로 보관;
- `fork-ci.yml` 은 **모든 브랜치**에서 공통 테스트를 돌리고 debug APK를 만들며, `workflow_dispatch` 시
  텔레메트리 엔드포인트와 key를 덮어쓸 수 있습니다(`telemetry_base_url` / `telemetry_api_key`).

---

## 설치

업스트림과 같습니다. Shizuku가 필요합니다(Android 16에서는 [fork 판](https://github.com/thedjchi/Shizuku) 권장).

1. [Shizuku](https://shizuku.rikka.app/guide/setup/) 를 설치하고 활성화합니다;
2. 이 저장소에서 빌드한 APK를 설치합니다 — [다운로드 페이지](https://303562915.github.io/unicanta/) 또는
   [Releases](https://github.com/303562915/unicanta/releases) 에서 서명된 패키지를 받으면 되고,
   직접 빌드할 필요는 없습니다;
3. 앱 선택 → 휴지통 클릭.

> [!Warning]
> **면책 조항**: 사용은 본인 책임입니다. **핵심 앱**을 제거하면 bootloop에 빠지며 공장 초기화만이 답입니다.
> 일부 oplus 앱은 제거를 거부하는 것으로 알려져 있습니다(업스트림 issue #338 참고).

## 빌드

**로컬에서 컴파일하지 않습니다.** 모든 컴파일은 GitHub Actions에서 일어나며 **push마다 자동 트리거**됩니다
(모든 브랜치로의 `push`, `workflow_dispatch` 수동 실행 포함).

[`.github/workflows/build.yml`](.github/workflows/build.yml) 참고. 한 번의 전체 빌드는 다음을 포함합니다.

1. **테스트**: `:composeApp:desktopTest`, 실패하면 뒤의 빌드는 중단됩니다;
2. **Debug APK**: `:androidApp:assembleDebug`, 산출물과 SHA-256을 artifact로 업로드;
3. **Release APK**: `:androidApp:assembleRelease`(R8 축소), 저장소에 서명 키
   `CANTA_KEYSTORE_BASE64`(추가로 `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`)가 설정된 경우에만
   실행되고, 없으면 이 작업은 자동으로 건너뛰며 테스트와 Debug APK는 정상 산출됩니다.
   **master push에서는 이 job이 돌지 않습니다**: 같은 push에서 `development-release.yml` 이 이미 서명 APK를
   만들기 때문에 한 번 더 빌드하면 runner만 낭비입니다. 수동 `workflow_dispatch` 때는 여전히 실행됩니다.

다른 텔레메트리 백엔드를 임시로 가리키려면 `fork-ci.yml` 의 `telemetry_base_url` /
`telemetry_api_key` 두 dispatch 입력을 쓰면 됩니다(`build.yml` 에는 이 입력이 없습니다).
로컬에 JDK나 Gradle 캐시를 준비할 필요는 없습니다.

## 로컬 회귀

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

커버 범위: 정상 쓰기, challenge 재사용 거부, payload 변조 → PoW 실패, 잘못된 이벤트 유형,
다섯 가지 verdict, ROM 버전 단위와 패밀리 단위 조회, `purge_raw_events`.

호스팅 데이터베이스 쪽 마이그레이션 테스트(PGlite + 마이그레이션 + 플랜/댓글 단정)는 로컬에서 진행하며
저장소에 포함되지 않습니다.

## 개인정보

- `brand` / ROM 패밀리 / ROM 메이저 버전 / SDK, 그리고 이벤트 유형과 배치 버킷만 저장합니다;
- 기기 모델, build 번호, fingerprint, 설치 ID는 **일절 업로드하지 않습니다**;
- 원본 이벤트는 35일 뒤 `purge_raw_events()` 로 폐기하고 집계만 남깁니다;
- 원본 테이블은 RLS가 켜져 있고 **policy가 하나도 없습니다**: anon은 RPC만 호출할 수 있고 테이블을 직접
  읽어도 데이터를 얻을 수 없습니다. 내부 함수는 `anon` / `authenticated` 에 열려 있지 않습니다.

## 디렉터리

| 경로 | 내용 |
|---|---|
| `composeApp/` | 공유 UI와 비즈니스 로직(Compose Multiplatform) |
| `androidApp/` | Android 셸, 매니페스트, 아이콘 |
| `desktopApp/` `webApp/` | 데스크톱과 web 셸 |
| `server/node/` | 단일 파일 자체 호스팅 백엔드 + e2e 테스트 |
| `docs/` | VitePress 문서 사이트 |
| `packages/` | 플랫폼 관련 보조 패키지 |

## 알려진 TODO

- 이 fork는 release 서명과 배포를 하지 않았습니다; `build.yml` 은 `CANTA_KEYSTORE_BASE64` 등 secrets를
  설정하면 Release APK를 산출할 수 있고, 설정이 없으면 해당 작업을 자동으로 건너뜁니다.

## 감사의 말

- **Canta**: 이 프로젝트의 기반;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): debloat 목록과 안전 권고의 출처;
  > 클라이언트는 업스트림에 **직접 연결하지 않습니다**: `bloat-list-sync.yml` 이 매주 업스트림의
  > `uad_lists.json` 을 이 저장소의 `site/bloat/bloat_list.json` 으로 동기화하고(`_sync_meta.json` 에
  > 업스트림 commit 기록), 앱은 기본적으로 이 자체 호스팅 사본을 읽습니다. 등급에 대한 이의는 업스트림에도
  > 데이터베이스에도 들어가지 않고 이 저장소의 `site/bloat/level_fixes.json` 으로 갑니다: 바꾸려는 사람은
  > `.github/ISSUE_TEMPLATE/level-correction.md` 에 따라 issue를 올리고, 관리자가 `level-fix-confirm`
  > 라벨을 붙이면 `bloat-corrections.yml` 이 확인해 그 파일에 병합합니다. 일주일 안에 모든 기기에 자동
  > 반영되며 릴리스는 필요 없습니다.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- 아이콘은 [icon kitchen](https://icon.kitchen) 에서.

업스트림 배포 패키지의 SHA-256 인증서 지문(**업스트림** 배포물 검증용이며, 이 fork의 빌드 산출물이 아닙니다):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## 스크린샷

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| 메인 화면 | 검색 | 제거 |

스크린샷은 업스트림 버전에서 가져온 것이며, 이 fork의 UI는 캡슐형 하단 바와 중국어 라벨로 바뀌었습니다.
