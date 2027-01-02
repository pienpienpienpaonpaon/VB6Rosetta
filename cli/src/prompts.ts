import fs from "node:fs";
import path from "node:path";
import {
  CANCEL_SYMBOL,
  cancel,
  confirm,
  intro,
  isCancel,
  log,
  multiselect,
  note,
  outro,
  select,
  text,
} from "@clack/prompts";
import {
  buildDockerRunArgs,
  formatCommandForDisplay,
  PRESETS,
  resolvePresetOptions,
  resolvePrimaryOutputFile,
} from "./command.ts";
import {
  discoverVb6Inputs,
  hasExistingEntries,
  resolveInputFile,
  resolveSampleInput,
  stripSurroundingQuotes,
  suggestDefaultOutputDir,
  validateSafeCleanOutputDir,
} from "./discovery.ts";
import {
  buildDockerImage,
  checkDockerDaemon,
  hasDockerImage,
  resetOutputDirectory,
  runVb6RosettaContainer,
} from "./docker.ts";
import { describeExitCode, openInBrowser, summarizeReport } from "./report.ts";
import type {
  AnalysisMode,
  CommandRunner,
  Encoding,
  PresetId,
  PresetOptions,
  PromptAdapter,
  PromptMultiSelectOptions,
  PromptSelectOptions,
  ReportSummary,
  ResolvedInput,
  RunConfig,
  Target,
} from "./types.ts";

export interface WizardDeps {
  prompts: PromptAdapter;
  runner: CommandRunner;
  repoRoot: string;
  cwd: string;
  image: string;
  platform: NodeJS.Platform;
  fileExists?: (filePath: string) => boolean;
}

type ExtraFlag = "includeSource" | "exportSource" | "exportAssets";

const ENCODING_OPTIONS: Array<{ value: Encoding; label: string; hint: string }> = [
  { value: "cp932", label: "cp932（Shift_JIS / Windows-31J）", hint: "日本語 VB6 の標準" },
  { value: "utf-8", label: "utf-8", hint: "同梱サンプル・UTF-8 変換済みソース" },
  { value: "windows-1252", label: "windows-1252", hint: "西欧語 VB6 ソース" },
  { value: "gbk", label: "gbk", hint: "簡体字中国語 VB6 ソース" },
];

const MODE_OPTIONS: Array<{ value: AnalysisMode; label: string; hint: string }> = [
  { value: "hybrid", label: "hybrid（既定・推奨）", hint: "AST 優先、失敗時は正規表現で補完" },
  { value: "strict", label: "strict", hint: "AST 解析のみ（失敗と診断をそのまま記録）" },
  { value: "regex", label: "regex", hint: "コード部を正規表現のみで高速解析" },
];

const TARGET_OPTIONS: readonly { value: Target; label: string; hint: string }[] = [
  { value: "html-xp", label: "html-xp", hint: "XP.css 風 HTML 画面設計書" },
  { value: "wpf-xaml", label: "wpf-xaml", hint: "WPF XAML 叩き台と移植課題レポート" },
  { value: "logic-md", label: "logic-md", hint: "移植用ロジック仕様書 Markdown" },
];

const EXTRA_FLAG_OPTIONS: readonly { value: ExtraFlag; label: string; hint: string }[] = [
  { value: "includeSource", label: "--include-source", hint: "ロジック MD に元コード抜粋を掲載" },
  {
    value: "exportSource",
    label: "--export-source",
    hint: "入力ソースを UTF-8・LF に正規化して source/ へ出力",
  },
  {
    value: "exportAssets",
    label: "--export-assets",
    hint: "参照される .frx / .ctx と対応画像を migration/resources/ へ出力",
  },
];

