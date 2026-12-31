# VB6 画面・設計書再生成ツール 構想設計書

## 1. 概要と目的

VB6 プロジェクト（`.vbp` / `.frm` / `.bas` / `.cls`）を解析し、以下の3種類の成果物を自動生成する **Docker 稼働型の CLI ツール** を構築する。

1. **設計ドキュメント（HTML + `XP.css`）**: 画面レイアウトの視覚化（ワイヤーフレーム）、項目一覧、タブ切替、グリッド定義、イベント・画面遷移一覧をオフライン閲覧可能な HTML として出力する。
2. **WPF XAML 叩き台（`.xaml`）**: 画面移植の初期コストを下げるため、座標・サイズ・コントロール名・`TabIndex` 等を引き継いだ `Canvas` ベースの XAML を出力する。
3. **画面ロジック仕様書（Markdown `.md`）**: 後工程の移植（C# / WPF 等への書き換えや、AI を活用したコード変換）の直接のインプットとして、イベント別の処理構造・呼び出し関係・DB/外部I/O・VB6特有の移植リスクを構造化して出力する。

### 設計上のコア方針

* **中間表現（IR: Intermediate Representation）による疎結合化**: 解析処理（パーサー）と出力処理（HTML / XAML / Logic MD 生成）を完全に分離し、共通の中間 JSON を介して連携する。
* **ハイブリッド解析（AST + 正規表現）**: `proleap-vb6-parser`（Java / ANTLR4）による高精度な構文解析をベースとしつつ、構文エラーや未知の OCX 記法で処理が止まらないよう、**実行モードによる正規表現フォールバック**を前提に設計する。
* **完全ローカル・Docker 完結**: 業務ソースコードを外部に送信せず、Java ランタイムやフォント・CSS 資産をコンテナ内に閉じ込めて、どの開発端末・CI 環境でも同じ結果を再現できるようにする。

---

## 2. 全体アーキテクチャ

処理パイプラインを **前処理 → 解析（IR生成） → レンダリング（HTML / XAML / Logic MD）** の3段階に分ける。

```text
[VB6 ソース一式 (CP932)]
   │  (.vbp / .frm / .bas / .cls)
   ▼
┌────────────────────────────────────────────────────────┐
│ 1. 前処理レイヤー (Preprocessor)                       │
│  - 文字コード判定・変換 (CP932 -> UTF-8 一時領域)      │
│  - .frm の「ヘッダー部(UI定義)」と「コード部」の分離   │
└───────────────────────────┬────────────────────────────┘
                            ▼
┌────────────────────────────────────────────────────────┐
│ 2. 解析レイヤー (Analyzer / Mode切替)                  │
│  - [UI定義] 専用パーサー (Begin...End + 座標/SSTab補正)│
│  - [コード部] proleap-vb6-parser (AST/ASG)             │
│               ＋ 正規表現エクストラクター (補完/代替)  │
└───────────────────────────┬────────────────────────────┘
                            ▼
                 [ 中間表現 (IR JSON) ]
                  - 画面/コントロール階層
                  - プロシージャ/イベント/呼出関係/I/O
                  - 解析ログ(AST成功/Regex補完)
                            │
      ┌─────────────────────┼─────────────────────┐
      ▼                     ▼                     ▼
┌───────────────┐   ┌───────────────┐   ┌────────────────────┐
│ 3A. HTML 生成 │   │ 3B. XAML 生成 │   │ 3C. Logic MD 生成  │
│ - XP.css同梱  │   │ - WPF Canvas  │   │ - イベント別構造   │
│ - SSTab/Grid  │   │ - 15twip=1DIP │   │ - 呼出/DB/リスク   │
│ - 目次/項目表 │   │ - TODO一覧    │   │ - 移植用コード抜粋 │
└───────────────┘   └───────────────┘   └────────────────────┘
```

---

## 3. 解析モード設計（AST と正規表現の使い分け）

