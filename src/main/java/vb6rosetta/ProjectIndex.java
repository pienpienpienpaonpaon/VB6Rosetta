package vb6rosetta;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.StringJoiner;
import vb6rosetta.ProjectReport.FileResult;

final class ProjectIndex {
    static Path write(Path output, ProjectReport report) throws IOException {
        String name = escape(report.projectName());
        var page =
                new StringBuilder(
                        """
                <!doctype html>
                <html lang="ja">
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>%s</title>
                <link rel="stylesheet" href="assets/xp.css">
                <link rel="stylesheet" href="assets/screen.css">
                <main>
                <h1>%s</h1>
                <p class="source">%s · %s · %s</p>
                <p>生成 %d 画面 · AST 成功 %d ファイル · フォールバック %d ファイル · エラー %d 件</p>
                <p><a href="report.json">解析レポート</a></p>
                <h2>画面とモジュール</h2>
                <div class="table-wrap"><table>
                <thead><tr><th>名称</th><th>元ファイル</th><th>状態</th><th>生成物</th></tr></thead>
                <tbody>
                """
                                .formatted(
                                        name,
                                        name,
                                        escape(report.input()),
                                        escape(report.mode()),
                                        escape(report.encoding()),
                                        report.summary().forms(),
                                        report.summary().astSuccesses(),
                                        report.summary().regexFallbackFiles(),
                                        report.summary().failedFiles()));
        Map<String, FileResult> byPath = new HashMap<>();
        for (FileResult file : report.files()) {
            byPath.putIfAbsent(file.sourceFile(), file);
            var links = new StringJoiner(" / ");
            file.artifacts().forEach((kind, artifact) -> links.add(link(artifact, kind)));
            page.append("<tr><td>")
                    .append(escape(file.name()))
                    .append("</td><td>")
                    .append(escape(file.sourceFile()))
                    .append("</td><td>")
                    .append(escape(file.status()))
                    .append("</td><td>")
                    .append(links)
                    .append("</td></tr>\n");
        }
        page.append("</tbody></table></div>\n");
        if (!report.mdiRelationships().isEmpty()) {
            page.append("<h2>MDI の親子関係</h2><ul>\n");
            for (var relation : report.mdiRelationships()) {
                page.append("<li>")
                        .append(escape(relation.parent()))
                        .append(" → ")
                        .append(escape(String.join("、", relation.children())))
                        .append("</li>\n");
            }
            page.append("</ul>\n");
        }
        writeTransitions(page, report, byPath);
        page.append("</main>\n</html>\n");
        return Files.writeString(output.resolve("index.html"), page);
    }

    private static void writeTransitions(
            StringBuilder page, ProjectReport report, Map<String, FileResult> byPath) {
        page.append("<h2>画面遷移</h2>\n");
        if (report.transitions().isEmpty()) {
            page.append("<p>抽出された遷移はありません。</p>\n");
            return;
        }
        page.append("<ul>\n");
        for (var transition : report.transitions()) {
            var evidence = transition.evidence();
            page.append("<li>")
                    .append(
                            screenLink(
                                    byPath.get(transition.sourceFile()), transition.sourceName()))
                    .append(" → ")
                    .append(screenLink(byPath.get(transition.targetFile()), evidence.target()));
            if (!transition.resolved()) {
                page.append("（未解決）");
            }
            page.append(" · ")
                    .append(escape(evidence.action()))
                    .append(" · L")
                    .append(evidence.line())
                    .append("</li>\n");
        }
        page.append("</ul>\n");
    }

    private static String screenLink(FileResult file, String name) {
        if (file == null) {
            return escape(name);
        }
        String artifact = file.artifacts().getOrDefault("html", file.artifacts().get("logic"));
        return artifact == null ? escape(name) : link(artifact, name);
    }

    private static String link(String artifact, String label) {
        int slash = artifact.indexOf('/');
        String filename =
                URLEncoder.encode(artifact.substring(slash + 1), StandardCharsets.UTF_8)
                        .replace("+", "%20");
        return "<a href=\""
                + artifact.substring(0, slash + 1)
                + filename
                + "\">"
                + escape(label)
                + "</a>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
