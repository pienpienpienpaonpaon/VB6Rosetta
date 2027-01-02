# 開発者向けガイド

VB6Rosetta のビルド、品質検査、CI、公開 VB6 サンプル回帰テスト、使用している依存資産とライセンスの一覧です。ツールの使い方は [README.md](../README.md)・[利用者向けガイド（対話型ツール）](./user-guide.md)・[直接 CLI 実行ガイド](./direct-cli-guide.md) を参照してください。

## Java の開発

JDK 21 と Maven 3.9.13 を使用します。Maven Enforcer は JDK 21 と Maven 3.9.13 以上の 3.x を要求します。リポジトリルートで実行してください。

| コマンド | 用途 |
| --- | --- |
| `mvn spotless:apply` | 本体とテストの Java を Google Java Format の AOSP スタイル（字下げ 4 スペース）に揃え、インポートを整理する |
| `mvn test` | JUnit Jupiter のテストを実行する |
| `mvn clean verify` | 書式、コーディング規約、コンパイラ警告、静的解析、テスト、カバレッジを検査する |

Checkstyle は本体とテストの Java に対し、命名、波括弧、ワイルドカードインポートの禁止などを検査します。コンパイラは `-Xlint:all -Werror` で警告をエラーとして扱い、SpotBugs は本体のバイトコードを検査します。IDE と Git でも Java の改行は LF に統一します。[.editorconfig](../.editorconfig)・[.gitattributes](../.gitattributes)・[Checkstyle のルール](../config/checkstyle.xml)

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

### 実行用 Fat JAR のビルド

`pom.xml` の `maven-shade-plugin` により、`package` / `verify` フェーズで依存パッケージを同梱した Fat JAR（メインクラス `vb6rosetta.Vb6Rosetta`）が `target/vb6rosetta.jar` に生成されます。

```powershell
mvn --batch-mode -DskipTests package
```

`Dockerfile` のマルチステージビルドでは、`mvn --batch-mode --no-transfer-progress verify` で検査と JAR 生成を行い、`eclipse-temurin:21-jre-alpine` 上の `/app/vb6rosetta.jar` に配置しています。

## 対話型 CLI（`cli/`）の開発

`cli/` は VB6Rosetta の Docker 実行をラップする TypeScript 製対話型 CLI です。ビルドステップを持たず、Node.js 26 のネイティブ Type Stripping（`erasableSyntaxOnly` 準拠）で `src/index.ts` を直接実行します。

- **ランタイム**: Volta（`2.0.2`）で Node.js `26.15.1`（Active LTS `Lithium`、同梱 `npm 11.21.3`）を `cli/package.json` の `volta.node` にピン留めしています。`engines` は `node >= 26.0.0`、`npm >= 11.10.0` です。
- **サプライチェーン対策（`cli/.npmrc`）**: `min-release-age=7`、`save-exact=true`、`fund=false`、`audit=true` を設定しています。
  - npm `11.21.3` では `npm config get min-release-age` が `7` を返します。`npm config get before` は生の設定値のため `null` になりますが、npm 内部の `flatten()` が `flatOptions.before = new Date(Date.now() - 86400000 * age)` に変換して適用します。
  - 緊急のセキュリティパッチを 7 日待たずに導入する必要がある場合のみ、単発で `npm install --min-release-age=0 <pkg>` を使用します。

| コマンド（`cli/` で実行） | 用途 |
| --- | --- |
| `npm start` | 対話型 CLI（`node src/index.ts`）を起動する |
| `npm run check` | Biome による lint・format・import 整理の検査 |
| `npm run check:fix` | Biome による自動修正・整形 |
| `npm run typecheck` | `tsc --noEmit` による型検査（`types: ["node"]`） |
| `npm test` | `node --test test/*.test.ts` による単体テスト実行 |
| `npm run verify` | `check`・`typecheck`・`test` の一括実行 |

> **Windows 環境での制約**: 検証した Windows 環境では OS の Application Control ポリシーにより `cli/node_modules/@biomejs/cli-win32-x64/biome.exe` の起動がブロックされます。Linux ランナー上の CI（`cli-check` ジョブ）で Biome 検査を担保しています。

