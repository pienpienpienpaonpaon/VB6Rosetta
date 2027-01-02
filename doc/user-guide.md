# 利用者向け実行ガイド

VB6Rosetta を使って VB6 プロジェクトや単体フォームを解析・変換する手順、CLI オプション、終了コード、よくある質問をまとめています。

- 出力されたファイルの読み方: [出力成果物ガイド](./outputs-guide.md)
- AI / LLM 移行での活用方法: [AI / LLM 移行ガイド](./llm-migration-guide.md)
- 開発・CI・ライセンス詳細: [開発者向けガイド](./development.md)

## 1. 動作要件と安全設計

| 実行方式 | 必要な環境 | 特徴 |
| --- | --- | --- |
| **Docker 実行（推奨）** | Docker Desktop または Docker Engine（Linux コンテナ） | 初回イメージビルド時のみネットワークを使用。変換時は `--network none` と入力の読み取り専用（`:ro` / `readonly`）マウントで完全に隔離・オフライン実行できます。 |
| **JAR 直接実行（補足）** | Java 21（JRE 21 以上） | 配布またはビルド済みの `vb6rosetta.jar` を `java -jar` で直接実行できます。Docker が利用できない環境向けです。 |

> **安全上の注意**: VB6Rosetta は入力された VB6 ソースを書き換えず、解析結果を外部へ送信しません。ただし、JAR 直接実行では OS / コンテナレベルでのネットワーク遮断や読み取り専用強制が働かないため、機密性の高い業務ソースを扱う場合は Docker 実行を推奨します。

## 2. 導入手順

### 2.1 Docker イメージをビルドする（推奨）

リポジトリルートで Docker イメージをビルドします（初回のみベースイメージと Maven 依存パッケージの取得が必要です）。

```powershell
# Windows PowerShell
docker build --load --tag vb6rosetta:latest .
docker run --rm --network none vb6rosetta:latest --version
docker run --rm --network none vb6rosetta:latest --help
```

```bash
# macOS / Linux (Bash)
docker build --load --tag vb6rosetta:latest .
docker run --rm --network none vb6rosetta:latest --version
docker run --rm --network none vb6rosetta:latest --help
```

バージョン情報とヘルプ（`Usage: vb6rosetta ...`）が表示され、いずれも終了コード `0` で終了すれば準備完了です。

### 2.2 補足: ビルド済み JAR を直接実行する

Java 21 が導入されている環境では、ビルド済み Fat JAR（`vb6rosetta.jar`）を使って Docker なしで実行できます。

1. **JAR を用意する**: 配布された `vb6rosetta.jar` を配置するか、リポジトリルートで Maven により生成します（生成先: `target/vb6rosetta.jar`）。

   ```powershell
   # ビルド（JDK 21 と Maven 3.9.13 以上が必要）
   mvn --batch-mode -DskipTests package
   ```

2. **動作確認**:

   ```powershell
   java -jar target/vb6rosetta.jar --version
   java -jar target/vb6rosetta.jar --help
   ```

3. **変換実行の例**:

   ```powershell
   # Windows PowerShell
   java -jar target/vb6rosetta.jar `
     --input "<path-to-vb6-src>\Project1.vbp" `
     --output ".\output"

   # macOS / Linux (Bash)
   java -jar target/vb6rosetta.jar \
     --input "<path-to-vb6-src>/Project1.vbp" \
     --output "./output"
   ```

以降のコマンド例は Docker 実行を基準に示していますが、`docker run ... vb6rosetta:latest` の部分を `java -jar target/vb6rosetta.jar` に置き換え、`--input` / `--output` にホスト側のパスを直接指定すれば同じオプションで実行できます。

### 2.3 対話型 CLI で実行する（おすすめ）

Docker の `--mount` や CLI オプションを覚えていなくても、質問に答えるだけで安全に VB6Rosetta Docker コンテナを実行できる対話型 CLI（`cli/`）を用意しています。

- **動作要件**: Docker（Linux コンテナ）および Node.js `26.15.1`（Volta 管理を推奨、`npm >= 11.10.0`）
- **起動手順**（リポジトリルートから）:

  ```bash
  cd cli
  npm ci
  npm start
  ```

