# AIとの対話

## 2027-01-02

1. **ユーザー依頼**: `README.md` の最初に画面キャプチャーのサンプルを入れてアピールしたい。
2. **AI 提案**:
   - リポジトリ内に `doc/images/` を作成し、メインビジュアル 1 枚（画面設計書）＋追加 3 枚（プロジェクトトップ＆画面遷移図、ロジック仕様書、WPF XAML ビューア）の計 4 枚構成とする案を提示。
   - 題材候補として「案 A: 架空の日本語業務サンプル（`.vbp` + 複数フォーム + `.bas`）」「案 B: 公開英語サンプル」「案 C: 既存 `frmSample.frm`」の 3 案を提示し、著作権・個人情報配慮と日本語 UI の統一感から案 A を推奨。
3. **ユーザー合意**: 「提案内容で試してみて」と承認。
4. **実施判断**:
   - 撮影用サンプル `OrderManager`（CP932 / CRLF、`.vbp` + 1 `.bas` + 5 `.frm`）を Git 追跡対象外の `target/readme-demo/input/` に作成。
   - Docker イメージ `vb6rosetta:latest` を `--network none`・入力 `:ro` マウントで実行し、全 6 ファイルの AST 成功（エラー 0・フォールバック 0）を確認。
   - `README.md` では既存構成を保ったまま、冒頭に `screen-design.png`、`## 主な特徴` の直後に `## 出力イメージ`（`project-index.png` 全幅 + `logic-spec.png` / `wpf-xaml.png` の 2 列テーブル）を追加。
   - `logic-spec.png` と `wpf-xaml.png` は 2 列テーブルで揃えて見せるため、どちらも `1280x1380` で撮影し、XAML 側の 2 件の TODO ハイライト行およびロジック仕様書側の Mermaid 図が映るように調整。
5. **追加依頼**: 「この画面つくった、サンプルプロジェクトは残しておくことは可能?今後も使いそうだが」
6. **AI 提案**: `samples/order-manager/` へ保存し `.gitattributes` に `*.vbp -text` / `*.bas -text` を追記する最小構成（1）、対話型 CLI への同梱サンプル追加（2）、再撮影スクリプトの `scripts/` 配置（3）の選択肢を提示。
7. **ユーザー選択**: `1,3`（サンプルプロジェクト保全＋再撮影スクリプト整備）。対話型 CLI（`cli/`）と既存 `src/test/resources/frmSample.frm` は変更しない。
