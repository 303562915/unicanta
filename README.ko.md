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
| 텔레메트리 백엔드 | 업스트림 서버 | Cloudflare Workers + D1; 독립 참고 구현은 `server/node` |
| 제거 권장 | 범용 debloat 목록 | **브랜드 / 기기 / ROM 버전**으로 판정하는 안전 규칙 |
| 벽돌화 시그널 | 없음 | `restored` 이벤트 신설 (build 번호가 그대로인데 다시 설치됨 = 수동 복구), 점수 판정에서 별도로 집계 |
| 일괄 제거 | 바로 실행 | 대량 작업 전에 경고를 띄우고 「이전 배치 이후 새로 설치된 패키지」를 나열 |
| 커뮤니티 플랜 | 없음 | 업로드 / 열람 / 좋아요 / 댓글, 설치 ID 기준 중복 제거 |
| ROM 대응 | 일부 ROM에서 패키지 목록을 읽을 수 없음 | HyperOS / MIUI가 패키지 목록을 숨길 때의 폴백과 권한 부여 진입점 |

---

## 주요 변경

### 1. Cloudflare 텔레메트리

클라이언트(`util/Telemetry.kt`)는 선택적으로 활성화하는 패키지 분석을 이 프로젝트의 Cloudflare 서비스로 전송합니다. Worker 소스와 D1 마이그레이션은 [`edge/`](edge/)에 공개되어 있습니다.

| 경로 | 용도 |
|---|---|
| `POST /api/v1/telemetry-challenges` | 한 번만 사용할 수 있는 Proof of Work 챌린지 발급 |
| `POST /api/v1/telemetry-events` | 익명 패키지 이벤트 검증 및 수신 |
| `GET /api/v1/package-scores` | D1에서 패키지의 전체 집계 점수 조회 |

ROM별 점수는 공개 오프라인 스냅샷도 사용합니다. 클라이언트에는 이전 데이터베이스 엔드포인트나 API 키 빌드 설정이 없습니다. 빌드와 검증은 GitHub Actions에서 진행합니다.

[`server/node/`](server/node/)는 원래 텔레메트리 프로토콜을 구현한 독립 SQLite 버전이며, 별도 배포를 위한 참고 자료로 남겨 둡니다. 현재 앱은 위의 Cloudflare 경로를 사용합니다.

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
지울 수 있습니다. 테스트성 업로드는 표시가 붙고 정상 순위에 들지 않습니다. 커뮤니티 콘텐츠는 Cloudflare D1에서 제공하며, 공개 스키마는 [`edge/migrations/`](edge/migrations/)에, 접근 규칙은 [`edge/src/`](edge/src/)에 있습니다.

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
- `pull_request_build.yml` — PR의 공통 테스트와 Android, desktop, WASM 빌드를 확인합니다.
- `build.yml` — `master` 변경 사항의 테스트를 실행하고 Debug APK를 생성합니다.
- `development-release.yml` — `master`에 push하면 서명된 `dev` 프리릴리스를 지속적으로 갱신합니다.
- `release.yml` — `v*` 태그 또는 수동 실행으로 서명된 안정 버전과 체크섬, 증명을 게시합니다.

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

**로컬 빌드는 하지 않습니다**. 모든 빌드와 검증은 GitHub Actions에서 진행합니다. 로컬에 JDK나 Gradle 캐시를 준비할 필요가 없습니다.

- `pull_request_build.yml` — PR의 공통 테스트와 Android, desktop, WASM 빌드를 확인합니다.
- `build.yml` — `master` 변경 사항의 테스트를 실행하고 Debug APK를 생성합니다.
- `development-release.yml` — `master`에 push하면 서명된 `dev` 프리릴리스를 지속적으로 갱신합니다.
- `release.yml` — `v*` 태그 또는 수동 실행으로 서명된 안정 버전과 체크섬, 증명을 게시합니다.

## 로컬 회귀

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

커버 범위: 정상 쓰기, challenge 재사용 거부, payload 변조 → PoW 실패, 잘못된 이벤트 유형,
다섯 가지 verdict, ROM 버전 단위와 패밀리 단위 조회, `purge_raw_events`.

## 개인정보

- `brand` / ROM 패밀리 / ROM 메이저 버전 / SDK, 그리고 이벤트 유형과 배치 버킷만 저장합니다;
- 기기 모델, build 번호, fingerprint, 설치 ID는 **일절 업로드하지 않습니다**;
- 원본 이벤트는 35일 뒤 `purge_raw_events()` 로 폐기하고 집계만 남깁니다;
- 현재 Cloudflare 읽기·쓰기 및 신원 확인 방식은 [`edge/`](edge/) 소스에서 확인할 수 있습니다. 공개 인터페이스는 공개 콘텐츠와 집계 데이터를 제공하며, 자세한 내용은 [개인정보 처리방침](privacy_policy.md)에 있습니다.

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
