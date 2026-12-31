package vb6rosetta;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.Transition;

final class ProjectIndex {
    static Path write(Path output, ProjectReport report) throws IOException {
        Map<String, FileResult> byPath = new HashMap<>();
        for (FileResult file : report.files()) {
            byPath.putIfAbsent(file.sourceFile(), file);
        }
        var summary = report.summary();
        Map<String, Object> model =
                Map.of(
                        "name", report.projectName(),
                        "input", report.input(),
                        "mode", report.mode(),
                        "encoding", report.encoding(),
                        "summary",
                                Map.of(
                                        "forms", summary.forms(),
                                        "astSuccesses", summary.astSuccesses(),
                                        "regexFallbackFiles", summary.regexFallbackFiles(),
                                        "failedFiles", summary.failedFiles()),
                        "files", report.files().stream().map(ProjectIndex::fileView).toList(),
                        "mdiRelationships",
                                report.mdiRelationships().stream()
                                        .map(
                                                relation ->
                                                        Map.of(
                                                                "parent",
                                                                relation.parent(),
                                                                "children",
                                                                relation.children()))
                                        .toList(),
                        "transitions",
                                report.transitions().stream()
                                        .map(transition -> transitionView(transition, byPath))
                                        .toList());
        return HtmlTemplates.write("index.ftlh", model, output.resolve("index.html"));
    }

    private static Map<String, Object> fileView(FileResult file) {
        var artifacts =
                file.artifacts().entrySet().stream()
                        .map(entry -> link(entry.getValue(), entry.getKey()))
                        .toList();
        return Map.of(
                "name", file.name(),
                "sourceFile", file.sourceFile(),
                "status", file.status(),
                "artifacts", artifacts);
    }

    private static Map<String, Object> transitionView(
            Transition transition, Map<String, FileResult> byPath) {
        var evidence = transition.evidence();
        return Map.of(
                "source", screenLink(byPath.get(transition.sourceFile()), transition.sourceName()),
                "target", screenLink(byPath.get(transition.targetFile()), evidence.target()),
                "resolved", transition.resolved(),
                "action", evidence.action(),
                "line", evidence.line());
    }

    private static Map<String, String> screenLink(FileResult file, String name) {
        String artifact =
                file == null
                        ? null
                        : file.artifacts().getOrDefault("html", file.artifacts().get("logic"));
        return artifact == null ? Map.of("label", name) : link(artifact, name);
    }

    private static Map<String, String> link(String artifact, String label) {
        int slash = artifact.indexOf('/');
        String filename =
                URLEncoder.encode(artifact.substring(slash + 1), StandardCharsets.UTF_8)
                        .replace("+", "%20");
        return Map.of("href", artifact.substring(0, slash + 1) + filename, "label", label);
    }
}