export function createClackPromptAdapter(): PromptAdapter {
  return {
    cancelSymbol: CANCEL_SYMBOL,
    isCancel,
    intro,
    outro,
    cancel,
    note,
    log: {
      info: log.info,
      success: log.success,
      warn: log.warn,
      error: log.error,
    },
    text: (options) => text(options),
    select: <T extends string>(options: PromptSelectOptions<T>) =>
      select<string>({
        message: options.message,
        initialValue: options.initialValue,
        options: options.options.map((opt) => ({
          value: opt.value,
          label: opt.label,
          hint: opt.hint,
        })),
      }) as Promise<T | symbol>,
    multiselect: <T extends string>(options: PromptMultiSelectOptions<T>) =>
      multiselect<string>({
        message: options.message,
        initialValues: options.initialValues,
        required: options.required,
        options: options.options.map((opt) => ({
          value: opt.value,
          label: opt.label,
          hint: opt.hint,
        })),
      }) as Promise<T[] | symbol>,
    confirm: (options) => confirm(options),
  };
}

function handleCancel(prompts: PromptAdapter): number {
  prompts.cancel("操作をキャンセルしました。");
  return 0;
}

function formatReportSummary(summary: ReportSummary): string {
  const lines: string[] = [];
  if (summary.toolVersion) {
    lines.push(`ツールバージョン: ${summary.toolVersion}`);
  }
  if (summary.projectName) {
    lines.push(`プロジェクト名: ${summary.projectName}`);
  }
  if (summary.forms !== null) {
    lines.push(`フォーム数: ${summary.forms}`);
  }
  lines.push(
    `解析ファイル: ${summary.analyzedFiles} / 失敗: ${summary.failedFiles} / スキップ: ${summary.skippedFiles}`,
  );
  lines.push(
    `正規表現フォールバック: ${summary.regexFallbackFiles} ファイル（${summary.regexFallbackCount} 件）`,
  );
  const statusParts = [
    `ok=${summary.statusCounts.ok}`,
    `fallback=${summary.statusCounts.fallback}`,
    `skipped=${summary.statusCounts.skipped}`,
    `error=${summary.statusCounts.error}`,
  ];
  if (summary.statusCounts.other > 0) {
    statusParts.push(`other=${summary.statusCounts.other}`);
  }
  lines.push(`ステータス集計: ${statusParts.join(", ")}`);
  return lines.join("\n");
}

function formatExtraFlags(options: PresetOptions): string {
  const flags: string[] = [];
  if (options.includeSource) {
    flags.push("--include-source");
  }
  if (options.exportSource) {
    flags.push("--export-source");
  }
  if (options.exportAssets) {
    flags.push("--export-assets");
  }
  return flags.length > 0 ? flags.join(", ") : "なし";
}

function formatSummaryNote(config: RunConfig): string {
  const commandText = formatCommandForDisplay("docker", buildDockerRunArgs(config));
  const lines = [
    `入力: ${config.input.hostFilePath}`,
    `種別: ${config.input.isProject ? "プロジェクト (.vbp)" : "単体画面 (.frm / .ctl)"}`,
    `文字コード: ${config.encoding}`,
    `出力先: ${config.outputDir}`,
  ];
  if (config.cleanOutput) {
    lines.push("既存出力: 削除して新規作成");
  }
  lines.push(
    `Docker イメージ: ${config.image}`,
    `解析モード: ${config.mode}`,
    `ターゲット: ${config.targets.join(", ")}`,
    `追加フラグ: ${formatExtraFlags(config)}`,
    "",
    "実行コマンド（--network none / 入力 readonly）:",
    commandText,
  );
  return lines.join("\n");
}

