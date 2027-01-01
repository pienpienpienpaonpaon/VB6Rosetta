# 出力成果物ガイド

VB6Rosetta が出力するディレクトリ構成、HTML 設計書・画面遷移図の操作方法、WPF XAML・ロジック仕様書・機械可読ファイルの見方と制約をまとめています。

- 実行方法・CLI オプション: [利用者向け実行ガイド](./user-guide.md)
- AI / LLM での活用手順: [AI / LLM 移行ガイド](./llm-migration-guide.md)

## 1. まず開くファイル（目的別早見表）

| やりたいこと | 最初に開くファイル | 備考 |
| --- | --- | --- |
| プロジェクト全体を見渡したい | `index.html` | プロジェクト変換時（`html-xp`） |
| 画面遷移・MDI 関係図を見たい | `index.html#diagram` / `transitions.md` | プロジェクト変換時 |
| 個別画面のレイアウト・項目一覧を見たい | `html/<stem>.html` | `html-xp` 指定時 |
| ロジック仕様書をブラウザーで読みたい | `logic/<stem>_logic.html` | `html-xp` + `logic-md` 指定時（Markdown 本体は `logic/<stem>_logic.md`） |
| WPF XAML 叩き台と TODO を確認したい | `xaml/<stem>.xaml.html` / `xaml/xaml_migration_report.html` | `html-xp` + `wpf-xaml` 指定時（元ファイルは `.xaml` / `.md`） |
| 画面間のデータ受け渡し・共有変数を確認したい | `cross_references.md` / `cross_references.json` | プロジェクト変換時 |
| 解析結果・エラー・フォールバック件数を確認したい | `report.json` | 常に出力 |
| AI / LLM に渡して移植を進めたい | `LLM_INDEX.md` / `manifest.json` | `LLM_INDEX.md` はプロジェクト変換時 |

※ `<stem>` は入力ファイル名から拡張子を除いた識別名です（同名ファイルがある場合は衝突しない名前が自動割り当てされます）。

## 2. 出力ディレクトリ構成

プロジェクト（`.vbp`）を既定設定（`--targets html-xp,wpf-xaml,logic-md`）で変換したときの構成です。

```text
<output>/
├── index.html                        # 全画面一覧・解析サマリー・画面遷移図
├── report.json                       # 解析結果・AST 成功率・フォールバック件数・エラー一覧
├── manifest.json                     # 機械可読マニフェスト（推奨移植順・成果物リンク等）
├── LLM_INDEX.md                      # AI / LLM・人間向けの全体移植ガイド
├── transitions.md                    # 画面遷移・MDI 関係図（Mermaid）と遷移一覧表
├── cross_references.json             # 画面間データ受け渡し・共有変数・共通プロシージャ参照
├── cross_references.md               # 上記の人間向け Markdown レポート
├── assets/                           # オフライン閲覧用の CSS / JS / 同梱ライセンス
├── ir/
│   └── <stem>.ir.json                # 画面またはモジュール単位の中間表現（IR JSON）
├── html/
│   └── <stem>.html                   # XP.css ベースの画面設計書（フォーム / ユーザーコントロール）
├── logic/
│   ├── <stem>_logic.md               # ロジック仕様書（Markdown）
│   └── <stem>_logic.html             # 同オフライン HTML ビューア（html-xp 併用時）
├── xaml/
│   ├── <stem>.xaml                   # WPF Canvas ベースの XAML 叩き台
│   ├── <stem>.xaml.html              # 同オフライン HTML ビューア（html-xp 併用時）
│   ├── xaml_migration_report.md      # 未対応 OCX・TODO 等の WPF 移植課題一覧
│   └── xaml_migration_report.html    # 同オフライン HTML ビューア（html-xp 併用時）
├── migration/
│   ├── runtime_contract.json         # INI / DB SQL / HTTP 等の静的解析
│   ├── <stem>.ui.json                # 元コントロールと XAML 対応・UI 状態変更・操作候補
│   ├── <stem>.resources.json         # FRX/CTX 参照・抽出結果（参照がある場合のみ）
│   └── resources/<stem>/             # 同梱 FRX/CTX・抽出画像（--export-assets 指定時）
└── source/                           # UTF-8・LF 正規化済みソース（--export-source 指定時）
    ├── <stem>.<元拡張子>
    └── project/<project>.vbp         # プロジェクト入力時の元 .vbp（元バイト列のまま）
```

### 単体入力（`.frm` / `.ctl`）との違い

