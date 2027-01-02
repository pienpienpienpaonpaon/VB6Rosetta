# AI / LLM 移行ガイド

VB6Rosetta の出力を使って、AI エージェントや LLM と一緒に C# / WPF 等への移行を進めるための推奨手順とファイル構成です。

- 実行方法（対話型ツール）: [利用者向けガイド（対話型ツール）](./user-guide.md)
- コマンド直接実行・CLI オプション: [直接 CLI 実行ガイド](./direct-cli-guide.md)
- 出力ファイル全体の見方: [出力成果物ガイド](./outputs-guide.md)

## 1. 実行方法（おすすめ: 対話型ツール）

LLM が元コード・画面構造・設定/DB 契約・バイナリ資産まで一式参照できるよう、`--include-source` / `--export-source` / `--export-assets` を含めたフル出力で実行します。

### 対話型ツールで実行する（推奨）

リポジトリの `cli/` フォルダで `npm start` を起動し、プリセットで既定の **「標準変換（フル出力・おすすめ）」** を選ぶと、必要なオプションがすべて自動で有効になります（初回のみ `npm ci` が必要です。詳細は [利用者向けガイド（対話型ツール）](./user-guide.md)）。

```bash
cd cli
npm ci
npm start
```

### 直接 CLI で実行する場合（自動化・スクリプト向け）

Docker コマンドやビルド済み JAR から直接実行する場合は以下のコマンドを使えます（全オプションは [直接 CLI 実行ガイド](./direct-cli-guide.md) を参照）。

#### Docker 実行

```powershell
# Windows PowerShell
$inputDir = (Resolve-Path -LiteralPath '<path-to-vb6-src>').Path
$outputDir = (New-Item -ItemType Directory -Force -Path '.\vb6-migration-pack').FullName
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

```bash
# macOS / Linux (Bash)
INPUT_DIR="$(cd '<path-to-vb6-src>' && pwd)"
OUTPUT_DIR="$(mkdir -p ./vb6-migration-pack && cd ./vb6-migration-pack && pwd)"
docker run --rm --network none \
  --mount "type=bind,source=${INPUT_DIR},target=/workspace/in,readonly" \
  --mount "type=bind,source=${OUTPUT_DIR},target=/workspace/out" \
  vb6rosetta:latest \
  --input /workspace/in/Project1.vbp \
  --output /workspace/out \
  --targets html-xp,wpf-xaml,logic-md \
  --include-source \
  --export-source \
  --export-assets
```

#### 補足: ビルド済み JAR で実行する場合

Java 21 環境で Docker を使わずに実行する場合は、以下の形式で同じ成果物を生成できます。

```powershell
java -jar target/vb6rosetta.jar `
  --input "<path-to-vb6-src>\Project1.vbp" `
  --output ".\vb6-migration-pack" `
  --targets html-xp,wpf-xaml,logic-md `
  --include-source `
  --export-source `
  --export-assets
