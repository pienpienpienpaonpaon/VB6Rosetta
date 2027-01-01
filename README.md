# VB6Rosetta

VB6 のフォームとプロジェクトを読み取り、画面単位の IR JSON、オフライン HTML 設計書、WPF XAML の叩き台、ロジック Markdown を生成する CLI です。

## Java の開発

JDK 21 と Maven 3.9.13 を使用します。Maven Enforcer は JDK 21 と Maven 3.9.13 以上の 3.x を要求します。リポジトリルートで実行してください。

| コマンド | 用途 |
| --- | --- |
| `mvn spotless:apply` | 本体とテストの Java を Google Java Format の AOSP スタイル（字下げ 4 スペース）に揃え、インポートを整理する |
| `mvn test` | JUnit Jupiter のテストを実行する |
| `mvn clean verify` | 書式、コーディング規約、コンパイラ警告、静的解析、テスト、カバレッジを検査する |

Checkstyle は本体とテストの Java に対し、命名、波括弧、ワイルドカードインポートの禁止などを検査します。コンパイラは `-Xlint:all -Werror` で警告をエラーとして扱い、SpotBugs は本体のバイトコードを検査します。IDE と Git でも Java の改行は LF に統一します。[.editorconfig](./.editorconfig)・[.gitattributes](./.gitattributes)・[Checkstyle のルール](./config/checkstyle.xml)

単体テストは `src/test/java/` に `*Test.java` として置きます。テストを検出できない場合や、JaCoCo のプロジェクト全体のカバレッジが行 95% または分岐 85% を下回る場合はビルドが失敗します。テスト結果は `target/surefire-reports/`、カバレッジの HTML は `target/site/jacoco/index.html` で確認できます。

ホストに JDK と Maven がない場合は、Docker のビルドで同じ検査を実行できます。Java を整形する場合は Maven イメージで作業ディレクトリをマウントします。

```powershell
$projectRoot = (Get-Location).Path
$buildOutput = (New-Item -ItemType Directory -Force -Path 'target/java-docker').FullName
docker run --rm `
  --mount "type=bind,source=$projectRoot/pom.xml,target=/workspace/pom.xml,readonly" `
  --mount "type=bind,source=$projectRoot/config,target=/workspace/config,readonly" `
  --mount "type=bind,source=$projectRoot/src,target=/workspace/src" `
  --mount "type=bind,source=$buildOutput,target=/workspace/target" `
  --mount "type=volume,source=vb6rosetta-maven-cache,target=/root/.m2" `
  --workdir /workspace maven:3.9.13-eclipse-temurin-21-noble `
  mvn --batch-mode --no-transfer-progress spotless:apply