単体ファイルを指定した場合、プロジェクト単位のファイル（`index.html`、`transitions.md`、`LLM_INDEX.md`、`cross_references.*`、`source/project/`）は出力されません。また、`--targets` の既定値は `html-xp` のみです。

### オプションによる出力の変化

| 指定 | 追加・省略されるファイル |
| --- | --- |
| `--targets` | 指定した種別（`html-xp`、`wpf-xaml`、`logic-md`）のみ生成。`html-xp` を外すと `*.html` や `assets/` は生成されません。 |
| `--export-source` | `source/` 配下に正規化済みソース（プロジェクト入力時は元 `.vbp` も）を追加します。 |
| `--export-assets` | 画面定義が参照する入力ディレクトリ内の `.frx` / `.ctx` と抽出画像を `migration/resources/<stem>/` へ追加します。 |

## 3. プロジェクトトップ（`index.html`）と画面遷移図

プロジェクト変換時に `html-xp` を含めると、全体の入口となる `index.html` が生成されます。

- **サマリー**: 入力ファイル、解析モード、文字コード、起動起点（`Startup`）、生成画面数、AST 成功数、フォールバック数、エラー件数。
- **関連リンク**: `解析レポート`（`report.json`）、`画面遷移 Markdown`（`transitions.md`）、`WPF XAML 移植課題`（`xaml/xaml_migration_report.html`）、`LLM マニフェスト`（`manifest.json`）、`LLM 移植ガイド`（`LLM_INDEX.md`）。
- **画面とモジュール**: 各ファイルの名称・元ファイル・状態（`ok` / `fallback` / `error` / `skipped`）・各生成物への相対リンク。
- **MDI の親子関係**: MDI 親フォームと子フォームの対応（存在する場合に表示）。
- **画面遷移**: 抽出された画面遷移の箇条書き一覧（未解決先は `（未解決）` 表示）。

### 画面遷移・関係図（`index.html#diagram`）の操作

Mermaid で生成した図をオフラインでインタラクティブに操作できます。

- **フィルタ切替**（対象が存在する場合に表示）:
  - `Hide / Unload・自己遷移を表示`
  - `MDI 枠でグループ化`
  - `モジュール起点を含める`
- **ズームと保存**:
  - `−` / `＋` / `リセット` で表示倍率を調整
  - `Mermaid コピー` で現在の図の Mermaid 定義をコピー
  - `Mermaid 原文` で定義テキストの表示 / 非表示を切替
  - `SVG 保存` で図を SVG ファイルとしてダウンロード
- **ノードの色・枠の凡例**:
  - **青**: 起動起点
  - **白枠**: フォーム
  - **太枠青**: MDI 親
  - **灰二重枠**: モジュール
  - **破線橙**: 未解決先
- **ノードクリック・キーボード操作**:
  - 実線ノードをクリックすると、その画面の設計書（`html/<stem>.html`）へ移動します。
  - 破線橙ノードをクリック（またはフォーカスして `Enter` / `Space`）すると、表示できない理由（`.vbp` 未登録、読み込みエラー、スキップ等）と参照元一覧のポップオーバーを表示します。閉じるには `×` ボタン、`Escape` キー、外側クリック、再クリック、またはフィルタ変更を行います。

## 4. 画面設計書（`html/<stem>.html`）

各フォーム・ユーザーコントロールの画面レイアウトを `XP.css` でオフライン再現した設計書です。

- **上部固定バー**: パンくずリストと関連ページリンク（`プロジェクト一覧`、`画面遷移図`、`ロジック仕様書`、`WPF XAML` 等）から 1 クリックで移動できます。
- **画面プレビューとツールバー**:
  - クライアント領域の推定サイズ（px）を表示します。
  - 初期表示は枠幅に合わせて自動縮小されます（小さい画面は `100%` のまま）。
  - `幅に合わせる`・`全体に合わせる`・`100%` の切替と、手動ズーム（`−` / `＋`）が使えます。
- **タブ（`SSTab`）と印刷対応**:
  - 画面上の `SSTab` はタブを切り替えて閲覧できます。
  - ブラウザーから印刷するとき（`@media print`）は、`タブ詳細` セクションに全タブの内容が展開されます。
- **画面項目一覧**: コントロールの名前・種類・所属（親コントロールやタブページ）・位置/サイズ・`TabIndex`・元ファイルの行番号・データバインド情報を一覧表示します。
- **解析警告**: 未知の OCX や `.frx` 参照など、画面定義解析で検出した注記・警告を確認できます。

## 5. ロジック仕様書（`logic/<stem>_logic.md` / `.html`）

各フォーム・モジュール・クラスのコード部を構造化してまとめた移植用仕様書です。

