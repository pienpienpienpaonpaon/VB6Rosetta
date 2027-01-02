# VB6Rosetta

VB6 のプロジェクト（`.vbp`）や単体フォーム（`.frm` / `.ctl`）を読み取り、**オフライン HTML 設計書**、**WPF XAML の叩き台**、**ロジック仕様書（Markdown / HTML）**、**AI / LLM 移行支援データ**を生成する CLI ツールです。

## 主な特徴

- **3 種類の設計・移行成果物を一括生成** — 画面レイアウトを再現した HTML 設計書（`XP.css` ベース）、WPF `Canvas` ベースの XAML 叩き台、イベント・画面遷移・DB/I/O・移植リスクをまとめたロジック仕様書を中間表現（IR JSON）経由で出力します。
- **完全ローカル・オフラインで安全に解析** — Docker では `--network none` と入力の読み取り専用（`readonly`）マウントで実行できます。生成された HTML は外部 CDN を参照せず、出力ディレクトリごと持ち運んで `file://` で閲覧できます。
- **止まりにくいハイブリッド解析** — 既定の `hybrid` モードでは `proleap-vb6-parser`（AST）で解析し、構文エラーが発生したファイルのみ正規表現へフォールバックして処理を継続します。

## クイックスタート（Docker）

Docker（Linux コンテナ）を使用します。初回ビルドのみネットワーク接続が必要ですが、変換実行は完全オフラインで行えます。

### 対話型 CLI で実行する（おすすめ）

Docker のマウントやオプションを暗記せずに質問へ答えるだけで実行できる TypeScript 製 CLI（`cli/`）を同梱しています（動作要件: Docker + Node.js 26 / Volta）。

```bash
cd cli
npm ci
npm start
```

Docker イメージの自動ビルド、同梱サンプルの試行、既定のフル出力プリセット、`--network none` + 入力 `readonly` マウントでの安全な実行、終了後のブラウザー起動確認まで対話で完了します。オプションやプリセットの詳細は [利用者向け実行ガイド](./doc/user-guide.md#23-対話型-cli-で実行するおすすめ) を参照してください。

### 1. イメージをビルドする

```powershell
# Windows PowerShell
docker build --load --tag vb6rosetta:latest .
```

```bash
# macOS / Linux (Bash)
docker build --load --tag vb6rosetta:latest .
```

### 2. 付属のサンプルフォームで試す

リポジトリ同梱の `src/test/resources/frmSample.frm`（UTF-8）を変換します。

```powershell
# Windows PowerShell（リポジトリルートで実行）
$inputPath = (Resolve-Path -LiteralPath 'src/test/resources').Path
$outputPath = (New-Item -ItemType Directory -Force -Path 'target/vb6rosetta-demo').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputPath,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputPath,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/frmSample.frm --output /workspace/out --encoding utf-8
```

```bash
# macOS / Linux (Bash)（リポジトリルートで実行）
INPUT_PATH="$PWD/src/test/resources"
OUTPUT_PATH="$(mkdir -p target/vb6rosetta-demo && cd target/vb6rosetta-demo && pwd)"
docker run --rm --network none \
  --mount "type=bind,source=${INPUT_PATH},target=/workspace/in,readonly" \
  --mount "type=bind,source=${OUTPUT_PATH},target=/workspace/out" \
  vb6rosetta:latest \
  --input /workspace/in/frmSample.frm --output /workspace/out --encoding utf-8
```

完了後、`target/vb6rosetta-demo/html/frmSample.html` をブラウザーで開きます。

### 3. 自分の VB6 プロジェクト（`.vbp`）を変換する

`--input` に `.vbp` を指定すると、HTML 設計書・WPF XAML・ロジック仕様書をまとめて生成します（既定の文字コードは `cp932`）。

```powershell
# Windows PowerShell
$inputPath = (Resolve-Path -LiteralPath '<path-to-vb6-src>').Path
$outputPath = (New-Item -ItemType Directory -Force -Path '.\vb6-output').FullName
docker run --rm --network none `
  --mount "type=bind,source=$inputPath,target=/workspace/in,readonly" `
  --mount "type=bind,source=$outputPath,target=/workspace/out" `
  vb6rosetta:latest `
  --input /workspace/in/Project1.vbp --output /workspace/out
```

完了後、`vb6-output/index.html` をブラウザーで開きます。

### 補足: ビルド済み JAR を直接実行する

Java 21 がインストールされている環境では、ビルド済みの `vb6rosetta.jar` を使って Docker なしでも実行できます（生成手順は [利用者向け実行ガイド](./doc/user-guide.md#22-補足-ビルド済み-jar-を直接実行する) を参照）。

```powershell
java -jar target/vb6rosetta.jar `
  --input "<path-to-vb6-src>\Project1.vbp" --output ".\vb6-output"
```

> 機密性の高い業務ソースを扱う場合は、ネットワーク遮断と読み取り専用マウントを強制できる Docker 実行を推奨します。

## まず開く出力ファイル

| 目的 | ファイル |
| --- | --- |
| 画面一覧・画面遷移図・全体サマリー | `index.html`（プロジェクト変換時） |
| 個別画面のレイアウト・項目一覧 | `html/<stem>.html` |
| ロジック仕様書 | `logic/<stem>_logic.html` / `logic/<stem>_logic.md` |
| WPF XAML 叩き台・移植課題 | `xaml/<stem>.xaml.html` / `xaml/xaml_migration_report.html` |
| 解析結果・エラー・フォールバック件数 | `report.json` |
| AI / LLM への移行インプット | `LLM_INDEX.md` / `manifest.json` |

## ドキュメント

- [利用者向け実行ガイド](./doc/user-guide.md) — 動作要件、Docker / JAR 実行手順、目的別コマンド例、CLI オプション一覧、終了コード、FAQ
- [出力成果物ガイド](./doc/outputs-guide.md) — 出力ディレクトリ構成、HTML ビューア / 画面遷移図の操作、WPF XAML・ロジック仕様書・制約の見方
- [AI / LLM 移行ガイド](./doc/llm-migration-guide.md) — `--include-source` / `--export-source` / `--export-assets` を使った移行支援データと推奨手順
- [開発者向けガイド](./doc/development.md) — Java / Maven 開発、GitHub Actions CI、公開 VB6 サンプル回帰テスト、全依存資産・ライセンス一覧
- [変更履歴](./CHANGELOG.md) — バージョンごとの変更点（Keep a Changelog / SemVer 準拠）
- [構想設計書](./vb6画面-設計書再生成ツール-構想設計書.md) — ツール全体の設計方針とアーキテクチャ

## ライセンス・同梱資産

解析エンジンには ProLeap VB6 Parser の文法（MIT）と ANTLR 4.13.2（BSD-3-Clause）を使用し、生成 HTML のオフライン閲覧用として XP.css 0.2.6（MIT）、markdown-it 15.3.0（MIT）、highlight.js 11.13.0（BSD-3-Clause）、Mermaid 11.17.2（MIT）を同梱しています。全依存パッケージおよびライセンス一覧は [開発者向けガイド](./doc/development.md#使用する依存資産) を参照してください。
