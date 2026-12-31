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
docker run --rm `
  --mount "type=bind,source=$projectRoot,target=/workspace" `
  --mount "type=volume,source=vb6rosetta-maven-cache,target=/root/.m2" `
  --workdir /workspace maven:3.9.13-eclipse-temurin-21-noble `
  mvn --batch-mode --no-transfer-progress spotless:apply
```

同じ Docker コマンドの最後を `mvn --batch-mode --no-transfer-progress clean verify` にすると、レポートがホスト側の `target/` に出力されます。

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
