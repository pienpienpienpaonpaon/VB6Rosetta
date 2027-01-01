package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.MdiRelationship;
import vb6rosetta.ProjectReport.Summary;
import vb6rosetta.ProjectReport.Transition;

class ScreenRelationDiagramTest {
    @Test
    void returnsEmptyBundleWhenNoTransitionsMdiOrStartup() {
        ProjectReport report =
                new ProjectReport(
                        "Empty.vbp",
                        "Empty",
                        null,
                        "hybrid",
                        "UTF-8",
                        summary(1),
                        List.of(form("frmOnly.frm", "frmOnly", "frmOnly", "html/frmOnly.html")),
                        List.of(),
                        List.of());

        ScreenRelationDiagram.DiagramBundle bundle = ScreenRelationDiagram.build(report);
        assertFalse(bundle.hasDiagram());
        assertFalse(bundle.hasCloseOrSelf());
        assertFalse(bundle.hasMdi());
        assertFalse(bundle.hasModules());
        assertEquals("", bundle.defaultMermaid());

        String md = ScreenRelationDiagram.renderMarkdown(report);
        assertTrue(md.contains("# 画面遷移・関係図: Empty"));
        assertTrue(md.contains("図示できる画面遷移・MDI 関係はありません。"));
        assertTrue(md.contains("抽出された遷移はありません。"));
    }

    @Test
    void resolvesSubMainStartupModulesAndHandlesMultipleAndUnresolvedCases() {
        FileResult modA = moduleWithMain("modA.bas", "modA", "logic/modA_logic.html");
        FileResult modB = moduleWithMain("modB.bas", "modB", "logic/modB_logic.md");
        FileResult mainForm = form("frmMain.frm", "frmMain", "メイン画面", "html/frmMain.html");
        ProjectReport multiple =
                new ProjectReport(
                        "App.vbp",
                        "App",
                        "Sub Main",
                        "hybrid",
                        "UTF-8",
                        summary(1),
                        List.of(
                                modA,
                                modB,
                                mainForm,
                                new FileResult(
                                        "broken.frm",
                                        "FORM",
                                        4,
                                        "broken",
                                        null,
                                        "error",
                                        null,
                                        List.of(),
                                        List.of(),
                                        Map.of(),
                                        null)),
                        List.of(),
                        List.of(
                                transition(
                                        "modA.bas",
                                        "modA",
                                        "frmMain.frm",
                                        true,
                                        "Main",
                                        "Show",
                                        "frmMain",
                                        "vbModeless",
                                        12,
                                        "ast")));

        ScreenRelationDiagram.DiagramBundle bundle = ScreenRelationDiagram.build(multiple);
        assertTrue(bundle.hasDiagram());
        assertTrue(bundle.hasModules());
        assertTrue(bundle.defaultMermaid().contains("start([\"起動\"]):::startNode"));
        assertTrue(bundle.defaultMermaid().contains("start -->|\"Sub Main\"| n0"));
        assertTrue(bundle.defaultMermaid().contains("start -->|\"Sub Main\"| n1"));
        assertTrue(bundle.defaultMermaid().contains("frmMain（メイン画面）"));
        assertEquals("logic/modA_logic.html", bundle.nodeLinks().get("n0"));
        assertEquals("logic/modB_logic.md", bundle.nodeLinks().get("n1"));
        assertEquals("html/frmMain.html", bundle.nodeLinks().get("n2"));

        String withoutModules =
                ScreenRelationDiagram.renderMermaid(
                        multiple, new ScreenRelationDiagram.Options(false, false, false));
        assertEquals("", withoutModules);

        ProjectReport missingSubMain =
                new ProjectReport(
                        "App2.vbp",
                        "App2",
                        "Sub Main",
                        "hybrid",
                        "UTF-8",
                        summary(0),
                        List.of(
                                new FileResult(
                                        "modEmpty.bas",
                                        "MODULE",
                                        1,
                                        "modEmpty",
                                        null,
                                        "ok",
                                        "proleap-ast",
                                        List.of(),
                                        List.of(),
                                        Map.of(),
                                        null)),
                        List.of(),
                        List.of());
        String unresolved = ScreenRelationDiagram.build(missingSubMain).defaultMermaid();
        assertTrue(unresolved.contains("start -.->|\"Sub Main\"| n1"));
        assertTrue(unresolved.contains("classDef unresolvedNode"));
        ScreenRelationDiagram.UnresolvedInfo subMainInfo =
                ScreenRelationDiagram.build(missingSubMain).unresolvedNodes().get("n1");
        assertEquals("Sub Main", subMainInfo.target());
        assertTrue(subMainInfo.summary().contains("Sub Main"));
        assertEquals("App2.vbp", subMainInfo.references().getFirst().source());
        assertEquals("Startup=\"Sub Main\"", subMainInfo.references().getFirst().detail());
        assertEquals(null, subMainInfo.references().getFirst().href());
    }

