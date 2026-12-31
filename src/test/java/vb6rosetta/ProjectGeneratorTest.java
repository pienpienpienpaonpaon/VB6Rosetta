package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
        Path project =
                write(
                        input.resolve("Demo.vbp"),
                        """
                Type=Exe
                Name="Demo <Test> & '${input}'"
                Form=Main.frm
                Form="screens\\DETAIL view #購買+.frm"
                Module=Tools; Tools.bas
                Class=State; State.cls
                UserControl=Widgets.ctl
                """);

        Path output = temp.resolve("out");
        Run run = run(project, output, "--encoding", "UTF-8");
        assertEquals(0, run.exitCode(), run.errors());
        JsonNode report = json(output.resolve("report.json"));
        assertEquals(2, report.at("/summary/forms").asInt());
        assertEquals(4, report.at("/summary/analyzedFiles").asInt());
        assertEquals(1, report.at("/summary/skippedFiles").asInt());
        assertEquals("Shell", report.at("/mdiRelationships/0/parent").asText());
        assertEquals("frmDetail", report.at("/mdiRelationships/0/children/0").asText());
        assertEquals(3, report.path("transitions").size(), report.toPrettyString());
        assertEquals(
                "screens/DETAIL view #購買+.frm", report.at("/transitions/0/targetFile").asText());
        assertEquals(
                "frmDetail",
                json(output.resolve("ir/DETAIL view #購買+.ir.json")).at("/form/name").asText());
        String index = Files.readString(output.resolve("index.html"));
        assertTrue(index.contains("Demo &lt;Test&gt; &amp; &#39;${input}&#39;"));
        assertTrue(index.contains("Shell → frmDetail"));
        assertTrue(
                index.contains(
                        "<a href=\"logic/Tools_logic.md\">Tools</a> → "
                                + "<a href=\"html/DETAIL%20view%20%23%E8%B3%BC%E8%B2%B7%2B.html\">frmDetail</a>"));
        assertTrue(index.contains(" → frmMissing（未解決） · Show · L4"));
        String xaml = Files.readString(output.resolve("xaml/DETAIL view #購買+.xaml"));
        assertTrue(xaml.contains("PasswordBox"), xaml);
        assertTrue(xaml.contains("Canvas.Left=\"10"), xaml);
        assertTrue(Files.isRegularFile(output.resolve("xaml/xaml_migration_report.md")));
        assertTrue(Files.isRegularFile(output.resolve("logic/State_logic.md")));
        assertTrue(Files.isRegularFile(output.resolve("assets/xp.css")));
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
    void rejectsInvalidModeAndTargetCombinationsBeforeReadingInputs() {
        Path input = temp.resolve("missing.vbp");
        Path output = temp.resolve("out");
        assertEquals(2, run(input, output, "--mode", "legacy").exitCode());
        assertEquals(2, run(input, output, "--targets", "html-xp,").exitCode());
        assertEquals(2, run(input, output, "--targets", "html-xp,html-xp").exitCode());
        assertEquals(2, run(input, output, "--include-source", "--include-source").exitCode());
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
                    Docgen.run(args.toArray(String[]::new), out, err),
                    errors.toString(StandardCharsets.UTF_8));
        }
    }

    private record Run(int exitCode, String errors) {}
}