実務の VB6 ソースには、古いサードパーティ製 OCX の独自プロパティ、`#If` による条件付きコンパイル、省略記法などが混在し、厳格な文法パーサーが一部ファイルでエラーを起こすケースがある。これを吸収するため、CLI オプションで以下の **3つの解析モード** を切り替えられるようにする。

| モード名 | 動作仕様 | 想定ユースケース |
| :--- | :--- | :--- |
| **`hybrid`（既定）** | コード部を `proleap-vb6-parser` で解析し、構文エラーが発生したファイルや未対応構文のみ自動的に正規表現エクストラクターへフォールバックする。 | 通常運用。解析精度と「全画面を止めずに最後まで出し切る」実用性のバランスを重視する場合。 |
| **`strict`** | `proleap-vb6-parser` のみを使用する。パースエラーが発生したファイルはエラーレポートに記録し、正規表現による補完を行わない。 | 構文エラー箇所の洗い出しや、AST ベースで厳密な依存関係・影響調査を行いたい場合。 |
| **`regex`** | `proleap-vb6-parser` を起動せず、`.frm` ヘッダー解析＋正規表現のみで高速に抽出する。 | 大規模プロジェクト（数百画面）の初回棚卸し、またはレイアウト確認だけを最速で行いたい場合。 |

### 解析責務の分担

* **`.frm` ヘッダー部（`Begin VB.Form` ～ `End`）**: 構文が単純かつ `SSTab` の `-75000 twips` 補正や `BeginProperty` スキップ等の独自処理が多いため、モードに関わらず専用の軽量パーサーで確実にツリー化する。
* **`.frm` コード部 / `.bas` / `.cls`**:
  * **AST 優先抽出**: `With` ブロック内のプロパティ変更（`.TextMatrix`, `.ColWidth`, `.Visible`, `.Enabled`, `.Move`）、プロシージャ定義（引数・戻り値・スコープ）、イベントハンドラ（`cmdSave_Click` 等）、画面遷移（`Form2.Show` / `Load Form2`）、外部モジュール呼び出し、DB/ファイルI/O、エラー処理（`On Error`）をコメント・文字列を除外して正確に抽出する。
  * **正規表現フォールバック**: AST が失敗した場合に、簡易パターンマッチでプロシージャ境界・イベント一覧・画面遷移・グリッド列名候補を拾い、IR 上に `source: "regex_fallback"` のフラグを付与して設計書上で識別できるようにする。

---

## 4. 中間表現（IR JSON）スキーマ設計

HTML・WPF XAML・Logic MD のすべてから共通参照できるよう、画面ごとに以下のような JSON を生成する。

```json
{
  "meta": {
    "sourceFile": "frmOrderList.frm",
    "parseMode": "hybrid",
    "codeParseEngine": "proleap-ast",
    "warnings": [
      "grdDetail: 列見出しはコード部(Form_Load)から推定"
    ]
  },
  "form": {
    "name": "frmOrderList",
    "caption": "受注照会",
    "scaleMode": 1,
    "clientWidthTwips": 8400,
    "clientHeightTwips": 4500
  },
  "controls": [
    {
      "name": "sstMain",
      "type": "TabDlg.SSTab",
      "index": null,
      "boundsTwips": { "left": 180, "top": 180, "width": 8040, "height": 3600 },
      "tabIndex": 0,
      "props": {
        "Tabs": 2,
        "TabHeight": 520,
        "TabCaptions": ["検索条件", "明細一覧"]
      },
      "children": [
        {
          "name": "grdDetail",
          "type": "MSFlexGridLib.MSFlexGrid",
          "tabPage": 1,
          "boundsTwips": { "left": 180, "top": 700, "width": 7590, "height": 2370 },
          "gridMeta": {
            "rows": 10,
            "cols": 4,
            "fixedRows": 1,
            "fixedCols": 1,
            "columns": [
              { "title": "受注No", "align": "center", "widthTwips": 1200, "source": "ast" }
            ]
          }
        }
      ]
    }
  ],
  "moduleVars": [
    { "name": "m_strSelectedNo", "type": "String", "scope": "Private", "line": 12 }
  ],
  "procedures": [
    {
      "name": "cmdSearch_Click",
      "kind": "Sub",
      "scope": "Private",
      "isEvent": true,
      "eventControl": "cmdSearch",
      "eventName": "Click",
      "lineStart": 142,
      "lineEnd": 178,
      "params": [],
      "calls": ["modDb.OpenConnection", "LoadOrderList"],
      "referencedControls": ["txtCustomerCode", "chkAll", "grdDetail"],
      "ioOperations": [
        { "kind": "DB_QUERY", "detail": "SELECT ... FROM T_ORDER WHERE ...", "line": 156 }
      ],
      "migrationRisks": ["On Error GoTo", "ADODB.Recordset"],
      "sourceCode": "Private Sub cmdSearch_Click()\n  ...\nEnd Sub"
    }
  ],
  "transitions": [
    { "targetForm": "frmOrderDetail", "trigger": "grdDetail_DblClick", "mode": "vbModal" }
  ],
  "dynamicUiNotes": [
    { "target": "cmdDelete", "action": "Visible = False", "location": "Form_Load" }
  ]
}
```

