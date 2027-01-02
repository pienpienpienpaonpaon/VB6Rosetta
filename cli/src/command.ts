import path from "node:path";
import type { PresetDefinition, PresetId, PresetOptions, RunConfig, Target } from "./types.ts";

export const DEFAULT_IMAGE = "vb6rosetta:latest";

export const PRESETS: readonly PresetDefinition[] = [
  {
    id: "standard-full",
    label: "標準変換（フル出力・おすすめ）",
    hint: "hybrid / 全ターゲット / ソース抜粋・エクスポート・資産出力すべて有効",
    options: {
      mode: "hybrid",
      targets: ["html-xp", "wpf-xaml", "logic-md"],
      includeSource: true,
      exportSource: true,
      exportAssets: true,
    },
  },
  {
    id: "standard-light",
    label: "標準変換（軽量）",
    hint: "hybrid / 全ターゲット / 追加エクスポートなし",
    options: {
      mode: "hybrid",
      targets: ["html-xp", "wpf-xaml", "logic-md"],
      includeSource: false,
      exportSource: false,
      exportAssets: false,
    },
  },
  {
    id: "fast-inventory",
    label: "高速棚卸し",
    hint: "regex / html-xp のみ / 追加エクスポートなし",
    options: {
      mode: "regex",
      targets: ["html-xp"],
      includeSource: false,
      exportSource: false,
      exportAssets: false,
    },
  },
  {
    id: "strict-check",
    label: "厳密 AST チェック",
    hint: "strict / 全ターゲット / 追加エクスポートなし",
    options: {
      mode: "strict",
      targets: ["html-xp", "wpf-xaml", "logic-md"],
      includeSource: false,
      exportSource: false,
      exportAssets: false,
    },
  },
] as const;

export function resolvePresetOptions(presetId: Exclude<PresetId, "custom">): PresetOptions {
  const preset = PRESETS.find((item) => item.id === presetId);
  if (!preset) {
    throw new Error(`未対応のプリセットです: ${presetId}`);
  }
  return {
    mode: preset.options.mode,
    targets: [...preset.options.targets],
    includeSource: preset.options.includeSource,
    exportSource: preset.options.exportSource,
    exportAssets: preset.options.exportAssets,
  };
}

export function buildDockerBuildArgs(repoRoot: string, image: string): string[] {
  return ["build", "--load", "--tag", image, path.resolve(repoRoot)];
}

function validateMountDir(label: string, dirPath: string): void {
  if (!path.isAbsolute(dirPath)) {
    throw new Error(`${label}は絶対パスで指定してください: ${dirPath}`);
  }
  if (dirPath.includes(",")) {
    throw new Error(
      `${label}にカンマ（,）を含めることはできません（Docker の --mount 解析が壊れるため）: ${dirPath}`,
    );
  }
}

function validateContainerRelPath(relPath: string): void {
  if (relPath.length === 0 || relPath.startsWith("/") || relPath.includes("\\")) {
    throw new Error(`コンテナ内の相対入力パスが不正です: ${relPath}`);
  }
  if (relPath.split("/").some((segment) => segment.length === 0 || segment === "..")) {
    throw new Error(`コンテナ内の相対入力パスが不正です: ${relPath}`);
  }
}

export function buildDockerRunArgs(config: RunConfig): string[] {
  if (config.targets.length === 0) {
    throw new Error("--targets には 1 つ以上のターゲットを指定してください。");
  }
  validateMountDir("入力マウントディレクトリ", config.input.mountDir);
  validateMountDir("出力ディレクトリ", config.outputDir);
  validateContainerRelPath(config.input.containerRelativePath);

  const args: string[] = [
    "run",
    "--rm",
    "--network",
    "none",
    "--mount",
    `type=bind,source=${config.input.mountDir},target=/workspace/in,readonly`,
    "--mount",
    `type=bind,source=${config.outputDir},target=/workspace/out`,
    config.image,
    "--input",
    `/workspace/in/${config.input.containerRelativePath}`,
    "--output",
    "/workspace/out",
    "--encoding",
    config.encoding,
    "--mode",
    config.mode,
    "--targets",
    config.targets.join(","),
  ];

  if (config.includeSource) {
    args.push("--include-source");
  }
  if (config.exportSource) {
    args.push("--export-source");
  }
  if (config.exportAssets) {
    args.push("--export-assets");
  }

  return args;
}

const NEEDS_QUOTE_PATTERN = /[\s"'$`\\;|&<>()]/u;

function quoteArgForDisplay(arg: string): string {
  if (arg.length === 0) {
    return '""';
  }
  if (!NEEDS_QUOTE_PATTERN.test(arg)) {
    return arg;
  }
  return `"${arg.replaceAll('"', '\\"')}"`;
}

export function formatCommandForDisplay(binary: string, args: readonly string[]): string {
  return [binary, ...args].map(quoteArgForDisplay).join(" ");
}

export function resolvePrimaryOutputFile(
  outputDir: string,
  stem: string,
  isProject: boolean,
  targets: readonly Target[],
): string {
  if (isProject) {
    return path.join(outputDir, "index.html");
  }
  if (targets.includes("html-xp")) {
    return path.join(outputDir, "html", `${stem}.html`);
  }
  if (targets.includes("logic-md")) {
    return path.join(outputDir, "logic", `${stem}_logic.html`);
  }
  if (targets.includes("wpf-xaml")) {
    return path.join(outputDir, "xaml", `${stem}.xaml.html`);
  }
  return path.join(outputDir, "report.json");
}
