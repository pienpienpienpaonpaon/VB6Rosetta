package vb6rosetta;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.MdiRelationship;
import vb6rosetta.ProjectReport.Summary;
import vb6rosetta.ProjectReport.Transition;

final class LlmManifestWriter {
    static final String SCHEMA_VERSION = "1.0";
    private static final Set<String> EXTERNAL_KINDS =
            Set.of("DB_IO", "EXTERNAL_IO", "API_DECLARATION");
    private static final ObjectMapper JSON =
            new ObjectMapper().setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);

    private LlmManifestWriter() {}

    record Manifest(
            String schemaVersion,
            String toolVersion,
            String input,
            String projectName,
            String startup,
            String mode,
            String encoding,
            Summary summary,
            List<MigrationStep> recommendedMigrationOrder,
            List<FileEntry> files,
            List<TransitionEntry> transitions,
            List<MdiRelationship> mdiRelationships,
            List<ExternalDependency> externalDependencies,
            List<ProjectInput.Dependency> projectDependencies,
            String crossReferences,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> migrationArtifacts) {
        Manifest {
            recommendedMigrationOrder = List.copyOf(recommendedMigrationOrder);
            files = List.copyOf(files);
            transitions = List.copyOf(transitions);
            mdiRelationships = List.copyOf(mdiRelationships);
            externalDependencies = List.copyOf(externalDependencies);
            projectDependencies = List.copyOf(projectDependencies);
            migrationArtifacts = Collections.unmodifiableMap(new TreeMap<>(migrationArtifacts));
        }
    }

    record MigrationStep(
            int order, String sourceFile, String kind, String name, String role, String reason) {}

    record FileEntry(
            String sourceFile,
            String kind,
            String name,
            String caption,
            String status,
            String codeParseEngine,
            boolean hasMain,
            int procedureCount,
            int warningCount,
            int diagnosticCount,
            Map<String, String> artifacts) {
        FileEntry {
            artifacts = Collections.unmodifiableMap(new TreeMap<>(artifacts));
        }
    }

    record TransitionEntry(
            String sourceFile,
            String sourceName,
            String targetFile,
            String target,
            String action,
            String modality,
            String procedure,
            int line,
            boolean resolved) {}

    record ExternalDependency(
            String category, String target, String detail, int count, List<String> files) {
        ExternalDependency {
            files = List.copyOf(files);
        }
    }

    static Path writeManifest(Path output, ProjectReport report, Map<String, CodeIr> codesByFile)
            throws IOException {
        return writeManifest(output, report, codesByFile, false);
    }

    static Path writeManifest(
            Path output,
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasCrossReferences)
            throws IOException {
        return writeManifest(output, report, codesByFile, hasCrossReferences, Map.of());
    }

    static Path writeManifest(
            Path output,
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasCrossReferences,
            Map<String, String> migrationArtifacts)
            throws IOException {
        Path path = output.resolve("manifest.json");
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        JSON.writerWithDefaultPrettyPrinter()
                .writeValue(
                        path.toFile(),
                        build(report, codesByFile, hasCrossReferences, migrationArtifacts));
        return path;
    }

    static Path writeIndex(
            Path output,
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasTransitionsMd,
            boolean hasXamlMigrationMd)
            throws IOException {
        return writeIndex(output, report, codesByFile, hasTransitionsMd, hasXamlMigrationMd, null);
    }

    static Path writeIndex(
            Path output,
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasTransitionsMd,
            boolean hasXamlMigrationMd,
            CrossReferenceAnalyzer.CrossReferences crossRefs)
            throws IOException {
        return writeIndex(
                output,
                report,
                codesByFile,
                hasTransitionsMd,
                hasXamlMigrationMd,
                crossRefs,
                Map.of());
    }

    static Path writeIndex(
            Path output,
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasTransitionsMd,
            boolean hasXamlMigrationMd,
            CrossReferenceAnalyzer.CrossReferences crossRefs,
            Map<String, String> migrationArtifacts)
            throws IOException {
        Manifest manifest = build(report, codesByFile, crossRefs != null, migrationArtifacts);
        Path path = output.resolve("LLM_INDEX.md");
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        Files.writeString(
                path,
                renderMarkdown(manifest, report, hasTransitionsMd, hasXamlMigrationMd, crossRefs));
        return path;
    }

    static Manifest build(ProjectReport report, Map<String, CodeIr> codesByFile) {
        return build(report, codesByFile, false);
    }

    static Manifest build(
            ProjectReport report, Map<String, CodeIr> codesByFile, boolean hasCrossReferences) {
        return build(report, codesByFile, hasCrossReferences, Map.of());
    }

    private static Manifest build(
            ProjectReport report,
            Map<String, CodeIr> codesByFile,
            boolean hasCrossReferences,
            Map<String, String> migrationArtifacts) {
        List<MigrationStep> migrationOrder = buildMigrationOrder(report);
        List<FileEntry> files =
                report.files().stream().map(LlmManifestWriter::toFileEntry).toList();
        List<TransitionEntry> transitions =
                report.transitions().stream().map(LlmManifestWriter::toTransitionEntry).toList();
        List<ExternalDependency> dependencies = buildExternalDependencies(codesByFile);
        return new Manifest(
                SCHEMA_VERSION,
                report.toolVersion(),
                report.input(),
                report.projectName(),
                report.startup(),
                report.mode(),
                report.encoding(),
                report.summary(),
                migrationOrder,
                files,
                transitions,
                report.mdiRelationships(),
                dependencies,
                report.dependencies(),
                hasCrossReferences ? "cross_references.json" : null,
                migrationArtifacts);
    }

    static String renderMarkdown(
            Manifest manifest,
            ProjectReport report,
            boolean hasTransitionsMd,
            boolean hasXamlMigrationMd) {
        return renderMarkdown(manifest, report, hasTransitionsMd, hasXamlMigrationMd, null);
    }

    static String renderMarkdown(
            Manifest manifest,
            ProjectReport report,
            boolean hasTransitionsMd,
            boolean hasXamlMigrationMd,
            CrossReferenceAnalyzer.CrossReferences crossRefs) {
        StringBuilder out = new StringBuilder();
        out.append("# LLM 移植ガイド: ")
                .append(cleanMarkdownText(manifest.projectName()))
                .append("\n\n");
        out.append("- 入力ファイル: ").append(inlineCode(manifest.input())).append('\n');
        out.append("- プロジェクト名: ").append(inlineCode(manifest.projectName())).append('\n');
        if (manifest.startup() != null && !manifest.startup().isBlank()) {
            out.append("- 起動起点: ").append(inlineCode(manifest.startup())).append('\n');
        }
        out.append("- 解析モード: ").append(inlineCode(manifest.mode())).append('\n');
        out.append("- 文字コード: ").append(inlineCode(manifest.encoding())).append('\n');
        out.append("- 生成ツール: ")
                .append(inlineCode("VB6Rosetta " + manifest.toolVersion()))
                .append('\n');
        Summary summary = manifest.summary();
        out.append("- 集計: フォーム ").append(summary.forms());
        if (summary.userControls() > 0) {
            out.append(" / ユーザーコントロール ").append(summary.userControls());
        }
        out.append(" / モジュール ")
                .append(summary.modules())
                .append(" / クラス ")
                .append(summary.classes())
                .append(" / 解析済み ")
                .append(summary.analyzedFiles())
                .append(" / エラー ")
                .append(summary.failedFiles())
                .append(" / スキップ ")
                .append(summary.skippedFiles());
        if (summary.astSuccessRate() != null) {
            out.append(" / AST 成功 ")
                    .append(summary.astSuccesses())
                    .append('/')
                    .append(summary.astAttempts())
                    .append(
                            String.format(
                                    Locale.ROOT, " (%.1f%%)", summary.astSuccessRate() * 100.0));
        }
        if (summary.regexFallbackFiles() > 0) {
            out.append(" / フォールバック ")
                    .append(summary.regexFallbackFiles())
                    .append(" ファイル (")
                    .append(summary.regexFallbackCount())
                    .append(" 件)");
        }
        out.append('\n');

        out.append("\n## 主要ドキュメント\n\n");
        out.append("- [manifest.json](manifest.json) — 機械可読な軽量マニフェスト\n");
        if (manifest.migrationArtifacts().containsKey("runtimeContract")) {
            out.append("- ")
                    .append(artifactLink(manifest.migrationArtifacts().get("runtimeContract")))
                    .append(" — 設定・DB・HTTP の静的解析\n");
        }
        if (manifest.migrationArtifacts().containsKey("projectSource")) {
            out.append("- ")
                    .append(artifactLink(manifest.migrationArtifacts().get("projectSource")))
                    .append(" — 元の VB6 プロジェクト定義\n");
        }
        if (hasTransitionsMd) {
            out.append("- [transitions.md](transitions.md) — 画面遷移・MDI 関係図\n");
        }
        if (crossRefs != null) {
            out.append("- [cross_references.md](cross_references.md) — クロスリファレンス（画面間データ契約 ")
                    .append(crossRefs.screenDataContracts().size())
                    .append(" 件・共有グローバル変数 ")
                    .append(crossRefs.globalSymbols().size())
                    .append(" 件・共通プロシージャ参照 ")
                    .append(crossRefs.moduleProcedureCallers().size())
                    .append(" 件）\n");
        }
        if (hasXamlMigrationMd) {
            out.append(
                    "- [xaml/xaml_migration_report.md](xaml/xaml_migration_report.md)"
                            + " — WPF XAML 移植課題レポート\n");
        }
        out.append("- [report.json](report.json) — 詳細な解析レポート\n");

        out.append("\n## 推奨移植順\n\n");
        if (manifest.recommendedMigrationOrder().isEmpty()) {
            out.append("移植対象の解析済みファイルはありません。\n");
        } else {
            out.append("ファイル種別と画面遷移の件数に基づく目安です。\n\n");
            for (MigrationStep step : manifest.recommendedMigrationOrder()) {
                out.append(step.order())
                        .append(". ")
                        .append(inlineCode(step.name()))
                        .append(" (")
                        .append(inlineCode(step.sourceFile()))
                        .append(" / ")
                        .append(cleanMarkdownText(step.kind()))
                        .append(") — ")
                        .append(cleanMarkdownText(step.role()))
                        .append(": ")
                        .append(cleanMarkdownText(step.reason()))
                        .append('\n');
            }
        }

        out.append("\n## ファイル・生成物一覧\n\n");
        if (manifest.files().isEmpty()) {
            out.append("対象ファイルはありません。\n");
        } else {
            boolean hasSource =
                    manifest.files().stream()
                            .anyMatch(file -> file.artifacts().containsKey("source"));
            boolean hasUi =
                    manifest.files().stream()
                            .anyMatch(file -> file.artifacts().containsKey("uiContract"));
            boolean hasResources =
                    manifest.files().stream()
                            .anyMatch(file -> file.artifacts().containsKey("resourceIndex"));
            out.append("| VB_Name | 元ファイル | 種別 | 状態 | IR | XAML | ロジック |");
            out.append(hasSource ? " ソース |" : "");
            out.append(hasUi ? " UI・操作候補 |" : "");
            out.append(hasResources ? " 資産 |" : "");
            out.append("\n| --- | --- | --- | --- | --- | --- | --- |");
            out.append(
                    " --- |"
                            .repeat(
                                    (hasSource ? 1 : 0)
                                            + (hasUi ? 1 : 0)
                                            + (hasResources ? 1 : 0)));
            out.append('\n');
            for (FileEntry file : manifest.files()) {
                Map<String, String> artifacts = file.artifacts();
                out.append("| ")
                        .append(tableCell(file.name()))
                        .append(" | ")
                        .append(inlineCodeTableCell(file.sourceFile()))
                        .append(" | ")
                        .append(tableCell(file.kind()))
                        .append(" | ")
                        .append(tableCell(file.status()))
                        .append(" | ")
                        .append(artifactLink(artifacts.get("ir")))
                        .append(" | ")
                        .append(artifactLink(artifacts.get("xaml")))
                        .append(" | ")
                        .append(artifactLink(artifacts.get("logic")));
                if (hasSource) {
                    out.append(" | ").append(artifactLink(artifacts.get("source")));
                }
                if (hasUi) {
                    out.append(" | ").append(artifactLink(artifacts.get("uiContract")));
                }
                if (hasResources) {
                    out.append(" | ").append(artifactLink(artifacts.get("resourceIndex")));
                }
                out.append(" |\n");
            }
        }

        if (!manifest.projectDependencies().isEmpty()) {
            out.append("\n## プロジェクト参照（COM / ActiveX）\n\n");
            out.append("| 種別 | ライブラリ | バージョン | 説明 | WPF / .NET 置換候補 |\n");
            out.append("| --- | --- | --- | --- | --- |\n");
            for (ProjectInput.Dependency dep : manifest.projectDependencies()) {
                String library =
                        dep.library() != null && !dep.library().isBlank()
                                ? inlineCodeTableCell(dep.library())
                                : (dep.raw() != null && !dep.raw().isBlank()
                                        ? inlineCodeTableCell(dep.raw())
                                        : "-");
                String version =
                        dep.version() == null || dep.version().isBlank()
                                ? "-"
                                : tableCell(dep.version());
                String description =
                        dep.description() == null || dep.description().isBlank()
                                ? "-"
                                : tableCell(dep.description());
                out.append("| ")
                        .append(tableCell(dep.kind()))
                        .append(" | ")
                        .append(library)
                        .append(" | ")
                        .append(version)
                        .append(" | ")
                        .append(description)
                        .append(" | ")
                        .append(tableCell(replacementHint(dep)))
                        .append(" |\n");
            }
        }

        out.append("\n## 外部依存関係\n\n");
        if (manifest.externalDependencies().isEmpty()) {
            out.append("検出された外部依存関係はありません。\n");
        } else {
            out.append("| 種別 | 対象 | 詳細 | 件数 | 参照ファイル |\n");
            out.append("| --- | --- | --- | --- | --- |\n");
            for (ExternalDependency dep : manifest.externalDependencies()) {
                String files =
                        String.join(
                                ", ",
                                dep.files().stream()
                                        .map(LlmManifestWriter::inlineCodeTableCell)
                                        .toList());
                out.append("| ")
                        .append(tableCell(categoryLabel(dep.category())))
                        .append(" | ")
                        .append(dep.target().isEmpty() ? "-" : inlineCodeTableCell(dep.target()))
                        .append(" | ")
                        .append(dep.detail().isEmpty() ? "-" : tableCell(dep.detail()))
                        .append(" | ")
                        .append(dep.count())
                        .append(" | ")
                        .append(files)
                        .append(" |\n");
            }
        }

        List<FileEntry> issues =
                manifest.files().stream()
                        .filter(file -> !"ok".equals(file.status()) || file.warningCount() > 0)
                        .toList();
        if (!issues.isEmpty()) {
            Map<String, FileResult> bySource = new HashMap<>();
            for (FileResult file : report.files()) {
                bySource.putIfAbsent(file.sourceFile(), file);
            }
            out.append("\n## 注意事項・診断サマリー\n\n");
            for (FileEntry file : issues) {
                FileResult detail = bySource.get(file.sourceFile());
                out.append("- ")
                        .append(inlineCode(file.sourceFile()))
                        .append(" [")
                        .append(cleanMarkdownText(file.status()))
                        .append(']');
                if (file.warningCount() > 0) {
                    out.append(" — 画面警告 ").append(file.warningCount()).append(" 件");
                }
                if (file.diagnosticCount() > 0) {
                    out.append(" — 診断 ").append(file.diagnosticCount()).append(" 件");
                }
                if (detail != null && !detail.diagnostics().isEmpty()) {
                    out.append(": ")
                            .append(cleanMarkdownText(detail.diagnostics().getFirst().message()));
                } else if (detail != null && !detail.warnings().isEmpty()) {
                    out.append(": ")
                            .append(cleanMarkdownText(detail.warnings().getFirst().message()));
                }
                out.append('\n');
            }
        }
        return out.toString();
    }

    private static List<MigrationStep> buildMigrationOrder(ProjectReport report) {
        Set<String> mdiParents = new TreeSet<>();
        for (MdiRelationship relation : report.mdiRelationships()) {
            mdiParents.add(ProjectInput.key(relation.parent()));
        }
        String startupKey = null;
        if (report.startup() != null
                && !report.startup().isBlank()
                && !"sub main".equalsIgnoreCase(report.startup().strip())) {
            startupKey = ProjectInput.key(report.startup().strip());
        }

        Map<String, Integer> outgoingCount = new HashMap<>();
        Map<String, Integer> incomingCount = new HashMap<>();
        for (Transition transition : report.transitions()) {
            outgoingCount.merge(transition.sourceFile(), 1, Integer::sum);
            if (transition.targetFile() != null) {
                incomingCount.merge(transition.targetFile(), 1, Integer::sum);
            }
        }

        List<RankedFile> ranked = new ArrayList<>();
        for (FileResult file : report.files()) {
            if ("error".equals(file.status()) || "skipped".equals(file.status())) {
                continue;
            }
            ranked.add(rank(file, mdiParents, startupKey, outgoingCount, incomingCount));
        }
        ranked.sort(
                Comparator.comparingInt(RankedFile::priority)
                        .thenComparingInt(RankedFile::outgoing)
                        .thenComparing(Comparator.comparingInt(RankedFile::incoming).reversed())
                        .thenComparing(RankedFile::sourceFile));

        List<MigrationStep> steps = new ArrayList<>(ranked.size());
        for (int index = 0; index < ranked.size(); index++) {
            RankedFile item = ranked.get(index);
            FileResult file = item.file();
            steps.add(
                    new MigrationStep(
                            index + 1,
                            file.sourceFile(),
                            file.kind(),
                            file.name(),
                            item.role(),
                            item.reason()));
        }
        return steps;
    }

    private static RankedFile rank(
            FileResult file,
            Set<String> mdiParents,
            String startupKey,
            Map<String, Integer> outgoingCount,
            Map<String, Integer> incomingCount) {
        String kind = file.kind();
        if ("CLASS".equals(kind)) {
            return new RankedFile(file, 1, 0, 0, "モデル/クラス", "依存関係の少ないクラスモジュールから先に移植");
        }
        if ("MODULE".equals(kind)) {
            if (file.hasMain()) {
                return new RankedFile(file, 2, 0, 0, "共通モジュール (Sub Main)", "起動起点を含む共通モジュールを移植");
            }
            return new RankedFile(file, 2, 0, 0, "共通モジュール", "画面から参照される共通処理を移植");
        }
        if ("USERCONTROL".equals(kind)) {
            return new RankedFile(file, 3, 0, 0, "ユーザーコントロール", "複数画面で再利用されるコントロールを先に移植");
        }
        if ("FORM".equals(kind)) {
            boolean isMdiParent = matchesKey(file, mdiParents);
            boolean isStartup = startupKey != null && matchesKey(file, Set.of(startupKey));
            if (isMdiParent && isStartup) {
                return new RankedFile(file, 6, 0, 0, "MDI 親・起動画面", "各子画面の移植後に MDI 親かつ起動画面を統合");
            }
            if (isStartup) {
                return new RankedFile(file, 6, 0, 0, "起動画面", "遷移先画面の移植後に起動画面を統合");
            }
            if (isMdiParent) {
                return new RankedFile(file, 5, 0, 0, "MDI 親画面", "子画面の移植後に MDI コンテナ画面を統合");
            }
            int outgoing = outgoingCount.getOrDefault(file.sourceFile(), 0);
            int incoming = incomingCount.getOrDefault(file.sourceFile(), 0);
            String role = outgoing == 0 ? "子画面（リーフ）" : "画面";
            String reason = outgoing == 0 ? "遷移先の少ない末端画面から先に移植" : "遷移元・被参照関係を考慮し統合前に移植";
            return new RankedFile(file, 4, outgoing, incoming, role, reason);
        }
        return new RankedFile(file, 7, 0, 0, "その他", "補助ファイルを移植");
    }

    private static boolean matchesKey(FileResult file, Set<String> keys) {
        if (file.name() != null && keys.contains(ProjectInput.key(file.name()))) {
            return true;
        }
        String stem = ProjectInput.stem(ProjectInput.filename(Path.of(file.sourceFile())));
        return keys.contains(ProjectInput.key(stem));
    }

    private static FileEntry toFileEntry(FileResult file) {
        return new FileEntry(
                file.sourceFile(),
                file.kind(),
                file.name(),
                file.caption(),
                file.status(),
                file.codeParseEngine(),
                file.hasMain(),
                file.procedureCount(),
                file.warnings().size(),
                file.diagnostics().size(),
                file.artifacts());
    }

    private static TransitionEntry toTransitionEntry(Transition transition) {
        CodeIr.Transition evidence = transition.evidence();
        String modality =
                evidence.modality() == null || evidence.modality().isEmpty()
                        ? null
                        : evidence.modality();
        return new TransitionEntry(
                transition.sourceFile(),
                transition.sourceName(),
                transition.targetFile(),
                evidence.target(),
                evidence.action(),
                modality,
                evidence.procedure(),
                evidence.line(),
                transition.resolved());
    }

    private static List<ExternalDependency> buildExternalDependencies(
            Map<String, CodeIr> codesByFile) {
        Map<String, CodeIr> sortedCodes = new TreeMap<>(codesByFile);
        Map<DepKey, DepAccumulator> grouped = new LinkedHashMap<>();
        for (Map.Entry<String, CodeIr> entry : sortedCodes.entrySet()) {
            String sourceFile = entry.getKey();
            CodeIr code = entry.getValue();
            if (code == null) {
                continue;
            }
            for (CodeIr.Finding finding : code.findings()) {
                if (!EXTERNAL_KINDS.contains(finding.kind())) {
                    continue;
                }
                String target = normalizeField(finding.target());
                String detail = normalizeField(finding.detail());
                DepKey key =
                        new DepKey(
                                finding.kind(),
                                target.toLowerCase(Locale.ROOT),
                                detail.toLowerCase(Locale.ROOT));
                DepAccumulator acc =
                        grouped.computeIfAbsent(
                                key, ignored -> new DepAccumulator(finding.kind(), target, detail));
                acc.count++;
                acc.files.add(sourceFile);
            }
        }
        return grouped.values().stream()
                .sorted(
                        Comparator.comparing(DepAccumulator::category)
                                .thenComparing(acc -> acc.target.toLowerCase(Locale.ROOT))
                                .thenComparing(acc -> acc.detail.toLowerCase(Locale.ROOT)))
                .map(
                        acc ->
                                new ExternalDependency(
                                        acc.category,
                                        acc.target,
                                        acc.detail,
                                        acc.count,
                                        List.copyOf(acc.files)))
                .toList();
    }

    private static String normalizeField(String value) {
        return value == null ? "" : value.strip();
    }

    private static String replacementHint(ProjectInput.Dependency dependency) {
        String key =
                (dependency.library() == null ? "" : dependency.library()).toLowerCase(Locale.ROOT);
        if (key.contains("msado") || key.contains("adodb")) {
            return "接続先に対応する ADO.NET プロバイダーを確認";
        }
        if (key.contains("msxml")) {
            return "HTTP は HttpClient、応答形式に応じたパーサーを使用";
        }
        if (key.contains("scrrun")) {
            return "System.IO";
        }
        if (key.contains("msflxgrd") || key.contains("mshflxgrd")) {
            return "WPF DataGrid";
        }
        if (key.contains("tabctl32")) {
            return "WPF TabControl";
        }
        if (key.contains("mscomctl")) {
            return "WPF ToolBar/StatusBar/TreeView/ListView";
        }
        return "-";
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "DB_IO" -> "DB_IO (DB)";
            case "EXTERNAL_IO" -> "EXTERNAL_IO (外部I/O・COM)";
            case "API_DECLARATION" -> "API_DECLARATION (Win32 API)";
            default -> category;
        };
    }

    private static String artifactLink(String path) {
        if (path == null) {
            return "-";
        }
        String label = tableCell(path);
        String href = DocumentViewerRenderer.encodeArtifactPath(path);
        return "[" + label + "](" + href + ")";
    }

    static String inlineCode(String text) {
        String clean = cleanMarkdownText(text);
        String delimiter = "`";
        while (clean.contains(delimiter)) {
            delimiter += "`";
        }
        String padding = clean.contains("`") ? " " : "";
        return delimiter + padding + clean + padding + delimiter;
    }

    private static String inlineCodeTableCell(String text) {
        return inlineCode(text).replace("|", "\\|");
    }

    private static String tableCell(String text) {
        return cleanMarkdownText(text).replace("|", "\\|").replace("`", "\\`");
    }

    private static String cleanMarkdownText(String text) {
        return text == null
                ? ""
                : text.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').strip();
    }

    private record RankedFile(
            FileResult file, int priority, int outgoing, int incoming, String role, String reason) {
        String sourceFile() {
            return file.sourceFile();
        }
    }

    private record DepKey(String category, String targetKey, String detailKey) {}

    private static final class DepAccumulator {
        private final String category;
        private final String target;
        private final String detail;
        private final Set<String> files = new TreeSet<>();
        private int count;

        private DepAccumulator(String category, String target, String detail) {
            this.category = category;
            this.target = target;
            this.detail = detail;
        }

        private String category() {
            return category;
        }
    }
}
