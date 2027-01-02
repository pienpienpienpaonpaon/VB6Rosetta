import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { ResolvedInput } from "./types.ts";

export const VB6_EXTENSIONS = [".vbp", ".frm", ".ctl"] as const;

const SKIP_DIRS = new Set([".git", "node_modules", "target", ".idea", ".vscode"]);
const DEFAULT_MAX_DEPTH = 6;
const INVALID_SEGMENT_CHARS = new Set(["<", ">", ":", '"', "/", "\\", "|", "?", "*"]);

export function stripSurroundingQuotes(rawPath: string): string {
  const trimmed = rawPath.trim();
  if (trimmed.length < 2) {
    return trimmed;
  }
  const first = trimmed[0];
  const last = trimmed[trimmed.length - 1];
  if ((first === '"' && last === '"') || (first === "'" && last === "'")) {
    return trimmed.slice(1, -1);
  }
  return trimmed;
}

function isSupportedVb6FileName(fileName: string): boolean {
  if (fileName.length <= 4) {
    return false;
  }
  const lower = fileName.toLowerCase();
  return VB6_EXTENSIONS.some((ext) => lower.endsWith(ext));
}

function compareCodePoint(a: string, b: string): number {
  if (a < b) {
    return -1;
  }
  if (a > b) {
    return 1;
  }
  return 0;
}

function toPosixRelative(baseDir: string, filePath: string): string {
  return path.relative(baseDir, filePath).split(path.sep).join("/");
}

export function discoverVb6Inputs(dirPath: string, options?: { maxDepth?: number }): string[] {
  const rootDir = path.resolve(dirPath);
  const maxDepth = options?.maxDepth ?? DEFAULT_MAX_DEPTH;
  const stat = fs.statSync(rootDir);
  if (!stat.isDirectory()) {
    throw new Error(`指定されたパスはディレクトリではありません: ${rootDir}`);
  }

  const found: Array<{ absPath: string; relPosix: string; isProject: boolean }> = [];

  function walk(currentDir: string, depth: number): void {
    const entries = fs.readdirSync(currentDir, { withFileTypes: true });
    for (const entry of entries) {
      if (entry.isSymbolicLink()) {
        continue;
      }
      const entryPath = path.join(currentDir, entry.name);
      if (entry.isDirectory()) {
        if (depth < maxDepth && !SKIP_DIRS.has(entry.name)) {
          walk(entryPath, depth + 1);
        }
        continue;
      }
      if (entry.isFile() && isSupportedVb6FileName(entry.name)) {
        found.push({
          absPath: entryPath,
          relPosix: toPosixRelative(rootDir, entryPath),
          isProject: entry.name.toLowerCase().endsWith(".vbp"),
        });
      }
    }
  }

  walk(rootDir, 0);
  found.sort((a, b) => {
    if (a.isProject !== b.isProject) {
      return a.isProject ? -1 : 1;
    }
    return (
      compareCodePoint(a.relPosix.toLowerCase(), b.relPosix.toLowerCase()) ||
      compareCodePoint(a.relPosix, b.relPosix)
    );
  });

  return found.map((item) => item.absPath);
}

function validateContainerRelativePath(relPath: string): void {
  if (relPath.length === 0) {
    throw new Error("コンテナ内の相対入力パスが空です。");
  }
  if (relPath.startsWith("/")) {
    throw new Error("コンテナ内の相対入力パスを '/' で始めることはできません。");
  }
  if (relPath.includes("\\")) {
    throw new Error("コンテナ内の相対入力パスにバックスラッシュは含められません。");
  }
  const segments = relPath.split("/");
  if (segments.some((segment) => segment.length === 0 || segment === "..")) {
    throw new Error(`コンテナ内の相対入力パスが不正です: ${relPath}`);
  }
}

export function resolveInputFile(filePath: string): ResolvedInput {
  const hostFilePath = path.resolve(filePath);
  if (!fs.existsSync(hostFilePath)) {
    throw new Error(`入力ファイルが見つかりません: ${hostFilePath}`);
  }
  const stat = fs.statSync(hostFilePath);
  if (!stat.isFile()) {
    throw new Error(`入力パスは通常ファイルではありません: ${hostFilePath}`);
  }
  const fileName = path.basename(hostFilePath);
  if (!isSupportedVb6FileName(fileName)) {
    throw new Error(`未対応の拡張子です（.vbp / .frm / .ctl を指定してください）: ${fileName}`);
  }
  const ext = path.extname(fileName);
  const mountDir = path.dirname(hostFilePath);
  const containerRelativePath = fileName;
  validateContainerRelativePath(containerRelativePath);

  return {
    hostFilePath,
    mountDir,
    containerRelativePath,
    stem: path.basename(fileName, ext),
    isProject: ext.toLowerCase() === ".vbp",
  };
}

export function resolveSampleInput(repoRoot: string): ResolvedInput {
  const samplePath = path.join(repoRoot, "src", "test", "resources", "frmSample.frm");
  return resolveInputFile(samplePath);
}

function sanitizeOutputSegment(stem: string): string {
  let result = "";
  for (const ch of stem) {
    const code = ch.charCodeAt(0);
    if (code <= 0x1f || INVALID_SEGMENT_CHARS.has(ch)) {
      result += "_";
    } else {
      result += ch;
    }
  }
  result = result.replace(/[. ]+$/u, "").trim();
  return result.length > 0 ? result : "output";
}

export function suggestDefaultOutputDir(cwd: string, stem: string): string {
  const safeStem = sanitizeOutputSegment(stem);
  return path.resolve(cwd, "vb6rosetta-output", safeStem);
}

export function hasExistingEntries(dirPath: string): boolean {
  if (!fs.existsSync(dirPath)) {
    return false;
  }
  const stat = fs.statSync(dirPath);
  if (!stat.isDirectory()) {
    return false;
  }
  return fs.readdirSync(dirPath).length > 0;
}

function normalizeForCompare(dirPath: string): string {
  const resolved = path.resolve(dirPath);
  return process.platform === "win32" ? resolved.toLowerCase() : resolved;
}

function isSameOrAncestor(candidateDir: string, targetDir: string): boolean {
  const normCandidate = normalizeForCompare(candidateDir);
  const normTarget = normalizeForCompare(targetDir);
  const rel = path.relative(normCandidate, normTarget);
  if (rel === "") {
    return true;
  }
  return rel !== ".." && !rel.startsWith(`..${path.sep}`) && !path.isAbsolute(rel);
}

export function validateSafeCleanOutputDir(
  outputDir: string,
  protectedDirs: readonly string[],
  homeDir: string = os.homedir(),
): string | null {
  const resolved = path.resolve(outputDir);
  if (path.parse(resolved).root === resolved) {
    return `ファイルシステムルートは削除できません: ${resolved}`;
  }
  if (homeDir.length > 0 && isSameOrAncestor(resolved, homeDir)) {
    return `ホームディレクトリまたはその親ディレクトリは削除できません: ${resolved}`;
  }
  for (const protectedDir of protectedDirs) {
    if (isSameOrAncestor(resolved, protectedDir)) {
      return `保護対象ディレクトリ（${path.resolve(protectedDir)}）またはその親ディレクトリは削除できません: ${resolved}`;
    }
  }
  return null;
}
