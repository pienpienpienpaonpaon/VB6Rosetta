# AIとの対話

## 2027-01-02

1. **方式の検討と選定（時系列）**
   - 当初案: PowerShell スクリプト（`.ps1`）とシェルスクリプト（`.sh`）を併用する案を検討。
   - 見直し: OS ごとの二重保守やシェル差異による不具合リスクを避けるため、クロスプラットフォーム対応の **Node.js** 実装へ変更。
   - 構成の具体化: **Volta + TypeScript（Node.js ネイティブ実行）+ 最小依存 + Lint / Format / Test** の構成を採用することで合意。

2. **仕様・運用方針の合意事項**
   - **標準プリセット**: フル出力（`standard-full`）を標準とする。
   - **実行方式**: Docker 専用とし、`--network none` と入力ディレクトリの `readonly` マウントを必須化する。
   - **パッケージ管理とサプライチェーン対策**: `cli/.npmrc` に `min-release-age=7`（npm 11.10.0 以上で対応）と `save-exact=true`、`fund=false`、`audit=true` を設定する。
   - **依存構成**: `@clack/prompts`（実行時）、`@biomejs/biome`・`typescript`・`@types/node`（開発時）の最小構成。
   - **テスト**: Node.js 標準の `node:test` を採用。
   - **CI**: `.github/workflows/ci.yml` に `cli-check` ジョブを追加し、`repo-lint` の JSON 妥当性チェックへ `cli/` 設定ファイルを追加する。

3. **実装・検証過程で確認・決定した事項**
   - Volta で Node.js `26.15.1`（Active LTS `Lithium`、同梱 `npm 11.21.3`）を導入・ピン留めし、npm の別途ピン留めは不要と判断した。
   - `cli/.npmrc` の `min-release-age=7` により `@clack/prompts` `1.9.1`（公開 5.30 日前）が回避され `1.9.0` が導入されたことを確認した。
   - TypeScript `7.1.2` では既定の `types` が空のため、`cli/tsconfig.json` に `"types": ["node"]` を追加した。
   - ローカル Windows 環境で `@biomejs/biome` の `biome.exe` が Application Control ポリシーによりブロックされたため、ポリシー回避は行わず、Linux ランナー上の CI（`cli-check` ジョブ）で Biome 検査を担保する方針とした。
   - レビュー指摘を反映し、`--export-source` / `--export-assets` のヒント文を `doc/user-guide.md` に合わせ、入力パスのカンマ拒否・出力先の既存通常ファイル拒否・`ProjectGenerator.java` の実 `status` 値（`ok` / `fallback` / `skipped` / `error`）集計へ改善した。
   - `.github/workflows/ci.yml` では既存ジョブの `actions/checkout@v7`・`actions/upload-artifact@v7` の世代に合わせて `actions/setup-node@v7` を採用した。

4. **追加の UX 改善要望**
   - Docker コンテナ起動・解析開始直前に、`prompts.log.info` で対象ファイル名とイメージ名を含む開始ログを表示する要望を追加。
   - `cli/test/prompts.test.ts` で、`docker run` 呼び出しより前に開始ログが出力される順序を検証する。

5. **出力先の安全な初期化（削除して新規作成）要望**
   - 出力先に既存ファイルがある場合に、ユーザー確認のうえ既存内容を削除して新規作成する機能を追加（初期値 `No`、実際の削除は最終確認で `Yes` を選んだ直後）。
   - 安全ガードとして、ファイルシステムルート・ホームディレクトリ（および祖先）・`cwd` / `repoRoot` / `input.mountDir`（およびそれらの親）は削除対象から拒否し、実行直前にも再検証する。

6. **ドキュメント体系の再編（対話型ツール前提化）**
   - 初心者向けに `README.md` と `doc/user-guide.md` を対話型ツール（`cli/`）前提の構成へ刷新。
   - 従来の直接 CLI（Docker / JAR 手動実行）ドキュメントは `doc/direct-cli-guide.md` へ分離し、`### 2.2 補足: ビルド済み JAR を直接実行する` の見出し番号を維持。
   - `doc/outputs-guide.md`・`doc/llm-migration-guide.md`・`doc/development.md` の案内リンク・手順を整合。

7. **CI `cli-check` の Biome 設定エラー修正と Linux コンテナ実検証**
   - GitHub Actions で `vcs.root` 未指定により `cli/.gitignore` が見つからず失敗したため、`cli/biome.json` に `vcs.root: ".."` および `files.includes: ["**", "!package-lock.json", "!vb6rosetta-output"]` を追加し、`.gitignore` に `/cli/vb6rosetta-output/` を追記。
   - Linux Docker コンテナ（`node:26.15.1-bookworm-slim`）上で実 Biome 2.6.12 を実行し、検出されたフォーマット・インポート順の 7 ファイルを修正して全チェック通過を確認。
