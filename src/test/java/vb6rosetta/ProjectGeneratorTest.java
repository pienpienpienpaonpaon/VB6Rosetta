package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectGeneratorTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path temp;

    @Test
    void producesProjectArtifactsAndResolvesWindowsReferences() throws IOException {
        Path input = Files.createDirectory(temp.resolve("input"));
        Path childDir = Files.createDirectory(input.resolve("Screens"));
        write(
                input.resolve("Main.frm"),
                """
                VERSION 5.00
                Begin VB.MDIForm Shell
                   Caption = "Projekt & Bericht"
                End
                Attribute VB_Name = "Shell"
                Private Sub MDIForm_Load()
                    frmDetail.Show vbModal
                End Sub
                """);
        write(
                childDir.resolve("Detail view #購買+.frm"),
                """
                Begin VB.Form frmDetail
                    MDIChild = -1
                    ScaleMode = 3
                    Begin VB.TextBox txtSecret
                        PasswordChar = "*"
                        Left = 150
                        Top = 300
                        Width = 1500
                        Height = 450
                        TabIndex = 2
                    End
                End
                Attribute VB_Name = "frmDetail"
                """);
        write(
                input.resolve("Tools.bas"),
                """
                Attribute VB_Name = "Tools"
                Public Sub GoToDetail()
                    frmDetail.Show
                    frmMissing.Show
                End Sub
                """);
        write(
                input.resolve("State.cls"),
                """
                VERSION 1.0 CLASS
                BEGIN
                  MultiUse = -1
                END
                Attribute VB_Name = "State"
                Public Function Current() As Integer
                    Current = 1
                End Function
                """);
        write(
                input.resolve("Widgets.ctl"),
                """
                VERSION 5.00
                Begin VB.UserControl Widgets
                    ClientWidth = 2400
                    ClientHeight = 1200
                    Begin VB.TextBox txtAmount
                        Left = 150
                        Top = 150
                        Width = 1200
                        Height = 300
                    End
                End
                Attribute VB_Name = "Widgets"
                Public Event OnEnter(ByVal Text As String)
                Private Sub UserControl_Initialize()
                    RaiseEvent OnEnter(txtAmount.Text)
                End Sub
                """);
        Path project =
                write(
                        input.resolve("Demo.vbp"),
                        """
                Type=Exe
                Name="Demo <Test> & '${input}'"
                Startup="Shell"
                Form=Main.frm
                Form="screens\\DETAIL view #購買+.frm"
                Module=Tools; Tools.bas
                Class=State; State.cls
                UserControl=Widgets.ctl
                PropertyPage=Props.pag
                """);

        Path output = temp.resolve("out");
        Run run = run(project, output, "--encoding", "UTF-8");
        assertEquals(0, run.exitCode(), run.errors());
        JsonNode report = json(output.resolve("report.json"));
        String version = AppVersion.version();
        assertEquals(version, report.path("toolVersion").asText());
        assertEquals("Shell", report.path("startup").asText());
        assertEquals(
                "Projekt & Bericht",
                report.path("files")
                        .valueStream()
                        .filter(file -> "Main.frm".equals(file.path("sourceFile").asText()))
                        .findFirst()
                        .orElseThrow()
                        .path("caption")
                        .asText());
        assertEquals(2, report.at("/summary/forms").asInt());
        assertEquals(1, report.at("/summary/userControls").asInt());
        assertEquals(1, report.at("/summary/modules").asInt());
        assertEquals(1, report.at("/summary/classes").asInt());
        assertEquals(5, report.at("/summary/analyzedFiles").asInt());
        assertEquals(1, report.at("/summary/skippedFiles").asInt());
        assertFalse(report.toString().contains("moduleCode"));
        assertTrue(
                report.path("files")
                        .valueStream()
                        .filter(file -> "Tools.bas".equals(file.path("sourceFile").asText()))
                        .findFirst()
                        .orElseThrow()
                        .at("/artifacts/ir")
                        .asText()
                        .equals("ir/Tools.ir.json"));
        JsonNode toolsIr = json(output.resolve("ir/Tools.ir.json"));
        assertEquals(version, toolsIr.at("/meta/toolVersion").asText());
        assertEquals("Tools.bas", toolsIr.at("/meta/sourceFile").asText());
        assertEquals("MODULE", toolsIr.at("/meta/kind").asText());
        assertEquals("Tools", toolsIr.at("/meta/name").asText());
        assertEquals(1, toolsIr.at("/code/procedures").size());
        JsonNode stateIr = json(output.resolve("ir/State.ir.json"));
        assertEquals(version, stateIr.at("/meta/toolVersion").asText());
        assertEquals("CLASS", stateIr.at("/meta/kind").asText());
        assertEquals("State", stateIr.at("/meta/name").asText());
        assertEquals(1, stateIr.at("/code/procedures").size());
        assertTrue(Files.isRegularFile(output.resolve("cross_references.json")));
        assertTrue(Files.isRegularFile(output.resolve("cross_references.md")));
        JsonNode manifest = json(output.resolve("manifest.json"));
        assertEquals("cross_references.json", manifest.path("crossReferences").asText());
        assertEquals("1.0", manifest.path("schemaVersion").asText());
        assertEquals(version, manifest.path("toolVersion").asText());
        assertEquals("Shell", manifest.path("startup").asText());
        assertEquals(2, manifest.at("/summary/forms").asInt());
        assertEquals(1, manifest.at("/summary/userControls").asInt());
        assertEquals(1, manifest.at("/summary/modules").asInt());
        assertEquals(1, manifest.at("/summary/classes").asInt());
        assertEquals(5, manifest.path("recommendedMigrationOrder").size());
        assertEquals("State.cls", manifest.at("/recommendedMigrationOrder/0/sourceFile").asText());
        assertEquals("Tools.bas", manifest.at("/recommendedMigrationOrder/1/sourceFile").asText());
        assertEquals(
                "Widgets.ctl", manifest.at("/recommendedMigrationOrder/2/sourceFile").asText());
        assertEquals("Main.frm", manifest.at("/recommendedMigrationOrder/4/sourceFile").asText());
        assertEquals(3, manifest.path("transitions").size());
        assertTrue(Files.isRegularFile(output.resolve("ir/Widgets.ir.json")));
        assertTrue(Files.isRegularFile(output.resolve("html/Widgets.html")));
        String widgetsLogic = Files.readString(output.resolve("logic/Widgets_logic.md"));
        assertTrue(widgetsLogic.contains("イベント宣言"), widgetsLogic);
        assertTrue(widgetsLogic.contains("イベント発行"), widgetsLogic);
        assertTrue(widgetsLogic.contains("OnEnter"), widgetsLogic);
        String widgetsXaml = Files.readString(output.resolve("xaml/Widgets.xaml"));
        assertTrue(widgetsXaml.contains("<UserControl"), widgetsXaml);
        assertTrue(widgetsXaml.contains("<UserControl.Resources>"), widgetsXaml);
        assertTrue(Files.isRegularFile(output.resolve("LLM_INDEX.md")));
        String llmIndex = Files.readString(output.resolve("LLM_INDEX.md"));
        assertTrue(llmIndex.contains("# LLM 移植ガイド: Demo <Test> & '${input}'"));
        assertTrue(llmIndex.contains("- 生成ツール: `VB6Rosetta " + version + "`"));
        assertTrue(llmIndex.contains("ユーザーコントロール 1"));
        assertTrue(llmIndex.contains("[manifest.json](manifest.json)"));
        assertTrue(llmIndex.contains("[transitions.md](transitions.md)"));
        assertTrue(llmIndex.contains("[cross_references.md](cross_references.md)"));
        assertTrue(llmIndex.contains("画面間データ契約"));
        assertTrue(
                llmIndex.contains(
                        "[xaml/xaml_migration_report.md](xaml/xaml_migration_report.md)"));
        assertTrue(llmIndex.contains("ir/Tools.ir.json"));
        assertTrue(llmIndex.contains("ir/State.ir.json"));
        assertTrue(llmIndex.contains("Widgets.ctl"));
        assertTrue(llmIndex.contains("Props.pag"));
        Path outputRepeat = temp.resolve("out-repeat");
        assertEquals(0, run(project, outputRepeat, "--encoding", "UTF-8").exitCode());
        assertEquals(
                Files.readString(output.resolve("manifest.json")),
                Files.readString(outputRepeat.resolve("manifest.json")));
        assertEquals(llmIndex, Files.readString(outputRepeat.resolve("LLM_INDEX.md")));
        assertEquals("Shell", report.at("/mdiRelationships/0/parent").asText());
        assertEquals("frmDetail", report.at("/mdiRelationships/0/children/0").asText());
        assertEquals(3, report.path("transitions").size(), report.toPrettyString());
        assertEquals(
                "screens/DETAIL view #購買+.frm", report.at("/transitions/0/targetFile").asText());
        assertEquals(
                "frmDetail",
                json(output.resolve("ir/DETAIL view #購買+.ir.json")).at("/form/name").asText());
        String index = Files.readString(output.resolve("index.html"));
        assertTrue(
                index.contains("<meta name=\"generator\" content=\"VB6Rosetta " + version + "\">"));
        assertTrue(index.contains("Generated by VB6Rosetta v" + version));
        assertTrue(
                index.contains(
                        "<a class=\"footer-link\" href=\""
                                + HtmlTemplates.PROJECT_URL
                                + "\" target=\"_blank\" rel=\"noopener noreferrer\">"));
        assertTrue(
                index.contains(
                        "<link rel=\"icon\" type=\"image/png\" href=\"assets/favicon.png\">"));
        assertTrue(index.contains("<img class=\"footer-logo\" src=\"assets/favicon.png\""));
        assertTrue(index.contains("Demo &lt;Test&gt; &amp; &#39;${input}&#39;"));
        assertTrue(index.contains("起動: Shell"));
        assertTrue(index.contains("<a href=\"transitions.md\">画面遷移 Markdown</a>"));
        assertTrue(index.contains("<h2 id=\"diagram\">画面遷移・関係図</h2>"));
        assertTrue(index.contains("aria-label=\"パンくずリスト\""));
        assertTrue(index.contains("id=\"files\""));
        assertTrue(index.contains("id=\"diagram\""));
        assertTrue(index.contains("id=\"transitions\""));
        assertTrue(index.contains("href=\"#diagram\""));
        assertTrue(index.contains("assets/diagram.js"));
        assertTrue(index.contains("assets/mermaid.min.js"));
        assertTrue(index.contains("id=\"diagram-popover\""));
        assertTrue(index.contains("破線橙ノードをクリックすると未解決の理由を表示します"));
        assertTrue(index.contains("unresolvedNodes"));
        assertTrue(index.contains("frmMissing"));
        assertTrue(index.contains("logic/Tools_logic.html"));
        assertTrue(index.contains("Shell → frmDetail"));
        assertTrue(
                index.contains(
                        "<a href=\"logic/Tools_logic.html\">Tools</a> → "
                                + "<a href=\"html/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.html\">frmDetail</a>"));
        assertTrue(index.contains(" → frmMissing（未解決） · Show · L4"));
        assertTrue(index.contains("<a href=\"xaml/xaml_migration_report.html\">WPF XAML 移植課題</a>"));
        assertTrue(index.contains("<a href=\"manifest.json\">LLM マニフェスト</a>"));
        assertTrue(index.contains("<a href=\"LLM_INDEX.md\">LLM 移植ガイド</a>"));
        String xaml = Files.readString(output.resolve("xaml/DETAIL view #購買+.xaml"));
        assertTrue(xaml.contains("PasswordBox"), xaml);
        assertTrue(xaml.contains("Canvas.Left=\"10"), xaml);
        assertTrue(Files.isRegularFile(output.resolve("transitions.md")));
        String transitionsMd = Files.readString(output.resolve("transitions.md"));
        assertTrue(transitionsMd.contains("# 画面遷移・関係図: Demo <Test> & '${input}'"));
        assertTrue(transitionsMd.contains("```mermaid"));
        assertTrue(transitionsMd.contains("起動起点: `Shell`"));
        assertTrue(transitionsMd.contains("subgraph mdi_0"));
        assertTrue(Files.isRegularFile(output.resolve("xaml/DETAIL view #購買+.xaml.html")));
        assertTrue(Files.isRegularFile(output.resolve("xaml/xaml_migration_report.md")));
        assertTrue(Files.isRegularFile(output.resolve("xaml/xaml_migration_report.html")));
        assertTrue(Files.isRegularFile(output.resolve("logic/Tools_logic.html")));
        assertTrue(Files.isRegularFile(output.resolve("logic/State_logic.md")));
        assertTrue(Files.isRegularFile(output.resolve("logic/State_logic.html")));
        String detailHtml = Files.readString(output.resolve("html/DETAIL view #購買+.html"));
        assertTrue(detailHtml.contains("../index.html"));
        assertTrue(detailHtml.contains("../index.html#files"));
        assertTrue(detailHtml.contains("../index.html#diagram"));
        assertTrue(detailHtml.contains("aria-label=\"パンくずリスト\""));
        assertTrue(
                detailHtml.contains(
                        "../logic/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B_logic.html"));
        assertTrue(
                detailHtml.contains("../xaml/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.xaml.html"));
        String detailLogicHtml =
                Files.readString(output.resolve("logic/DETAIL view #購買+_logic.html"));
        assertTrue(detailLogicHtml.contains("aria-label=\"パンくずリスト\""));
        assertTrue(detailLogicHtml.contains("../index.html#diagram"));
        assertTrue(
                detailLogicHtml.contains("../html/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.html"));
        assertTrue(
                detailLogicHtml.contains(
                        "../xaml/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.xaml.html"));
        String toolsLogicHtml = Files.readString(output.resolve("logic/Tools_logic.html"));
        assertTrue(toolsLogicHtml.contains("../index.html#files"));
        assertTrue(toolsLogicHtml.contains("aria-label=\"パンくずリスト\""));
        String detailXamlHtml = Files.readString(output.resolve("xaml/DETAIL view #購買+.xaml.html"));
        assertTrue(detailXamlHtml.contains("aria-label=\"パンくずリスト\""));
        assertTrue(detailXamlHtml.contains("../index.html#diagram"));
        assertTrue(detailXamlHtml.contains("xaml_migration_report.html"));
        String migrationHtml = Files.readString(output.resolve("xaml/xaml_migration_report.html"));
        assertTrue(migrationHtml.contains("aria-label=\"パンくずリスト\""));
        assertTrue(migrationHtml.contains("../index.html#diagram"));
        assertTrue(
                detailXamlHtml.contains(
                        "../logic/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B_logic.html"));
        for (String key : List.of("logicHtml", "xamlHtml")) {
            assertTrue(report.path("files").toString().contains(key), key);
        }
        assertFalse(report.path("files").toString().contains("sourceHtml"));
        assertFalse(detailHtml.contains("source-line-link"));
        assertFalse(detailHtml.contains("元ソース"));
        assertFalse(index.contains("source-line-link"));
        for (String asset :
                List.of(
                        "xp.css",
                        "favicon.png",
                        "preview.js",
                        "diagram.js",
                        "markdown-it.min.js",
                        "markdown-it-LICENSE.txt",
                        "highlight.min.js",
                        "hljs-vbnet.min.js",
                        "github.min.css",
                        "highlight-js-LICENSE.txt",
                        "mermaid.min.js",
                        "mermaid-LICENSE.txt",
                        "viewer.js",
                        "viewer.css")) {
            assertTrue(Files.isRegularFile(output.resolve("assets/" + asset)), asset);
        }
    }

    @Test
    void generatesDiagramAndTransitionsMdForHtmlOnlyProjectAndIgnoresNoneStartup()
            throws IOException {
        Path input = Files.createDirectory(temp.resolve("proj"));
        write(
                input.resolve("frmStart.frm"),
                """
                Begin VB.Form frmStart
                    Caption = "開始"
                End
                Attribute VB_Name = "frmStart"
                Private Sub Form_Load()
                    frmNext.Show
                End Sub
                """);
        write(
                input.resolve("frmNext.frm"),
                """
                Begin VB.Form frmNext
                    Caption = "次画面"
                End
                Attribute VB_Name = "frmNext"
                """);
        Path project =
                write(
                        input.resolve("HtmlOnly.vbp"),
                        """
                Type=Exe
                Name="HtmlOnly"
                Startup="(None)"
                Form=frmStart.frm
                Form=frmNext.frm
                """);
        Path output = temp.resolve("html-only-proj");
        Run run = run(project, output, "--encoding", "UTF-8", "--targets", "html-xp");
        assertEquals(0, run.exitCode(), run.errors());
        JsonNode report = json(output.resolve("report.json"));
        assertTrue(report.path("startup").isNull());
        assertTrue(Files.isRegularFile(output.resolve("index.html")));
        assertTrue(Files.isRegularFile(output.resolve("transitions.md")));
        assertTrue(Files.isRegularFile(output.resolve("assets/mermaid.min.js")));
        assertTrue(Files.isRegularFile(output.resolve("assets/diagram.js")));
        assertFalse(Files.exists(output.resolve("assets/viewer.js")));
        assertFalse(Files.exists(output.resolve("assets/markdown-it.min.js")));
    }

    @Test
    void convertsSingleUserControlFileWithCtlExtension() throws IOException {
        Path ctl =
                write(
                        temp.resolve("Pad.ctl"),
                        """
                VERSION 5.00
                Begin VB.UserControl Pad
                    ClientWidth = 1500
                    ClientHeight = 900
                    Begin VB.CommandButton btnOk
                        Caption = "OK"
                    End
                End
                Attribute VB_Name = "Pad"
                Public Event Pressed()
                Private Sub UserControl_Initialize()
                    RaiseEvent Pressed
                End Sub
                """);
        Path output = temp.resolve("ctl-out");
        Run run = run(ctl, output, "--encoding", "UTF-8", "--targets", "html-xp,wpf-xaml,logic-md");
        assertEquals(0, run.exitCode(), run.errors());
        JsonNode report = json(output.resolve("report.json"));
        assertEquals(0, report.at("/summary/forms").asInt());
        assertEquals(1, report.at("/summary/userControls").asInt());
        assertTrue(Files.readString(output.resolve("xaml/Pad.xaml")).contains("<UserControl"));
        assertTrue(Files.readString(output.resolve("logic/Pad_logic.md")).contains("イベント宣言"));
    }

    @Test
    void copiesOnlyRequiredViewerAssetsPerTargetCombination() throws IOException {
        Path form =
                write(
                        temp.resolve("Solo.frm"),
                        """
                Begin VB.Form Solo
                    Caption = "Solo"
                    Begin VB.Label lbl
                        Caption = "Hello"
                    End
                End
                """);
        Path htmlOnly = temp.resolve("html-only");
        assertEquals(0, run(form, htmlOnly, "--targets", "html-xp").exitCode());
        assertTrue(Files.isRegularFile(htmlOnly.resolve("assets/xp.css")));
        assertTrue(Files.isRegularFile(htmlOnly.resolve("manifest.json")));
        assertFalse(Files.exists(htmlOnly.resolve("cross_references.json")));
        assertFalse(Files.exists(htmlOnly.resolve("cross_references.md")));
        assertFalse(Files.exists(htmlOnly.resolve("LLM_INDEX.md")));
        assertFalse(Files.exists(htmlOnly.resolve("assets/viewer.js")));
        assertFalse(Files.exists(htmlOnly.resolve("assets/markdown-it.min.js")));
        assertFalse(Files.exists(htmlOnly.resolve("assets/mermaid.min.js")));

        Path htmlAndXaml = temp.resolve("html-xaml");
        assertEquals(0, run(form, htmlAndXaml, "--targets", "html-xp,wpf-xaml").exitCode());
        assertTrue(Files.isRegularFile(htmlAndXaml.resolve("xaml/Solo.xaml.html")));
        assertTrue(Files.isRegularFile(htmlAndXaml.resolve("assets/viewer.js")));
        assertTrue(Files.isRegularFile(htmlAndXaml.resolve("assets/highlight.min.js")));
        assertFalse(Files.exists(htmlAndXaml.resolve("assets/mermaid.min.js")));
        assertFalse(Files.exists(htmlAndXaml.resolve("assets/hljs-vbnet.min.js")));
    }

    @Test
    void continuesAfterMissingInvalidAndRepeatedProjectReferences() throws IOException {
        Path input = Files.createDirectory(temp.resolve("input"));
        Path one = Files.createDirectory(input.resolve("one"));
        Path two = Files.createDirectory(input.resolve("two"));
        write(one.resolve("Same.frm"), "Begin VB.Form First\nEnd\n");
        write(two.resolve("Same.frm"), "Begin VB.Form Second\nEnd\n");
        write(input.resolve("Broken.frm"), "Begin VB.Form Broken\n");
        write(temp.resolve("Outside.frm"), "Begin VB.Form Outside\nEnd\n");
        Path project =
                write(
                        input.resolve("Mixed.vbp"),
                        """
                Form=one\\Same.frm
                Form=two\\Same.frm
                Form=one\\Same.frm
                Form=Broken.frm
                Form=Missing.frm
                Form=..\\Outside.frm
                Form=C:\\source\\External.frm
                Module=ReadMe; ReadMe.txt
                """);
        Path output = temp.resolve("out");
        Run run = run(project, output, "--mode", "regex", "--targets", "logic-md");
        assertEquals(1, run.exitCode(), run.errors());
        assertTrue(run.errors().contains("Missing.frm"));
        assertTrue(run.errors().contains("ReadMe.txt"));
        JsonNode summary = json(output.resolve("report.json")).path("summary");
        assertEquals(2, summary.path("forms").asInt());
        assertEquals(4, summary.path("failedFiles").asInt());
        assertEquals(2, summary.path("skippedFiles").asInt());
        assertTrue(Files.isRegularFile(output.resolve("ir/Same.ir.json")));
        assertTrue(Files.isRegularFile(output.resolve("logic/Same-2_logic.md")));
        assertFalse(Files.exists(output.resolve("html")));
        assertFalse(Files.exists(output.resolve("index.html")));
        assertFalse(Files.exists(output.resolve("assets")));
        assertFalse(Files.exists(output.resolve("xaml")));
        assertFalse(Files.exists(output.resolve("ir/Outside.ir.json")));
    }

    @Test
    void reportsStrictErrorsAndHybridFallbackOnOriginalLines() throws IOException {
        Path input = temp.resolve("frmJpBroken.frm");
        try (var fixture = getClass().getResourceAsStream("/fixtures/frmJpBroken.frm")) {
            Files.copy(fixture, input);
        }
        Path strict = temp.resolve("strict");
        Path hybrid = temp.resolve("hybrid");
        Path regex = temp.resolve("regex");
        Run strictRun = run(input, strict, "--mode", "strict", "--targets", "logic-md");
        assertEquals(1, strictRun.exitCode(), strictRun.errors());
        JsonNode strictReport = json(strict.resolve("report.json"));
        assertEquals(1, strictReport.at("/summary/failedFiles").asInt());
        assertTrue(
                strictReport
                        .at("/files/0/diagnostics")
                        .valueStream()
                        .anyMatch(diagnostic -> diagnostic.path("line").asInt() == 27));

        Run hybridRun = run(input, hybrid, "--targets", "logic-md", "--include-source");
        assertEquals(0, hybridRun.exitCode(), hybridRun.errors());
        assertTrue(hybridRun.errors().contains("[warning]"));
        JsonNode hybridIr = json(hybrid.resolve("ir/frmJpBroken.ir.json"));
        assertEquals("regex-fallback", hybridIr.at("/meta/codeParseEngine").asText());
        assertTrue(hybridIr.path("code").toString().contains("regex_fallback"));
        assertEquals(
                1, json(hybrid.resolve("report.json")).at("/summary/regexFallbackFiles").asInt());
        String withSource = Files.readString(hybrid.resolve("logic/frmJpBroken_logic.md"));
        assertTrue(withSource.contains("quantity = )"), withSource);

        Run regexRun = run(input, regex, "--mode", "regex", "--targets", "logic-md");
        assertEquals(0, regexRun.exitCode(), regexRun.errors());
        JsonNode regexIr = json(regex.resolve("ir/frmJpBroken.ir.json"));
        assertEquals("regex", regexIr.at("/meta/codeParseEngine").asText());
        assertFalse(
                Files.readString(regex.resolve("logic/frmJpBroken_logic.md"))
                        .contains("quantity = )"));
    }

    @Test
    void decodesWindows1252AndGbkWithoutTranscodingTheInput() throws IOException {
        for (String encoding : List.of("windows-1252", "GBK")) {
            String caption = "GBK".equals(encoding) ? "输入年份" : "Crème €";
            Path input = temp.resolve(encoding + ".frm");
            Files.writeString(
                    input,
                    "Begin VB.Form Test\n Caption = \"" + caption + "\"\nEnd\n",
                    Charset.forName(encoding));
            Path output = temp.resolve(encoding + "-out");
            Run run = run(input, output, "--encoding", encoding);
            assertEquals(0, run.exitCode(), run.errors());
            assertEquals(
                    caption,
                    json(output.resolve("ir/" + encoding + ".ir.json"))
                            .at("/form/caption")
                            .asText());
            assertTrue(
                    Files.readString(output.resolve("html/" + encoding + ".html"))
                            .contains(caption));
        }
    }

    @Test
    void exportsNormalizedUtf8SourcesAndParsesVbpDependencies() throws IOException {
        Path input = Files.createDirectory(temp.resolve("dep-input"));
        Charset cp932 = Charset.forName("windows-31j");
        String frmText =
                "VERSION 5.00\r\n"
                        + "Begin VB.Form frmSales\r\n"
                        + "   Caption = \"売上\"\r\n"
                        + "End\r\n"
                        + "Attribute VB_Name = \"frmSales\"\r\n"
                        + "Private Sub Form_Load()\r\n"
                        + "End Sub\r\n";
        String basText =
                "Attribute VB_Name = \"Main\"\r\n"
                        + "Public Sub Main()\r\n"
                        + "    frmSales.Show\r\n"
                        + "End Sub\r\n";
        String clsText =
                "Attribute VB_Name = \"Payment\"\r\n"
                        + "' DTO コメント\r\n"
                        + "Public Amount As Currency\r\n";
        Files.writeString(input.resolve("frmSales.frm"), frmText, cp932);
        Files.writeString(input.resolve("Main.bas"), basText, cp932);
        Files.writeString(input.resolve("Payment.cls"), clsText, cp932);
        Path project =
                Files.writeString(
                        input.resolve("Sales.vbp"),
                        """
                Type=Exe
                Name="SalesApp"
                Startup="Sub Main"
                Reference=*\\G{2A75196C-D9EB-4129-B803-931327F72D5C}#2.8#0#C:\\Program Files (x86)\\Common Files\\System\\ado\\msado28.tlb#Microsoft ActiveX Data Objects 2.8 Library
                Reference=*\\G{F5078F18-C551-11D3-89B9-0000F81FE221}#6.0#0#C:/Windows/SysWOW64/msxml6.dll#Microsoft XML, v6.0
                Reference=*\\G{11111111-1111-1111-1111-111111111111}#1.0#0##Fallback Description Only
                Reference=*\\G{22222222-2222-2222-2222-222222222222}#1.0#0#   #
                Reference=malformed-reference-line
                Object={5E9E78A0-531B-11CF-91F6-C2863C385E30}#1.0#0; MSFLXGRD.OCX
                Object=malformed-object-line
                Form=frmSales.frm
                Module=Main; Main.bas
                Class=Payment; Payment.cls
                """,
                        cp932);

        Path output = temp.resolve("dep-out");
        Run run =
                run(project, output, "--encoding", "cp932", "--export-source", "--include-source");
        assertEquals(0, run.exitCode(), run.errors());

        for (String rel : List.of("source/frmSales.frm", "source/Main.bas", "source/Payment.cls")) {
            Path exported = output.resolve(rel);
            assertTrue(Files.isRegularFile(exported), rel);
            String text = Files.readString(exported, StandardCharsets.UTF_8);
            assertFalse(text.contains("\r"), rel);
            assertTrue(text.endsWith("\n"), rel);
            assertTrue(Files.isRegularFile(output.resolve(rel + ".html")), rel + ".html");
        }
        String indexHtml = Files.readString(output.resolve("index.html"));
        assertTrue(indexHtml.contains("<a href=\"source/frmSales.frm.html\">ソース</a>"));
        assertTrue(indexHtml.contains("<a href=\"source/Main.bas.html\">ソース</a>"));
        assertTrue(indexHtml.contains("<a href=\"source/Payment.cls.html\">ソース</a>"));
        assertTrue(
                indexHtml.contains(
                        "<a class=\"source-line-link\" href=\"source/Main.bas.html#L3\">L3</a>"));
        String salesHtml = Files.readString(output.resolve("html/frmSales.html"));
        assertTrue(salesHtml.contains("<a href=\"../source/frmSales.frm.html\">元ソース</a>"));
        String salesLogicHtml = Files.readString(output.resolve("logic/frmSales_logic.html"));
        assertTrue(salesLogicHtml.contains("data-source-href=\"../source/frmSales.frm.html\""));
        assertTrue(salesLogicHtml.contains("<a href=\"../source/frmSales.frm.html\">元ソース</a>"));
        String salesXamlHtml = Files.readString(output.resolve("xaml/frmSales.xaml.html"));
        assertTrue(salesXamlHtml.contains("data-source-href=\"../source/frmSales.frm.html\""));
        assertTrue(salesXamlHtml.contains("<a href=\"../source/frmSales.frm.html\">元ソース</a>"));
        String salesSourceHtml = Files.readString(output.resolve("source/frmSales.frm.html"));
        assertTrue(salesSourceHtml.contains("data-viewer=\"source\""));
        assertTrue(salesSourceHtml.contains("<a href=\"../html/frmSales.html\">画面設計書</a>"));
        assertTrue(
                salesSourceHtml.contains("<a href=\"../logic/frmSales_logic.html\">ロジック仕様書</a>"));
        assertTrue(salesSourceHtml.contains("<a href=\"../xaml/frmSales.xaml.html\">WPF XAML</a>"));
        String mainSourceHtml = Files.readString(output.resolve("source/Main.bas.html"));
        assertTrue(mainSourceHtml.contains("../index.html#files"));
        assertTrue(mainSourceHtml.contains("<a href=\"../logic/Main_logic.html\">ロジック仕様書</a>"));
        assertEquals(
                frmText.replace("\r\n", "\n"),
                Files.readString(output.resolve("source/frmSales.frm"), StandardCharsets.UTF_8));
        assertTrue(
                Files.readString(output.resolve("logic/Payment_logic.md"))
                        .contains("Public Amount As Currency"));

        JsonNode report = json(output.resolve("report.json"));
        JsonNode deps = report.path("dependencies");
        assertEquals(7, deps.size());
        assertEquals("Reference", deps.get(0).path("kind").asText());
        assertEquals("msado28.tlb", deps.get(0).path("library").asText());
        assertEquals("2.8", deps.get(0).path("version").asText());
        assertEquals("msxml6.dll", deps.get(1).path("library").asText());
        assertEquals("Fallback Description Only", deps.get(2).path("library").asText());
        assertTrue(deps.get(2).path("path").isNull());
        assertTrue(deps.get(3).path("library").isNull());
        assertTrue(deps.get(4).path("library").isNull());
        assertEquals("Reference=malformed-reference-line", deps.get(4).path("raw").asText());
        assertEquals("Object", deps.get(5).path("kind").asText());
        assertEquals("MSFLXGRD.OCX", deps.get(5).path("library").asText());
        assertTrue(deps.get(5).path("path").isNull());
        assertTrue(deps.get(6).path("library").isNull());
        assertEquals("Object=malformed-object-line", deps.get(6).path("raw").asText());

        assertTrue(Files.isRegularFile(output.resolve("cross_references.json")));
        assertTrue(Files.isRegularFile(output.resolve("cross_references.md")));
        JsonNode manifest = json(output.resolve("manifest.json"));
        assertEquals("cross_references.json", manifest.path("crossReferences").asText());
        assertEquals(7, manifest.path("projectDependencies").size());
        assertTrue(manifest.at("/projectDependencies/4/guid").isMissingNode());
        assertEquals(
                "source/frmSales.frm",
                report.path("files")
                        .valueStream()
                        .filter(file -> "frmSales.frm".equals(file.path("sourceFile").asText()))
                        .findFirst()
                        .orElseThrow()
                        .at("/artifacts/source")
                        .asText());
        assertEquals(
                "source/frmSales.frm.html",
                report.path("files")
                        .valueStream()
                        .filter(file -> "frmSales.frm".equals(file.path("sourceFile").asText()))
                        .findFirst()
                        .orElseThrow()
                        .at("/artifacts/sourceHtml")
                        .asText());

        String index = Files.readString(output.resolve("LLM_INDEX.md"));
        assertTrue(index.contains("| ソース |"));
        assertTrue(index.contains("[source/frmSales.frm](source/frmSales.frm)"));
        assertTrue(index.contains("[source/Main.bas](source/Main.bas)"));
        assertTrue(index.contains("[source/Payment.cls](source/Payment.cls)"));
        assertTrue(index.contains("## プロジェクト参照（COM / ActiveX）"));
        assertTrue(index.contains("接続先に対応する ADO.NET プロバイダーを確認"));
        assertTrue(index.contains("HTTP は HttpClient、応答形式に応じたパーサーを使用"));
        assertTrue(index.contains("WPF DataGrid"));
        assertTrue(index.contains("Reference=malformed-reference-line"));
    }

    @Test
    void indexesMigrationContractsAndExportsOnlyRequestedResources() throws IOException {
        Path input = Files.createDirectory(temp.resolve("in"));
        Path project =
                write(input.resolve("Example.vbp"), "Form=Example.frm\nStartup=\"Example\"\n");
        write(
                input.resolve("Example.frm"),
                """
                Begin VB.Form Example
                    Picture = "Picture.frx":&H0004&
                    Icon = "Missing.frx":0000
                    MouseIcon = "Picture.frx":0000
                End
                Attribute VB_Name = "Example"
                """);
        byte[] gif = Base64.getDecoder().decode("R0lGODlhAQABAAAAACwAAAAAAQABAAA=");
        byte[] frx =
                ByteBuffer.allocate(16 + gif.length)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(0)
                        .putInt(gif.length + 8)
                        .putInt(0x746C)
                        .putInt(gif.length)
                        .put(gif)
                        .array();
        Files.write(input.resolve("picture.frx"), frx);

        Path defaultOutput = temp.resolve("no-export");
        assertEquals(0, run(project, defaultOutput, "--targets", "logic-md").exitCode());
        JsonNode defaultManifest = JSON.readTree(defaultOutput.resolve("manifest.json").toFile());
        Path defaultIndex =
                defaultOutput.resolve(
                        defaultManifest.at("/files/0/artifacts/resourceIndex").asText());
        assertEquals(
                "not_requested",
                JSON.readTree(defaultIndex.toFile()).get(0).path("extraction").asText());
        assertFalse(defaultManifest.path("migrationArtifacts").has("projectSource"));
        assertFalse(Files.exists(defaultOutput.resolve("migration/resources")));

        Path output = temp.resolve("with-export");
        assertEquals(
                0,
                run(project, output, "--targets", "wpf-xaml", "--export-source", "--export-assets")
                        .exitCode());
        JsonNode manifest = JSON.readTree(output.resolve("manifest.json").toFile());
        assertTrue(
                Files.isRegularFile(
                        output.resolve(
                                manifest.at("/migrationArtifacts/runtimeContract").asText())));
        assertTrue(
                Files.isRegularFile(
                        output.resolve(manifest.at("/files/0/artifacts/uiContract").asText())));
        assertArrayEquals(
                Files.readAllBytes(project),
                Files.readAllBytes(
                        output.resolve(manifest.at("/migrationArtifacts/projectSource").asText())));
        JsonNode resources =
                JSON.readTree(
                        output.resolve(manifest.at("/files/0/artifacts/resourceIndex").asText())
                                .toFile());
        JsonNode picture = resources.get(0);
        assertEquals("extracted", picture.path("extraction").asText());
        assertEquals(2, picture.path("line").asInt());
        assertArrayEquals(gif, Files.readAllBytes(output.resolve(picture.path("asset").asText())));
        assertArrayEquals(
                frx, Files.readAllBytes(output.resolve(picture.path("container").asText())));
        assertEquals("unavailable", resources.get(1).path("extraction").asText());
        assertEquals("container_only", resources.get(2).path("extraction").asText());
        assertEquals(picture.path("container"), resources.get(2).path("container"));
    }

    @Test
    void appliesVbpCondCompConstantsDuringAstAnalysis() throws IOException {
        Path input = Files.createDirectory(temp.resolve("cond-input"));
        write(
                input.resolve("Mod.bas"),
                """
                Attribute VB_Name = "Mod"
                #If FLAG = 1 And OTHER = 0 Then
                Public Sub ActiveProc()
                End Sub
                #Else
                Public Sub InactiveProc()
                End Sub
                #End If
                """);
        Path project =
                write(
                        input.resolve("Cond.vbp"),
                        """
                Type=Exe
                Name="Cond"
                Module=Mod; Mod.bas
                CondComp="FLAG = 1 : OTHER = 0"
                """);
        Path output = temp.resolve("cond-out");
        Run run = run(project, output, "--encoding", "UTF-8", "--mode", "strict");
        assertEquals(0, run.exitCode(), run.errors());
        JsonNode ir = json(output.resolve("ir/Mod.ir.json"));
        assertEquals(
                List.of("ActiveProc"),
                ir.at("/code/procedures")
                        .valueStream()
                        .map(node -> node.path("name").asText())
                        .toList());
    }

    @Test
    void rejectsInvalidModeAndTargetCombinationsBeforeReadingInputs() {
        Path input = temp.resolve("missing.vbp");
        Path output = temp.resolve("out");
        assertEquals(2, run(input, output, "--mode", "legacy").exitCode());
        assertEquals(2, run(input, output, "--targets", "html-xp,").exitCode());
        assertEquals(2, run(input, output, "--targets", "html-xp,html-xp").exitCode());
        assertEquals(2, run(input, output, "--include-source", "--include-source").exitCode());
        assertEquals(2, run(input, output, "--export-source", "--export-source").exitCode());
        assertEquals(2, run(input, output, "--mode").exitCode());
        assertEquals(1, run(input, output).exitCode());
        assertFalse(Files.exists(output));
    }

    private static Path write(Path file, String content) throws IOException {
        return Files.writeString(file, content);
    }

    private static JsonNode json(Path file) throws IOException {
        return JSON.readTree(file.toFile());
    }

    private static Run run(Path input, Path output, String... extra) {
        List<String> args =
                new ArrayList<>(
                        List.of("--input", input.toString(), "--output", output.toString()));
        args.addAll(List.of(extra));
        var errors = new ByteArrayOutputStream();
        try (var out = new PrintStream(OutputStream.nullOutputStream());
                var err = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
            return new Run(
                    Vb6Rosetta.run(args.toArray(String[]::new), out, err),
                    errors.toString(StandardCharsets.UTF_8));
        }
    }

    private record Run(int exitCode, String errors) {}
}
