import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  discoverVb6Inputs,
  hasExistingEntries,
  resolveInputFile,
  resolveSampleInput,
  stripSurroundingQuotes,
  suggestDefaultOutputDir,
  validateSafeCleanOutputDir,
} from "../src/discovery.ts";

function makeTempDir(t: test.TestContext): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "vb6rosetta-cli-test-"));
  t.after(() => {
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return dir;
}

test("stripSurroundingQuotes removes one matching pair of quotes after trimming", () => {
  assert.equal(stripSurroundingQuotes('  "path/to/App.vbp"  '), "path/to/App.vbp");
  assert.equal(stripSurroundingQuotes(" 'path/to/Form1.frm' "), "path/to/Form1.frm");
  assert.equal(stripSurroundingQuotes('""path/to/App.vbp""'), '"path/to/App.vbp"');
  assert.equal(stripSurroundingQuotes("\"mismatch'"), "\"mismatch'");
  assert.equal(stripSurroundingQuotes("plain.frm"), "plain.frm");
  assert.equal(stripSurroundingQuotes('"'), '"');
});

test("discoverVb6Inputs prioritizes .vbp, sorts deterministically, and skips excluded dirs", (t) => {
  const root = makeTempDir(t);
  const sub = path.join(root, "forms");
  const deep = path.join(root, "a", "b", "c");
  const gitDir = path.join(root, ".git");
  const nodeModules = path.join(root, "node_modules");
  const targetDir = path.join(root, "target");

  for (const dir of [sub, deep, gitDir, nodeModules, targetDir]) {
    fs.mkdirSync(dir, { recursive: true });
  }

  fs.writeFileSync(path.join(sub, "FormZ.FRM"), "", "utf8");
  fs.writeFileSync(path.join(sub, "CtrlA.ctl"), "", "utf8");
  fs.writeFileSync(path.join(root, "App.vbp"), "", "utf8");
  fs.writeFileSync(path.join(root, "Sub.vbp"), "", "utf8");
  fs.writeFileSync(path.join(root, ".frm"), "", "utf8"); // length === 4 -> ignored
  fs.writeFileSync(path.join(root, "readme.txt"), "", "utf8");
  fs.writeFileSync(path.join(deep, "Deep.frm"), "", "utf8");
  fs.writeFileSync(path.join(gitDir, "Ignored.frm"), "", "utf8");
  fs.writeFileSync(path.join(nodeModules, "Ignored.vbp"), "", "utf8");
  fs.writeFileSync(path.join(targetDir, "Ignored.ctl"), "", "utf8");

  const results = discoverVb6Inputs(root);
  const rels = results.map((p) => path.relative(root, p).split(path.sep).join("/"));
  assert.deepEqual(rels, [
    "App.vbp",
    "Sub.vbp",
    "a/b/c/Deep.frm",
    "forms/CtrlA.ctl",
    "forms/FormZ.FRM",
  ]);

  const shallow = discoverVb6Inputs(root, { maxDepth: 1 });
  const shallowRels = shallow.map((p) => path.relative(root, p).split(path.sep).join("/"));
  assert.deepEqual(shallowRels, ["App.vbp", "Sub.vbp", "forms/CtrlA.ctl", "forms/FormZ.FRM"]);
});

test("resolveInputFile resolves valid files and rejects missing or unsupported inputs", (t) => {
  const root = makeTempDir(t);
  const vbpPath = path.join(root, "Sample.vbp");
  const frmPath = path.join(root, "Main.frm");
  const txtPath = path.join(root, "note.txt");
  const shortExt = path.join(root, ".frm");

  fs.writeFileSync(vbpPath, "", "utf8");
  fs.writeFileSync(frmPath, "", "utf8");
  fs.writeFileSync(txtPath, "", "utf8");
  fs.writeFileSync(shortExt, "", "utf8");

  const vbp = resolveInputFile(vbpPath);
  assert.equal(vbp.hostFilePath, path.resolve(vbpPath));
  assert.equal(vbp.mountDir, path.resolve(root));
  assert.equal(vbp.containerRelativePath, "Sample.vbp");
  assert.equal(vbp.stem, "Sample");
  assert.equal(vbp.isProject, true);

  const frm = resolveInputFile(frmPath);
  assert.equal(frm.stem, "Main");
  assert.equal(frm.isProject, false);

  assert.throws(() => resolveInputFile(path.join(root, "Missing.frm")), /見つかりません/u);
  assert.throws(() => resolveInputFile(root), /通常ファイルではありません/u);
  assert.throws(() => resolveInputFile(txtPath), /未対応の拡張子/u);
  assert.throws(() => resolveInputFile(shortExt), /未対応の拡張子/u);
});

test("resolveSampleInput resolves repository frmSample.frm", () => {
  const repoRoot = path.resolve(import.meta.dirname, "..", "..");
  const sample = resolveSampleInput(repoRoot);
  assert.equal(sample.containerRelativePath, "frmSample.frm");
  assert.equal(sample.stem, "frmSample");
  assert.equal(sample.isProject, false);
});

test("suggestDefaultOutputDir sanitizes invalid characters and falls back cleanly", () => {
  const cwd = path.resolve(os.tmpdir(), "vb6rosetta-cwd");
  assert.equal(
    suggestDefaultOutputDir(cwd, 'My:App*?"<Form>'),
    path.resolve(cwd, "vb6rosetta-output", "My_App____Form_"),
  );
  assert.equal(
    suggestDefaultOutputDir(cwd, "   ... "),
    path.resolve(cwd, "vb6rosetta-output", "output"),
  );
});

test("hasExistingEntries distinguishes missing, empty, and non-empty directories", (t) => {
  const root = makeTempDir(t);
  const missing = path.join(root, "missing");
  const empty = path.join(root, "empty");
  const nonEmpty = path.join(root, "non-empty");
  const file = path.join(root, "plain.txt");

  fs.mkdirSync(empty);
  fs.mkdirSync(nonEmpty);
  fs.writeFileSync(path.join(nonEmpty, "a.html"), "", "utf8");
  fs.writeFileSync(file, "", "utf8");

  assert.equal(hasExistingEntries(missing), false);
  assert.equal(hasExistingEntries(file), false);
  assert.equal(hasExistingEntries(empty), false);
  assert.equal(hasExistingEntries(nonEmpty), true);
});

test("validateSafeCleanOutputDir rejects root, home, protected dirs, and ancestors", (t) => {
  const root = makeTempDir(t);
  const fakeHome = path.join(root, "home");
  const protectedDir = path.join(fakeHome, "work", "project");
  const safeOut = path.join(protectedDir, "vb6rosetta-output", "App");
  const dotDotSibling = path.join(fakeHome, "work", "..foo");
  const fsRoot = path.parse(path.resolve(root)).root;

  assert.equal(validateSafeCleanOutputDir(safeOut, [protectedDir], fakeHome), null);
  assert.equal(validateSafeCleanOutputDir(dotDotSibling, [protectedDir], fakeHome), null);

  assert.match(validateSafeCleanOutputDir(fsRoot, [protectedDir], fakeHome) ?? "", /ルート/u);
  assert.match(validateSafeCleanOutputDir(fakeHome, [protectedDir], fakeHome) ?? "", /ホーム/u);
  assert.match(validateSafeCleanOutputDir(root, [protectedDir], fakeHome) ?? "", /ホーム/u);
  assert.match(
    validateSafeCleanOutputDir(protectedDir, [protectedDir], fakeHome) ?? "",
    /保護対象/u,
  );
  assert.match(
    validateSafeCleanOutputDir(path.join(fakeHome, "work"), [protectedDir], fakeHome) ?? "",
    /保護対象/u,
  );
});