- **主な内容**:
  - 対象ファイル、解析モード、解析エンジン（`proleap-ast` / `regex-fallback` / `regex`）、集計情報
  - モジュール変数・定数・Win32 API 宣言（`Declare`）
  - 画面遷移・外部依存・呼び出し関係（Mermaid 図）
  - DB / ファイル / レジストリ / 印刷等の外部 I/O 一覧
  - イベント・プロシージャ詳細（対象コントロール、呼び出し先、移植リスクタグ、元ファイル行番号）
  - `--include-source` 指定時は、モジュールヘッダー・宣言部（プロシージャを含まない `.cls` / `.bas` を含む）と各プロシージャの元コードを併記
- **オフライン HTML ビューア（`*_logic.html`）**:
  - `html-xp` を併用すると自動生成されます。
  - サイドバーの **目次**、コードのシンタックスハイライト、Mermaid 図、`コピー`、`原文表示`、`元のファイルを開く` を利用できます。

### 解析エンジンの見分け方

| 値 | 意味 | 確認ポイント |
| --- | --- | --- |
| `proleap-ast` | AST パーサー（`proleap-vb6-parser`）で解析成功 | 最も高精度な抽出結果です。 |
| `regex-fallback` | `hybrid` モードで AST が失敗し、正規表現で補完 | `report.json` の診断と元ソースの該当箇所を併用確認してください。 |
| `regex` | `--mode regex` で正規表現のみを使用 | 棚卸し・概要把握向けです。詳細な移植時は `hybrid` での再実行を推奨します。 |

## 6. WPF XAML と移植課題レポート

### `xaml/<stem>.xaml`（叩き台）

- 座標・サイズは VB6 の `twips` を WPF の DIP（15 twips = 1 DIP）に換算します（`ScaleMode` に応じて倍率を切替）。
- 初期レイアウトは再現性を優先し、`Canvas` を軸に配置します。
- `Caption` 内のアクセスキー（`&`）は WPF 形式の `_` に置換されます。
- コントロール配列（例: `txtItem(0)`）は `x:Name` に使える形式へ正規化し、`Tag` 等にインデックス情報を残します。
- `PasswordChar` が設定された `TextBox` は `<PasswordBox>` として出力されます。
- プロジェクト内のユーザーコントロール（`.ctl`）は対応する XAML 参照と紐付けられます。
- グリッド、未対応のサードパーティ OCX、`.frx` 参照画像など手動対応が必要な箇所には `<!-- TODO: ... -->` コメントが残ります。

### `xaml/<stem>.xaml.html`（ビューア）と `xaml_migration_report`

- `html-xp` を併用すると、シンタックスハイライト付きの `xaml/<stem>.xaml.html` が生成され、サイドバーに **TODO 項目（N 件）** が列挙されて該当行へジャンプできます。
- プロジェクト全体または対象画面の移植課題は、`xaml/xaml_migration_report.md` および `xaml/xaml_migration_report.html` に一覧化されます。

## 7. 機械可読ファイルと解析上の制約

| ファイル | 用途 |
| --- | --- |
| `report.json` | 全ファイルの処理結果（`ok` / `fallback` / `error` / `skipped`）、AST 成功率、フォールバック件数、警告、`.vbp` の `dependencies`（`Reference=` / `Object=`）。 |
| `ir/<stem>.ir.json` | HTML・XAML・ロジック MD の共通入力となる中間表現 JSON（画面階層、座標、`SSTab` 補正後座標、コード解析結果）。 |
| `cross_references.json` / `.md` | プロジェクト内の画面間データ受け渡し、共有グローバル変数、共通プロシージャの呼び出し元。 |
| `transitions.md` | Mermaid 図と遷移一覧テーブルの Markdown（`html-xp` または `logic-md` 指定時）。 |

### 解析上の制約・留意事項

- **動的実行時の値**: 実行時に組み立てられる SQL 文字列・接続文字列・ファイルパス・設定値などは静的解析の範囲に留まります。DB スキーマや本番設定値は別途確認してください。
- **未対応 OCX・バイナリ資源**: 画面定義が読めない独自 OCX や欠落した `.frx` は代替表示と警告・TODO として出力されます。
- **画像抽出の上限**: `--export-assets` で個別抽出する StdPicture 画像は、32 MiB 以下の対応形式（JPEG / PNG / GIF / BMP）が対象です。
- **ローカル共有時の注意**: HTML は `assets/` への相対リンクを使っています。ファイル単体ではなく出力ディレクトリごと移動・共有してください。