- **CLI オプション**:

  | オプション | 説明 |
  | --- | --- |
  | `--image <name>` | 使用する Docker イメージ名（既定: `vb6rosetta:latest`） |
  | `--help`, `-h` | ヘルプを表示して終了（終了コード `0`） |

- **プリセット**（既定の初期値は先頭の `標準変換（フル出力・おすすめ）`）:

  | プリセット | `--mode` | `--targets` | 追加フラグ |
  | --- | --- | --- | --- |
  | 標準変換（フル出力・おすすめ） | `hybrid` | `html-xp,wpf-xaml,logic-md` | `--include-source` / `--export-source` / `--export-assets` すべて有効 |
  | 標準変換（軽量） | `hybrid` | `html-xp,wpf-xaml,logic-md` | なし |
  | 高速棚卸し | `regex` | `html-xp` | なし |
  | 厳密 AST チェック | `strict` | `html-xp,wpf-xaml,logic-md` | なし |
  | カスタム設定 | 個別選択 | 個別選択（1 つ以上必須） | 個別選択 |

- **主な安全設計**:
  - Docker 専用フロントエンドとして、コンテナ起動時に必ず `--rm`、`--network none`、入力ディレクトリの `readonly` バインドマウントを付与します。
  - 実行前に入力・出力先・イメージ・オプションおよび実際の `docker run` コマンドを表示し、確認後に起動します。
  - `cli/.npmrc` に `min-release-age=7` と `save-exact=true` を設定しており、`npm ci` / `npm install` 時に公開から 7 日未満の新規バージョン取得を抑止してサプライチェーンリスクを低減しています。

## 3. 入力ファイルの準備と制約

### 指定できる入力ファイル

`--input` に指定できる拡張子は以下の 3 種類です（大文字・小文字は区別しません）。

| 拡張子 | 用途 | 既定の `--targets` |
| --- | --- | --- |
| `.vbp` | VB6 プロジェクト一括変換（推奨） | `html-xp,wpf-xaml,logic-md` |
| `.frm` | フォーム単体の変換 | `html-xp` |
| `.ctl` | ユーザーコントロール単体の変換 | `html-xp` |

### `.vbp` プロジェクト変換時の配置ルール

- 入力ディレクトリに `.vbp` ファイルと、そこから相対パスで参照される `.frm` / `.ctl` / `.bas` / `.cls` および画面定義が参照する `.frx` / `.ctx` を揃えてください。
- プロジェクトの基準ディレクトリ外（親ディレクトリ `..` や絶対パス、ドライブ指定など）を指す参照は、安全上の理由によりエラーとして記録されます。その場合でも、読み込みに成功した他ファイルの生成は継続します。
- `--export-assets` 指定時の `.frx` / `.ctx` 参照も同じ制約に従い、基準ディレクトリ内への相対参照のみを対象とします。

## 4. 目的別コマンド例

Windows PowerShell では、Docker のマウントに絶対パスが必要です。`$inputDir` と `$outputDir`（Bash では `INPUT_DIR` と `OUTPUT_DIR`）にそれぞれ対象フォルダを指定してください。

### ① VB6 プロジェクトを一括変換する（標準）

HTML 設計書・WPF XAML・ロジック Markdown の 3 種類をまとめて生成します。

```powershell
# Windows PowerShell
$inputDir = (Resolve-Path -LiteralPath '<path-to-vb6-src>').Path
$outputDir = (New-Item -ItemType Directory -Force -Path '.\vb6-output').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/Project1.vbp `
  --output /workspace/out
```

```bash
# macOS / Linux (Bash)
INPUT_DIR="$(cd '<path-to-vb6-src>' && pwd)"
OUTPUT_DIR="$(mkdir -p ./vb6-output && cd ./vb6-output && pwd)"
docker run --rm --network none \
  --mount "type=bind,source=${INPUT_DIR},target=/workspace/in,readonly" \
  --mount "type=bind,source=${OUTPUT_DIR},target=/workspace/out" \
  vb6rosetta:latest \
  --input /workspace/in/Project1.vbp \
  --output /workspace/out
```

完了後、出力フォルダの `index.html` をブラウザーで開きます。

### ② 付属のサンプルフォームで試す

リポジトリ同梱の `src/test/resources/frmSample.frm`（UTF-8）を使って動作を確認できます。

```powershell
# Windows PowerShell（リポジトリルートで実行）
$inputDir = (Resolve-Path -LiteralPath 'src/test/resources').Path
$outputDir = (New-Item -ItemType Directory -Force -Path 'target/vb6rosetta-demo').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/frmSample.frm `
  --output /workspace/out `
  --encoding utf-8
