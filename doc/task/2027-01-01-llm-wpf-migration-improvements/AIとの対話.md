# AIとの対話

## 2027-01-01

- **ユーザー依頼（初回）**: `TailwindTraders-PointOfSale` の出力結果を LLM 視点で評価し、C# WPF 移植のために追加出力すべき情報・ディレクトリ構造の追いやすさ・改善点を指摘してほしい。
- **AI の提案・評価**:
  - 欠落情報: UTF-8 ソース、`.ctl`（UserControl）解析、`.vbp` の `Reference`/`Object`、`.frx` リソース抽出、フォーム間データ契約、グローバル変数クロスリファレンス、DB スキーマ・型モデル集約。
  - 構造課題: `report.json` に `moduleCode` がインライン化されて肥大（130 KB）、人間向け HTML と機械向けデータの混在、`Main_logic.md` の重複による肥大（元 19.6 KB に対し 61.7 KB）。
  - バグ: `frmSales.Reset` の `FILE_IO` 誤認、複数行 SQL 切断・変数経由 SQL 漏れ、`frSubTotals` の偽 `Header`、XAML 色/配置/イベント欠落。
- **ユーザー決定**:
  - 優先度高 3 項目（`manifest.json`/`LLM_INDEX.md` 新設と `moduleCode` 分離、UTF-8 ソース出力と `.vbp` 参照出力、`.ctl` 対応）と優先度中 2 項目（画面間データ契約とグローバル参照、ノイズ削減・バグ修正）を実施する。
  - 実作業はサブエージェントで行い、優先度高から逐次実行し、5 つの別コミットに分けて反映する。
- **実施結果**:
  - コミット 1（`aa1e5a4`）: `manifest.json` / `LLM_INDEX.md` 新設、`moduleCode` を `ir/<stem>.ir.json` へ分離、`summary.forms` 修正。
  - コミット 2（`2b49bfc`）: `--export-source`、`--include-source` 宣言部対応、`.vbp` `Reference=` / `Object=` 出力。
  - コミット 3（`581fa90`）: `.ctl`（UserControl）解析・HTML・`<UserControl>` XAML 対応。
  - コミット 4（`d85ceb3`）: 画面間データ受け渡し契約・グローバル変数 Read/Write・共通プロシージャ呼び出し元を `cross_references.json` / `cross_references.md` へ出力。
  - コミット 5（`c1f4e5f`）: `Reset` 誤認・複数行/変数 SQL・Caption なし `VB.Frame` の偽 `Header` 修正、`logic/*.md` 重複圧縮、IR JSON コンパクト化。
  - `TailwindTraders-PointOfSale` のオフライン Docker CLI 実測で `report.json` -85.8%、`logic/Main_logic.md` -62.4%、`ir/frmSales.ir.json` -42.0% と全バグ解消を確認済み。
