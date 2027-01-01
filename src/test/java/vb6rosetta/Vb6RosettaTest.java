package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Vb6RosettaTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path temp;

    @Test
    void convertsCp932AndBuildsTheOfflineDesignDocument() throws IOException {
        String fixture = fixture();
        Path input = temp.resolve("日本語.frm");
        byte[] original =
                fixture.replace("\r\n", "\n")
                        .replace("\n", "\r\n")
                        .getBytes(Charset.forName("windows-31j"));
        Files.write(input, original);
        Path output = temp.resolve("出力先");
        Result result = run("--input", input.toString(), "--output", output.toString());
        assertEquals(0, result.code(), result.error());

        JsonNode ir = JSON.readTree(output.resolve("ir/日本語.ir.json").toFile());
        assertEquals("日本語.frm", ir.at("/meta/sourceFile").asText());
        assertEquals("受注照会 & 明細", ir.at("/form/caption").asText());
        assertEquals(2, ir.at("/controls").size());
        assertEquals("㈱ 髙橋 <照会> \"東京\" ' C:\\VB6", ir.at("/controls/0/props/caption").asText());
        assertFalse(ir.toString().contains("lblCode"));

        JsonNode tabs = ir.at("/controls/1");
        assertEquals("明細一覧", tabs.at("/tabs/captions/1").asText());
        assertEquals(-15, tabs.at("/children/0/boundsTwips/left").asInt());
        assertEquals(0, tabs.at("/children/0/tabPage").asInt());
        assertEquals("C:\\受注", tabs.at("/children/0/props/text").asText());
        assertEquals(180, tabs.at("/children/1/boundsTwips/left").asInt());
        assertEquals("-74820", tabs.at("/children/1/props/left").asText());
        assertEquals(1, tabs.at("/children/1/tabPage").asInt());
        assertEquals(300, tabs.at("/children/1/children/0/boundsTwips/left").asInt());
        assertEquals(1, tabs.at("/children/2/index").asInt());
        assertEquals(1, tabs.at("/children/2/tabPage").asInt());
        assertEquals(-90, tabs.at("/children/2/boundsTwips/left").asInt());
        assertEquals("picture", tabs.at("/children/3/resourceProperties/0").asText());
        int resourceLine =
                fixture.lines().toList().indexOf("         Picture = \"frmSample.frx\":0000") + 1;
        assertTrue(
                ir.at("/meta/warnings")
                        .valueStream()
                        .anyMatch(
                                warning ->
                                        warning.get("line").asInt() == resourceLine
                                                && warning.get("message")
                                                        .asText()
                                                        .contains("FRX")));

        String html = Files.readString(output.resolve("html/日本語.html"));
        assertTrue(html.contains("受注照会 &amp; 明細"));
        assertTrue(html.contains("&lt;照会&gt; &quot;東京&quot; &#39; C:\\VB6"));
        assertTrue(html.contains("width:560.000px"));
        assertTrue(html.contains("data-control=\"FrameDetails\" style=\"left:12.000px;"));
        assertTrue(html.contains("MSFlexGrid"));
        assertTrue(html.contains("FRX リソース"));
        assertTrue(html.contains("role=\"tabpanel\""));
        assertTrue(html.contains("class=\"printed-tab\""));
        assertTrue(html.contains("../assets/xp.css"));
        assertTrue(Files.isRegularFile(output.resolve("assets/xp-css-LICENSE.txt")));
        assertTrue(Files.isRegularFile(output.resolve("assets/tabs.js")));
        assertTrue(Files.isRegularFile(output.resolve("assets/preview.js")));
        assertFalse(Files.readString(output.resolve("assets/xp.css")).contains("@font-face"));
        assertArrayEquals(original, Files.readAllBytes(input));
    }

    @Test
    void convertsExplicitUtf8WithBomAndProducesDeterministicArtifacts() throws IOException {
        Path input = Files.writeString(temp.resolve("sample.FRM"), "\uFEFF" + fixture());
        Path first = temp.resolve("first");
        Path second = temp.resolve("second");
        for (Path output : new Path[] {first, second}) {
            Result result =
                    run(
                            "--input",
                            input.toString(),
                            "--output",
                            output.toString(),
                            "--encoding",
                            "utf-8",
                            "--targets",
                            "html-xp");
            assertEquals(0, result.code(), result.error());
        }
        for (String file :
                new String[] {
                    "ir/sample.ir.json",
                    "html/sample.html",
                    "assets/xp.css",
                    "assets/tabs.js",
                    "assets/preview.js"
                }) {
            assertEquals(-1, Files.mismatch(first.resolve(file), second.resolve(file)));
        }
    }

    @Test
    void rendersDesignerBoundsWithACustomRuntimeScale() throws IOException {
        Path input =
                Files.writeString(
                        temp.resolve("scale.frm"),
                        """
                Begin VB.Form Form1
                    ScaleMode = 0
                    Begin VB.Label Label1
                        Left = 12
                        Top = 43
                        Width = 77
                        Height = 8
                    End
                End
                """);
        Path output = temp.resolve("out");
        Result result = run("--input", input.toString(), "--output", output.toString());
        assertEquals(0, result.code(), result.error());
        String html = Files.readString(output.resolve("html/scale.html"));
        assertTrue(html.contains("12, 43 / 77 × 8 twips"));
        assertTrue(html.contains("data-control=\"Label1\" style=\"left:0.800px;"));
        JsonNode ir = JSON.readTree(output.resolve("ir/scale.ir.json").toFile());
        assertEquals("user", ir.at("/form/runtimeScale/unit").asText());
    }

    @Test
    void providesHelpAndRejectsUnsupportedArguments() {
        Result help = run("--help");
        assertEquals(0, help.code());
        assertTrue(help.output().contains("Usage: vb6rosetta"));
        assertTrue(help.output().contains("vb6rosetta --help"));
        assertFalse(help.output().contains("vb6-docgen"));
        assertEquals(2, run("--input", "readme.txt", "--output", "out").code());
        assertEquals(2, run("--input", "screen.frm", "--output", "out", "--targets", "pdf").code());
        assertEquals(
                2, run("--input", "screen.frm", "--output", "out", "--encoding", "ascii").code());
        assertEquals(
                2,
                run(
                                "--input",
                                "screen.frm",
                                "--output",
                                "out",
                                "--export-source",
                                "--export-source")
                        .code());
    }

    @Test
    void exportsNormalizedUtf8SourceForSingleForm() throws IOException {
        String fixture = fixture();
        Path input = temp.resolve("単体.frm");
        byte[] original =
                fixture.replace("\r\n", "\n")
                        .replace("\n", "\r\n")
                        .getBytes(Charset.forName("windows-31j"));
        Files.write(input, original);
        Path output = temp.resolve("single-export");
        Result result =
                run("--input", input.toString(), "--output", output.toString(), "--export-source");
        assertEquals(0, result.code(), result.error());

        Path exported = output.resolve("source/単体.frm");
        assertTrue(Files.isRegularFile(exported));
        String content = Files.readString(exported, StandardCharsets.UTF_8);
        assertFalse(content.contains("\r"));
        assertTrue(content.endsWith("\n"));
        assertEquals(fixture.lines().toList(), content.lines().toList());
        assertArrayEquals(original, Files.readAllBytes(input));

        JsonNode report = JSON.readTree(output.resolve("report.json").toFile());
        assertEquals("source/単体.frm", report.at("/files/0/artifacts/source").asText());
        JsonNode manifest = JSON.readTree(output.resolve("manifest.json").toFile());
        assertEquals("source/単体.frm", manifest.at("/files/0/artifacts/source").asText());
    }

    @Test
    void rejectsInvalidInputsBeforeCreatingArtifacts() throws IOException {
        Path broken =
                Files.writeString(
                        temp.resolve("broken.frm"),
                        "Begin VB.Form Broken\nAttribute VB_Name = \"Broken\"\nEnd\n");
        Path undecodable = Files.write(temp.resolve("encoding.frm"), new byte[] {(byte) 0x81});
        Path output = temp.resolve("out");
        Result syntax = run("--input", broken.toString(), "--output", output.toString());
        assertEquals(1, syntax.code());
        assertTrue(syntax.error().contains("L1"));
        Result encoding = run("--input", undecodable.toString(), "--output", output.toString());
        assertEquals(1, encoding.code());
        assertTrue(encoding.error().contains("文字コード"));
        Result missing =
                run(
                        "--input",
                        temp.resolve("missing.frm").toString(),
                        "--output",
                        output.toString());
        assertEquals(1, missing.code());
        assertFalse(Files.exists(output));
    }

    private static String fixture() throws IOException {
        try (var resource =
                Objects.requireNonNull(
                        Vb6RosettaTest.class.getResourceAsStream("/frmSample.frm"))) {
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Result run(String... arguments) {
        var stdout = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        try (var output = new PrintStream(stdout, true, StandardCharsets.UTF_8);
                var stderr = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            return new Result(
                    Vb6Rosetta.run(arguments, output, stderr),
                    stdout.toString(StandardCharsets.UTF_8),
                    error.toString(StandardCharsets.UTF_8));
        }
    }

    private record Result(int code, String output, String error) {}
}
