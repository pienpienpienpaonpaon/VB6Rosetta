# VB6Rosetta

VB6 の単一フォームを読み取り、画面単位の IR JSON とオフラインで閲覧できる HTML 設計書を生成する CLI です。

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

## Docker で実行する

Docker の Linux コンテナを使用します。初回ビルドでは、ベースイメージと Maven の依存パッケージを取得します。PowerShell でリポジトリルートから付属の合成フォームを変換できます。

```powershell
docker build --load --tag vb6-docgen:phase1 .
$inputPath = (Resolve-Path -LiteralPath 'src/test/resources').Path
$outputPath = (New-Item -ItemType Directory -Force -Path 'target/phase1-demo').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputPath,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputPath,target=/workspace/out" `
  vb6-docgen:phase1 `
  --input /workspace/in/frmSample.frm --output /workspace/out --encoding utf-8
```

出力先の `html/frmSample.html` をブラウザーで開きます。`ir/frmSample.ir.json` に解析結果があり、`assets/` と一緒に出力ディレクトリごと移動できます。入力の既定文字コードは `cp932` です。付属サンプルは編集しやすい UTF-8 で保存し、自動テストでも CP932・CRLF に変換して確認します。

## VB6 サンプルの回帰テスト

`mvn test` には、CP932・CRLF で保存した正常フォームと異常フォームのテストが含まれます。SSTab の所属と座標、コントロール配列、日本語の文字、未知の OCX の診断を確認します。公開ソースの再検証では固定コミットを使います。[サンプル一覧](./scripts/public-samples.json)

公開ソースが必要になったら、PowerShell でリポジトリルートから取得スクリプトを実行します。サンプル一覧の URL と完全なコミット SHA を使い、Git の追跡対象外である `testdata/repos/` に復元します。新規取得では VB6 ソース、`.frx`、ライセンス関連ファイルを展開し、改行と文字コードはコミットに保存されたバイト列のまま保持します。固定コミットで変更のない既存チェックアウトは再利用します。版や内容が異なる場合は、該当ディレクトリを表示して終了します。

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File scripts/Get-PublicSamples.ps1
```

`-Id vbSpec` で 1 件だけ取得できます。既存の内容を保全して別の場所に取得する場合は、`-CorpusRoot testdata/recheck` のように `testdata/` 配下を指定します。

取得したサンプルで回帰テストを実行します。

```powershell
mvn '-Dvb6.samples.root=testdata/repos' '-Dtest=PublicSampleTest' test
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File scripts/Test-PublicSamples.ps1 -Image vb6-docgen:phase1
```

JUnit はサンプルのフォーム名、キャプション、HTML のローカル資産を照合します。Docker のスクリプトは版を確認して許可拡張子のファイルだけを隔離し、読み取り専用の入力と `--network none` で CLI を実行します。現行 CLI が `windows-1252` や GBK を拒否した場合は、その終了結果を表示し、作業用コピーを UTF-8 に変換して再実行します。出力は `target/public-samples/` に保存されます。[検証結果](./doc/task/2026-12-31-vb6-sample-validation/実施ログ.md)・[修正計画](./doc/task/2026-12-31-vb6-sample-validation/計画.md)

## Phase 1 の解析範囲

画面定義から標準コントロール、フレーム、`SSTab`、グリッドの基本情報を抽出します。HTML に画面項目一覧と解析警告を表示し、未対応 OCX と `.frx` 参照は画面上に注記を載せます。単位を確定できない座標の元の値は画面項目一覧で確認できます。印刷時は選択中のレイアウトに加えて、タブ別の詳細を表示します。

今後の対象には、VB6 コード解析、ロジック仕様書、`.vbp` 一括変換、WPF XAML があります。[構想設計書](./vb6画面-設計書再生成ツール-構想設計書.md)

## 使用する依存資産

- Java 21 の Eclipse Temurin と Maven 3.9.13 のコンテナを使用します。[Eclipse Temurin イメージ](https://adoptium.net/installation/containers/)・[Maven イメージ](https://hub.docker.com/_/maven)
- JSON の読み書きに Jackson Databind 2.21.4（Apache License 2.0）、自動テストに JUnit Jupiter 5.13.4（EPL 2.0）を使用します。[Jackson Databind](https://central.sonatype.com/artifact/com.fasterxml.jackson.core/jackson-databind/2.21.4)・[JUnit Jupiter](https://central.sonatype.com/artifact/org.junit.jupiter/junit-jupiter/5.13.4)
- 書式の統一に Spotless 2.46.1 と Google Java Format 1.28.0（いずれも Apache License 2.0）を使用します。[Spotless](https://github.com/diffplug/spotless/blob/main/LICENSE.txt)・[Google Java Format](https://github.com/google/google-java-format/blob/master/LICENSE)
- 静的解析に Maven Checkstyle Plugin 3.6.0 と SpotBugs Maven Plugin 4.9.3.0（いずれも Apache License 2.0）を使用します。解析エンジンは Checkstyle 10.26.1（LGPL 2.1 以降）と SpotBugs 4.9.3（LGPL 2.1）です。[Maven Checkstyle Plugin](https://maven.apache.org/plugins/maven-checkstyle-plugin/)・[Checkstyle](https://checkstyle.org/licenses.html)・[SpotBugs Maven Plugin](https://spotbugs.github.io/spotbugs-maven-plugin/licenses.html)・[SpotBugs](https://github.com/spotbugs/spotbugs/blob/master/LICENSE)
- ビルド環境の検証に Maven Enforcer Plugin 3.6.2（Apache License 2.0）、カバレッジの計測に JaCoCo 0.8.14（EPL 2.0）を使用します。[Maven Enforcer Plugin](https://maven.apache.org/enforcer/maven-enforcer-plugin/)・[JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/license.html)
- 画面プレビューに XP.css 0.2.6（MIT）を同梱します。フォント定義とソースマップ参照を取り除き、表示にはシステムフォントを使います。[XP.css](https://github.com/botoxparty/XP.css)・[同梱ライセンス](./src/main/resources/assets/xp-css-LICENSE.txt)
