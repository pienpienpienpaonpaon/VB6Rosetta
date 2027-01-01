# AIとの対話

- **依頼（2027-01-01）**: プロジェクト名 `VB6Rosetta` に合わせて旧名称（`vb6-docgen`、`Docgen`、`phase1` タグ等）を統一し、検証まで実施する。
- **命名統一の判断**:
  - Maven `artifactId` / `finalName` / JAR 名 / CLI コマンド名 / Docker イメージ名: `vb6rosetta`（`vb6rosetta.jar`、`vb6rosetta:latest`）。
  - Java メインクラス / テストクラス: `vb6rosetta.Vb6Rosetta` / `vb6rosetta.Vb6RosettaTest`。
  - PowerShell 関数名: `Invoke-Vb6Rosetta`。
  - `README.md` のデモ出力先は `target/phase1-demo` から `target/vb6rosetta-demo` に合わせる。
  - `Vb6RosettaTest` の `Result` に標準出力 `output` を保持し、`--help` の出力内容（`Usage: vb6rosetta`、`vb6rosetta --help` を含み、`vb6-docgen` を含まない）を直接テストする。
- **履歴保全の方針**:
  - 既存の過去タスク記録（`doc/task/2026-*` および既存の `doc/task/2027-01-01-screen-*`）は履歴保全のため変更しない。
- **検証時の補足**:
  - `PublicSampleTest` は `scripts/public-samples.json` を参照するため、Docker Maven 実行時に `scripts` も読み取り専用でマウントした。
  - `target/java-docker/` は `clean` なしの実行だったため旧 JAR（`vb6-docgen.jar`、`original-vb6-docgen.jar`）が残存しているが、Docker イメージ（`/app`）および新規ビルド成果物は `vb6rosetta.jar` のみであることを確認した。

