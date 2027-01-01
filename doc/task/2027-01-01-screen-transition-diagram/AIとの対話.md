# AIとの対話

## 2027-01-01

- **ユーザー依頼**: 画面関係の遷移や関係を図示して出すことができるか、機能追加の検討を依頼された。
- **AI 提案**: 既存の抽出データ（`ProjectReport.transitions`, `mdiRelationships`）と同梱済み `mermaid.min.js` を活かす 3 段階の案（A: `index.html` 全体遷移図＋起動起点・MDI・フィルタ、B: 各画面の 1 ホップ図追加、C: モジュール依存図タブ追加）および独立 Markdown ファイル（`transitions.md`）出力の要否を提示した。
- **ユーザー回答**: 「a , 個別コピーもほしい」
- **合意した判断**:
  - 案 A として `index.html` にプロジェクト全体の画面遷移・関係図（起動起点・MDI 親子グルーピング・モジュール起点・フィルタ切替・ズーム・原文表示・Mermaid コピー・SVG 保存・ノードクリック遷移）を実装する。
  - 独立 Markdown ファイル `transitions.md` をプロジェクト出力ルートへ生成し、`index.html` からリンクする。
  - 個別ロジックビューア（`logic/*_logic.html`）の Mermaid 図にも `Mermaid コピー` ボタンを追加する。
  - 既存の `2026-12-31-markdown-xaml-viewer` の未コミット変更は保全する。

### パンくずリスト追加の依頼

- **ユーザー依頼**: `index.html` との間で行き来するのが大変なため、パンくずリストを追加できるか依頼された。
- **対応**: 全生成 HTML ページ（`index.html`, `html/*.html`, `logic/*_logic.html`, `xaml/*.xaml.html`, `xaml/xaml_migration_report.html`）に上部固定（`position: sticky`）のパンくずリストバーと `index.html#diagram` / `index.html#files` への 1 クリックリンクを追加し、`target/public-samples-diagram/` を再生成した。
