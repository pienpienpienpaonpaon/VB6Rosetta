import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  buildBrowserOpenCommand,
  describeExitCode,
  openInBrowser,
  summarizeReport,
} from "../src/report.ts";
import type { CommandRunner } from "../src/types.ts";

function makeTempDir(t: test.TestContext): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "vb6rosetta-cli-test-"));
  t.after(() => {
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return dir;
}

test("summarizeReport parses ProjectReport schema and counts file statuses", (t) => {
  const dir = makeTempDir(t);
  const report = {
    toolVersion: "0.3.0",
    input: "Sample.vbp",
    projectName: "SampleApp",
    startup: "frmMain",
    mode: "hybrid",
    encoding: "windows-31j",
    summary: {
      forms: 2,
      analyzedFiles: 4,
      failedFiles: 1,
      skippedFiles: 0,
      astAttempts: 4,
      astSuccesses: 2,
      astSuccessRate: 0.5,
      regexFallbackFiles: 1,
      regexFallbackCount: 3,
      modules: 1,
      classes: 1,
      userControls: 0,
    },
    files: [
      { sourceFile: "frmMain.frm", kind: "FORM", status: "ok" },
      { sourceFile: "frmSub.frm", kind: "FORM", status: "fallback" },
      { sourceFile: "modDup.bas", kind: "MODULE", status: "skipped" },
      { sourceFile: "modBroken.bas", kind: "MODULE", status: "error" },
      { sourceFile: "clsHelper.cls", kind: "CLASS", status: "ok" },
      { sourceFile: "unknown.frm", kind: "FORM", status: "custom" },
    ],
    mdiRelationships: [],
    transitions: [],
    dependencies: [],
  };

  fs.writeFileSync(path.join(dir, "report.json"), JSON.stringify(report), "utf8");
  assert.deepEqual(summarizeReport(dir), {
    toolVersion: "0.3.0",
    projectName: "SampleApp",
    forms: 2,
    analyzedFiles: 4,
    failedFiles: 1,
    skippedFiles: 0,
    regexFallbackFiles: 1,
    regexFallbackCount: 3,
    statusCounts: { ok: 2, fallback: 1, skipped: 1, error: 1, other: 1 },
  });
});

test("summarizeReport returns null for missing, malformed, or non-object report.json", (t) => {
  const dir = makeTempDir(t);
  assert.equal(summarizeReport(dir), null);

  fs.writeFileSync(path.join(dir, "report.json"), "{invalid", "utf8");
  assert.equal(summarizeReport(dir), null);

  fs.writeFileSync(path.join(dir, "report.json"), "[]", "utf8");
  assert.equal(summarizeReport(dir), null);
});

test("describeExitCode explains exit codes 0, 1, 2, and unexpected codes", () => {
  assert.match(describeExitCode(0), /正常終了/u);
  assert.match(describeExitCode(1), /エラー/u);
  assert.match(describeExitCode(2), /オプション/u);
  assert.match(describeExitCode(99), /99/u);
});

test("buildBrowserOpenCommand maps supported platforms and openInBrowser handles failures", () => {
  assert.deepEqual(buildBrowserOpenCommand("out/index.html", "win32"), {
    command: "cmd",
    args: ["/c", "start", "", "out/index.html"],
  });
  assert.deepEqual(buildBrowserOpenCommand("out/index.html", "darwin"), {
    command: "open",
    args: ["out/index.html"],
  });
  assert.deepEqual(buildBrowserOpenCommand("out/index.html", "linux"), {
    command: "xdg-open",
    args: ["out/index.html"],
  });
  assert.equal(buildBrowserOpenCommand("out/index.html", "freebsd"), null);

  const okRunner: CommandRunner = () => ({ status: 0, stdout: "", stderr: "" });
  assert.equal(openInBrowser("out/index.html", "linux", okRunner), true);

  const failRunner: CommandRunner = () => ({ status: 1, stdout: "", stderr: "failed" });
  assert.equal(openInBrowser("out/index.html", "linux", failRunner), false);

  const throwingRunner: CommandRunner = () => {
    throw new Error("boom");
  };
  assert.equal(openInBrowser("out/index.html", "linux", throwingRunner), false);
  assert.equal(openInBrowser("out/index.html", "freebsd", okRunner), false);
});