## CI（GitHub Actions）

リポジトリには 3 つの GitHub Actions ワークフローがあります。

- [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) — `master` への push / pull request および手動実行（`workflow_dispatch`）で実行します。
  - `java-lint`: `maven:3.9.13-eclipse-temurin-21-noble` コンテナで Enforcer（`validate`）、Spotless、Checkstyle、`javac -Xlint:all -Werror`、SpotBugs を検査。失敗時は Checkstyle / SpotBugs の XML レポートをアップロード。
  - `java-test`: 同コンテナで JUnit 5 単体テストと JaCoCo カバレッジ閾値（行 95% / 分岐 85%）を検査（Spotless / Checkstyle / SpotBugs はスキップ）。サマリーを Job Summary に出力し、Surefire / JaCoCo のレポートを保存。
  - `repo-lint`: `actionlint`（`shellcheck` 自動連携）、Hadolint（`Dockerfile`）、カスタム JS（`*.min.js` 以外）の `node --check`、JSON / XML 設定ファイル（`cli/package.json`・`cli/tsconfig.json`・`cli/biome.json` を含む）の妥当性検証、`scripts/*.ps1` の PowerShell 構文検査、`pom.xml` / `Dockerfile` / `CHANGELOG.md` のバージョン整合検査を実行。
  - `cli-check`: `cli/package.json` の `volta.node` を読み取って Node.js をセットアップし、`cli/` で `npm ci`、Biome `npm run check`、`npm run typecheck`、`npm test`、`node src/index.ts --help` を実行。
  - `docker-smoke`: `java-lint` / `java-test` 成功後に Docker イメージをビルドし、OCI ラベル、`--network none`・入力 `:ro` マウントでの `--version` / `--help` および `src/test/resources/frmSample.frm` の変換・出力検証（`toolVersion` および JSON / XML 妥当性を含む）を実行。
- [`.github/workflows/release.yml`](../.github/workflows/release.yml) — バージョンタグ（`v*`）の push および手動実行（`workflow_dispatch`）で実行します。バージョン整合チェック（タグ・`pom.xml`・`Dockerfile`・`CHANGELOG.md`）、JAR ビルドと SHA-256 チェックサム生成、Docker イメージの OCI ラベルおよびオフライン動作検証、GitHub Release の公開（`CHANGELOG.md` から該当版のリリースノートを自動抽出）を行います。
- [`.github/workflows/public-samples.yml`](../.github/workflows/public-samples.yml) — 外部リポジトリの取得を伴う公開 VB6 サンプル回帰テストのため、手動実行（`workflow_dispatch`）専用に分離しています。`scripts/Get-PublicSamples.ps1`、`PublicSampleTest`、Docker イメージビルド、`scripts/Test-PublicSamples.ps1` を順に実行します。

## バージョン管理とリリース手順

