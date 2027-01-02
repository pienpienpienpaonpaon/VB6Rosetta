import { spawnSync } from "node:child_process";
import fs from "node:fs";
import { buildDockerBuildArgs, buildDockerRunArgs } from "./command.ts";
import { validateSafeCleanOutputDir } from "./discovery.ts";
import type { CommandResult, CommandRunOptions, CommandRunner, RunConfig } from "./types.ts";

export function createSpawnCommandRunner(): CommandRunner {
  return (command: string, args: readonly string[], options?: CommandRunOptions): CommandResult => {
    const result = spawnSync(command, [...args], {
      shell: false,
      stdio: options?.stdio ?? "pipe",
      cwd: options?.cwd,
      encoding: "utf8",
    });
    return {
      status: result.status,
      stdout: typeof result.stdout === "string" ? result.stdout : "",
      stderr: typeof result.stderr === "string" ? result.stderr : "",
      error: result.error,
    };
  };
}

export function checkDockerDaemon(runner: CommandRunner): { ok: boolean; detail: string } {
  const result = runner("docker", ["info", "--format", "{{.ServerVersion}}"], { stdio: "pipe" });
  if (result.error) {
    return {
      ok: false,
      detail: `docker コマンドを実行できませんでした: ${result.error.message}`,
    };
  }
  if (result.status !== 0) {
    const detail = result.stderr.trim() || result.stdout.trim() || `終了コード ${result.status}`;
    return {
      ok: false,
      detail,
    };
  }
  const version = result.stdout.trim();
  return {
    ok: true,
    detail: version.length > 0 ? `Docker Server ${version}` : "Docker デーモン稼働中",
  };
}

export function hasDockerImage(runner: CommandRunner, image: string): boolean {
  const result = runner("docker", ["image", "inspect", image], { stdio: "pipe" });
  return !result.error && result.status === 0;
}

export function buildDockerImage(runner: CommandRunner, repoRoot: string, image: string): number {
  const args = buildDockerBuildArgs(repoRoot, image);
  const result = runner("docker", args, { stdio: "inherit" });
  return result.status ?? 1;
}

export function resetOutputDirectory(outputDir: string, protectedDirs: readonly string[]): void {
  const reason = validateSafeCleanOutputDir(outputDir, protectedDirs);
  if (reason !== null) {
    throw new Error(reason);
  }
  fs.rmSync(outputDir, { recursive: true, force: true });
  fs.mkdirSync(outputDir, { recursive: true });
}

export function runVb6RosettaContainer(runner: CommandRunner, config: RunConfig): number {
  fs.mkdirSync(config.outputDir, { recursive: true });
  const args = buildDockerRunArgs(config);
  const result = runner("docker", args, { stdio: "inherit" });
  return result.status ?? 1;
}