```

## 2. 移行支援ファイルの役割

| ファイル | 出力条件 | 主な内容 |
| --- | --- | --- |
| `LLM_INDEX.md` | プロジェクト変換時 | プロジェクト全体の集計、主要ドキュメントへのリンク、推奨移植順、`.vbp` の `Reference=` / `Object=` 置換候補テーブル。最初に渡す入口ドキュメント。 |
| `manifest.json` | 常に出力（スキーマ `1.0`） | 機械可読マニフェスト。`recommendedMigrationOrder`、`files[].artifacts`、`transitions`、`mdiRelationships`、`externalDependencies`、`projectDependencies`、`crossReferences`、`migrationArtifacts` を保持。 |
| `cross_references.json` / `.md` | プロジェクト変換時 | 画面間のデータ受け渡し契約、共有グローバル変数、共通プロシージャの呼び出し元一覧。 |
| `migration/<stem>.ui.json` | 画面単位（`.frm` / `.ctl`） | 元コントロールと生成 XAML の対応、イベント、グリッド定義、UI 状態変更、ソース根拠に基づく操作シナリオ候補。 |
| `migration/runtime_contract.json` | 常に出力 | INI のセクション・キー、DB の SQL・パラメーター・トランザクション、HTTP 呼び出しなどの静的解析結果。 |
| `migration/<stem>.resources.json` | FRX / CTX 参照がある画面 | 参照元コントロール・プロパティ・オフセット・解決状況・抽出結果。`--export-assets` 時は同梱/抽出先ファイルへのリンクを含む。 |
| `migration/resources/<stem>/` | `--export-assets` 指定時 | 入力ディレクトリ内の `.frx` / `.ctx` 同梱ファイル、および 32 MiB 以下の対応 StdPicture 画像（JPEG / PNG / GIF / BMP）の個別抽出ファイル。 |
| `source/<stem>.<元拡張子>` | `--export-source` 指定時 | UTF-8・LF に正規化された元ソース。プロジェクト入力時は元バイト列の `.vbp` も `source/project/<project>.vbp` に出力。 |

※ プロジェクトの依存参照（`Reference=` / `Object=`）や `report.json` の警告・フォールバック件数も併せて確認すると、移植リスクの把握が容易になります。

## 3. AI / LLM を使った推奨移行ステップ

一度に全ファイルをコンテキストへ詰め込むのではなく、`manifest.json` と `LLM_INDEX.md` を起点に段階的に渡すと精度が安定します。

### Step 1: 全体構成と移行順序の把握

- **渡すファイル**: `LLM_INDEX.md`、`manifest.json`、`transitions.md`（必要に応じて `report.json`）
- **依頼例**: プロジェクトの役割分担、起動起点、外部ライブラリ置換候補（`projectDependencies`）、推奨移植順（`recommendedMigrationOrder`）、解析エラーや `regex-fallback` のある注意ファイルを確認して移行計画を作成する。

### Step 2: 共通モジュール・クラス（基盤層）の移植

- **渡すファイル**: 対象の `logic/<stem>_logic.md`、`source/<stem>.bas` または `.cls`、`cross_references.json`
- **依頼例**: 共有変数や共通プロシージャの呼び出し元を壊さないよう、C# のサービス／ユーティリティ／状態管理クラスへ変換する。

### Step 3: 画面単位の移植（推奨順）

1 画面（または関連する小グループ）ごとに以下を渡します。

- **渡すファイル**:
  - `xaml/<stem>.xaml`（レイアウト叩き台）
  - `xaml/xaml_migration_report.md`（対象画面の課題・TODO）
  - `migration/<stem>.ui.json`（コントロール対応・状態変更・操作シナリオ候補）
  - `migration/<stem>.resources.json`（画像・FRX 資産対応）
  - `logic/<stem>_logic.md`（イベント・処理・移植リスク・元コード）
  - 必要に応じて `cross_references.json`（前後の画面とのデータ受け渡し）
- **依頼例**: WPF の View（XAML）と ViewModel / コードビハインドを実装し、`<!-- TODO: ... -->`（グリッドや未対応 OCX、FRX 画像など）を方針に沿って解消する。

### Step 4: 外部連携・設定・動作確認

- **渡すファイル**: `migration/runtime_contract.json`、`migration/<stem>.ui.json` の操作シナリオ候補
- **依頼例**: DB 接続・トランザクション・SQL パラメーター・INI 設定読み込み・HTTP 呼び出しの実装漏れを確認し、手動／自動テスト項目を作成する。

## 4. 人間が別途補完すべき確認事項

静的解析と AI 変換だけでは確定できない情報は、必ず担当者側で確認・補完してください。

- **データベース**: テーブル定義・インデックス・制約・ビュー・ストアドプロシージャ本体・実際のテストデータ。
- **運用環境の設定値**: 本番／検証環境の INI ファイル、レジストリ値、環境変数、接続文字列、認証情報。
- **未対応 OCX / 外部 DLL**: サードパーティ製コントロールや Win32 API の正確な挙動、代替ライブラリの選定。
- **自動抽出できなかった資源**: 欠落した `.frx` / `.ctx`、32 MiB を超える画像、非 StdPicture 形式のバイナリデータ。
- **操作シナリオ候補**: `migration/*.ui.json` の操作候補はソースコード上の根拠から構成した確認項目です。実際の業務ルール・権限・例外処理は運用仕様と照合してください。
