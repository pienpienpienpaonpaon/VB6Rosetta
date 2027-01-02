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