    @Test
    void rendersFormStartupMdiGroupingAndFlatEdgeModes() {
        FileResult parent = form("frmMdi.frm", "frmMdi", "親", "html/frmMdi.html");
        FileResult child = form("frmChild.frm", "frmChild", "子", "html/frmChild.html");
        ProjectReport report =
                new ProjectReport(
                        "Mdi.vbp",
                        "Mdi",
                        "frmMdi",
                        "hybrid",
                        "UTF-8",
                        summary(2),
                        List.of(parent, child),
                        List.of(
                                new MdiRelationship("frmMdi", List.of("frmChild", "frmGhost")),
                                new MdiRelationship("frmOrphanParent", List.of())),
                        List.of());

        ScreenRelationDiagram.DiagramBundle bundle = ScreenRelationDiagram.build(report);
        assertTrue(bundle.hasMdi());
        assertTrue(bundle.defaultMermaid().contains("subgraph mdi_0 [\"MDI: frmMdi（親）\"]"));
        assertTrue(bundle.defaultMermaid().contains("classDef mdiParentNode"));
        assertTrue(bundle.defaultMermaid().contains("start -->|\"起動\"| n0"));

        String flat = bundle.variants().get("0-0-0");
        assertFalse(flat.contains("subgraph"));
        assertTrue(flat.contains("-.->|\"MDIChild\"|"));

        String md = ScreenRelationDiagram.renderMarkdown(report);
        assertTrue(md.contains("## MDI 親子関係"));
        assertTrue(md.contains("- `frmOrphanParent` → なし"));
        assertTrue(md.contains("- `frmMdi` → `frmChild`、`frmGhost`"));

        ProjectReport unresolvedStartup =
                new ProjectReport(
                        "Missing.vbp",
                        "Missing",
                        "frmMissingStart",
                        "hybrid",
                        "UTF-8",
                        summary(0),
                        List.of(),
                        List.of(),
                        List.of());
        ScreenRelationDiagram.DiagramBundle unresolvedBundle =
                ScreenRelationDiagram.build(unresolvedStartup);
        assertTrue(unresolvedBundle.defaultMermaid().contains("start -.->|\"起動\"| n0"));
        ScreenRelationDiagram.UnresolvedInfo startInfo =
                unresolvedBundle.unresolvedNodes().get("n0");
        assertEquals("frmMissingStart", startInfo.target());
        assertTrue(startInfo.summary().contains("Missing.vbp"));
        assertTrue(startInfo.summary().contains("frmMissingStart"));
        assertEquals("Missing.vbp", startInfo.references().getFirst().source());

        ScreenRelationDiagram.UnresolvedInfo ghostInfo = bundle.unresolvedNodes().get("n2");
        assertEquals("frmGhost", ghostInfo.target());
        assertEquals("frmMdi", ghostInfo.references().getFirst().source());
        assertEquals("MDIChild 参照", ghostInfo.references().getFirst().detail());
        assertEquals("html/frmMdi.html", ghostInfo.references().getFirst().href());
    }

