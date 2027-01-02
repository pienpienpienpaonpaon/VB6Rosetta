package vb6rosetta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.Transition;

final class ProjectIndex {
    private static final ObjectMapper JSON = new ObjectMapper();

    static Path write(
            Path output,
            ProjectReport report,
            boolean hasXamlMigrationHtml,
            ScreenRelationDiagram.DiagramBundle diagram)
            throws IOException {
        Map<String, FileResult> byPath = new HashMap<>();
        for (FileResult file : report.files()) {
            byPath.putIfAbsent(file.sourceFile(), file);
        }
        var summary = report.summary();
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("name", report.projectName());
        model.put("input", report.input());
        model.put("mode", report.mode());
        model.put("encoding", report.encoding());
        if (report.startup() != null && !report.startup().isBlank()) {
            model.put("startup", report.startup());
        }
        model.put(
                "breadcrumbs",
                DocumentViewerRenderer.breadcrumbModels(
                        List.of(
                                DocumentViewerRenderer.Breadcrumb.current(
                                        report.projectName() + "（プロジェクト一覧）"))));
        model.put(
                "sectionLinks",
                List.of(
                        Map.of("label", "画面とモジュール", "href", "#files"),
                        Map.of("label", "画面遷移・関係図", "href", "#diagram"),
                        Map.of("label", "画面遷移", "href", "#transitions")));
        model.put("hasXamlMigrationHtml", hasXamlMigrationHtml);
        model.put("hasTransitionsMd", true);
        model.put("hasDiagram", diagram.hasDiagram());
        model.put("defaultMermaid", diagram.defaultMermaid());
        model.put(
                "diagramControls",
                Map.of(
                        "hasCloseOrSelf", diagram.hasCloseOrSelf(),
                        "hasMdi", diagram.hasMdi(),
                        "hasModules", diagram.hasModules(),
                        "defaultCloseSelf", diagram.defaultKey().startsWith("1-"),
                        "defaultMdi", diagram.hasMdi(),
                        "defaultModules", diagram.hasModules()));
        Map<String, Object> diagramPayload = new LinkedHashMap<>();
        diagramPayload.put("projectName", report.projectName());
        diagramPayload.put("defaultKey", diagram.defaultKey());
        diagramPayload.put("variants", diagram.variants());
        diagramPayload.put("nodeLinks", diagram.nodeLinks());
        diagramPayload.put("nodeLabels", diagram.nodeLabels());
        diagramPayload.put("unresolvedNodes", diagram.unresolvedNodes());
        model.put("diagramJson", JSON.writeValueAsString(diagramPayload));
        model.put(
                "summary",
                Map.of(
                        "forms", summary.forms(),
                        "astSuccesses", summary.astSuccesses(),
                        "regexFallbackFiles", summary.regexFallbackFiles(),
                        "failedFiles", summary.failedFiles()));
        model.put("files", report.files().stream().map(ProjectIndex::fileView).toList());
        model.put(
                "mdiRelationships",
                report.mdiRelationships().stream()
                        .map(
                                relation ->
                                        Map.of(
                                                "parent",
                                                relation.parent(),
                                                "children",
                                                relation.children()))
                        .toList());
        model.put(
                "transitions",
                report.transitions().stream()
                        .map(transition -> transitionView(transition, byPath))
                        .toList());
        return HtmlTemplates.write("index.ftlh", model, output.resolve("index.html"));
    }

    private static Map<String, Object> fileView(FileResult file) {
        Map<String, String> map = file.artifacts();
        List<Map<String, String>> artifacts = new ArrayList<>();
        addArtifact(artifacts, map.get("html"), "画面");
        String logic = map.getOrDefault("logicHtml", map.get("logic"));
        addArtifact(artifacts, logic, "ロジック");
        String xaml = map.getOrDefault("xamlHtml", map.get("xaml"));
        addArtifact(artifacts, xaml, "XAML");
        addArtifact(artifacts, map.get("ir"), "IR");
        String source = map.getOrDefault("sourceHtml", map.get("source"));
        addArtifact(artifacts, source, "ソース");
        return Map.of(
                "name", file.name(),
                "sourceFile", file.sourceFile(),
                "status", file.status(),
                "artifacts", artifacts);
    }

    private static void addArtifact(
            List<Map<String, String>> artifacts, String path, String label) {
        if (path != null) {
            artifacts.add(link(path, label));
        }
    }

    private static Map<String, Object> transitionView(
            Transition transition, Map<String, FileResult> byPath) {
        var evidence = transition.evidence();
        FileResult sourceFile = byPath.get(transition.sourceFile());
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("source", screenLink(sourceFile, transition.sourceName()));
        model.put("target", screenLink(byPath.get(transition.targetFile()), evidence.target()));
        model.put("resolved", transition.resolved());
        model.put("action", evidence.action());
        model.put("line", evidence.line());
        String sourceHtml = sourceFile == null ? null : sourceFile.artifacts().get("sourceHtml");
        if (sourceHtml != null && evidence.line() > 0) {
            model.put(
                    "lineHref",
                    DocumentViewerRenderer.encodeArtifactPath(sourceHtml) + "#L" + evidence.line());
        }
        return model;
    }

    private static Map<String, String> screenLink(FileResult file, String name) {
        if (file == null) {
            return Map.of("label", name);
        }
        Map<String, String> artifacts = file.artifacts();
        String artifact =
                artifacts.getOrDefault(
                        "html", artifacts.getOrDefault("logicHtml", artifacts.get("logic")));
        return artifact == null ? Map.of("label", name) : link(artifact, name);
    }

    private static Map<String, String> link(String artifact, String label) {
        return Map.of("href", DocumentViewerRenderer.encodeArtifactPath(artifact), "label", label);
    }
}
