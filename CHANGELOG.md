# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Interactive TypeScript CLI under `cli/` for running the VB6Rosetta Docker image without memorizing options (`--network none`, readonly input bind mount, automatic image build/rebuild, bundled sample flow, directory discovery, `report.json` summary, and optional browser launch).
- Default `standard-full` preset enabling `hybrid` mode, all targets (`html-xp`, `wpf-xaml`, `logic-md`), `--include-source`, `--export-source`, and `--export-assets`, alongside `standard-light`, `fast-inventory`, `strict-check`, and `custom`.
- Volta-pinned Node.js `26.15.1` toolchain with native Type Stripping, `cli/.npmrc` (`min-release-age=7`, `save-exact=true`, `fund=false`, `audit=true`), minimal dependencies (`@clack/prompts`, `@biomejs/biome`, `typescript`, `@types/node`), and `node:test` unit tests.
- GitHub Actions `cli-check` job in `.github/workflows/ci.yml` and JSON validation coverage for `cli/package.json`, `cli/tsconfig.json`, and `cli/biome.json` in `repo-lint`.

## [0.1.0] - 2027-01-01

### Added

- Multi-encoding VB6 preprocessing supporting CP932, UTF-8, Windows-1252, and GBK inputs, separating form definitions and code while preserving original line numbers.
- Dedicated `.frm`/`.ctl` UI parser handling nested controls, control arrays, `BeginProperty` blocks, coordinate units, and `SSTab` page assignments with adjusted coordinates.
- Code analysis in `hybrid` (default), `strict`, and `regex` modes using the unmodified ProLeap VB6 grammar with ANTLR 4.13.2, tracking extraction sources (`ast`, `regex_fallback`, and form definition) and diagnostics.
- Offline HTML design documents using bundled `XP.css`, interactive tab/preview scripts, and Mermaid diagrams.
- WPF XAML layout drafts and `xaml_migration_report.md` documenting controls, `ScaleMode`, `TabIndex`, access keys, control arrays, password inputs, and migration issues (grids, unknown OCX, `.frx` references).
- Logic specifications exported as Markdown (`logic/*_logic.md`) and HTML, with line-number references by default and optional `--include-source` excerpts.
- Batch `.vbp` project conversion producing `index.html`, `report.json`, per-screen IR JSON, and relative offline links controlled via `--targets`.
- LLM migration outputs including `manifest.json`, `LLM_INDEX.md`, `cross_references.*`, `--export-source`, and `--export-assets`.
- CLI `--version` / `-V` option reporting version and build revision, and `toolVersion` metadata embedded in JSON, Markdown, and HTML outputs.
- Docker multi-stage image with OCI image labels (`org.opencontainers.image.*`) and `--network none` offline execution support.
- GitHub Actions CI workflow (Java lint/test/coverage, repository linters, Docker offline smoke test) and tag-triggered release workflow.
