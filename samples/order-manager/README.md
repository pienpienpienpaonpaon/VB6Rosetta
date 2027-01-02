# OrderManager（架空の日本語業務サンプル）

VB6Rosetta の動作確認および `README.md` のスクリーンショット作成に使用する、架空の日本語業務システム「受注管理システム」のサンプルプロジェクトです。

- **文字コード**: CP932（Shift_JIS）
- **改行コード**: CRLF（[.gitattributes](../../.gitattributes) で `*.vbp` / `*.bas` / `*.frm` を `-text` 指定して保護）
- **ライセンス / 出典**: 本リポジトリオリジナルの合成サンプル（実在の企業・個人・業務データは含みません）

## ファイル構成

| ファイル | 役割 |
| --- | --- |
| `OrderManager.vbp` | プロジェクトファイル（`Startup="Sub Main"`、フォーム 5 件・標準モジュール 1 件） |
| `modMain.bas` | 起動処理（`Sub Main`）、DB 接続ヘルパー、得意先コンボボックス読み込み |
| `frmLogin.frm` | ログイン画面（パスワード欄・`frmMain` への遷移） |
| `frmMain.frm` | MDI 親フォーム（`frmOrderInquiry` / `frmCustomerMaster` を子フォームとして表示） |
| `frmOrderInquiry.frm` | 受注照会・明細画面（MDI 子、`SSTab`、`MSFlexGrid`、SQL 検索、CSV 出力） |
| `frmOrderDetail.frm` | 受注詳細・登録画面（モーダル表示、SQL 更新、`frmCustomerMaster` 参照） |
| `frmCustomerMaster.frm` | 得意先マスタ画面（MDI 子、Win32 API `GetPrivateProfileString` 宣言あり） |

## 変換コマンド例（Docker CLI / オフライン）

リポジトリルートで実行します。入力は読み取り専用（`readonly`）、ネットワーク無効（`--network none`）で変換します。

### PowerShell（Windows）

```powershell
New-Item -ItemType Directory -Force -Path target/readme-demo/output | Out-Null
docker run --rm --network none `
  --mount "type=bind,source=$PWD\samples\order-manager,target=/input,readonly" `
  --mount "type=bind,source=$PWD\target\readme-demo\output,target=/output" `
  vb6rosetta:latest `
  --input /input/OrderManager.vbp `
  --output /output `
  --encoding cp932 `
  --mode hybrid `
  --targets html-xp,wpf-xaml,logic-md `
  --include-source `
  --export-source
```

### Bash（macOS / Linux）

```bash
mkdir -p target/readme-demo/output
docker run --rm --network none \
  --mount "type=bind,source=$PWD/samples/order-manager,target=/input,readonly" \
  --mount "type=bind,source=$PWD/target/readme-demo/output,target=/output" \
  vb6rosetta:latest \
  --input /input/OrderManager.vbp \
  --output /output \
  --encoding cp932 \
  --mode hybrid \
  --targets html-xp,wpf-xaml,logic-md \
  --include-source \
  --export-source
```

## README スクリーンショットの再撮影

変換完了後、Node.js（外部パッケージ不要）と Chrome / Chromium / Edge を使って `doc/images/` の 4 枚を再撮影できます。

```bash
node scripts/capture-readme-screenshots.cjs
```

主なオプション:

- `--input-dir <dir>`: 変換結果ディレクトリ（既定: `target/readme-demo/output`）
- `--output-dir <dir>`: PNG 出力ディレクトリ（既定: `doc/images`）
- `--chrome <path>`: Chrome / Chromium / Edge 実行ファイルパス（環境変数 `CHROME_PATH` でも指定可）
- `--help`: ヘルプを表示