async function ensureDockerImage(deps: WizardDeps): Promise<number | null> {
  const { prompts, runner, repoRoot, image } = deps;
  const exists = hasDockerImage(runner, image);

  if (!exists) {
    const shouldBuild = await prompts.confirm({
      message: `Docker イメージ「${image}」が見つかりません。このリポジトリから自動ビルドしますか？`,
      initialValue: true,
    });
    if (prompts.isCancel(shouldBuild)) {
      return handleCancel(prompts);
    }
    if (!shouldBuild) {
      prompts.outro("イメージのビルドをスキップして終了しました。");
      return 0;
    }
    prompts.log.info(`Docker イメージをビルドしています: ${image}`);
    const buildExit = buildDockerImage(runner, repoRoot, image);
    if (buildExit !== 0) {
      prompts.log.error(`Docker イメージのビルドに失敗しました（終了コード ${buildExit}）。`);
      prompts.outro("エラーを確認してから再実行してください。");
      return buildExit;
    }
    prompts.log.success(`Docker イメージをビルドしました: ${image}`);
    return null;
  }

  const imageAction = await prompts.select<"use" | "rebuild">({
    message: `既存の Docker イメージ「${image}」が見つかりました。どうしますか？`,
    initialValue: "use",
    options: [
      { value: "use", label: "既存イメージをそのまま使う" },
      { value: "rebuild", label: "最新ソースから再ビルドする" },
    ],
  });
  if (prompts.isCancel(imageAction)) {
    return handleCancel(prompts);
  }
  if (imageAction === "rebuild") {
    prompts.log.info(`Docker イメージを再ビルドしています: ${image}`);
    const buildExit = buildDockerImage(runner, repoRoot, image);
    if (buildExit !== 0) {
      prompts.log.error(`Docker イメージの再ビルドに失敗しました（終了コード ${buildExit}）。`);
      prompts.outro("エラーを確認してから再実行してください。");
      return buildExit;
    }
    prompts.log.success(`Docker イメージを再ビルドしました: ${image}`);
  }
  return null;
}

async function promptForUserInput(
  prompts: PromptAdapter,
  cwd: string,
): Promise<ResolvedInput | symbol> {
  while (true) {
    const rawPath = await prompts.text({
      message: "VB6 のファイル（.vbp / .frm / .ctl）またはフォルダのパスを入力してください",
      placeholder: "./path/to/Project.vbp",
      validate: (value) => {
        const cleaned = stripSurroundingQuotes(value ?? "");
        if (cleaned.length === 0) {
          return "パスを入力してください。";
        }
        const resolved = path.resolve(cwd, cleaned);
        if (resolved.includes(",")) {
          return "Docker の --mount 制約により、パスにカンマ（,）は含められません。";
        }
        if (!fs.existsSync(resolved)) {
          return `パスが見つかりません: ${resolved}`;
        }
        return undefined;
      },
    });
    if (prompts.isCancel(rawPath)) {
      return rawPath;
    }

    const cleanedPath = stripSurroundingQuotes(rawPath);
    const absPath = path.resolve(cwd, cleanedPath);
    let stat: fs.Stats;
    try {
      stat = fs.statSync(absPath);
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      prompts.log.error(`パスを確認できませんでした: ${message}`);
      continue;
    }

    if (stat.isFile()) {
      try {
        return resolveInputFile(absPath);
      } catch (error) {
        const message = error instanceof Error ? error.message : String(error);
        prompts.log.warn(message);
        continue;
      }
    }

    if (stat.isDirectory()) {
      const candidates = discoverVb6Inputs(absPath);
      if (candidates.length === 0) {
        prompts.log.warn("指定フォルダ内に .vbp / .frm / .ctl が見つかりませんでした。");
        continue;
      }
      const selected = await prompts.select<string>({
        message: "解析する VB6 ファイルを選択してください（.vbp 優先）",
        options: candidates.map((candidate) => {
          const rel = path.relative(absPath, candidate).split(path.sep).join("/");
          const isProject = candidate.toLowerCase().endsWith(".vbp");
          return {
            value: candidate,
            label: rel,
            hint: isProject ? "プロジェクト" : "画面 / コントロール",
          };
        }),
      });
      if (prompts.isCancel(selected)) {
        return selected;
      }
      return resolveInputFile(selected);
    }

    prompts.log.warn("通常ファイルまたはフォルダを指定してください。");
  }
}

interface OutputDirSelection {
  outputDir: string;
  cleanOutput: boolean;
}