```

```bash
# macOS / Linux (Bash)（リポジトリルートで実行）
INPUT_DIR="$PWD/src/test/resources"
OUTPUT_DIR="$(mkdir -p target/vb6rosetta-demo && cd target/vb6rosetta-demo && pwd)"
docker run --rm --network none \
  --mount "type=bind,source=${INPUT_DIR},target=/workspace/in,readonly" \
  --mount "type=bind,source=${OUTPUT_DIR},target=/workspace/out" \
  vb6rosetta:latest \
  --input /workspace/in/frmSample.frm \
  --output /workspace/out \
  --encoding utf-8
```

完了後、`target/vb6rosetta-demo/html/frmSample.html` をブラウザーで開きます。

### ③ 単体フォームの設計書・ロジック・XAML を出力する

単体 `.frm` / `.ctl` の既定 `--targets` は `html-xp` のみです。XAML やロジック仕様書も出したい場合は `--targets` を明示します。

```powershell
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/frmOrderList.frm `
  --output /workspace/out `
  --targets html-xp,wpf-xaml,logic-md
```

### ④ 大規模プロジェクトを高速に棚卸しする（`--mode regex`）

AST パーサーを使わず正規表現のみで抽出するため、数百画面規模の初回棚卸しや画面レイアウト確認に適しています。

```powershell
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/Project1.vbp `
  --output /workspace/out `
  --mode regex `
  --targets html-xp
```

### ⑤ 構文エラー箇所を厳密に確認する（`--mode strict`）

正規表現による補完を行わず、AST 解析の診断をそのまま記録します。構文エラーや未対応記法の洗い出しに使います。

```powershell
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/Project1.vbp `
  --output /workspace/out `
  --mode strict
```

### ⑥ AI / LLM 移植向けにフル出力する

元コード抜粋・UTF-8 正規化済みソース・FRX/CTX 資産もまとめて出力します。活用手順の詳細は [AI / LLM 移行ガイド](./llm-migration-guide.md) を参照してください。

```powershell
docker run --rm --network none `
  --mount "type=bind,source=$inputDir,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputDir,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/Project1.vbp `
  --output /workspace/out `
  --targets html-xp,wpf-xaml,logic-md `
  --include-source `
  --export-source `
  --export-assets
