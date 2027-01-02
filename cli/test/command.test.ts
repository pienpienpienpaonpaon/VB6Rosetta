import assert from "node:assert/strict";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  buildDockerBuildArgs,
  buildDockerRunArgs,
  DEFAULT_IMAGE,
  formatCommandForDisplay,
  PRESETS,
  resolvePresetOptions,
  resolvePrimaryOutputFile,
} from "../src/command.ts";
import type { RunConfig } from "../src/types.ts";

function sampleConfig(overrides?: Partial<RunConfig>): RunConfig {
  const baseDir = path.resolve(os.tmpdir(), "vb6-in");
  const outDir = path.resolve(os.tmpdir(), "vb6-out");
  return {
    image: DEFAULT_IMAGE,
    input: {
      hostFilePath: path.join(baseDir, "Sample.vbp"),
      mountDir: baseDir,
      containerRelativePath: "Sample.vbp",
      stem: "Sample",
      isProject: true,
    },
    outputDir: outDir,
    encoding: "cp932",
    mode: "hybrid",
    targets: ["html-xp", "wpf-xaml", "logic-md"],
    includeSource: true,
    exportSource: true,
    exportAssets: true,
    ...overrides,
  };
}

test("PRESETS starts with standard-full and resolvePresetOptions returns defensive copies", () => {
  assert.equal(PRESETS[0]?.id, "standard-full");

  const full = resolvePresetOptions("standard-full");
  assert.deepEqual(full, {
    mode: "hybrid",
    targets: ["html-xp", "wpf-xaml", "logic-md"],
    includeSource: true,
    exportSource: true,
    exportAssets: true,
  });

  full.targets.push("html-xp");
  assert.deepEqual(resolvePresetOptions("standard-full").targets, [
    "html-xp",
    "wpf-xaml",
    "logic-md",
  ]);

  assert.deepEqual(resolvePresetOptions("standard-light"), {
    mode: "hybrid",
    targets: ["html-xp", "wpf-xaml", "logic-md"],
    includeSource: false,
    exportSource: false,
    exportAssets: false,
  });

  assert.deepEqual(resolvePresetOptions("fast-inventory"), {
    mode: "regex",
    targets: ["html-xp"],
    includeSource: false,
    exportSource: false,
    exportAssets: false,
  });

  assert.deepEqual(resolvePresetOptions("strict-check"), {
    mode: "strict",
    targets: ["html-xp", "wpf-xaml", "logic-md"],
    includeSource: false,
    exportSource: false,
    exportAssets: false,
  });
});

test("buildDockerBuildArgs builds --load --tag invocation", () => {
  const repoRoot = path.resolve(os.tmpdir(), "repo");
  assert.deepEqual(buildDockerBuildArgs(repoRoot, "vb6rosetta:dev"), [
    "build",
    "--load",
    "--tag",
    "vb6rosetta:dev",
    repoRoot,
  ]);
});

test("buildDockerRunArgs enforces --rm, --network none, readonly input mount, and flag order", () => {
  const config = sampleConfig();
  const args = buildDockerRunArgs(config);

  assert.deepEqual(args, [
    "run",
    "--rm",
    "--network",
    "none",
    "--mount",
    `type=bind,source=${config.input.mountDir},target=/workspace/in,readonly`,
    "--mount",
    `type=bind,source=${config.outputDir},target=/workspace/out`,
    DEFAULT_IMAGE,
    "--input",
    "/workspace/in/Sample.vbp",
    "--output",
    "/workspace/out",
    "--encoding",
    "cp932",
    "--mode",
    "hybrid",
    "--targets",
    "html-xp,wpf-xaml,logic-md",
    "--include-source",
    "--export-source",
    "--export-assets",
  ]);

  const minimal = buildDockerRunArgs(
    sampleConfig({
      targets: ["html-xp"],
      includeSource: false,
      exportSource: false,
      exportAssets: false,
    }),
  );
  assert.equal(minimal.includes("--include-source"), false);
  assert.equal(minimal.includes("--export-source"), false);
  assert.equal(minimal.includes("--export-assets"), false);
});

test("buildDockerRunArgs rejects empty targets, relative paths, traversal, and commas", () => {
  assert.throws(() => buildDockerRunArgs(sampleConfig({ targets: [] })), /--targets/u);

  const relMount = sampleConfig();
  relMount.input = { ...relMount.input, mountDir: "relative/in" };
  assert.throws(() => buildDockerRunArgs(relMount), /絶対パス/u);

  assert.throws(() => buildDockerRunArgs(sampleConfig({ outputDir: "relative/out" })), /絶対パス/u);

  const badRel = sampleConfig();
  badRel.input = { ...badRel.input, containerRelativePath: "../escape.frm" };
  assert.throws(() => buildDockerRunArgs(badRel), /不正です/u);

  const slashRel = sampleConfig();
  slashRel.input = { ...slashRel.input, containerRelativePath: "/abs.frm" };
  assert.throws(() => buildDockerRunArgs(slashRel), /不正です/u);

  const commaDir = path.resolve(os.tmpdir(), "dir,with,comma");
  assert.throws(() => buildDockerRunArgs(sampleConfig({ outputDir: commaDir })), /カンマ/u);
});

test("formatCommandForDisplay quotes only arguments needing quoting", () => {
  const formatted = formatCommandForDisplay("docker", [
    "run",
    "--mount",
    "type=bind,source=a b/in,target=/workspace/in,readonly",
    'quote"val',
    "",
  ]);
  assert.equal(
    formatted,
    'docker run --mount "type=bind,source=a b/in,target=/workspace/in,readonly" "quote\\"val" ""',
  );
});

test("resolvePrimaryOutputFile picks entry file for project and single form targets", () => {
  const outDir = path.resolve(os.tmpdir(), "out");
  assert.equal(
    resolvePrimaryOutputFile(outDir, "App", true, ["html-xp"]),
    path.join(outDir, "index.html"),
  );
  assert.equal(
    resolvePrimaryOutputFile(outDir, "Form1", false, ["html-xp", "logic-md"]),
    path.join(outDir, "html", "Form1.html"),
  );
  assert.equal(
    resolvePrimaryOutputFile(outDir, "Form1", false, ["wpf-xaml", "logic-md"]),
    path.join(outDir, "logic", "Form1_logic.html"),
  );
  assert.equal(
    resolvePrimaryOutputFile(outDir, "Form1", false, ["wpf-xaml"]),
    path.join(outDir, "xaml", "Form1.xaml.html"),
  );
  assert.equal(
    resolvePrimaryOutputFile(outDir, "Form1", false, []),
    path.join(outDir, "report.json"),
  );
});
