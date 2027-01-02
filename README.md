# <img src="./doc/images/vb6rosetta-icon.png" alt="" width="44" height="44" align="absmiddle"> VB6Rosetta

VB6 のプロジェクト（`.vbp`）や単体フォーム（`.frm` / `.ctl`）を読み取り、**オフライン HTML 設計書**、**WPF XAML の叩き台**、**ロジック仕様書（Markdown / HTML）**、**AI / LLM 移行支援データ**を生成するツールです。

![VB6Rosetta が生成するオフライン HTML 設計書（画面プレビュー・画面項目一覧）](./doc/images/screen-design.png)
*▲ VB6 フォームから自動生成したオフライン HTML 設計書（XP.css ベースの画面プレビュー・タブ切替・画面項目一覧・元ソースへの行リンク）*

## 主な特徴

- **質問に答えるだけで安全に実行** — 同梱の対話型ツール（`cli/`）を使えば、Docker のマウントやオプションを覚えなくても、ガイドに沿って設計書生成からブラウザー表示まで完了できます。
- **3 種類の設計・移行成果物を一括生成** — 画面レイアウトを再現した HTML 設計書（`XP.css` ベース）、WPF `Canvas` ベースの XAML 叩き台、イベント・画面遷移・DB/I/O・移植リスクをまとめたロジック仕様書を中間表現（IR JSON）経由で出力します。
- **完全ローカル・オフラインで安全に解析** — Docker の `--network none` と入力の読み取り専用（`readonly`）マウントで実行します。生成された HTML は外部 CDN を参照せず、出力フォルダごと持ち運んで `file://` で閲覧できます。
- **止まりにくいハイブリッド解析** — 既定の `hybrid` モードでは `proleap-vb6-parser`（AST）で解析し、構文エラーが発生したファイルのみ正規表現へフォールバックして処理を継続します。

## 出力イメージ

同梱の架空業務サンプル（[受注管理システム `samples/order-manager/`](./samples/order-manager/README.md)）をオフライン Docker CLI で変換した出力例です。

### プロジェクト一覧・画面遷移図（`index.html`）

![プロジェクト一覧と Mermaid 画面遷移・MDI 関係図](./doc/images/project-index.png)

### ロジック仕様書 ＆ WPF XAML ビューア

| ロジック仕様書（`logic/<stem>_logic.html`） | WPF XAML ビューア（`xaml/<stem>.xaml.html`） |
| --- | --- |
| ![ロジック仕様書のオフライン HTML ビューア](./doc/images/logic-spec.png) | ![WPF XAML ビューアと TODO ハイライト](./doc/images/wpf-xaml.png) |
| 変数・画面遷移図・DB/I/O・移植リスク・コード抜粋と元ソースへの行リンク | `Canvas` ベースの XAML 叩き台、TODO サイドバー、該当行ハイライト・ソース行リンク |

## クイックスタート（対話型ツール）

はじめて使う方は、対話型ツール（`cli/`）で進めるのがいちばん簡単で安全です。

### 1. 事前準備

- **Docker Desktop**（または Docker Engine、Linux コンテナが起動している状態）
- **Node.js `26.15.1`**（Volta 推奨、`npm >= 11.10.0`）

### 2. 初回セットアップと起動

```bash
cd cli
npm ci
npm start
```

（2 回目以降は `npm start` だけで起動できます。）

### 3. 質問に答えて実行・ブラウザーで確認

- Docker イメージがまだなければ、その場で自動ビルドできます。
- 手元に VB6 ソースがなくても、**同梱サンプル（`src/test/resources/frmSample.frm`）**ですぐ試せます。
- 既定プリセットは **「標準変換（フル出力・おすすめ）」** で、設計書・XAML・ロジック仕様書・移行支援データまで一式出力します。
- 完了後、そのまま生成された HTML をブラウザーで開いて確認できます。

各質問ステップの詳しい説明や困ったときの対処は [利用者向けガイド（対話型ツール）](./doc/user-guide.md) をご覧ください。

> **コマンドを直接実行・自動化したい場合（Node.js なし・JAR 直接実行を含む）**: [直接 CLI 実行ガイド（Docker / JAR）](./doc/direct-cli-guide.md) を参照してください。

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

- [利用者向けガイド（対話型ツール）](./doc/user-guide.md) — はじめての方へ。準備、同梱サンプルでの実行、全 9 ステップの解説、安全設計、よくある質問
- [直接 CLI 実行ガイド（Docker / JAR）](./doc/direct-cli-guide.md) — Docker コマンドやビルド済み JAR の直接実行、目的別コマンド例、全 CLI オプション、終了コード
- [出力成果物ガイド](./doc/outputs-guide.md) — 出力ディレクトリ構成、HTML ビューア / 画面遷移図の操作、WPF XAML・ロジック仕様書・制約の見方
- [AI / LLM 移行ガイド](./doc/llm-migration-guide.md) — 対話型ツールの「標準変換（フル出力・おすすめ）」等を使った移行支援データと推奨手順
- [開発者向けガイド](./doc/development.md) — Java / Maven 開発、対話型 CLI 開発、GitHub Actions CI、公開 VB6 サンプル回帰テスト、全依存資産・ライセンス一覧
- [変更履歴](./CHANGELOG.md) — バージョンごとの変更点（Keep a Changelog / SemVer 準拠）
- [構想設計書](./vb6画面-設計書再生成ツール-構想設計書.md) — ツール全体の設計方針とアーキテクチャ

## ライセンス・同梱資産

解析エンジンには ProLeap VB6 Parser の文法（MIT）と ANTLR 4.13.2（BSD-3-Clause）を使用し、生成 HTML のオフライン閲覧用として XP.css 0.2.6（MIT）、markdown-it 15.3.0（MIT）、highlight.js 11.13.0（BSD-3-Clause）、Mermaid 11.17.2（MIT）を同梱しています。全依存パッケージおよびライセンス一覧は [開発者向けガイド](./doc/development.md#使用する依存資産) を参照してください。