```

同じ Docker コマンドの最後を `mvn --batch-mode --no-transfer-progress verify` にすると、レポートがホスト側の `target/java-docker/` に出力されます。

## CI（GitHub Actions）

リポジトリには 2 つの GitHub Actions ワークフローがあります。

- [`.github/workflows/ci.yml`](./.github/workflows/ci.yml) — `master` への push / pull request および手動実行（`workflow_dispatch`）で実行します。
  - `java-lint`: `maven:3.9.13-eclipse-temurin-21-noble` コンテナで Enforcer（`validate`）、Spotless、Checkstyle、`javac -Xlint:all -Werror`、SpotBugs を検査。失敗時は Checkstyle / SpotBugs の XML レポートをアップロード。
  - `java-test`: 同コンテナで JUnit 5 単体テストと JaCoCo カバレッジ閾値（行 95% / 分岐 85%）を検査（Spotless / Checkstyle / SpotBugs はスキップ）。サマリーを Job Summary に出力し、Surefire / JaCoCo のレポートを保存。
  - `repo-lint`: `actionlint`（`shellcheck` 自動連携）、Hadolint（`Dockerfile`）、カスタム JS（`*.min.js` 以外）の `node --check`、JSON / XML 設定ファイルの妥当性検証、`scripts/*.ps1` の PowerShell 構文検査を実行。
  - `docker-smoke`: `java-lint` / `java-test` 成功後に Docker イメージをビルドし、`--network none`・入力 `:ro` マウントで `--help` および `src/test/resources/frmSample.frm` の変換・出力検証（JSON / XML 妥当性を含む）を実行。
- [`.github/workflows/public-samples.yml`](./.github/workflows/public-samples.yml) — 外部リポジトリの取得を伴う公開 VB6 サンプル回帰テストのため、手動実行（`workflow_dispatch`）専用に分離しています。`scripts/Get-PublicSamples.ps1`、`PublicSampleTest`、Docker イメージビルド、`scripts/Test-PublicSamples.ps1` を順に実行します。

## Docker で実行する

Docker の Linux コンテナを使用します。初回ビルドでは、ベースイメージと Maven の依存パッケージを取得します。PowerShell でリポジトリルートから付属の合成フォームを変換できます。

```powershell
docker build --load --tag vb6rosetta:latest .
$inputPath = (Resolve-Path -LiteralPath 'src/test/resources').Path
$outputPath = (New-Item -ItemType Directory -Force -Path 'target/vb6rosetta-demo').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputPath,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputPath,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/frmSample.frm --output /workspace/out --encoding utf-8
```

出力先の `html/frmSample.html` をブラウザーで開きます。プレビューは初期表示で枠幅に合わせて自動縮小（小さい画面は `100%` のまま）され、ツールバーから `幅に合わせる`・`全体に合わせる`・`100%`・手動ズーム（`−` / `＋`）を切り替えられます。`ir/frmSample.ir.json` に解析結果があり、`assets/` と一緒に出力ディレクトリごと移動できます。入力の既定文字コードは `cp932` です。付属サンプルは編集しやすい UTF-8 で保存し、自動テストでも CP932・CRLF に変換して確認します。

## プロジェクト変換

プロジェクトを変換するときは、同じ Docker コマンドの `--input` に `.vbp` を指定します。入力ディレクトリにはフォームと、プロジェクトから相対パスで参照するモジュールやクラスを揃えます。

| オプション | 指定値と動作 |
| --- | --- |
| `--encoding` | `cp932`（既定）、`utf-8`、`windows-1252`、`gbk` |
| `--mode` | `hybrid`（既定）は AST で解析し、構文エラー時に正規表現で補完。`strict` は AST の診断を記録。`regex` は正規表現で抽出。 |
| `--targets` | `html-xp,wpf-xaml,logic-md` の中からカンマ区切りで指定。単体フォームの既定は `html-xp`、プロジェクトの既定は 3 種類。 |
| `--include-source` | ロジック Markdown にモジュールヘッダー・宣言部（プロシージャを含まない `.cls`/`.bas` を含む）と各プロシージャの元コードを掲載。既定は元行番号を記載。 |
| `--export-source` | 入力ソースを UTF-8・LF に正規化して `source/<stem><元拡張子>` へ出力。プロジェクト入力では元バイト列の `.vbp` も `source/project/` へ出力し、`manifest.json` と `LLM_INDEX.md` にリンクを記録。 |
| `--export-assets` | 画面定義が参照する入力ディレクトリ内の FRX/CTX を `migration/resources/` に同梱。32 MiB 以下の対応 StdPicture 画像（JPEG、PNG、GIF、BMP）は個別に抽出。 |

画面定義を読めたフォームはすべて IR を生成します。プロジェクトの `.vbp` に含まれる `Reference=` / `Object=` 参照も `report.json`（`dependencies`）、`manifest.json`（`projectDependencies`）、`LLM_INDEX.md`（置換候補付きの参照テーブル）へ出力します。プロジェクトで `html-xp` を指定すると `index.html` から画面や遷移、Mermaid による画面遷移・関係図（起動起点・MDI 親子グルーピング・モジュール起点・フィルタ切替・ズーム・Mermaid コピー・SVG 保存・ノードクリック遷移）を確認でき、各 HTML ページ上部固定のパンくずリストと関連リンクから `index.html` や画面遷移図へ 1 クリックで戻れます。`html-xp` または `logic-md` を指定すると、Mermaid 図と遷移一覧テーブルを含む `transitions.md` も出力ルートへ生成します。一部の参照先が読めない場合も解析できたファイルの生成を続け、失敗を `report.json` に記録して終了コード 1 を返します。プロジェクトのディレクトリ外を指す参照はエラーとして記録します。

## VB6 サンプルの回帰テスト

`mvn test` には、CP932・CRLF で保存した正常フォームと異常フォームのテストが含まれます。SSTab の所属と座標、コントロール配列、日本語の文字、未知の OCX の診断を確認します。公開ソースの再検証では固定コミットを使います。[サンプル一覧](./scripts/public-samples.json)

公開ソースが必要になったら、PowerShell でリポジトリルートから取得スクリプトを実行します。サンプル一覧の URL と完全なコミット SHA を使い、Git の追跡対象外である `testdata/repos/` に復元します。新規取得では VB6 ソース（`.vbp`、`.frm`、`.bas`、`.cls`、`.ctl`）、`.frx`/`.ctx`、ライセンス関連ファイルを展開し、改行と文字コードはコミットに保存されたバイト列のまま保持します。固定コミットで変更のない既存チェックアウトは再利用します。版や内容が異なる場合は、該当ディレクトリを表示して終了します。

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File scripts/Get-PublicSamples.ps1
```

`-Id vbSpec` で 1 件だけ取得できます。既存の内容を保全して別の場所に取得する場合は、`-CorpusRoot testdata/recheck` のように `testdata/` 配下を指定します。

取得したサンプルで回帰テストを実行します。

```powershell
mvn '-Dvb6.samples.root=testdata/repos' '-Dtest=PublicSampleTest' test
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File scripts/Test-PublicSamples.ps1 -Image vb6rosetta:latest
```

JUnit は代表フォームとプロジェクトを変換し、キャプション、ローカル資産、画面遷移とコード解析結果を照合します。Docker のスクリプトは既定で `.vbp` を持つサンプルをプロジェクト単位（`html-xp,wpf-xaml,logic-md`）で一括生成し、`index.html`、`transitions.md`、`LLM_INDEX.md`、`manifest.json`、`cross_references.*`、`report.json` の全成果物、XAML の XML 妥当性、代表フォームのキャプション・HTML 資産を検証します（`.vbp` のないサンプルは単体フォームとして検証）。`-Id`（対象絞り込み）、`-Targets`（出力種別）、`-IncludeSource`、`-ExportSource`、`-ExportAssets`、`-FormsOnly`（単体フォームのみ検証）を指定できます。入力は許可拡張子のファイルだけを隔離し、読み取り専用マウントと `--network none` で CLI を実行します。出力は `target/public-samples/` に保存されます。[検証結果](./doc/task/2026-12-31-vb6-sample-validation/実施ログ.md)・[修正計画](./doc/task/2026-12-31-vb6-sample-validation/計画.md)

## 解析範囲

LLM に移植を依頼するときは、`manifest.json` の `migrationArtifacts` とファイルごとの `artifacts` から必要な情報を参照できます。

| 成果物 | 内容 |
| --- | --- |
| `cross_references.json` | 画面間のデータ受け渡し、共有変数、共通プロシージャの参照元（プロジェクト入力）。 |
| `migration/*.ui.json` | 元コントロールと生成 XAML の対応、イベント、グリッド、UI の状態変更と操作シナリオ候補。操作候補はソース上の根拠から構成した確認項目です。 |
| `migration/runtime_contract.json` | INI のセクション・キー、DB の SQL・パラメーター・トランザクション、HTTP 呼び出しなどの静的解析。DB スキーマや運用環境の設定値は別途確認が必要です。 |
| `migration/*.resources.json` | FRX/CTX の参照元、プロパティ、オフセット、解決・抽出状況。`--export-assets` で抽出または同梱したファイルへのリンクを含みます。 |

画面定義から標準コントロール、MDI メニュー、`SSTab`、グリッド、データバインドを抽出します。コード解析はイベント、プロシージャ、画面遷移、動的 UI、外部 I/O と移植上の注意を元行番号とともに記録します。未対応 OCX と `.frx` の代替表示は HTML と XAML に明記し、XAML の移植課題は `xaml/xaml_migration_report.md` で確認できます。`html-xp` ターゲットを併用すると、オフライン閲覧用の `logic/*_logic.html`、`xaml/*.xaml.html`、`xaml/xaml_migration_report.html` も生成し、目次・シンタックスハイライト・Mermaid 図・TODO ジャンプ・原文切替を利用できます（生の `.md` と `.xaml` も従来どおり出力します）。[構想設計書](./vb6画面-設計書再生成ツール-構想設計書.md)

## 使用する依存資産

- ProLeap VB6 Parser の MIT ライセンスの文法をコミット `53e7b5c5754d108225be5a925026d3608c6abe75` に固定し、ANTLR 4.13.2（BSD 3-Clause）で Java の構文解析器を生成します。[ProLeap の取得元](https://github.com/uwol/proleap-vb6-parser/tree/53e7b5c5754d108225be5a925026d3608c6abe75)・[ANTLR](https://www.antlr.org/license.html)

- Java 21 の Eclipse Temurin と Maven 3.9.13 のコンテナを使用します。[Eclipse Temurin イメージ](https://adoptium.net/installation/containers/)・[Maven イメージ](https://hub.docker.com/_/maven)
- JSON の読み書きに Jackson Databind 2.21.4（Apache License 2.0）、自動テストに JUnit Jupiter 5.13.4（EPL 2.0）を使用します。[Jackson Databind](https://central.sonatype.com/artifact/com.fasterxml.jackson.core/jackson-databind/2.21.4)・[JUnit Jupiter](https://central.sonatype.com/artifact/org.junit.jupiter/junit-jupiter/5.13.4)
- HTML の生成に Apache FreeMarker 2.3.35（Apache License 2.0）を使用します。[FreeMarker](https://freemarker.apache.org/freemarkerdownload.html)
- 書式の統一に Spotless 2.46.1 と Google Java Format 1.28.0（いずれも Apache License 2.0）を使用します。[Spotless](https://github.com/diffplug/spotless/blob/main/LICENSE.txt)・[Google Java Format](https://github.com/google/google-java-format/blob/master/LICENSE)
- 静的解析に Maven Checkstyle Plugin 3.6.0 と SpotBugs Maven Plugin 4.9.3.0（いずれも Apache License 2.0）を使用します。解析エンジンは Checkstyle 10.26.1（LGPL 2.1 以降）と SpotBugs 4.9.3（LGPL 2.1）です。[Maven Checkstyle Plugin](https://maven.apache.org/plugins/maven-checkstyle-plugin/)・[Checkstyle](https://checkstyle.org/licenses.html)・[SpotBugs Maven Plugin](https://spotbugs.github.io/spotbugs-maven-plugin/licenses.html)・[SpotBugs](https://github.com/spotbugs/spotbugs/blob/master/LICENSE)
- ビルド環境の検証に Maven Enforcer Plugin 3.6.2（Apache License 2.0）、カバレッジの計測に JaCoCo 0.8.14（EPL 2.0）を使用します。[Maven Enforcer Plugin](https://maven.apache.org/enforcer/maven-enforcer-plugin/)・[JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/license.html)
- CI（GitHub Actions）専用で、成果物には同梱しません:
  - `actionlint` 1.7.12（MIT）: [rhysd/actionlint](https://github.com/rhysd/actionlint)（ワークフローと `run:` スクリプトの静的検査）
  - `hadolint/hadolint-action` v3.5.0（MIT、内部で Hadolint GPL-3.0 を利用）: [hadolint/hadolint-action](https://github.com/hadolint/hadolint-action)（`Dockerfile` の静的検査）
- 画面プレビューに XP.css 0.2.6（MIT）を同梱します。フォント定義とソースマップ参照を取り除き、表示にはシステムフォントを使います。[XP.css](https://github.com/botoxparty/XP.css)・[同梱ライセンス](./src/main/resources/assets/xp-css-LICENSE.txt)
- ロジック Markdown と XAML のオフライン閲覧用に以下を同梱します。`file://` で動作するよう UMD / クラシックビルドを使用し、ソースマップ参照は取り除いています。
  - markdown-it 15.3.0（MIT）: [markdown-it](https://github.com/markdown-it/markdown-it)・[同梱ライセンス](./src/main/resources/assets/markdown-it-LICENSE.txt)
  - highlight.js（`@highlightjs/cdn-assets`）11.13.0（BSD-3-Clause、`highlight.min.js` / `languages/vbnet.min.js` / `styles/github.min.css`）: [highlight.js](https://github.com/highlightjs/highlight.js)・[同梱ライセンス](./src/main/resources/assets/highlight-js-LICENSE.txt)
  - Mermaid 11.17.2（MIT、`mermaid.min.js`）: [Mermaid](https://github.com/mermaid-js/mermaid)・[同梱ライセンス](./src/main/resources/assets/mermaid-LICENSE.txt)