---

## 5. 出力ジェネレーター設計

### 5.1. HTML 設計書ジェネレーター（`XP.css` ベース）

* **テーマ資産の同梱**: `XP.css` 本体および必要なアイコン・フォント調整用 CSS を出力ディレクトリの `./assets/` に自動コピーし、閉域環境・オフラインでもブラウザ単体で開けるようにする。
* **コントロール再現**:
  * `VB.Form` → `.window` + `.title-bar` + `.window-body`
  * `VB.CommandButton` / `TextBox` / `CheckBox` / `OptionButton` / `ComboBox` / `Frame` → セマンティックな HTML タグ＋絶対座標（`1 px = 15 twips` 換算）。
  * `TabDlg.SSTab` → `XP.css` のタブ部品（`role="tablist"` / `role="tabpanel"`）＋素の JS による切替。印刷用 CSS（`@media print`）で全タブ展開も可能にする。
  * `MSFlexGrid` / グリッド系 OCX → スクロール枠＋固定行/列スタイル付き `<table>`。コード部から抽出した列名・幅を反映する。
* **付帯ドキュメント**:
  * 各画面 HTML の下部に「画面項目一覧表」「イベント一覧」「画面遷移先」「動的 UI 変更メモ」「解析警告（AST/Regex 判定含む）」を併記し、対応するロジック Markdown への相対リンクも張る。
  * プロジェクト全体の目次ページ（`index.html`）と、画面遷移の簡易リスト／Mermaid 図を同時生成する。

### 5.2. WPF XAML ジェネレーター

* **座標・サイズ換算**: WPF の 1 DIP = 15 twips として変換する（`ScaleMode` が `vbPixels` 等の場合は倍率を切替）。
* **レイアウト構造**: 初期出力は再現性を優先し `Window` 直下に `Canvas` を配置する。`Frame` は `GroupBox` + 内部 `Canvas`、`SSTab` は `TabControl` + `TabItem` + 内部 `Canvas` へマッピングする。
* **プロパティ変換ルール**:
  * アクセスキー: `Caption` 内の `&` を WPF 形式の `_` に置換する。
  * コントロール配列: `txtItem(0)` のように `x:Name` に使えない文字を含む場合は `txtItem_0` に正規化し、`Tag="Index:0"` と元名の XML コメントを付与する。
  * `PasswordBox` 分岐: `PasswordChar` が空でない `TextBox` のみ `<PasswordBox>` として出力する。
* **移植支援コメント**: `MSFlexGrid`（`DataGrid` へ仮置換）、`Timer`、`.frx` 参照画像、未対応のサードパーティ OCX については、XAML 内に `<!-- TODO: ... -->` コメントを残し、別途 `xaml_migration_report.md` に一覧出力する。

