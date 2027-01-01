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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JapaneseFixturesTest {
    private static final Charset CP932 = Charset.forName("windows-31j");
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path temp;

    @Test
    void preservesCp932CaptionsAndRendersTheInactiveTabAtItsRestoredPosition() throws IOException {
        Path output = generate("frmJpNormal");
        String source = Files.readString(temp.resolve("frmJpNormal.frm"), CP932);
        assertTrue(source.contains("' 合成データ ① ② ㈱ ～"));
        assertTrue(source.contains("Name = \"MS UI Gothic\""));
        assertTrue(source.contains("Name = \"ＭＳ Ｐゴシック\""));

        JsonNode ir = JSON.readTree(output.resolve("ir/frmJpNormal.ir.json").toFile());
        assertEquals("① ② ㈱ ～ 商品照会", ir.at("/form/caption").asText());
        assertTrue(ir.at("/meta/warnings").isEmpty());
        assertEquals(600, ir.at("/controls/0/boundsTwips/width").asInt());

        JsonNode tabs = ir.at("/controls/1");
        assertEquals(0, tabs.at("/tabs/activePage").asInt(-1));
        assertEquals("検索条件", tabs.at("/tabs/captions/0").asText());
        assertEquals("照会明細", tabs.at("/tabs/captions/1").asText());
        assertEquals("商品コード ～ ① ②", tabs.at("/children/0/props/caption").asText());
        for (int index = 0; index < 2; index++) {
            JsonNode item = tabs.at("/children/" + (index + 1));
            assertEquals("txtItem", item.path("name").asText());
            assertEquals(index, item.path("index").asInt(-1));
            assertEquals(0, item.path("tabPage").asInt(-1));
        }
        JsonNode grid = tabs.at("/children/3");
        assertEquals("MSFlexGridLib.MSFlexGrid", grid.path("type").asText());
        assertEquals(1, grid.path("tabPage").asInt(-1));
        assertEquals("-74760", grid.at("/props/left").asText());
        assertEquals(240, grid.at("/boundsTwips/left").asInt());

        String html = Files.readString(output.resolve("html/frmJpNormal.html"));
        assertTrue(html.contains("① ② ㈱ ～ 商品照会"));
        assertTrue(html.contains("<button type=\"button\">詳細を検索</button>"));
        assertTrue(html.contains("aria-label=\"txtItem(0)\" value=\"①\""));
        assertTrue(html.contains("aria-label=\"txtItem(1)\" value=\"②\""));
        assertTrue(html.contains("role=\"tabpanel\""));
        assertTrue(html.contains("data-control=\"grdDetail\" style=\"left:16.000px;"));
        assertTrue(html.contains("<caption>5 行 × 2 列</caption>"));
    }

    @Test
    void reportsUnknownOcxWithTheOriginalLineWhileRenderingTheFormDefinition() throws IOException {
        Path output = generate("frmJpBroken");
        String source = Files.readString(temp.resolve("frmJpBroken.frm"), CP932);
        assertEquals("quantity = )", source.lines().toList().get(26).strip());

        JsonNode ir = JSON.readTree(output.resolve("ir/frmJpBroken.ir.json").toFile());
        assertEquals("構文エラーの確認 ㈱", ir.at("/form/caption").asText());
        JsonNode ocx = ir.at("/controls/0");
        assertEquals("TestOnlyWidgets.TestOnlyControl", ocx.path("type").asText());
        assertEquals(7, ocx.path("line").asInt());
        JsonNode warning = ir.at("/meta/warnings/0");
        assertEquals(7, warning.path("line").asInt());
        assertEquals("ocxUnknown", warning.path("target").asText());
        assertTrue(warning.path("message").asText().contains("TestOnlyWidgets.TestOnlyControl"));

        String html = Files.readString(output.resolve("html/frmJpBroken.html"));
        assertTrue(
                html.contains("<div class=\"placeholder\">TestOnlyWidgets.TestOnlyControl</div>"));
        assertTrue(html.contains("<button type=\"button\">再検索</button>"));
    }

    private Path generate(String name) throws IOException {
        String filename = name + ".frm";
        Path input = temp.resolve(filename);
        byte[] original;
        try (var resource =
                Objects.requireNonNull(getClass().getResourceAsStream("/fixtures/" + filename))) {
            original = resource.readAllBytes();
        }
        Files.write(input, original);
        String source = Files.readString(input, CP932);
        assertTrue(source.endsWith("\r\n"));
        String nonSeparators = source.replace("\r\n", "");
        assertFalse(nonSeparators.contains("\r"));
        assertFalse(nonSeparators.contains("\n"));

        Path output = temp.resolve("out");
        var error = new ByteArrayOutputStream();
        try (var stdout =
                        new PrintStream(
                                OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8);
                var stderr = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            int code =
                    Vb6Rosetta.run(
                            new String[] {
                                "--input", input.toString(), "--output", output.toString()
                            },
                            stdout,
                            stderr);
            assertEquals(0, code, error.toString(StandardCharsets.UTF_8));
        }
        assertArrayEquals(original, Files.readAllBytes(input));
        return output;
    }
}