    @Test
    void aggregatesEdgesAndFallsBackDefaultKeyWhenOnlyCloseOrSelfTransitionsExist() {
        FileResult a = form("frmA.frm", "frmA", null, "html/frmA.html");
        FileResult b = form("frmB.frm", "frmB", "", "html/frmB.html");
        ProjectReport rich =
                new ProjectReport(
                        "Flow.vbp",
                        "Flow",
                        null,
                        "hybrid",
                        "UTF-8",
                        summary(2),
                        List.of(a, b),
                        List.of(),
                        List.of(
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "cmdOne_Click",
                                        "Show",
                                        "frmB",
                                        "vbModal",
                                        10,
                                        "ast"),
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "cmdTwo_Click",
                                        "Show",
                                        "frmB",
                                        "vbModal",
                                        20,
                                        "ast"),
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "cmdThree_Click",
                                        "Load",
                                        "frmB",
                                        "",
                                        30,
                                        "ast"),
                                transition(
                                        "frmB.frm",
                                        "frmB",
                                        "frmA.frm",
                                        true,
                                        "cmdBack",
                                        "Show",
                                        "frmA",
                                        "",
                                        12,
                                        "ast"),
                                transition(
                                        "frmB.frm",
                                        "frmB",
                                        "frmA.frm",
                                        true,
                                        "cmdBack",
                                        "Show",
                                        "frmA",
                                        "",
                                        18,
                                        "ast"),
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmA.frm",
                                        true,
                                        "cmdClose_Click",
                                        "Unload",
                                        "frmA",
                                        "",
                                        40,
                                        "ast"),
                                transition(
                                        "frmB.frm",
                                        "frmB",
                                        null,
                                        false,
                                        null,
                                        "Show",
                                        "frmUnknown|Raw",
                                        "",
                                        50,
                                        "regex"),
                                transition(
                                        "frmB.frm",
                                        "frmB",
                                        null,
                                        false,
                                        null,
                                        "Show",
                                        "frmUnknown|Raw",
                                        "",
                                        55,
                                        "regex"),
                                transition(
                                        "frmB.frm",
                                        "frmB",
                                        "frmA.frm",
                                        true,
                                        "cmdAlt1",
                                        "Show",
                                        "frmA",
                                        "",
                                        60,
                                        "ast")));

        ScreenRelationDiagram.DiagramBundle bundle = ScreenRelationDiagram.build(rich);
        assertTrue(bundle.hasCloseOrSelf());
        assertEquals("0-0-0", bundle.defaultKey());
        assertTrue(bundle.defaultMermaid().contains("×3 / cmdOne_Click ほか"));
        assertTrue(bundle.defaultMermaid().contains("Show ×2"));
        assertFalse(bundle.defaultMermaid().contains("Unload"));
        String all = bundle.variants().get("1-0-0");
        assertTrue(all.contains("Unload / cmdClose_Click"));

        String md = ScreenRelationDiagram.renderMarkdown(rich);
        assertTrue(md.contains("## 画面遷移図（Hide / Unload・自己遷移を含む）"));
        assertTrue(md.contains("frmUnknown\\|Raw"));
        assertTrue(md.contains("| 未解決 |"));

        ProjectReport twoDistinct =
                new ProjectReport(
                        "Two.vbp",
                        "Two",
                        null,
                        "hybrid",
                        "UTF-8",
                        summary(2),
                        List.of(a, b),
                        List.of(),
                        List.of(
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "proc1",
                                        "Show",
                                        "frmB",
                                        "",
                                        1,
                                        "ast"),
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "proc2",
                                        "Show",
                                        "frmB",
                                        "",
                                        2,
                                        "ast")));
        assertTrue(
                ScreenRelationDiagram.build(twoDistinct)
                        .defaultMermaid()
                        .contains("Show / proc1, proc2"));

        ProjectReport sameProc =
                new ProjectReport(
                        "Same.vbp",
                        "Same",
                        null,
                        "hybrid",
                        "UTF-8",
                        summary(2),
                        List.of(a, b),
                        List.of(),
                        List.of(
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "proc1",
                                        "Show",
                                        "frmB",
                                        "",
                                        1,
                                        "ast"),
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmB.frm",
                                        true,
                                        "proc1",
                                        "Show",
                                        "frmB",
                                        "",
                                        2,
                                        "ast")));
        assertTrue(
                ScreenRelationDiagram.build(sameProc).defaultMermaid().contains("Show / proc1 ×2"));

        ProjectReport closeOnly =
                new ProjectReport(
                        "CloseOnly.vbp",
                        "CloseOnly",
                        null,
                        "hybrid",
                        "UTF-8",
                        summary(1),
                        List.of(a),
                        List.of(),
                        List.of(
                                transition(
                                        "frmA.frm",
                                        "frmA",
                                        "frmA.frm",
                                        true,
                                        "cmdHide",
                                        "Hide",
                                        "frmA",
                                        "",
                                        10,
                                        "ast")));
        ScreenRelationDiagram.DiagramBundle fallback = ScreenRelationDiagram.build(closeOnly);
        assertEquals("1-0-0", fallback.defaultKey());
        assertTrue(fallback.defaultMermaid().contains("Hide / cmdHide"));
    }

    @Test
    void recordsUnresolvedReasonsForFailedSkippedAndMissingForms() {
        FileResult callerWithLogicHtml =
                new FileResult(
                        "modCallerHtml.bas",
                        "MODULE",
                        1,
                        "modCallerHtml",
                        null,
                        "ok",
                        "proleap-ast",
                        List.of(),
                        List.of(),
                        Map.of("logicHtml", "logic/modCallerHtml_logic.html"),
                        null);
        FileResult callerWithLogicMd =
                new FileResult(
                        "modCallerMd.bas",
                        "MODULE",
                        2,
                        "modCallerMd",
                        null,
                        "ok",
                        "proleap-ast",
                        List.of(),
                        List.of(),
                        Map.of("logic", "logic/modCallerMd_logic.md"),
                        null);
        FileResult callerWithNoArtifact =
                new FileResult(
                        "modNoArt.bas",
                        "MODULE",
                        3,
                        "modNoArt",
                        null,
                        "ok",
                        "proleap-ast",
                        List.of(),
                        List.of(),
                        Map.of(),
                        null);
        FileResult callerForm = form("frmCaller.frm", "frmCaller", "呼出元", "html/frmCaller.html");
        FileResult failedWithDiag =
                new FileResult(
                        "frmFailDiag.frm",
                        "FORM",
                        4,
                        "frmFailDiag",
                        null,
                        "error",
                        null,
                        List.of(new CodeIr.Diagnostic("error", 4, "構文エラーです")),
                        List.of(),
                        Map.of(),
                        null);
        FileResult failedNoDiag =
                new FileResult(
                        "frmFailNoDiag.frm",
                        "FORM",
                        5,
                        "",
                        null,
                        "error",
                        null,
                        List.of(),
                        List.of(),
                        Map.of(),
                        null);
        FileResult skippedForm =
                new FileResult(
                        "frmSkip.frm",
                        "FORM",
                        6,
                        "frmSkip",
                        null,
                        "skipped",
                        null,
                        List.of(new CodeIr.Diagnostic("warning", 6, " ")),
                        List.of(),
                        Map.of(),
                        null);
        FileResult skippedModule =
                new FileResult(
                        "ReadMe.txt",
                        "MODULE",
                        7,
                        "ReadMe",
                        null,
                        "skipped",
                        null,
                        List.of(),
                        List.of(),
                        Map.of(),
                        null);
        ProjectReport report =
                new ProjectReport(
                        "Unres.vbp",
                        "Unres",
                        "frmFailDiag",
                        "hybrid",
                        "UTF-8",
                        summary(1),
                        List.of(
                                callerWithLogicHtml,
                                callerWithLogicMd,
                                callerWithNoArtifact,
                                callerForm,
                                failedWithDiag,
                                failedNoDiag,
                                skippedForm,
                                skippedModule),
                        List.of(),
                        List.of(
                                transition(
                                        "modCallerHtml.bas",
                                        "modCallerHtml",
                                        null,
                                        false,
                                        "OpenAll",
                                        "Show",
                                        "frmMissing",
                                        "vbModal",
                                        10,
                                        "ast"),
                                transition(
                                        "modCallerMd.bas",
                                        "modCallerMd",
                                        null,
                                        false,
                                        "",
                                        "Show",
                                        "frmMissing",
                                        "",
                                        20,
                                        "regex"),
                                transition(
                                        "modNoArt.bas",
                                        "modNoArt",
                                        null,
                                        false,
                                        "Go",
                                        "Show",
                                        "frmFailNoDiag",
                                        "",
                                        30,
                                        "ast"),
                                transition(
                                        "frmCaller.frm",
                                        "frmCaller",
                                        null,
                                        false,
                                        "cmdSkip_Click",
                                        "Load",
                                        "frmSkip",
                                        "",
                                        40,
                                        "ast")));

        ScreenRelationDiagram.DiagramBundle bundle = ScreenRelationDiagram.build(report);
        assertEquals(4, bundle.unresolvedNodes().size());

        ScreenRelationDiagram.UnresolvedInfo failDiagInfo =
                bundle.unresolvedNodes().values().stream()
                        .filter(info -> "frmFailDiag".equals(info.target()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(failDiagInfo.summary().contains("読み込み・解析に失敗した"));
        assertTrue(failDiagInfo.summary().contains("frmFailDiag.frm"));
        assertEquals("診断内容: 構文エラーです", failDiagInfo.detail());

        ScreenRelationDiagram.UnresolvedInfo failNoDiagInfo =
                bundle.unresolvedNodes().values().stream()
                        .filter(info -> "frmFailNoDiag".equals(info.target()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(failNoDiagInfo.summary().contains("読み込み・解析に失敗した"));
        assertTrue(failNoDiagInfo.detail().contains("report.json"));
        assertEquals(null, failNoDiagInfo.references().getFirst().href());

        ScreenRelationDiagram.UnresolvedInfo skipInfo =
                bundle.unresolvedNodes().values().stream()
                        .filter(info -> "frmSkip".equals(info.target()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(skipInfo.summary().contains("スキップされた"));
        assertTrue(skipInfo.detail().contains("report.json"));
        assertEquals("html/frmCaller.html", skipInfo.references().getFirst().href());
        assertEquals("Load / cmdSkip_Click · L40", skipInfo.references().getFirst().detail());

        ScreenRelationDiagram.UnresolvedInfo missingInfo =
                bundle.unresolvedNodes().values().stream()
                        .filter(info -> "frmMissing".equals(info.target()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(2, missingInfo.references().size());
        assertTrue(missingInfo.summary().contains("Unres.vbp"));
        assertEquals("logic/modCallerHtml_logic.html", missingInfo.references().getFirst().href());
        assertEquals("Show・vbModal / OpenAll · L10", missingInfo.references().getFirst().detail());
        assertEquals("logic/modCallerMd_logic.md", missingInfo.references().get(1).href());
        assertEquals("Show · L20", missingInfo.references().get(1).detail());
    }

    @Test
    void sanitizesSpecialCharactersAndTruncatesLongLabels() {
        assertEquals("?", ScreenRelationDiagram.sanitizeLabel(null));
        assertEquals("?", ScreenRelationDiagram.sanitizeLabel("  \"#<>{}|;\\  "));
        String sanitized =
                ScreenRelationDiagram.sanitizeLabel("A(1) \"<script>alert(1)</script>`\nB[2]");
        assertFalse(sanitized.contains("\""));
        assertFalse(sanitized.contains("<"));
        assertFalse(sanitized.contains(">"));
        assertFalse(sanitized.contains("["));
        assertFalse(sanitized.contains("]"));
        assertFalse(sanitized.contains("`"));
        assertTrue(sanitized.contains("（1）"));

        String longText = "あ".repeat(80);
        String truncated = ScreenRelationDiagram.sanitizeLabel(longText);
        assertEquals(60, truncated.length());
        assertTrue(truncated.endsWith("…"));
    }

    private static Summary summary(int forms) {
        return new Summary(forms, forms, 0, 0, forms, forms, forms == 0 ? null : 1.0, 0, 0);
    }

    private static FileResult form(String file, String name, String caption, String html) {
        return new FileResult(
                file,
                "FORM",
                1,
                name,
                caption,
                "ok",
                "proleap-ast",
                List.of(),
                List.of(),
                Map.of("html", html),
                null);
    }

    private static FileResult moduleWithMain(String file, String name, String logicPath) {
        String artifactKey = logicPath.endsWith(".html") ? "logicHtml" : "logic";
        CodeIr code =
                new CodeIr(
                        file,
                        "hybrid",
                        "proleap-ast",
                        List.of(),
                        List.of(
                                new CodeIr.Procedure(
                                        "Main", "Sub", "Public", List.of(), null, false, null, null,
                                        1, 5, "ast")),
                        List.of(),
                        List.of(),
                        0);
        return new FileResult(
                file,
                "MODULE",
                1,
                name,
                null,
                "ok",
                "proleap-ast",
                List.of(),
                List.of(),
                Map.of(artifactKey, logicPath),
                code);
    }

    private static Transition transition(
            String sourceFile,
            String sourceName,
            String targetFile,
            boolean resolved,
            String procedure,
            String action,
            String target,
            String modality,
            int line,
            String source) {
        return new Transition(
                sourceFile,
                sourceName,
                targetFile,
                resolved,
                new CodeIr.Transition(procedure, action, target, modality, line, source));
    }
}