### 5.3. 画面ロジック仕様書ジェネレーター（Markdown `.md`）

後工程の移植作業（人間による実装・レビュー、および LLM 等を使った C# / WPF コード変換）でそのまま参照・入力できるよう、画面ごとに 1 ファイルの Markdown を出力する。

* **出力セクション構成**:
  1. **メタ情報・サマリー**: 対象ファイル、解析エンジン（`proleap-ast` / `regex_fallback`）、プロシージャ数、検出された移植リスク一覧。
  2. **モジュール変数・定数・API宣言**: 画面内で状態を保持している `Private` / `Public` 変数、`Declare Function`（Win32 API）の一覧。
  3. **画面遷移・外部依存**: 呼び出している別フォーム（`Show` / `Load`）、依存する共通モジュール（`.bas` / `.cls`）の一覧と Mermaid 呼び出し図。
  4. **DB / ファイル / 外部 I/O 一覧**: `ADODB` / `DAO` のクエリ文字列、ストアド呼び出し、`Open ... For Input/Output` 等のファイル操作、レジストリ・印刷（`Printer`）処理の抽出結果。
  5. **イベント・プロシージャ詳細**:
     * イベントハンドラ（`Form_Load`, `cmdSearch_Click` 等）と内部ヘルパー関数に分類して出力。
     * 各プロシージャごとに「参照・操作しているコントロール」「呼び出し先」「移植リスクタグ（`On Error Resume Next`, `Variant`, `GoTo`, `ByRef 暗黙参照`, `1始まり配列` 等）」を明記。
     * オプション（`--include-source`）により、対応する元の VB6 コードブロックを行番号付きで折りたたまず（または `<details>` で）併記し、実装時に元ファイルを開き直す手間を省く。

#### 出力イメージ（抜粋）

````markdown
# 画面ロジック仕様書: frmOrderList（受注照会）

- **元ファイル**: `frmOrderList.frm`
- **解析エンジン**: `proleap-ast` (mode: `hybrid`)
- **移植リスク検知**: `ADODB.Recordset` (2件), `On Error GoTo` (3件)

## 1. イベント・プロシージャ一覧

| 種別 | 名前 | 対象コントロール | 主な呼出先 | リスクタグ | 行番号 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Event | `Form_Load` | Form | `InitGrid` | - | L40-L65 |
| Event | `cmdSearch_Click` | `cmdSearch` | `modDb.OpenConnection`, `LoadOrderList` | `ADODB`, `On Error GoTo` | L142-L178 |

## 2. プロシージャ詳細

### `Private Sub cmdSearch_Click()` (L142-L178)
- **操作コントロール**: `txtCustomerCode` (読取), `chkAll` (読取), `grdDetail` (書込)
- **外部呼出**: `modDb.OpenConnection`, `LoadOrderList`
- **DB/I/O**: `SELECT ... FROM T_ORDER WHERE ...` (L156)
- **移植メモ**: `On Error GoTo ErrHandler` は C# の `try-catch` へ変換。`grdDetail.TextMatrix` の直接書込は WPF `DataGrid` の `ItemsSource` バインドへ設計変更が必要。

```vb
Private Sub cmdSearch_Click()
    On Error GoTo ErrHandler
    ...
End Sub
````

````

---

## 6. Docker 実行環境設計

### 6.1. 技術スタック選定案

コンテナ内で完結させるため、以下のいずれかの構成をとる。

* **案A（Java 単一構成・推奨）**:
  * 解析（`proleap-vb6-parser`）から IR 生成、HTML / XAML / Logic MD テンプレート出力（Freemarker / Pebble / Thymeleaf 等）まですべて Java 17/21 で実装し、Fat JAR にまとめる。
  * **利点**: コンテナイメージが軽量（JRE のみ）で、プロセス間通信や複数言語の保守コストが発生しない。
* **案B（Java + Python ハイブリッド構成）**:
  * Java 側は `proleap-vb6-parser` でコード部を解析して JSON を吐く CLI に専念させ、Python 側で `.frm` ヘッダー解析・正規表現フォールバック・Jinja2 による HTML / XAML / Logic MD 生成を行う。
  * **利点**: テンプレートや正規表現の試行錯誤が速い。

### 6.2. マルチステージ Dockerfile イメージ（案Aベース）

```dockerfile
# Build stage
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -q -DskipTests package

