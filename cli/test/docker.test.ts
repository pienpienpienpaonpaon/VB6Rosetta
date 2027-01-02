import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  buildDockerImage,
  checkDockerDaemon,
  hasDockerImage,
  resetOutputDirectory,
  runVb6RosettaContainer,
} from "../src/docker.ts";
import type { CommandRunOptions, CommandRunner, RunConfig } from "../src/types.ts";

interface CallRecord {
  command: string;
  args: readonly string[];
  options: CommandRunOptions | undefined;
}

function makeTempDir(t: test.TestContext): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "vb6rosetta-cli-test-"));
  t.after(() => {
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return dir;
}

test("checkDockerDaemon returns ok with server version and descriptive failure", () => {
  const okRunner: CommandRunner = () => ({ status: 0, stdout: "28.1.0\n", stderr: "" });
  assert.deepEqual(checkDockerDaemon(okRunner), { ok: true, detail: "Docker Server 28.1.0" });

  const errRunner: CommandRunner = () => ({
    status: 1,
    stdout: "",
    stderr: "Cannot connect to Docker daemon\n",
  });
  assert.deepEqual(checkDockerDaemon(errRunner), {
    ok: false,
    detail: "Cannot connect to Docker daemon",
  });

  const spawnErrRunner: CommandRunner = () => ({
    status: null,
    stdout: "",
    stderr: "",
    error: new Error("ENOENT"),
  });
  const missing = checkDockerDaemon(spawnErrRunner);
  assert.equal(missing.ok, false);
  assert.match(missing.detail, /ENOENT/u);
});

test("hasDockerImage inspects the requested tag", () => {
  const calls: CallRecord[] = [];
  const runner: CommandRunner = (command, args, options) => {
    calls.push({ command, args, options });
    return { status: args[2] === "vb6rosetta:latest" ? 0 : 1, stdout: "", stderr: "" };
  };

  assert.equal(hasDockerImage(runner, "vb6rosetta:latest"), true);
  assert.equal(hasDockerImage(runner, "vb6rosetta:missing"), false);
  assert.deepEqual(calls[0]?.args, ["image", "inspect", "vb6rosetta:latest"]);
  assert.equal(calls[0]?.options?.stdio, "pipe");
});

test("buildDockerImage runs docker build with inherited stdio and propagates exit code", () => {
  const calls: CallRecord[] = [];
  const repoRoot = path.resolve(os.tmpdir(), "repo-root");
  const runner: CommandRunner = (command, args, options) => {
    calls.push({ command, args, options });
    return { status: 0, stdout: "", stderr: "" };
  };

  assert.equal(buildDockerImage(runner, repoRoot, "vb6rosetta:test"), 0);
  assert.deepEqual(calls[0], {
    command: "docker",
    args: ["build", "--load", "--tag", "vb6rosetta:test", repoRoot],
    options: { stdio: "inherit" },
  });

  const failRunner: CommandRunner = () => ({ status: null, stdout: "", stderr: "" });
  assert.equal(buildDockerImage(failRunner, repoRoot, "vb6rosetta:test"), 1);
});

test("runVb6RosettaContainer creates output directory and forwards exit code", (t) => {
  const root = makeTempDir(t);
  const inputDir = path.join(root, "in");
  const outputDir = path.join(root, "nested", "out");
  fs.mkdirSync(inputDir, { recursive: true });
  const inputFile = path.join(inputDir, "Form1.frm");
  fs.writeFileSync(inputFile, "", "utf8");

  const config: RunConfig = {
    image: "vb6rosetta:latest",
    input: {
      hostFilePath: inputFile,
      mountDir: inputDir,
      containerRelativePath: "Form1.frm",
      stem: "Form1",
      isProject: false,
    },
    outputDir,
    encoding: "cp932",
    mode: "hybrid",
    targets: ["html-xp"],
    includeSource: false,
    exportSource: false,
    exportAssets: false,
  };

  const calls: CallRecord[] = [];
  const runner: CommandRunner = (command, args, options) => {
    calls.push({ command, args, options });
    return { status: 2, stdout: "", stderr: "" };
  };

  assert.equal(runVb6RosettaContainer(runner, config), 2);
  assert.equal(fs.existsSync(outputDir), true);
  assert.equal(calls[0]?.command, "docker");
  assert.equal(calls[0]?.options?.stdio, "inherit");
  assert.equal(calls[0]?.args.includes("--network"), true);
  assert.equal(calls[0]?.args.includes("none"), true);
});

test("resetOutputDirectory recreates empty dir and refuses protected directories", (t) => {
  const root = makeTempDir(t);
  const protectedDir = path.join(root, "repo");
  const outDir = path.join(protectedDir, "vb6rosetta-output", "App");
  const nestedDir = path.join(outDir, "html");
  fs.mkdirSync(nestedDir, { recursive: true });
  fs.writeFileSync(path.join(outDir, "old.txt"), "old", "utf8");
  fs.writeFileSync(path.join(nestedDir, "old.html"), "<html></html>", "utf8");

  resetOutputDirectory(outDir, [protectedDir]);
  assert.equal(fs.existsSync(outDir), true);
  assert.deepEqual(fs.readdirSync(outDir), []);

  const keepFile = path.join(protectedDir, "keep.txt");
  fs.writeFileSync(keepFile, "keep", "utf8");
  assert.throws(() => resetOutputDirectory(protectedDir, [protectedDir]), /保護対象/u);
  assert.equal(fs.existsSync(keepFile), true);
});
