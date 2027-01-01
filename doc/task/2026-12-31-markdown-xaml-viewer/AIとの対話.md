# AI との対話

## 2026-12-31

- **ユーザー**: HTML 生成後に Markdown が読みにくいため、読みやすくする JS ライブラリを入れられるか調査・検討してほしい。
- **AI**: 現状コード（`ProjectIndex` / `index.ftlh` / `LogicRenderer` / `XamlRenderer`）と `file://` 制約（`fetch()`・ES Modules の CORS ブロック）を調査し、JS 同梱方式（`markdown-it` / `marked` + `DOMPurify`、`highlight.js`、`mermaid.min.js`）と Java 側変換方式（`commonmark-java`）を比較提示。変換方式・追加表示機能・XAML 移植課題レポートの対象範囲を確認した。
- **ユーザー**: 見栄え重視、JS ライブラリ同梱、XAML も見れるようにしてほしい。
- **AI（合意した方針）**: `markdown-it`（`html: false`）・`highlight.js`（`vbnet` + `xml` + `github.min.css`）・`mermaid.min.js` を固定バージョンでオフライン同梱し、`logic/*_logic.html`・`xaml/*.xaml.html`・`xaml/xaml_migration_report.html` の閲覧用 HTML を生成する。生 `.md` / `.xaml` は従来どおり維持する。