# Runtime stage
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /build/target/vb6-docgen.jar /app/vb6-docgen.jar
COPY assets/xp.css /app/assets/xp.css

ENTRYPOINT ["java", "-jar", "/app/vb6-docgen.jar"]
````

### 6.3. CLI インターフェースと実行例

ホスト側のソースフォルダを読み取り専用（`:ro`）でマウントし、出力先フォルダへ成果物を書き出す。

```bash
docker run --rm \
  -v /path/to/vb6_src:/workspace/in:ro \
  -v /path/to/output:/workspace/out \
  vb6-docgen:latest \
  --input /workspace/in/Project1.vbp \
  --output /workspace/out \
  --mode hybrid \
  --targets html-xp,wpf-xaml,logic-md \
  --include-source \
  --encoding cp932
```

### 6.4. 出力ディレクトリ構成

```text
/workspace/out/
├── index.html                    # 全画面一覧・解析サマリー・画面遷移図
├── report.json                   # AST成功率・正規表現フォールバック件数・警告一覧
├── assets/
│   └── xp.css                    # オフライン同梱 CSS
├── ir/
│   └── frmOrderList.ir.json      # 中間表現 JSON
├── html/
│   └── frmOrderList.html         # XP.css 画面設計書
├── logic/
│   └── frmOrderList_logic.md     # 移植用 画面ロジック仕様書
└── xaml/
    ├── frmOrderList.xaml         # WPF Canvas 叩き台
    └── xaml_migration_report.md  # 未対応OCX・TODO一覧
```

---

## 7. 想定リスクと対策

| リスク | 影響 | 対策 |
| :--- | :--- | :--- |
| **Shift_JIS（CP932）の文字化け・`\`（0x5C）問題** | パーサーのトークン誤認や日本語ラベルの破損 | 前処理で必ず UTF-8 へ変換した一時ファイルを作成してから ANTLR4 / 正規表現へ渡す。 |
| **サードパーティ製 OCX によるパース失敗** | `proleap-vb6-parser` が例外で停止する | `hybrid` モードを既定とし、失敗ファイルは自動で正規表現モードへ切り替えてログに記録する。 |
| **`.frx` バイナリ資源の欠落** | アイコン画像や ComboBox 初期値が復元できない | `.frx` 参照プロパティを検知し、HTML / XAML 上にプレースホルダー枠と注記を自動出力する。 |
| **WPF と VB6 のフォント・余白差異** | 自動生成 XAML でボタン文字がわずかに見切れる | XAML 生成時に `Padding="2"` やフォントサイズ調整オプション（`--xaml-font-scale` 等）を用意する。 |
| **ロジック MD の肥大化** | 数千行の巨大フォームで MD が読みにくくなる | `--include-source` を任意オプションにし、既定ではサマリー＋行番号参照、必要時のみ元コード展開にする。 |

---

## 8. 段階的実装ロードマップ

1. **Phase 1（MVP）**:
   * Docker 基盤、CP932 前処理、`.frm` ヘッダー解析 → IR JSON → `XP.css` HTML（単一ファイル）出力。
2. **Phase 2（ハイブリッド解析 & ロジック MD 出力）**:
   * `proleap-vb6-parser` の組み込み、`strict` / `hybrid` / `regex` モード切替、プロシージャ・イベント・画面遷移・DB/I/O・移植リスクの抽出と `logic/*.md` 出力。
3. **Phase 3（WPF XAML & 一括出力）**:
   * `.vbp` 配下の一括変換、`index.html` 目次生成、WPF XAML ジェネレーターおよび移行 TODO レポート出力。