package vb6rosetta;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class DocumentViewerRenderer {
    record NavLink(String label, String href) {}

    record Breadcrumb(String label, String href) {
        static Breadcrumb link(String label, String href) {
            return new Breadcrumb(label, href);
        }

        static Breadcrumb current(String label) {
            return new Breadcrumb(label, null);
        }
    }

    private DocumentViewerRenderer() {}

    static Path writeMarkdown(
            String title,
            String subtitle,
            String markdown,
            String rawFileName,
            List<NavLink> navLinks,
            Path output)
            throws IOException {
        return writeMarkdown(title, subtitle, markdown, rawFileName, List.of(), navLinks, output);
    }

    static Path writeMarkdown(
            String title,
            String subtitle,
            String markdown,
            String rawFileName,
            List<Breadcrumb> breadcrumbs,
            List<NavLink> navLinks,
            Path output)
            throws IOException {
        return write(
                "markdown",
                title,
                subtitle,
                markdown,
                rawFileName,
                breadcrumbs,
                navLinks,
                markdown.contains("```mermaid"),
                output);
    }

    static Path writeXaml(
            String title,
            String subtitle,
            String xaml,
            String rawFileName,
            List<NavLink> navLinks,
            Path output)
            throws IOException {
        return writeXaml(title, subtitle, xaml, rawFileName, List.of(), navLinks, output);
    }

    static Path writeXaml(
            String title,
            String subtitle,
            String xaml,
            String rawFileName,
            List<Breadcrumb> breadcrumbs,
            List<NavLink> navLinks,
            Path output)
            throws IOException {
        return write(
                "xaml", title, subtitle, xaml, rawFileName, breadcrumbs, navLinks, false, output);
    }

    static List<Map<String, String>> breadcrumbModels(List<Breadcrumb> breadcrumbs) {
        return breadcrumbs.stream()
                .map(
                        item ->
                                item.href() == null
                                        ? Map.of("label", item.label())
                                        : Map.of("label", item.label(), "href", item.href()))
                .toList();
    }

    static String encodeFileName(String fileName) {
        return URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String encodeArtifactPath(String artifact) {
        int slash = artifact.indexOf('/');
        return artifact.substring(0, slash + 1) + encodeFileName(artifact.substring(slash + 1));
    }

    private static Path write(
            String mode,
            String title,
            String subtitle,
            String source,
            String rawFileName,
            List<Breadcrumb> breadcrumbs,
            List<NavLink> navLinks,
            boolean hasMermaid,
            Path output)
            throws IOException {
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("mode", mode);
        model.put("title", title);
        model.put("subtitle", subtitle);
        model.put("source", source);
        model.put("rawHref", encodeFileName(rawFileName));
        model.put("hasMermaid", hasMermaid);
        model.put("breadcrumbs", breadcrumbModels(breadcrumbs));
        model.put(
                "navLinks",
                navLinks.stream()
                        .map(link -> Map.of("label", link.label(), "href", link.href()))
                        .toList());
        return HtmlTemplates.write("viewer.ftlh", model, output);
    }
}
