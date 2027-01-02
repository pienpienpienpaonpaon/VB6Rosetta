export type Encoding = "cp932" | "utf-8" | "windows-1252" | "gbk";

export type AnalysisMode = "hybrid" | "strict" | "regex";

export type Target = "html-xp" | "wpf-xaml" | "logic-md";

export type PresetId =
  | "standard-full"
  | "standard-light"
  | "fast-inventory"
  | "strict-check"
  | "custom";

export interface PresetOptions {
  mode: AnalysisMode;
  targets: Target[];
  includeSource: boolean;
  exportSource: boolean;
  exportAssets: boolean;
}

export interface PresetDefinition {
  id: Exclude<PresetId, "custom">;
  label: string;
  hint: string;
  options: PresetOptions;
}

export interface ResolvedInput {
  hostFilePath: string;
  mountDir: string;
  containerRelativePath: string;
  stem: string;
  isProject: boolean;
}

export interface RunConfig {
  image: string;
  input: ResolvedInput;
  outputDir: string;
  encoding: Encoding;
  mode: AnalysisMode;
  targets: Target[];
  includeSource: boolean;
  exportSource: boolean;
  exportAssets: boolean;
  cleanOutput?: boolean;
}

export interface CommandResult {
  status: number | null;
  stdout: string;
  stderr: string;
  error?: Error;
}

export interface CommandRunOptions {
  stdio?: "pipe" | "inherit";
  cwd?: string;
}

export type CommandRunner = (
  command: string,
  args: readonly string[],
  options?: CommandRunOptions,
) => CommandResult;

export interface ReportSummary {
  toolVersion: string | null;
  projectName: string | null;
  forms: number | null;
  analyzedFiles: number;
  failedFiles: number;
  skippedFiles: number;
  regexFallbackFiles: number;
  regexFallbackCount: number;
  statusCounts: {
    ok: number;
    fallback: number;
    skipped: number;
    error: number;
    other: number;
  };
}

export interface PromptOption<T extends string> {
  value: T;
  label: string;
  hint?: string;
}

export interface PromptTextOptions {
  message: string;
  placeholder?: string;
  initialValue?: string;
  defaultValue?: string;
  validate?: (value: string | undefined) => string | undefined;
}

export interface PromptSelectOptions<T extends string> {
  message: string;
  options: PromptOption<T>[];
  initialValue?: T;
}

export interface PromptMultiSelectOptions<T extends string> {
  message: string;
  options: readonly PromptOption<T>[];
  initialValues?: readonly T[];
  required?: boolean;
}

export interface PromptConfirmOptions {
  message: string;
  initialValue?: boolean;
  active?: string;
  inactive?: string;
}

export interface PromptAdapter {
  readonly cancelSymbol: symbol;
  isCancel(value: unknown): value is symbol;
  intro(title: string): void;
  outro(message: string): void;
  cancel(message: string): void;
  note(message: string, title?: string): void;
  log: {
    info(message: string): void;
    success(message: string): void;
    warn(message: string): void;
    error(message: string): void;
  };
  text(options: PromptTextOptions): Promise<string | symbol>;
  select<T extends string>(options: PromptSelectOptions<T>): Promise<T | symbol>;
  multiselect<T extends string>(options: PromptMultiSelectOptions<T>): Promise<T[] | symbol>;
  confirm(options: PromptConfirmOptions): Promise<boolean | symbol>;
}
