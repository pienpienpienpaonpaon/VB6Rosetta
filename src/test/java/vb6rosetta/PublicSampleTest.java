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
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

@EnabledIfSystemProperty(named = "vb6.samples.root", matches = ".+")
class PublicSampleTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path temp;

    @TestFactory
    Stream<DynamicTest> convertsPublicForms() throws IOException {
        Path corpus = Path.of(System.getProperty("vb6.samples.root"));
        JsonNode samples = JSON.readTree(Path.of("scripts/public-samples.json").toFile());
        assertTrue(samples.isArray() && !samples.isEmpty());
        return samples.valueStream()
                .flatMap(
                        sample ->
                                sample.required("forms")
                                        .valueStream()
                                        .map(form -> sampleTest(corpus, sample, form)));
    }

    private DynamicTest sampleTest(Path corpus, JsonNode sample, JsonNode form) {
        String id = sample.required("id").asText();
        String path = form.required("path").asText();
        return DynamicTest.dynamicTest(
                id + "/" + path, () -> checkForm(corpus.resolve(id).resolve(path), sample, form));
    }

    private void checkForm(Path original, JsonNode sample, JsonNode form) throws IOException {
        Path work = Files.createTempDirectory(temp, "sample-");
        Path output = work.resolve("output");
        String fileName = original.getFileName().toString();
        String encoding = sample.required("encoding").asText();
        Result converted = generate(original, output, encoding);
        if (converted.code() == 2 && !"cp932".equals(encoding) && !"utf-8".equals(encoding)) {
            assertTrue(converted.error().startsWith("--encoding "), converted.error());
            assertFalse(Files.exists(output));

            String decoded = Files.readString(original, Charset.forName(encoding));
            Path staged = Files.writeString(work.resolve(fileName), decoded);
            converted = generate(staged, output, "utf-8");
        }
        assertEquals(0, converted.code(), converted.error());
        String stem = fileName.substring(0, fileName.length() - ".frm".length());
        JsonNode ir = JSON.readTree(output.resolve("ir").resolve(stem + ".ir.json").toFile());
        assertEquals(fileName, ir.at("/meta/sourceFile").asText());
        assertEquals(form.required("caption").asText(), ir.at("/form/caption").asText());

        String html = Files.readString(output.resolve("html").resolve(stem + ".html"));
        if (form.has("previewContains")) {
            assertTrue(html.contains(form.get("previewContains").asText()));
        }
        for (String asset : new String[] {"xp.css", "screen.css", "tabs.js"}) {
            assertTrue(html.contains("../assets/" + asset), asset);
            assertTrue(Files.isRegularFile(output.resolve("assets").resolve(asset)), asset);
        }
    }

    private static Result generate(Path input, Path output, String encoding) {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(OutputStream.nullOutputStream());
                PrintStream err = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            int code =
                    Docgen.run(
                            new String[] {
                                "--input",
                                input.toString(),
                                "--output",
                                output.toString(),
                                "--encoding",
                                encoding,
                                "--targets",
                                "html-xp"
                            },
                            out,
                            err);
            return new Result(code, error.toString(StandardCharsets.UTF_8));
        }
    }

    private record Result(int code, String error) {}
}