async function promptForOutputDir(
  prompts: PromptAdapter,
  cwd: string,
  stem: string,
  protectedDirs: readonly string[],
): Promise<OutputDirSelection | symbol> {
  const defaultOutput = suggestDefaultOutputDir(cwd, stem);
  while (true) {
    const rawOutput = await prompts.text({
      message: "出力先ディレクトリを入力してください",
      initialValue: defaultOutput,
      defaultValue: defaultOutput,
      validate: (value) => {
        const cleaned = stripSurroundingQuotes(value ?? "");
        if (cleaned.length === 0) {
          return "出力先ディレクトリを入力してください。";
        }
        const resolved = path.resolve(cwd, cleaned);
        if (resolved.includes(",")) {
          return "Docker の --mount 制約により、パスにカンマ（,）は含められません。";
        }
        if (fs.existsSync(resolved) && !fs.statSync(resolved).isDirectory()) {
          return `出力先パスは既に通常ファイルとして存在します: ${resolved}`;
        }
        return undefined;
      },
    });
    if (prompts.isCancel(rawOutput)) {
      return rawOutput;
    }

    const outputDir = path.resolve(cwd, stripSurroundingQuotes(rawOutput));
    if (hasExistingEntries(outputDir)) {
      const unsafeReason = validateSafeCleanOutputDir(outputDir, protectedDirs);
      if (unsafeReason !== null) {
        prompts.log.warn(unsafeReason);
        continue;
      }
      const shouldClean = await prompts.confirm({
        message: `出力先「${outputDir}」には既存ファイルがあります。実行時に既存内容を削除して新規に作り直しますか？`,
        initialValue: false,
      });
      if (prompts.isCancel(shouldClean)) {
        return shouldClean;
      }
      if (!shouldClean) {
        continue;
      }
      return { outputDir, cleanOutput: true };
    }
    return { outputDir, cleanOutput: false };
  }
}

async function promptForPresetOptions(prompts: PromptAdapter): Promise<PresetOptions | symbol> {
  const presetId = await prompts.select<PresetId>({
    message: "出力プリセットを選択してください",
    initialValue: "standard-full",
    options: [
      ...PRESETS.map((preset) => ({
        value: preset.id,
        label: preset.label,
        hint: preset.hint,
      })),
      {
        value: "custom",
        label: "カスタム設定",
        hint: "--mode・--targets・追加フラグを個別に選択",
      },
    ],
  });
  if (prompts.isCancel(presetId)) {
    return presetId;
  }

  if (presetId !== "custom") {
    return resolvePresetOptions(presetId);
  }

  const mode = await prompts.select<AnalysisMode>({
    message: "解析モード（--mode）を選択してください",
    initialValue: "hybrid",
    options: MODE_OPTIONS,
  });
  if (prompts.isCancel(mode)) {
    return mode;
  }

  const targets = await prompts.multiselect<Target>({
    message: "生成ターゲット（--targets）を選択してください（1 つ以上必須）",
    options: TARGET_OPTIONS,
    initialValues: ["html-xp", "wpf-xaml", "logic-md"],
    required: true,
  });
  if (prompts.isCancel(targets)) {
    return targets;
  }

  const extraFlags = await prompts.multiselect<ExtraFlag>({
    message: "追加オプションを選択してください（任意）",
    options: EXTRA_FLAG_OPTIONS,
    required: false,
  });
  if (prompts.isCancel(extraFlags)) {
    return extraFlags;
  }

  return {
    mode,
    targets: [...targets],
    includeSource: extraFlags.includes("includeSource"),
    exportSource: extraFlags.includes("exportSource"),
    exportAssets: extraFlags.includes("exportAssets"),
  };
}

