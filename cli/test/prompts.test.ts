import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { runInteractiveWizard } from "../src/prompts.ts";
import type { CommandResult, CommandRunner, PromptAdapter } from "../src/types.ts";

const TEST_CANCEL = Symbol("TEST_CANCEL");

interface MockPromptState {
  texts: Array<string | symbol>;
  selects: Array<string | symbol>;
  multiselects: Array<string[] | symbol>;
  confirms: Array<boolean | symbol>;
  notes: Array<{ title?: string; message: string }>;
  logs: Array<{ level: string; message: string }>;
  cancelled: string[];
  outros: string[];
}

function createMockPrompts(overrides?: Partial<MockPromptState>): {
  prompts: PromptAdapter;
  state: MockPromptState;
  textValidators: Array<(value: string | undefined) => string | undefined>;
} {
  const state: MockPromptState = {
    texts: [...(overrides?.texts ?? [])],
    selects: [...(overrides?.selects ?? [])],
    multiselects: [...(overrides?.multiselects ?? [])],
    confirms: [...(overrides?.confirms ?? [])],
    notes: [],
    logs: [],
    cancelled: [],
    outros: [],
  };

  function next<T>(queue: T[], label: string): T {
    if (queue.length === 0) {
      throw new Error(`テスト用モック応答が不足しています: ${label}`);
    }
    return queue.shift() as T;
  }

  const textValidators: Array<(value: string | undefined) => string | undefined> = [];
  const prompts: PromptAdapter = {
    cancelSymbol: TEST_CANCEL,
    isCancel: (value: unknown): value is symbol => value === TEST_CANCEL,
    intro: () => {},
    outro: (message) => {
      state.outros.push(message);
    },
    cancel: (message) => {
      state.cancelled.push(message);
    },
    note: (message, title) => {
      state.notes.push({ message, title });
    },
    log: {
      info: (message) => {
        state.logs.push({ level: "info", message });
      },
      success: (message) => {
        state.logs.push({ level: "success", message });
      },
      warn: (message) => {
        state.logs.push({ level: "warn", message });
      },
      error: (message) => {
        state.logs.push({ level: "error", message });
      },
    },
    text: async (options) => {
      if (options.validate) {
        textValidators.push(options.validate);
      }
      return next(state.texts, "text");
    },
    select: async <T extends string>() => next(state.selects, "select") as T | symbol,
    multiselect: async <T extends string>() =>
      next(state.multiselects, "multiselect") as T[] | symbol,
    confirm: async () => next(state.confirms, "confirm"),
  };

  return { prompts, state, textValidators };
}

function makeTempDir(t: test.TestContext): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "vb6rosetta-cli-test-"));
  t.after(() => {
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return dir;
}

function createDockerRunner(options?: {
  daemonOk?: boolean;
  imageExists?: boolean;
  buildExit?: number;
  runExit?: number;
}): { runner: CommandRunner; calls: Array<{ command: string; args: readonly string[] }> } {
  const calls: Array<{ command: string; args: readonly string[] }> = [];
  const runner: CommandRunner = (command, args): CommandResult => {
    calls.push({ command, args });
    if (args[0] === "info") {
      return options?.daemonOk === false
        ? { status: 1, stdout: "", stderr: "daemon down" }
        : { status: 0, stdout: "28.1.0\n", stderr: "" };
    }
    if (args[0] === "image" && args[1] === "inspect") {
      return options?.imageExists === false
        ? { status: 1, stdout: "", stderr: "missing" }
        : { status: 0, stdout: "[]", stderr: "" };
    }
    if (args[0] === "build") {
      return { status: options?.buildExit ?? 0, stdout: "", stderr: "" };
    }
    if (args[0] === "run") {
      return { status: options?.runExit ?? 0, stdout: "", stderr: "" };
    }
    return { status: 0, stdout: "", stderr: "" };
  };
  return { runner, calls };
}

test("wizard standard-full flow enables all targets and export flags", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "App.vbp");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [`"${inputFile}"`, outDir],
    confirms: [true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(runCall.args.includes("--network"), true);
  assert.equal(runCall.args.includes("none"), true);
  assert.equal(runCall.args.includes("--include-source"), true);
  assert.equal(runCall.args.includes("--export-source"), true);
  assert.equal(runCall.args.includes("--export-assets"), true);
  assert.equal(runCall.args.includes("html-xp,wpf-xaml,logic-md"), true);
});

