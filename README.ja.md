<div align="center">

# Canta · unicanta

**root なしでプリインストールアプリをアンインストール**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | **日本語** | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

上流の Canta プロジェクトをベースに、[Shizuku](https://shizuku.rikka.app/) の権限で動作します。
パッケージ名は `io.github.a303562915.unicanta`、内部コードネームは **unicanta** です。

</div>

---

## この fork がやったこと

上流の Canta は「アプリを選ぶ → ゴミ箱をタップ → アンインストール」だけです。このブランチはその上に、
**アンインストールの前後**に関する三つを追加しました。何を消すのかが分かる（デバイスルール + コミュニティプラン）、
消し間違えに気づける（ブリック検知シグナル + 一括操作ガード）、そして**上流サーバーに依存しない**
（自前のテレメトリバックエンド、完全オフラインのセルフホストも可能）ことです。

| 項目 | 上流 | 本 fork |
|---|---|---|
| UI 言語 | 英語が中心 | 中国語に全面的に翻訳、アプリ名も設定項目も中国語 |
| アプリ ID | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| テレメトリバックエンド | 上流サーバー | 自前の Supabase プロジェクト、または `server/node` の単一ファイル構成でセルフホスト |
| アンインストール推奨 | 汎用の debloat リスト | **ブランド / 機種 / ROM バージョン** で判定する安全ルール |
| ブリック検知シグナル | なし | `restored` イベントを新設（build 番号が変わっていないのに再インストールされた = 手動復旧）。スコア判定でも独立して集計 |
| 一括アンインストール | そのまま実行 | 大量操作の前に警告を出し、「前回のバッチ以降に新しく入ったパッケージ」を列挙 |
| コミュニティプラン | なし | アップロード / 閲覧 / いいね / コメント、インストール ID ごとに重複を排除 |
| ROM 対応 | 一部 ROM ではパッケージ一覧を取得できない | HyperOS / MIUI がパッケージ一覧を隠す場合のフォールバックと権限付与の入口 |

---

## 主な変更

### 1. 自前のテレメトリバックエンド

クライアントの `util/Telemetry.kt` は 4 つの RPC しか使わないので、バックエンドの差し替えは定数 2 つの差し替えで済みます。

| RPC | リクエスト | レスポンス |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`、1 回限り、10 分間有効 |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | パッケージごとのグローバル集計 |
| `package_scores_for` | `{p_rom, p_rom_version}` | 指定 ROM（`-1` = ファミリー単位）の集計 |

サーバー側の実装は 2 種類で、プロトコルは完全に同じです。公開リポジトリにはセルフホスト版だけを
公開しています。**ホスト版データベース側（schema、マイグレーション、スコア判定用 fixture、デプロイ手順）は
リポジトリに含めず**、作者のローカルにのみ置いています。

- **単一ファイルでセルフホスト**：`server/node/server.mjs`。SQLite を内蔵し（`node:sqlite`、
  ネイティブモジュールのビルド不要）、`node server.mjs` で起動できます。環境変数は
  `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`。

クライアントの既定値は自前プロジェクトを指しています。ビルドは **GitHub Actions** の中だけで行い、
push のたびに自動で走ります（テスト → Debug APK → Release APK。`.github/workflows/build.yml` 参照）。
**ローカルではビルドしません。** テレメトリの向き先を変えたいときは、Actions で
`-Pcanta.telemetry.baseUrl` / `-Pcanta.telemetry.apiKey` を渡してください。

**Proof of Work はクライアントの `util/Pow.kt` と一致**しており、サーバーはクライアントの申告を信頼する必要がありません：

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

同じ challenge の再利用は拒否され、payload が改ざんされれば PoW 検証に失敗します。

### 2. `restored` イベントと一括アンインストールのガード

イベント種別：`uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**。

`restored` は本 fork で追加したものです。build 番号が変わっていないのにパッケージが再び入っているなら、
それは人の手によるものしかありえません。これが「このバッチのアンインストールでブリックを救った」唯一の
データ源であり、スコア判定で最も重い重みを持つシグナルでもあります。

合わせての UI 挙動：アンインストールのバッチが大きすぎる場合は先に `UnsafeSelectionDialog` を出します。
前回のバッチ以降に新しく現れたパッケージは名前を挙げ、復旧されたバッチは一覧の中で別に浮き上がらせます
（`RestoreSuspectsDialog`）。

スコア判定のしきい値（本プロジェクト独自、上流は非公開）：

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. デバイス安全ページとアンインストールルール

`util/SafetyRules.kt` は「このパッケージを消してよいか」をパッケージ名の判定から**デバイス判定**へ
引き上げます。ルールは `files/safety_rules.json` にあり、`brand / model / rom / romVersion` で照合し、
`SAFE` / `RISKY` / `CRITICAL` の 3 段階を返します。デバイスプロファイル（fingerprint を含む）は
端末内だけで使い、**アップロードしません**。これはまさにテレメトリが送らないと約束しているものです。

`SafetyRulesScreen` は 2 タブ：端末のルールに当たった状況と、コミュニティプランへの入口。

### 4. コミュニティプラン

`data/community/PlanRepository.kt`：プラン = ある端末で消したパッケージ群のうち、一度の再起動で
検証済みのもの。アップロード、全文閲覧、いいね、コメントに対応します。インストールごとに独立した
アイデンティティを持ち、自分のプランは本人しか削除できません。テスト目的のアップロードには印が付き、
通常のランキングには入りません。これらのオブジェクトはサーバー側データベースが提供し、
その schema は公開リポジトリに含まれません。

### 5. UI の作り直し

- フローティングのカプセル型ボトムバー `FloatingPillBar`：すりガラス調の角丸、アイコンが上で文字が下、
  4 つの入口は常に中国語ラベルを表示；
- 最初のタブは**いいねで決まるアンインストールランキング**に変更；
- 一覧の行はより密に、選択状態はより幅の広いカプセル；
- **システム Tips ページ**（`TweaksScreen` + `util/RomTweaks.kt`）：小米 / OPPO / vivo / 華為 / 三星 の
  5 グループで並べ、端末が属するグループを先頭に置きます。見出しはメーカー名 + 「お使いのシステム」
  ではなく「この端末で使えるもの」と直接書き、グループはこの 5 つだけで「その他」「共通」はありません。
  中身は押せる機能で、アンインストール済みのアプリをすべて復元（押すとまず何個戻すかを確認する
  ダイアログが出て、1 つずつ復元し、等価な `pm install-existing` コマンドも添えます）；
- プラン詳細ページ、アップロードダイアログ、コメント一覧。

### 6. ROM と権限への対応

- `hasInstalledAppsPermission()` は明示的に `packageManager.checkPermission(...)` を通すように変更。
  そうしないと一部 ROM では権限照会が常に `false` を返します；
- 実行時に `com.android.permission.GET_INSTALLED_APPS` を要求；
- 特権ランタイムからパッケージ一覧を読むことを優先し、読めないときはダイアログで ROM の
  「パッケージ一覧」スイッチ（HyperOS / MIUI）をオンにするよう案内；
- この権限付与の入口は UI 上に常設し、設定の中に埋めません。

### 7. ビルドと CI

- 独自の `applicationId`、release では R8 圧縮を有効にし、不足していた keep ルールを補完；
- Gradle wrapper のダウンロードにタイムアウトを設定し、distribution の取得で CI が固まるのを回避；
- **ローカルではビルドしない**：`build.yml` が **push のたびに** 自動でビルドします。テスト → Debug APK →
  Release APK（署名鍵が設定されている場合のみ）。成果物とテストレポートは artifact として保存；
- `fork-ci.yml` は**すべてのブランチ**で共通テストを実行して debug APK を生成し、
  `workflow_dispatch` 時にはテレメトリのエンドポイントと key を上書きできます
  （`telemetry_base_url` / `telemetry_api_key`）。

---

## インストール

上流と同じく Shizuku が必要です（Android 16 では [fork 版](https://github.com/thedjchi/Shizuku) を推奨）。

1. [Shizuku](https://shizuku.rikka.app/guide/setup/) をインストールして有効化します；
2. このリポジトリでビルドされた APK をインストールします —— [ダウンロードページ](https://303562915.github.io/unicanta/) または
   [Releases](https://github.com/303562915/unicanta/releases) から署名済みパッケージを取得してください。
   自分でビルドする必要はありません；
3. アプリを選ぶ → ゴミ箱をタップ。

> [!Warning]
> **免責事項**：自己責任でご利用ください。**重要なアプリ**をアンインストールすると bootloop になり、
> 工場出荷状態に戻すしかありません。一部の oplus アプリはアンインストールを拒否することが知られています
> （上流の issue #338 を参照）。

## ビルド

**ローカルではビルドしません**：ビルドはすべて GitHub Actions 内で行われ、**push のたびに自動で走ります**
（任意のブランチへの `push`、`workflow_dispatch` による手動実行も可）。

[`.github/workflows/build.yml`](.github/workflows/build.yml) を参照してください。1 回の完全なビルドは次の内容です：

1. **テスト**：`:composeApp:desktopTest`。失敗すると後続のビルドは止まります；
2. **Debug APK**：`:androidApp:assembleDebug`。成果物と SHA-256 を artifact としてアップロード；
3. **Release APK**：`:androidApp:assembleRelease`（R8 圧縮）。リポジトリに署名鍵
   `CANTA_KEYSTORE_BASE64`（ほかに `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`）が設定されている
   場合のみ実行され、未設定ならこのジョブは自動的にスキップされます（テストと Debug APK は通常どおり生成）。
   **master への push ではこの job は走りません**：同じ push で `development-release.yml` がすでに
   署名済み APK を出しているので、もう一度ビルドしても runner を無駄に焼くだけです。
   手動の `workflow_dispatch` では実行されます。

別のテレメトリバックエンドに一時的に向けたいときは、`fork-ci.yml` の `telemetry_base_url` /
`telemetry_api_key` という 2 つの dispatch 入力を使ってください（`build.yml` にはこの入力群はありません）。
ローカルに JDK や Gradle キャッシュを用意する必要はありません。

## ローカル回帰

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

カバー範囲：正常な書き込み、challenge の再利用拒否、payload 改ざん → PoW 失敗、不正なイベント種別、
5 種類の verdict、ROM バージョン単位とファミリー単位の照会、`purge_raw_events`。

ホスト版データベース側のマイグレーションテスト（PGlite + マイグレーション + プラン／コメントの検証）は
ローカルで行い、リポジトリには含めません。

## プライバシー

- 保存するのは `brand` / ROM ファミリー / ROM メジャーバージョン / SDK、およびイベント種別とバッチのバケットのみ；
- 機種、build 番号、fingerprint、インストール ID は**一切アップロードしません**；
- 生イベントは 35 日後に `purge_raw_events()` で破棄し、集計だけを残します；
- 生テーブルは RLS 有効で**ポリシーが 1 つもありません**：anon は RPC しか呼べず、テーブルを直接読んでも
  データは取れません。内部関数は `anon` / `authenticated` に公開していません。

## ディレクトリ

| パス | 内容 |
|---|---|
| `composeApp/` | 共有 UI とビジネスロジック（Compose Multiplatform） |
| `androidApp/` | Android シェル、マニフェスト、アイコン |
| `desktopApp/` `webApp/` | デスクトップと web のシェル |
| `server/node/` | 単一ファイルのセルフホストバックエンド + e2e テスト |
| `docs/` | VitePress ドキュメントサイト |
| `packages/` | プラットフォーム依存の補助パッケージ |

## 既知の TODO

- 本 fork は release 署名と配布を行っていません；`build.yml` は `CANTA_KEYSTORE_BASE64` などの secrets を
  設定すれば Release APK を生成でき、未設定ならそのジョブを自動でスキップします。

## 謝辞

- **Canta**：本プロジェクトの土台；
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/)：debloat リストと安全提案の出典；
  > クライアントは上流に**直接は接続しません**：`bloat-list-sync.yml` が毎週上流の `uad_lists.json` を
  > このリポジトリの `site/bloat/bloat_list.json` に同期し（`_sync_meta.json` に上流の commit を記録）、
  > アプリは既定でこの自前ホストのコピーを読みます。レベル分けへの異議は上流にもデータベースにも入らず、
  > このリポジトリの `site/bloat/level_fixes.json` に集約します：変更したい人は
  > `.github/ISSUE_TEMPLATE/level-correction.md` に従って issue を立て、メンテナが `level-fix-confirm`
  > ラベルを付け、`bloat-corrections.yml` が照合してそのファイルにマージします。1 週間以内にすべての端末で
  > 自動的に反映され、リリースは不要です。
- [@RikkaApps](https://github.com/RikkaApps)：Shizuku；
- アイコンは [icon kitchen](https://icon.kitchen) から。

上流の配布パッケージの SHA-256 証明書フィンガープリント（**上流**の配布物を検証するためのもので、
本 fork のビルド成果物ではありません）：

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## スクリーンショット

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| メイン画面 | 検索 | アンインストール |

スクリーンショットは上流版のもので、本 fork の UI はカプセル型ボトムバーと中国語ラベルに変わっています。
