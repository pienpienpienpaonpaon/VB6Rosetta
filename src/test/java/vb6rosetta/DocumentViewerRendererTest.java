package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentViewerRendererTest {
    @TempDir Path temp;

    @Test
    void rendersMarkdownViewerWithConditionalMermaidAndEscapedSource() throws IOException {
        Path withMermaid = temp.resolve("with_mermaid.html");
        String markdown =
                """
                # 見出し
                ```mermaid
                flowchart LR
                    a --> b
                ```
                </textarea><script>alert(1)</script>
                <img src=x onerror=alert(2)>
                """;
        DocumentViewerRenderer.writeMarkdown(
                "Title <Test>",
                "sub & meta",
                markdown,
                "Detail #購買+.md",
                List.of(
                        DocumentViewerRenderer.Breadcrumb.link("Demo <Proj>", "../index.html"),
                        DocumentViewerRenderer.Breadcrumb.current("Logic & <Spec>")),
                List.of(new DocumentViewerRenderer.NavLink("一覧", "../index.html")),
                withMermaid);

        String html = Files.readString(withMermaid);
        assertTrue(html.contains("data-viewer=\"markdown\""));
        assertTrue(html.contains("aria-label=\"パンくずリスト\""));
        assertTrue(html.contains("<a href=\"../index.html\">Demo &lt;Proj&gt;</a>"));
        assertTrue(html.contains("<span aria-current=\"page\">Logic &amp; &lt;Spec&gt;</span>"));
        assertTrue(html.contains("../assets/markdown-it.min.js"));
        assertTrue(html.contains("../assets/highlight.min.js"));
        assertTrue(html.contains("../assets/hljs-vbnet.min.js"));
        assertTrue(html.contains("../assets/mermaid.min.js"));
        assertTrue(html.contains("../assets/viewer.js"));
        assertTrue(html.contains("<title>Title &lt;Test&gt;</title>"));
        assertTrue(html.contains("sub &amp; meta"));
        assertTrue(html.contains("href=\"Detail%20%23%E8%B3%BC%E8%B2%B7%2B.md\""));
        assertTrue(html.contains("<a href=\"../index.html\">一覧</a>"));
        assertTrue(html.contains("&lt;/textarea&gt;&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(html.contains("&lt;img src=x onerror=alert(2)&gt;"));
        assertFalse(html.contains("</textarea><script>alert(1)</script>"));
        assertTrue(html.contains("id=\"toggle-raw-btn\""));

        Path withoutMermaid = temp.resolve("no_mermaid.html");
        DocumentViewerRenderer.writeMarkdown(
                "Plain",
                "plain.md",
                "# Plain\n\nNo diagram.",
                "plain.md",
                List.of(),
                withoutMermaid);
        String plainHtml = Files.readString(withoutMermaid);
        assertFalse(plainHtml.contains("../assets/mermaid.min.js"));
        assertTrue(plainHtml.contains("../assets/markdown-it.min.js"));
    }

    @Test
    void rendersXamlViewerWithoutMarkdownOrMermaidScripts() throws IOException {
        Path output = temp.resolve("Sample.xaml.html");
        String xaml =
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- TODO: grdMain — </textarea><script>window.__xss=1</script> -->
                <Window Title="Test" />
                """;
        DocumentViewerRenderer.writeXaml(
                "Sample — WPF XAML",
                "Sample.frm · Sample.xaml",
                xaml,
                "Sample.xaml",
                List.of(
                        DocumentViewerRenderer.Breadcrumb.link("Sample", "../html/Sample.html"),
                        DocumentViewerRenderer.Breadcrumb.current("WPF XAML")),
                List.of(new DocumentViewerRenderer.NavLink("画面設計書", "../html/Sample.html")),
                output);

        String html = Files.readString(output);
        assertTrue(html.contains("data-viewer=\"xaml\""));
        assertTrue(html.contains("aria-label=\"パンくずリスト\""));
        assertTrue(html.contains("<a href=\"../html/Sample.html\">Sample</a>"));
        assertTrue(html.contains("<span aria-current=\"page\">WPF XAML</span>"));
        assertTrue(html.contains("../assets/highlight.min.js"));
        assertTrue(html.contains("../assets/viewer.js"));
        assertFalse(html.contains("../assets/markdown-it.min.js"));
        assertFalse(html.contains("../assets/hljs-vbnet.min.js"));
        assertFalse(html.contains("../assets/mermaid.min.js"));
        assertFalse(html.contains("id=\"toggle-raw-btn\""));
        assertTrue(html.contains("xaml-card"));
        assertTrue(html.contains("href=\"Sample.xaml\""));
        assertTrue(html.contains("&lt;/textarea&gt;&lt;script&gt;window.__xss=1&lt;/script&gt;"));
        assertFalse(html.contains("</textarea><script>window.__xss=1</script>"));
    }

    @Test
    void encodesFileNamesAndArtifactPaths() {
        assertEquals(
                "DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.xaml.html",
                DocumentViewerRenderer.encodeFileName("DETAIL view #購買+.xaml.html"));
        assertEquals(
                "logic/Tools%20%231_logic.html",
                DocumentViewerRenderer.encodeArtifactPath("logic/Tools #1_logic.html"));
    }
}