test("wizard sample flow resolves bundled frmSample.frm", async (t) => {
  const repoRoot = path.resolve(import.meta.dirname, "..", "..");
  const cwd = makeTempDir(t);
  const outDir = path.join(cwd, "sample-out");

  const { prompts } = createMockPrompts({
    selects: ["use", "sample", "utf-8", "standard-light"],
    texts: [outDir],
    confirms: [true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot,
    cwd,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(runCall.args.includes("/workspace/in/frmSample.frm"), true);
  assert.equal(runCall.args.includes("utf-8"), true);
  assert.equal(runCall.args.includes("--include-source"), false);
});

test("wizard discovers inputs in a directory and prompts selection", async (t) => {
  const root = makeTempDir(t);
  const projectDir = path.join(root, "legacy");
  const outDir = path.join(root, "out");
  fs.mkdirSync(projectDir, { recursive: true });
  const vbpPath = path.join(projectDir, "Main.vbp");
  fs.writeFileSync(vbpPath, "", "utf8");
  fs.writeFileSync(path.join(projectDir, "Form1.frm"), "", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["use", "user", vbpPath, "cp932", "fast-inventory"],
    texts: [projectDir, outDir],
    confirms: [true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(runCall.args.includes("/workspace/in/Main.vbp"), true);
  assert.equal(runCall.args.includes("regex"), true);
});

test("wizard custom preset applies chosen mode, targets, and extra flags", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "Form1.frm");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["use", "user", "cp932", "custom", "strict"],
    multiselects: [
      ["wpf-xaml", "logic-md"],
      ["includeSource", "exportAssets"],
    ],
    texts: [inputFile, outDir],
    confirms: [true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(runCall.args.includes("strict"), true);
  assert.equal(runCall.args.includes("wpf-xaml,logic-md"), true);
  assert.equal(runCall.args.includes("--include-source"), true);
  assert.equal(runCall.args.includes("--export-source"), false);
  assert.equal(runCall.args.includes("--export-assets"), true);
});

test("wizard auto-builds missing docker image before running", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "Form1.frm");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["user", "cp932", "fast-inventory"],
    texts: [inputFile, outDir],
    confirms: [true, true],
  });
  const { runner, calls } = createDockerRunner({ imageExists: false });

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  assert.equal(
    calls.some((c) => c.args[0] === "build"),
    true,
  );
  assert.equal(
    calls.some((c) => c.args[0] === "run"),
    true,
  );
});

test("wizard returns 0 on cancel without launching container", async (t) => {
  const root = makeTempDir(t);
  const { prompts, state } = createMockPrompts({
    selects: ["use", TEST_CANCEL],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
  });

  assert.equal(exitCode, 0);
  assert.equal(state.cancelled.length, 1);
  assert.equal(
    calls.some((c) => c.args[0] === "run"),
    false,
  );
});

test("wizard returns 1 when docker daemon is unavailable", async (t) => {
  const root = makeTempDir(t);
  const { prompts, state } = createMockPrompts();
  const { runner, calls } = createDockerRunner({ daemonOk: false });

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
  });

  assert.equal(exitCode, 1);
  assert.equal(
    state.logs.some((entry) => entry.level === "error"),
    true,
  );
  assert.equal(calls.length, 1);
});

test("wizard text validators reject commas in input path and existing file as output dir", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "Form1.frm");
  const existingFile = path.join(root, "existing.txt");
  const commaDir = path.join(root, "dir,comma", "Form1.frm");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");
  fs.writeFileSync(existingFile, "x", "utf8");

  const { prompts, textValidators } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, outDir],
    confirms: [true],
  });
  const { runner } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const [inputValidator, outputValidator] = textValidators;
  assert.ok(inputValidator);
  assert.ok(outputValidator);
  assert.match(inputValidator(commaDir) ?? "", /カンマ/u);
  assert.match(outputValidator(existingFile) ?? "", /通常ファイル/u);
  assert.equal(outputValidator(outDir), undefined);
});

