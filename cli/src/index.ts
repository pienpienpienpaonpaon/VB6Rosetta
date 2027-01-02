import path from "node:path";
import { fileURLToPath } from "node:url";
import { DEFAULT_IMAGE } from "./command.ts";
import { createSpawnCommandRunner } from "./docker.ts";
import { createClackPromptAdapter, runInteractiveWizard } from "./prompts.ts";

export interface CliArgs {
  help: boolean;
  image: string;
}

const USAGE = [
  "Usage: node src/index.ts [--image <docker-image>] [--help]",
  "",
  "Options:",
  `  --image <name>  使用する Docker イメージ名（既定: ${DEFAULT_IMAGE}）`,
  "  --help, -h      このヘルプを表示して終了",
].join("\n");

export function parseCliArgs(args: readonly string[]): CliArgs {
  let help = false;
  let image: string | undefined;

  for (let index = 0; index < args.length; index += 1) {
    const arg = args[index];
    if (arg === "--help" || arg === "-h") {
      help = true;
      continue;
    }
    if (arg === "--image") {
      if (image !== undefined) {
        throw new Error("--image が重複して指定されています。");
      }
      const next = args[index + 1];
      if (!next || next.startsWith("-") || next.trim().length === 0) {
        throw new Error("--image の値が必要です。");
      }
      image = next;
      index += 1;
      continue;
    }
    throw new Error(`不明なオプションです: ${arg}`);
  }

  return {
    help,
    image: image ?? DEFAULT_IMAGE,
  };
}

export async function main(argv: readonly string[] = process.argv.slice(2)): Promise<number> {
  let parsed: CliArgs;
  try {
    parsed = parseCliArgs(argv);
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    console.error(`${message}\n\n${USAGE}`);
    return 2;
  }

  if (parsed.help) {
    console.log(USAGE);
    return 0;
  }

  const repoRoot = path.resolve(import.meta.dirname, "..", "..");
  return runInteractiveWizard({
    prompts: createClackPromptAdapter(),
    runner: createSpawnCommandRunner(),
    repoRoot,
    cwd: process.cwd(),
    image: parsed.image,
    platform: process.platform,
  });
}

const isDirectExecution =
  process.argv[1] !== undefined && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectExecution) {
  const exitCode = await main();
  process.exitCode = exitCode;
}
