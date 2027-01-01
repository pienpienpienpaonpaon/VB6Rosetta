# AI との対話

- ユーザーは、新規タスクとして公開サンプルでの動作分析、必要な修正の計画、継続利用できる自動テストを依頼した。
- 公開ソースは `testdata/` に置き、実行ファイルや OCX を実行せず、Docker の入力は指定拡張子のファイルだけを読み取り専用で渡す。英語の試料は `windows-1252`、日本語と自作試料は `cp932` を使用する。
- 現行 CLI は Phase 1 のため、`.vbp`、`windows-1252`、`--mode` の直接実行結果を記録し、英語フォームの画面解析は UTF-8 に変換した検証用コピーでも調べる。中国語の `VB-practice` は GBK を仮定して同様に調べる。
- 自作フォームで現行機能を常時テストし、公開データの再検証は固定した版を指定して起動する。解析器本体の変更は今回の修正計画に記載した。
- ユーザーはライセンス上の理由から `testdata/` を Git に含めず、固定バージョンとハッシュから必要時に再取得できる処理を依頼した。
- ユーザーは修正計画の実施を依頼した。画面定義、コード解析、一括変換と XAML の受入条件を実装し、固定版の公開サンプルで再検証する。
- ユーザーから `scripts/Test-PublicSamples.ps1` の実行時に `VB-practice` の中国語パスが文字化けし `Get-Item` で `ItemNotFoundException` になる報告があった。日本語 Windows PowerShell 5.1 の既定 `[Console]::OutputEncoding`（CP932）で `git ls-tree` の UTF-8 出力を誤解釈する不具合のため、スクリプト実行中のみ UTF-8 に切り替えて `finally` で復元する修正を行った。
- ユーザーから `scripts/Test-PublicSamples.ps1` で `.vbp` プロジェクトの一括生成・検証（`index.html`、`logic/`、`xaml/` 等を含む）ができるよう拡張する依頼があった。既定をプロジェクト単位（`html-xp,wpf-xaml,logic-md`）とし、`.ctl`/`.ctx` 対応とオプション（`-Id`、`-Targets`、`-IncludeSource`、`-ExportSource`、`-ExportAssets`、`-FormsOnly`）を追加した。旧 sparse-checkout に含まれない `.ctx` は既存チェックアウトを保全するためスキップして継続する方針とした。