VB6Rosetta 自体のバージョンは [Semantic Versioning 2.0.0](https://semver.org/) に従い、`pom.xml` の `<version>` を単一情報源（Single Source of Truth）として管理します。

- **アプリ内への埋め込み**: Maven のリソースフィルタリングで `vb6rosetta-version.properties` を生成し、同時に JAR マニフェストへ `Implementation-Version` と `Implementation-Revision` を記録します。実行時は `AppVersion` クラスがこれらを読み取り、CLI の `--version` / `-V` や各成果物へ出力します。
- **リビジョン指定ビルド**: ローカルや CI で短縮コミット SHA 等を埋め込む場合は、以下のように指定します（Windows PowerShell 5.1 では `-D...` 引数を引用符で囲みます）。

  ```powershell
  # Maven（Windows PowerShell 5.1）
  mvn --batch-mode -DskipTests "-Dapp.revision=<short-sha>" package

  # Docker
  docker build --load `
    --build-arg APP_VERSION=<version> `
    --build-arg APP_REVISION=<short-sha> `
    --tag vb6rosetta:<version> .
  ```

  ```bash
  # Maven（Bash）
  mvn --batch-mode -DskipTests -Dapp.revision=<short-sha> package

  # Docker（Bash）
  docker build --load \
    --build-arg APP_VERSION=<version> \
    --build-arg APP_REVISION=<short-sha> \
    --tag vb6rosetta:<version> .
  ```

- **出力の決定性**: 生成成果物には `toolVersion`（および HTML の `<meta name="generator">` とフッター）のみを記録し、ビルド時刻などの非決定的な値は含めません。

### リリースチェックリスト

1. `pom.xml` の `<version>` を `X.Y.Z` に更新する。
2. `Dockerfile` の `ARG APP_VERSION` の既定値を `X.Y.Z` に更新する。
3. [CHANGELOG.md](../CHANGELOG.md) に `## [X.Y.Z] - YYYY-MM-DD` セクションを追加し、変更内容を整理する。
4. 変更をコミットして `master` へ push し、CI（`ci.yml`）の成功を確認する。
5. タグ `vX.Y.Z` を作成して push する。

   ```bash
   git tag -a vX.Y.Z -m "Release vX.Y.Z"
   git push origin vX.Y.Z
   ```

6. `.github/workflows/release.yml` が自動実行され、整合チェック・JAR と SHA-256 の生成・Docker 検証・GitHub Release の公開が完了したことを確認する。

## VB6 サンプルの回帰テスト

`mvn test` には、CP932・CRLF で保存した正常フォームと異常フォームのテストが含まれます。SSTab の所属と座標、コントロール配列、日本語の文字、未知の OCX の診断を確認します。公開ソースの再検証では固定コミットを使います。[サンプル一覧](../scripts/public-samples.json)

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

JUnit は代表フォームとプロジェクトを変換し、キャプション、ローカル資産、画面遷移とコード解析結果を照合します。Docker のスクリプトは既定で `.vbp` を持つサンプルをプロジェクト単位（`html-xp,wpf-xaml,logic-md`）で一括生成し、`index.html`、`transitions.md`、`LLM_INDEX.md`、`manifest.json`、`cross_references.*`、`report.json` の全成果物、XAML の XML 妥当性、代表フォームのキャプション・HTML 資産を検証します（`.vbp` のないサンプルは単体フォームとして検証）。`-Id`（対象絞り込み）、`-Targets`（出力種別）、`-IncludeSource`、`-ExportSource`、`-ExportAssets`、`-FormsOnly`（単体フォームのみ検証）を指定できます。入力は許可拡張子のファイルだけを隔離し、読み取り専用マウントと `--network none` で CLI を実行します。出力は `target/public-samples/` に保存されます。[検証結果](./task/2026-12-31-vb6-sample-validation/実施ログ.md)・[修正計画](./task/2026-12-31-vb6-sample-validation/計画.md)

## 使用する依存資産

- ProLeap VB6 Parser の MIT ライセンスの文法をコミット `53e7b5c5754d108225be5a925026d3608c6abe75` に固定し、ANTLR 4.13.2（BSD 3-Clause）で Java の構文解析器を生成します。[ProLeap の取得元](https://github.com/uwol/proleap-vb6-parser/tree/53e7b5c5754d108225be5a925026d3608c6abe75)・[ANTLR](https://www.antlr.org/license.html)・[同梱ライセンス](../src/main/resources/proleap-vb6-parser-LICENSE.txt)
- Java 21 の Eclipse Temurin と Maven 3.9.13 のコンテナを使用します。[Eclipse Temurin イメージ](https://adoptium.net/installation/containers/)・[Maven イメージ](https://hub.docker.com/_/maven)
- JSON の読み書きに Jackson Databind 2.21.4（Apache License 2.0）、自動テストに JUnit Jupiter 5.13.4（EPL 2.0）を使用します。[Jackson Databind](https://central.sonatype.com/artifact/com.fasterxml.jackson.core/jackson-databind/2.21.4)・[JUnit Jupiter](https://central.sonatype.com/artifact/org.junit.jupiter/junit-jupiter/5.13.4)
- HTML の生成に Apache FreeMarker 2.3.35（Apache License 2.0）を使用します。[FreeMarker](https://freemarker.apache.org/freemarkerdownload.html)
- 書式の統一に Spotless 2.46.1 と Google Java Format 1.28.0（いずれも Apache License 2.0）を使用します。[Spotless](https://github.com/diffplug/spotless/blob/main/LICENSE.txt)・[Google Java Format](https://github.com/google/google-java-format/blob/master/LICENSE)
- 静的解析に Maven Checkstyle Plugin 3.6.0 と SpotBugs Maven Plugin 4.9.3.0（いずれも Apache License 2.0）を使用します。解析エンジンは Checkstyle 10.26.1（LGPL 2.1 以降）と SpotBugs 4.9.3（LGPL 2.1）です。[Maven Checkstyle Plugin](https://maven.apache.org/plugins/maven-checkstyle-plugin/)・[Checkstyle](https://checkstyle.org/licenses.html)・[SpotBugs Maven Plugin](https://spotbugs.github.io/spotbugs-maven-plugin/licenses.html)・[SpotBugs](https://github.com/spotbugs/spotbugs/blob/master/LICENSE)
- ビルド環境の検証に Maven Enforcer Plugin 3.6.2（Apache License 2.0）、カバレッジの計測に JaCoCo 0.8.14（EPL 2.0）を使用します。[Maven Enforcer Plugin](https://maven.apache.org/enforcer/maven-enforcer-plugin/)・[JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/license.html)
- Fat JAR の生成に Maven Shade Plugin 3.6.1（Apache License 2.0）を使用します。[Maven Shade Plugin](https://maven.apache.org/plugins/maven-shade-plugin/)
- CI（GitHub Actions）専用で、成果物には同梱しません:
  - `actionlint` 1.7.12（MIT）: [rhysd/actionlint](https://github.com/rhysd/actionlint)（ワークフローと `run:` スクリプトの静的検査）
  - `hadolint/hadolint-action` v3.5.0（MIT、内部で Hadolint GPL-3.0 を利用）: [hadolint/hadolint-action](https://github.com/hadolint/hadolint-action)（`Dockerfile` の静的検査）
- 対話型 CLI（`cli/`）で使用するツール・依存パッケージ（成果物の JAR や Docker イメージには同梱しません）:
  - Volta `2.0.2` / Node.js `26.15.1`（Active LTS `Lithium`、同梱 `npm 11.21.3`）
  - `@clack/prompts` `1.9.0`（MIT、2026-11-09 公開）: 対話型プロンプト UI
  - `@biomejs/biome` `2.6.12`（MIT OR Apache-2.0、2026-12-22 公開）: Lint / Formatter
  - `typescript` `7.1.2`（Apache-2.0、2026-12-17 公開）: 型検査（`tsc --noEmit`）
  - `@types/node` `26.6.12`（MIT、2026-12-10 公開）: Node.js 型定義
- 画面プレビューに XP.css 0.2.6（MIT）を同梱します。フォント定義とソースマップ参照を取り除き、表示にはシステムフォントを使います。[XP.css](https://github.com/botoxparty/XP.css)・[同梱ライセンス](../src/main/resources/assets/xp-css-LICENSE.txt)
- ロジック Markdown と XAML のオフライン閲覧用に以下を同梱します。`file://` で動作するよう UMD / クラシックビルドを使用し、ソースマップ参照は取り除いています。
  - markdown-it 15.3.0（MIT）: [markdown-it](https://github.com/markdown-it/markdown-it)・[同梱ライセンス](../src/main/resources/assets/markdown-it-LICENSE.txt)
  - highlight.js（`@highlightjs/cdn-assets`）11.13.0（BSD-3-Clause、`highlight.min.js` / `languages/vbnet.min.js` / `styles/github.min.css`）: [highlight.js](https://github.com/highlightjs/highlight.js)・[同梱ライセンス](../src/main/resources/assets/highlight-js-LICENSE.txt)
  - Mermaid 11.17.2（MIT、`mermaid.min.js`）: [Mermaid](https://github.com/mermaid-js/mermaid)・[同梱ライセンス](../src/main/resources/assets/mermaid-LICENSE.txt)

全体の設計背景については [構想設計書](../vb6画面-設計書再生成ツール-構想設計書.md) も参照してください。