export async function runInteractiveWizard(deps: WizardDeps): Promise<number> {
  const { prompts, runner, repoRoot, cwd, image, platform } = deps;
  const fileExists = deps.fileExists ?? fs.existsSync;

  prompts.intro("VB6Rosetta 対話型 Docker CLI");

  const daemon = checkDockerDaemon(runner);
  if (!daemon.ok) {
    prompts.log.error(`Docker デーモンに接続できませんでした: ${daemon.detail}`);
    prompts.note(
      "Docker Desktop（または dockerd）を起動してから、もう一度実行してください。",
      "Docker 起動の確認",
    );
    prompts.outro("処理を終了しました。");
    return 1;
  }
  prompts.log.success(`Docker 接続確認: ${daemon.detail}`);

  const imageResult = await ensureDockerImage(deps);
  if (imageResult !== null) {
    return imageResult;
  }

  const sourceKind = await prompts.select<"user" | "sample">({
    message: "解析する入力を選択してください",
    initialValue: "user",
    options: [
      { value: "user", label: "自分の VB6 プロジェクト／フォームを指定" },
      { value: "sample", label: "同梱サンプル（src/test/resources/frmSample.frm）で試す" },
    ],
  });
  if (prompts.isCancel(sourceKind)) {
    return handleCancel(prompts);
  }

  let resolvedInput: ResolvedInput;
  if (sourceKind === "sample") {
    try {
      resolvedInput = resolveSampleInput(repoRoot);
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      prompts.log.error(message);
      prompts.outro("処理を終了しました。");
      return 1;
    }
  } else {
    const selected = await promptForUserInput(prompts, cwd);
    if (prompts.isCancel(selected)) {
      return handleCancel(prompts);
    }
    resolvedInput = selected;
  }

  const encoding = await prompts.select<Encoding>({
    message: "入力ファイルの文字コード（--encoding）を選択してください",
    initialValue: sourceKind === "sample" ? "utf-8" : "cp932",
    options: ENCODING_OPTIONS,
  });
  if (prompts.isCancel(encoding)) {
    return handleCancel(prompts);
  }

  const protectedDirs = [cwd, repoRoot, resolvedInput.mountDir];
  const outputSelection = await promptForOutputDir(
    prompts,
    cwd,
    resolvedInput.stem,
    protectedDirs,
  );
  if (prompts.isCancel(outputSelection)) {
    return handleCancel(prompts);
  }

  const presetOptions = await promptForPresetOptions(prompts);
  if (prompts.isCancel(presetOptions)) {
    return handleCancel(prompts);
  }

  const config: RunConfig = {
    image,
    input: resolvedInput,
    outputDir: outputSelection.outputDir,
    encoding,
    mode: presetOptions.mode,
    targets: presetOptions.targets,
    includeSource: presetOptions.includeSource,
    exportSource: presetOptions.exportSource,
    exportAssets: presetOptions.exportAssets,
    cleanOutput: outputSelection.cleanOutput,
  };

  prompts.note(formatSummaryNote(config), "実行内容の確認");

  const shouldRun = await prompts.confirm({
    message: "この内容で Docker コンテナを実行しますか？",
    initialValue: true,
  });
  if (prompts.isCancel(shouldRun)) {
    return handleCancel(prompts);
  }
  if (!shouldRun) {
    prompts.cancel("実行を中止しました。");
    return 0;
  }

  if (config.cleanOutput) {
    prompts.log.info(`既存の出力先を削除して新規作成します: ${config.outputDir}`);
    try {
      resetOutputDirectory(config.outputDir, protectedDirs);
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      prompts.log.error(`出力先の初期化に失敗しました: ${message}`);
      prompts.outro("処理を終了しました。");
      return 1;
    }
  }

  prompts.log.info(
    `Docker コンテナを起動して解析を開始します（対象: ${config.input.containerRelativePath} / イメージ: ${config.image}）...`,
  );
  const exitCode = runVb6RosettaContainer(runner, config);
  const exitMessage = describeExitCode(exitCode);
  if (exitCode === 0) {
    prompts.log.success(exitMessage);
  } else {
    prompts.log.error(exitMessage);
  }

  const summary = summarizeReport(config.outputDir);
  if (summary) {
    prompts.note(formatReportSummary(summary), "report.json 要約");
  }

  const primaryOutput = resolvePrimaryOutputFile(
    config.outputDir,
    resolvedInput.stem,
    resolvedInput.isProject,
    config.targets,
  );
  if (fileExists(primaryOutput)) {
    const shouldOpen = await prompts.confirm({
      message: `生成結果（${primaryOutput}）をブラウザーで開きますか？`,
      initialValue: true,
    });
    if (prompts.isCancel(shouldOpen)) {
      prompts.cancel("ブラウザー起動をキャンセルしました。");
      return exitCode;
    }
    if (shouldOpen) {
      const opened = openInBrowser(primaryOutput, platform, runner);
      if (!opened) {
        prompts.log.warn(
          `ブラウザーを自動起動できませんでした。手動で開いてください: ${primaryOutput}`,
        );
      }
    }
  }

  prompts.outro(
    exitCode === 0
      ? `出力先: ${config.outputDir}`
      : `終了コード ${exitCode}（出力先: ${config.outputDir}）`,
  );
  return exitCode;
}
