import fs from "node:fs";
import path from "node:path";
import type { CommandRunner, ReportSummary } from "./types.ts";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function asNullableString(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

function asNullableNumber(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function asCount(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) ? value : 0;
}

export function summarizeReport(outputDir: string): ReportSummary | null {
  const reportPath = path.join(outputDir, "report.json");
  if (!fs.existsSync(reportPath)) {
    return null;
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(fs.readFileSync(reportPath, "utf8"));
  } catch {
    return null;
  }

  if (!isRecord(parsed)) {
    return null;
  }

  const summary = isRecord(parsed.summary) ? parsed.summary : {};
  const files = Array.isArray(parsed.files) ? parsed.files : [];

  let ok = 0;
  let fallback = 0;
  let skipped = 0;
  let error = 0;
  let other = 0;

  for (const file of files) {
    if (!isRecord(file)) {
      other += 1;
      continue;
    }
    if (file.status === "ok") {
      ok += 1;
    } else if (file.status === "fallback") {
      fallback += 1;
    } else if (file.status === "skipped") {
      skipped += 1;
    } else if (file.status === "error") {
      error += 1;
    } else {
      other += 1;
    }
  }

  return {
    toolVersion: asNullableString(parsed.toolVersion),
    projectName: asNullableString(parsed.projectName),
    forms: asNullableNumber(summary.forms),
    analyzedFiles: asCount(summary.analyzedFiles),
    failedFiles: asCount(summary.failedFiles),
    skippedFiles: asCount(summary.skippedFiles),
    regexFallbackFiles: asCount(summary.regexFallbackFiles),
    regexFallbackCount: asCount(summary.regexFallbackCount),
    statusCounts: { ok, fallback, skipped, error, other },
  };
}

export function describeExitCode(exitCode: number): string {
  switch (exitCode) {
    case 0:
      return "正常終了しました（終了コード 0）。";
    case 1:
      return "解析または入出力処理でエラーが発生しました（終了コード 1）。出力ログと report.json を確認してください。";
    case 2:
      return "CLI オプションの指定に誤りがあります（終了コード 2）。";
    default:
      return `予期しない終了コードで終了しました（終了コード ${exitCode}）。`;
  }
}

export function buildBrowserOpenCommand(
  filePath: string,
  platform: NodeJS.Platform,
): { command: string; args: string[] } | null {
  switch (platform) {
    case "win32":
      return { command: "cmd", args: ["/c", "start", "", filePath] };
    case "darwin":
      return { command: "open", args: [filePath] };
    case "linux":
      return { command: "xdg-open", args: [filePath] };
    default:
      return null;
  }
}

export function openInBrowser(
  filePath: string,
  platform: NodeJS.Platform,
  runner: CommandRunner,
): boolean {
  const openCmd = buildBrowserOpenCommand(filePath, platform);
  if (!openCmd) {
    return false;
  }
  try {
    const result = runner(openCmd.command, openCmd.args, { stdio: "pipe" });
    return !result.error && result.status === 0;
  } catch {
    return false;
  }
}