test("wizard logs container startup info before invoking docker run", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "App.vbp");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");

  const events: string[] = [];
  const { prompts } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, outDir],
    confirms: [true],
  });
  const baseInfo = prompts.log.info;
  prompts.log.info = (message) => {
    events.push(`info:${message}`);
    baseInfo(message);
  };

  const { runner: baseRunner } = createDockerRunner();
  const runner: CommandRunner = (command, args, options) => {
    if (args[0] === "run") {
      events.push("docker:run");
    }
    return baseRunner(command, args, options);
  };

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:custom",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  const infoIndex = events.findIndex(
    (event) =>
      event.startsWith("info:") && event.includes("App.vbp") && event.includes("vb6rosetta:custom"),
  );
  const runIndex = events.indexOf("docker:run");
  assert.notEqual(infoIndex, -1);
  assert.notEqual(runIndex, -1);
  assert.ok(infoIndex < runIndex);
});

test("wizard cleans existing output dir before docker run after final confirmation", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "App.vbp");
  const outDir = path.join(root, "out");
  fs.writeFileSync(inputFile, "", "utf8");
  fs.mkdirSync(outDir, { recursive: true });
  fs.writeFileSync(path.join(outDir, "stale.html"), "old", "utf8");

  const { prompts, state } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, outDir],
    confirms: [true, true],
  });

  let entriesAtDockerRun: string[] | null = null;
  const { runner: baseRunner } = createDockerRunner();
  const runner: CommandRunner = (command, args, options) => {
    if (args[0] === "run") {
      entriesAtDockerRun = fs.readdirSync(outDir);
    }
    return baseRunner(command, args, options);
  };

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  assert.equal(
    state.notes.some((note) => note.message.includes("削除して新規作成")),
    true,
  );
  assert.deepEqual(entriesAtDockerRun, []);
  assert.equal(fs.existsSync(path.join(outDir, "stale.html")), false);
});

test("wizard keeps existing output dir when final confirmation is declined", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "App.vbp");
  const outDir = path.join(root, "out");
  const staleFile = path.join(outDir, "stale.html");
  fs.writeFileSync(inputFile, "", "utf8");
  fs.mkdirSync(outDir, { recursive: true });
  fs.writeFileSync(staleFile, "old", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, outDir],
    confirms: [true, false],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  assert.equal(fs.existsSync(staleFile), true);
  assert.equal(
    calls.some((c) => c.args[0] === "run"),
    false,
  );
});

test("wizard re-prompts when user declines cleaning existing output dir", async (t) => {
  const root = makeTempDir(t);
  const inputFile = path.join(root, "App.vbp");
  const existingOut = path.join(root, "existing-out");
  const staleFile = path.join(existingOut, "stale.html");
  const freshOut = path.join(root, "fresh-out");
  fs.writeFileSync(inputFile, "", "utf8");
  fs.mkdirSync(existingOut, { recursive: true });
  fs.writeFileSync(staleFile, "old", "utf8");

  const { prompts } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, existingOut, freshOut],
    confirms: [false, true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: root,
    cwd: root,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  assert.equal(fs.existsSync(staleFile), true);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(
    runCall.args.some((arg) => arg.includes(`source=${freshOut}`)),
    true,
  );
});

test("wizard warns and rejects protected directory when cleaning existing output dir", async (t) => {
  const root = makeTempDir(t);
  const repoDir = path.join(root, "repo");
  const workDir = path.join(root, "work");
  const inputDir = path.join(root, "input");
  const safeOut = path.join(root, "safe-out");
  fs.mkdirSync(repoDir, { recursive: true });
  fs.mkdirSync(workDir, { recursive: true });
  fs.mkdirSync(inputDir, { recursive: true });
  const inputFile = path.join(inputDir, "App.vbp");
  fs.writeFileSync(inputFile, "", "utf8");

  const { prompts, state } = createMockPrompts({
    selects: ["use", "user", "cp932", "standard-full"],
    texts: [inputFile, inputDir, safeOut],
    confirms: [true],
  });
  const { runner, calls } = createDockerRunner();

  const exitCode = await runInteractiveWizard({
    prompts,
    runner,
    repoRoot: repoDir,
    cwd: workDir,
    image: "vb6rosetta:latest",
    platform: "linux",
    fileExists: () => false,
  });

  assert.equal(exitCode, 0);
  assert.equal(
    state.logs.some((entry) => entry.level === "warn" && entry.message.includes("保護対象")),
    true,
  );
  assert.equal(fs.existsSync(inputFile), true);
  const runCall = calls.find((c) => c.args[0] === "run");
  assert.ok(runCall);
  assert.equal(
    runCall.args.some((arg) => arg.includes(`source=${safeOut}`)),
    true,
  );
});