```

### ⑦ 英語・中国語・UTF-8 のソースを変換する

既定の文字コードは `cp932`（日本語 Shift_JIS / `windows-31j`）です。必要に応じて `--encoding` を指定します。

```powershell
# 例: UTF-8 のソース（他にも windows-1252, gbk を指定可能）
--encoding utf-8
```

## 5. CLI オプション一覧

各オプションは重複指定できません。

| オプション | 必須 | 指定値・既定値 | 説明 |
| --- | :---: | --- | --- |
| `--input` | 必須 | `<file.frm\|control.ctl\|project.vbp>` | 解析対象のプロジェクトまたは単体画面ファイル。 |
| `--output` | 必須 | `<directory>` | 成果物の出力先ディレクトリ。存在しない場合は自動作成されます。 |
| `--encoding` | 任意 | `cp932`（既定）/ `utf-8` / `windows-1252` / `gbk` | 入力ファイルの文字コード。`cp932` は内部で `windows-31j` として読み込みます。 |
| `--mode` | 任意 | `hybrid`（既定）/ `strict` / `regex` | コード部の解析モード（画面定義は全モードで専用パーサーを使用）。下表参照。 |
| `--targets` | 任意 | `html-xp`, `wpf-xaml`, `logic-md` のカンマ区切り | 出力種別。既定値は `.vbp` が 3 種類すべて、`.frm` / `.ctl` が `html-xp`。 |
| `--include-source` | 任意 | フラグ | ロジック Markdown にモジュールヘッダー・宣言部（プロシージャを含まない `.cls`/`.bas` を含む）と各プロシージャの元コードを掲載します。既定は元ファイルの行番号参照のみ。 |
| `--export-source` | 任意 | フラグ | 入力ソースを UTF-8・LF に正規化して `source/<stem><元拡張子>` へ出力します。プロジェクト入力時は元バイト列の `.vbp` も `source/project/<ファイル名>` へ出力し、`manifest.json` と `LLM_INDEX.md` に記録します。 |
| `--export-assets` | 任意 | フラグ | 画面定義が参照する入力ディレクトリ内の `.frx` / `.ctx` を `migration/resources/<stem>/` に同梱し、32 MiB 以下の対応 StdPicture 画像（JPEG / PNG / GIF / BMP）を個別に抽出します。 |
| `--version` / `-V` | 任意 | 単独指定 | VB6Rosetta のバージョン（ビルド時に埋め込まれた場合はリビジョン付き）を表示し、終了コード `0` で終了します。 |
| `--help` | 任意 | 単独指定 | 使用方法を表示し、終了コード `0` で終了します。 |

### 解析モード（`--mode`）の違い

| モード | 動作 | 推奨シーン |
| --- | --- | --- |
| `hybrid`（既定） | コード部を AST（`proleap-vb6-parser`）で解析し、構文エラーが発生したファイルのみ正規表現で自動補完します（補完箇所には `regex-fallback` として識別情報を記録）。 | 通常の設計書生成・移植作業全般。 |
| `strict` | AST のみで解析し、構文エラー発生時も正規表現補完を行いません。 | 構文エラー箇所の洗い出しや厳密な依存関係調査。 |
| `regex` | AST を起動せず、正規表現のみで高速に抽出します。 | 大規模プロジェクトの初回棚卸しやレイアウト確認。 |

## 6. 終了コード

| コード | 意味 | 確認先 |
| :---: | --- | --- |
| `0` | すべての対象ファイルを正常に処理しました（`hybrid` で正規表現フォールバックのみ発生した場合も `0`）。 | 出力ディレクトリの `index.html` または `html/<stem>.html`、`report.json` |
| `1` | 一部またはすべての読み込み・解析に失敗しました。プロジェクト変換では、成功したファイルの成果物は出力されています。 | 標準エラー出力、および `report.json` の `files[].status` / `diagnostics` |
| `2` | CLI オプションの指定エラーです（不明なオプション、値不足、重複、未対応拡張子など）。 | 標準エラー出力のエラーメッセージと使用方法 |

## 7. よくある質問・トラブルシューティング

### 日本語などのラベルやコメントが文字化けする

既定の `--encoding` は `cp932` です。元ファイルが UTF-8、欧文（Windows-1252）、簡体字中国語（GBK）で保存されている場合は、適切な `--encoding` を指定して再実行してください。

### 終了コード `1` が返った

プロジェクト変換では、一部の参照ファイルが読めない・壊れている場合でも、処理できた画面の生成は最後まで続きます。`report.json` を開き、`status` が `"error"` になっているファイルと `diagnostics` の内容を確認してください。

なお、`--mode strict` で AST 構文エラーが発生した場合も該当ファイルは `"error"` となり、終了コード `1` を返します。構文エラーがあっても全体を出したい場合は既定の `--mode hybrid` を使用してください。

### 「プロジェクトディレクトリ外を指す参照」というエラーが出る

`.vbp` 内の相対パスに `..` が含まれ、`.vbp` が置かれたディレクトリより上の階層を参照している場合や、絶対パスが記載されている場合に安全上の理由でエラーになります。

- 対処: 参照先ファイルを含む上位フォルダを入力ディレクトリとし、相対パスで収まる配置に揃えるか、必要なファイルをコピーした作業用入力ディレクトリを作ってマウントしてください。

### 出力された HTML を他の人へ共有・移動したい

出力ディレクトリごと（`assets/` や `html/`、`logic/`、`xaml/` などのサブフォルダ構成を保ったまま）コピーまたは ZIP 圧縮して渡してください。外部 CDN へのアクセスは不要で、ローカルの `file://` URL でそのまま閲覧できます。

### Docker でマウントエラーが出る

- `--mount "type=bind,source=...,target=..."` の `source` には **絶対パス** を指定してください（PowerShell では `(Resolve-Path -LiteralPath '...').Path`、Bash では `pwd` を使えます）。
- 出力ディレクトリは事前に作成しておくと確実です。
- PowerShell の行継続記号はバッククォート（`` ` ``）、Bash はバックスラッシュ（`\`）です。コピー＆ペースト時に末尾の空白が入らないよう注意してください。
