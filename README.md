# VB6Rosetta

VB6 の単一フォームを読み取り、画面単位の IR JSON とオフラインで閲覧できる HTML 設計書を生成する CLI です。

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
- 画面プレビューに XP.css 0.2.6（MIT）を同梱します。フォント定義とソースマップ参照を取り除き、表示にはシステムフォントを使います。[XP.css](https://github.com/botoxparty/XP.css)・[同梱ライセンス](./src/main/resources/assets/xp-css-LICENSE.txt)
