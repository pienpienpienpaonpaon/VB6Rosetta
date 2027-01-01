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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

@EnabledIfSystemProperty(named = "vb6.samples.root", matches = ".+")
class PublicSampleTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> PROJECTS =
            Set.of("SKSVB6", "vbSpec", "TailwindTraders-PointOfSale", "psc-flexgrid-ado");

    @TempDir Path temp;

    @TestFactory
    Stream<DynamicTest> convertsPublicForms() throws IOException {
        return samples()
                .flatMap(
                        sample ->
                                sample.required("forms")
                                        .valueStream()
                                        .map(form -> sampleTest(sample, form)));
    }

    @TestFactory
    Stream<DynamicTest> analyzesPublicProjectsAndWritesMigrationArtifacts() throws IOException {
        return samples()
                .filter(sample -> PROJECTS.contains(sample.required("id").asText()))
                .map(
                        sample ->
                                DynamicTest.dynamicTest(
                                        sample.required("project").asText(),
                                        () -> checkProject(sample)));
    }

    private static Stream<JsonNode> samples() throws IOException {
        JsonNode samples = JSON.readTree(Path.of("scripts/public-samples.json").toFile());
        assertTrue(samples.isArray() && !samples.isEmpty());
        return samples.valueStream();
    }

    private DynamicTest sampleTest(JsonNode sample, JsonNode form) {
        String id = sample.required("id").asText();
        String path = form.required("path").asText();
        return DynamicTest.dynamicTest(
                id + "/" + path, () -> checkForm(samplePath(sample, path), sample, form));
    }

    private void checkForm(Path original, JsonNode sample, JsonNode form) throws IOException {
        Path work = Files.createTempDirectory(temp, "sample-");
        Path output = work.resolve("output");
        String fileName = original.getFileName().toString();
        String encoding = sample.required("encoding").asText();
        Result converted = generate(original, output, encoding, "html-xp,logic-md");
        assertEquals(0, converted.code(), converted.error());
        String stem = fileName.substring(0, fileName.length() - ".frm".length());
        JsonNode ir = JSON.readTree(output.resolve("ir").resolve(stem + ".ir.json").toFile());
        assertEquals(fileName, ir.at("/meta/sourceFile").asText());
        assertEquals(form.required("caption").asText(), ir.at("/form/caption").asText());

        String html = Files.readString(output.resolve("html").resolve(stem + ".html"));
        if (form.has("previewContains")) {
            assertTrue(html.contains(form.get("previewContains").asText()));
        }
        for (String asset : new String[] {"xp.css", "screen.css", "tabs.js", "preview.js"}) {
            assertTrue(html.contains("../assets/" + asset), asset);
            assertTrue(Files.isRegularFile(output.resolve("assets").resolve(asset)), asset);
        }
        if ("frmRequestAproval.frm".equals(fileName)) {
            String facts = ir.path("code").toString().toLowerCase(Locale.ROOT);
            assertTrue(facts.contains("textmatrix"), facts);
            assertTrue(facts.contains("frmcustomers"), facts);
        }
        if ("frmSales.frm".equals(fileName)) {
            assertTrue(html.contains("data-control=\"fgItems\""));
        }
    }

    private void checkProject(JsonNode sample) throws IOException {
        String id = sample.required("id").asText();
        Path input = samplePath(sample, sample.required("project").asText());
        Path output = Files.createTempDirectory(temp, "project-");
        Result converted =
                generate(
                        input,
                        output,
                        sample.required("encoding").asText(),
                        "html-xp,wpf-xaml,logic-md");
        assertEquals(0, converted.code(), converted.error());
        JsonNode report = JSON.readTree(output.resolve("report.json").toFile());
        JsonNode manifest = JSON.readTree(output.resolve("manifest.json").toFile());
        assertFalse(report.toString().contains("moduleCode"));
        assertTrue(report.at("/summary/forms").asInt() >= 2);
        assertEquals(0, report.at("/summary/failedFiles").asInt());
        assertTrue(Files.isRegularFile(output.resolve("index.html")));
        assertTrue(Files.isRegularFile(output.resolve("transitions.md")));
        assertTrue(Files.isRegularFile(output.resolve("LLM_INDEX.md")));
        assertTrue(Files.isRegularFile(output.resolve("xaml/xaml_migration_report.md")));
        if ("SKSVB6".equals(id)) {
            assertEquals("Sub Main", report.path("startup").asText());
            assertEquals("frmMain", report.at("/mdiRelationships/0/parent").asText());
            assertFalse(report.at("/mdiRelationships/0/children").isEmpty());
            assertTrue(
                    manifest.path("externalDependencies")
                            .toString()
                            .toLowerCase(Locale.ROOT)
                            .contains("adodb"));
            JsonNode connectionIr =
                    JSON.readTree(output.resolve("ir/modConnection.ir.json").toFile());
            assertTrue(connectionIr.toString().toLowerCase(Locale.ROOT).contains("adodb"));
        }
        if ("TailwindTraders-PointOfSale".equals(id)) {
            assertEquals("Sub Main", report.path("startup").asText());
            assertEquals(2, report.at("/summary/userControls").asInt());
            assertEquals(0, report.at("/summary/skippedFiles").asInt());
            for (String ctl : List.of("ucNumbersPad.ctl", "ucLettersPad.ctl")) {
                JsonNode file =
                        report.path("files")
                                .valueStream()
                                .filter(item -> ctl.equals(item.path("sourceFile").asText()))
                                .findFirst()
                                .orElseThrow();
                assertEquals("ok", file.path("status").asText(), ctl);
            }
            assertTrue(
                    Files.readString(output.resolve("xaml/ucNumbersPad.xaml"))
                            .contains("<UserControl"));
            assertTrue(
                    Files.readString(output.resolve("xaml/frmSales.xaml"))
                            .contains("xaml/ucNumbersPad.xaml"));
            assertTrue(
                    manifest.path("externalDependencies")
                            .toString()
                            .toLowerCase(Locale.ROOT)
                            .contains("msxml2.serverxmlhttp60"));
            JsonNode mainIr = JSON.readTree(output.resolve("ir/Main.ir.json").toFile());
            assertTrue(
                    mainIr.toString().toLowerCase(Locale.ROOT).contains("msxml2.serverxmlhttp60"));
            assertTrue(
                    report.path("transitions")
                            .valueStream()
                            .anyMatch(item -> item.path("resolved").asBoolean()));
            assertTrue(Files.isRegularFile(output.resolve("cross_references.json")));
            assertTrue(Files.isRegularFile(output.resolve("cross_references.md")));
            assertEquals("cross_references.json", manifest.path("crossReferences").asText());
            assertTrue(
                    Files.readString(output.resolve("LLM_INDEX.md"))
                            .contains("[cross_references.md](cross_references.md)"));
            JsonNode crossRefs = JSON.readTree(output.resolve("cross_references.json").toFile());
            JsonNode paymentContract =
                    crossRefs
                            .path("screenDataContracts")
                            .valueStream()
                            .filter(
                                    c ->
                                            "frmSales".equals(c.path("fromName").asText())
                                                    && "frmPayment"
                                                            .equals(c.path("toName").asText()))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new AssertionError(
                                                    "Missing frmSales -> frmPayment contract: "
                                                            + crossRefs.path(
                                                                    "screenDataContracts")));
            assertTrue(
                    paymentContract
                            .path("inputs")
                            .valueStream()
                            .anyMatch(
                                    item ->
                                            "TransactionAmount"
                                                    .equals(item.path("member").asText())),
                    paymentContract::toPrettyString);
            assertTrue(
                    paymentContract
                            .path("outputs")
                            .valueStream()
                            .anyMatch(item -> "PaymentDone".equals(item.path("member").asText())),
                    paymentContract::toPrettyString);
            assertTrue(
                    paymentContract
                            .path("outputs")
                            .valueStream()
                            .anyMatch(item -> "GetPayments".equals(item.path("member").asText())),
                    paymentContract::toPrettyString);
            for (String symbol : List.of("CurrentPOS", "CurrentShift", "CurrentTicketID")) {
                JsonNode global =
                        crossRefs
                                .path("globalSymbols")
                                .valueStream()
                                .filter(g -> symbol.equals(g.path("symbol").asText()))
                                .findFirst()
                                .orElseThrow(
                                        () ->
                                                new AssertionError(
                                                        "Missing global symbol " + symbol));
                assertTrue(
                        !global.path("readers").isEmpty() || !global.path("writers").isEmpty(),
                        () -> "No references for " + symbol + ": " + global);
            }
            assertTrue(
                    Files.readString(output.resolve("transitions.md")).contains("## 画面間データ受け渡し"));
            String reportDeps = report.path("dependencies").toString().toLowerCase(Locale.ROOT);
            String manifestDeps =
                    manifest.path("projectDependencies").toString().toLowerCase(Locale.ROOT);
            for (String expected : List.of("msado28.tlb", "msxml6.dll", "msflxgrd.ocx")) {
                assertTrue(reportDeps.contains(expected), reportDeps);
                assertTrue(manifestDeps.contains(expected), manifestDeps);
            }
            Path frmSalesLogic = output.resolve("logic/frmSales_logic.md");
            String frmSalesLogicText = Files.readString(frmSalesLogic);
            assertFalse(
                    frmSalesLogicText.contains("ファイル I/O `Reset`"),
                    "frmSales.Reset should not be reported as FILE_IO");
            Path mainLogic = output.resolve("logic/Main_logic.md");
            String mainLogicText = Files.readString(mainLogic);
            long mainLogicBytes = Files.size(mainLogic);
            assertTrue(mainLogicText.startsWith("# モジュールロジック仕様書"));
            assertTrue(mainLogicText.contains("Where POSID = @POSID"), mainLogicText);
            assertTrue(mainLogicText.contains("from Customers"), mainLogicText);
            assertTrue(mainLogicBytes < 30_000, "Main_logic.md bytes=" + mainLogicBytes);
            String frmSalesXaml = Files.readString(output.resolve("xaml/frmSales.xaml"));
            assertFalse(frmSalesXaml.contains("Header=\"frSubTotals\""));
            long frmSalesIrBytes = Files.size(output.resolve("ir/frmSales.ir.json"));
            assertTrue(frmSalesIrBytes < 45_000, "frmSales.ir.json bytes=" + frmSalesIrBytes);
        }
    }

    private static Path samplePath(JsonNode sample, String relative) {
        return Path.of(System.getProperty("vb6.samples.root"))
                .resolve(sample.required("id").asText())
                .resolve(relative);
    }

    private static Result generate(Path input, Path output, String encoding, String targets) {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(OutputStream.nullOutputStream());
                PrintStream err = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            int code =
                    Vb6Rosetta.run(
                            new String[] {
                                "--input",
                                input.toString(),
                                "--output",
                                output.toString(),
                                "--encoding",
                                encoding,
                                "--targets",
                                targets
                            },
                            out,
                            err);
            return new Result(code, error.toString(StandardCharsets.UTF_8));
        }
    }

    private record Result(int code, String error) {}
}
