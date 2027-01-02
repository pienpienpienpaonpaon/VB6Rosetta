package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vb6rosetta.LlmManifestWriter.ExternalDependency;
import vb6rosetta.LlmManifestWriter.Manifest;
import vb6rosetta.LlmManifestWriter.MigrationStep;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.MdiRelationship;
import vb6rosetta.ProjectReport.Summary;
import vb6rosetta.ProjectReport.Transition;

class LlmManifestWriterTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path temp;

    @Test
    void ordersFilesDeterministicallyByRoleTransitionsAndSourceFile() {
        FileResult cls = file("clsDto.cls", "CLASS", "clsDto", "ok", "proleap-ast", false, 2);
        FileResult modUtil =
                file("modUtil.bas", "MODULE", "modUtil", "ok", "proleap-ast", false, 1);
        FileResult modMain = file("modMain.bas", "MODULE", "modMain", "ok", "proleap-ast", true, 1);
        FileResult uc = file("ucGrid.ctl", "USERCONTROL", "ucGrid", "ok", "proleap-ast", false, 1);
        FileResult leafB = file("frmLeafB.frm", "FORM", "frmLeafB", "ok", "proleap-ast", false, 1);
        FileResult leafA = file("frmLeafA.frm", "FORM", "frmLeafA", "ok", "proleap-ast", false, 1);
        FileResult hubForm =
                file("frmHub.frm", "FORM", "frmHub", "fallback", "regex-fallback", false, 2);
        FileResult mdiParent = file("frmMdi.frm", "FORM", "frmMdi", "ok", "proleap-ast", false, 1);
        FileResult startupForm = file("frmStart.frm", "FORM", null, "ok", "proleap-ast", false, 1);
        FileResult other = file("extra.dsr", "DESIGNER", "extra", "ok", "proleap-ast", false, 0);
        FileResult failed = file("frmBad.frm", "FORM", "frmBad", "error", null, false, 0);
        FileResult skipped = file("skip.ctl", "USERCONTROL", "skip", "skipped", null, false, 0);

        ProjectReport report =
                new ProjectReport(
                        "Order.vbp",
                        "Order",
                        "frmStart",
                        "hybrid",
                        "UTF-8",
                        new Summary(5, 9, 1, 1, 9, 8, 8.0 / 9.0, 1, 2, 2, 1),
                        List.of(
                                startupForm,
                                failed,
                                mdiParent,
                                other,
                                hubForm,
                                leafB,
                                leafA,
                                uc,
                                modUtil,
                                modMain,
                                cls,
                                skipped),
                        List.of(new MdiRelationship("frmMdi", List.of("frmLeafA", "frmLeafB"))),
                        List.of(
                                transition("frmHub.frm", "frmHub", "frmLeafA.frm", true, "vbModal"),
                                transition("frmMdi.frm", "frmMdi", "frmLeafA.frm", true, ""),
                                transition("frmMdi.frm", "frmMdi", null, false, "")));

        Manifest manifest = LlmManifestWriter.build(report, Map.of());
        List<String> orderedFiles =
                manifest.recommendedMigrationOrder().stream()
                        .map(MigrationStep::sourceFile)
                        .toList();
        assertEquals(
                List.of(
                        "clsDto.cls",
                        "modMain.bas",
                        "modUtil.bas",
                        "ucGrid.ctl",
                        "frmLeafA.frm",
                        "frmLeafB.frm",
                        "frmHub.frm",
                        "frmMdi.frm",
                        "frmStart.frm",
                        "extra.dsr"),
                orderedFiles);
        assertEquals("共通モジュール (Sub Main)", manifest.recommendedMigrationOrder().get(1).role());
        assertEquals("子画面（リーフ）", manifest.recommendedMigrationOrder().get(4).role());
        assertEquals("画面", manifest.recommendedMigrationOrder().get(6).role());
        assertEquals("MDI 親画面", manifest.recommendedMigrationOrder().get(7).role());
        assertEquals("起動画面", manifest.recommendedMigrationOrder().get(8).role());
        assertEquals("vbModal", manifest.transitions().get(0).modality());
        assertNull(manifest.transitions().get(1).modality());
    }

    @Test
    void labelsCombinedMdiParentAndStartupAndIgnoresSubMainStartup() {
        FileResult shell = file("Shell.frm", "FORM", "Shell", "ok", "proleap-ast", false, 1);
        ProjectReport combined =
                new ProjectReport(
                        "Shell.vbp",
                        "Shell",
                        "Shell",
                        "hybrid",
                        "UTF-8",
                        new Summary(1, 1, 0, 0, 1, 1, 1.0, 0, 0, 0, 0),
                        List.of(shell),
                        List.of(new MdiRelationship("Shell", List.of())),
                        List.of());
        Manifest combinedManifest = LlmManifestWriter.build(combined, Map.of());
        assertEquals("MDI 親・起動画面", combinedManifest.recommendedMigrationOrder().getFirst().role());

        ProjectReport subMain =
                new ProjectReport(
                        "Main.vbp",
                        "Main",
                        "Sub Main",
                        "hybrid",
                        "UTF-8",
                        new Summary(1, 1, 0, 0, 1, 1, 1.0, 0, 0, 0, 0),
                        List.of(shell),
                        List.of(),
                        List.of());
        Manifest subMainManifest = LlmManifestWriter.build(subMain, Map.of());
        assertEquals("子画面（リーフ）", subMainManifest.recommendedMigrationOrder().getFirst().role());
    }

    @Test
    void deduplicatesAndSortsExternalDependenciesAcrossFiles() {
        CodeIr a =
                codeWithFindings(
                        "a.bas",
                        List.of(
                                new CodeIr.Finding(
                                        "DB_IO", "Open", "ADODB.Connection", "COM", 10, "ast"),
                                new CodeIr.Finding(
                                        "API_DECLARATION",
                                        null,
                                        "kernel32!Sleep",
                                        "Declare",
                                        3,
                                        "ast"),
                                new CodeIr.Finding("EXTERNAL_IO", "Http", null, "  ", 20, "ast"),
                                new CodeIr.Finding(
                                        "UI_DYNAMIC", "Load", "txtA", "Add", 30, "ast")));
        CodeIr b =
                codeWithFindings(
                        "b.frm",
                        List.of(
                                new CodeIr.Finding(
                                        "DB_IO", "Init", "adodb.connection", "com", 12, "ast"),
                                new CodeIr.Finding(
                                        "EXTERNAL_IO",
                                        "Print",
                                        "Printer|A`1",
                                        "印刷\nジョブ",
                                        15,
                                        "regex_fallback"),
                                new CodeIr.Finding(
                                        "CUSTOM_EXT", "X", "CustomLib", "Note", 20, "ast")));

        Map<String, CodeIr> codes = new LinkedHashMap<>();
        codes.put("b.frm", b);
        codes.put("a.bas", a);
        codes.put("null.bas", null);

        ProjectReport report =
                new ProjectReport(
                        "Deps.vbp",
                        "Deps",
                        null,
                        "hybrid",
                        "UTF-8",
                        new Summary(1, 2, 0, 0, 2, 1, 0.5, 1, 1, 1, 0),
                        List.of(
                                file("a.bas", "MODULE", "modA", "ok", "proleap-ast", false, 1),
                                file(
                                        "b.frm",
                                        "FORM",
                                        "frmB",
                                        "fallback",
                                        "regex-fallback",
                                        false,
                                        1)),
                        List.of(),
                        List.of());

        Manifest manifest = LlmManifestWriter.build(report, codes);
        List<ExternalDependency> deps = manifest.externalDependencies();
        assertEquals(4, deps.size());
        assertEquals("API_DECLARATION", deps.get(0).category());
        assertEquals("kernel32!Sleep", deps.get(0).target());
        assertEquals(1, deps.get(0).count());

        assertEquals("DB_IO", deps.get(1).category());
        assertEquals("ADODB.Connection", deps.get(1).target());
        assertEquals(2, deps.get(1).count());
        assertEquals(List.of("a.bas", "b.frm"), deps.get(1).files());

        assertEquals("EXTERNAL_IO", deps.get(2).category());
        assertEquals("", deps.get(2).target());
        assertEquals("", deps.get(2).detail());

        assertEquals("EXTERNAL_IO", deps.get(3).category());
        assertEquals("Printer|A`1", deps.get(3).target());

        String md = LlmManifestWriter.renderMarkdown(manifest, report, false, false);
        assertTrue(md.contains("API_DECLARATION (Win32 API)"));
        assertTrue(md.contains("DB_IO (DB)"));
        assertTrue(md.contains("EXTERNAL_IO (外部I/O・COM)"));
        assertTrue(md.contains("`` Printer\\|A`1 ``"));
        assertTrue(md.contains("印刷 ジョブ"));
        assertFalse(md.contains("[transitions.md](transitions.md)"));
        assertFalse(md.contains("xaml_migration_report.md"));
        assertTrue(md.contains("## 注意事項・診断サマリー"));
    }

    @Test
    void writesJsonWithoutNullFieldsAndRendersEmptyAndIssueStates() throws IOException {
        FileResult withDiag =
                new FileResult(
                        "bad.frm",
                        "FORM",
                        1,
                        "bad",
                        null,
                        "error",
                        null,
                        false,
                        0,
                        List.of(new CodeIr.Diagnostic("error", 1, "壊れたフォーム")),
                        List.of(),
                        Map.of());
        FileResult withWarning =
                new FileResult(
                        "warn.frm",
                        "FORM",
                        2,
                        "warn",
                        "警告画面",
                        "ok",
                        "proleap-ast",
                        false,
                        1,
                        List.of(),
                        List.of(new ScreenIr.Warning(10, "OCX", "未知のコントロール")),
                        Map.of(
                                "ir",
                                "ir/warn.ir.json",
                                "xaml",
                                "xaml/warn.xaml",
                                "logic",
                                "logic/warn_logic.md"));
        FileResult quietSkip =
                new FileResult(
                        "skip.ctl",
                        "USERCONTROL",
                        3,
                        "skip",
                        null,
                        "skipped",
                        null,
                        false,
                        0,
                        List.of(),
                        List.of(),
                        Map.of());
        ProjectReport report =
                new ProjectReport(
                        "Issues.vbp",
                        "Issues",
                        "  ",
                        "strict",
                        "UTF-8",
                        new Summary(1, 1, 1, 1, 1, 1, 1.0, 0, 0, 0, 0),
                        List.of(withDiag, withWarning, quietSkip),
                        List.of(),
                        List.of(transition("warn.frm", "warn", null, false, "")));

        Path manifestPath = LlmManifestWriter.writeManifest(temp, report, Map.of());
        JsonNode json = JSON.readTree(manifestPath.toFile());
        assertEquals("1.0", json.path("schemaVersion").asText());
        assertEquals(AppVersion.version(), json.path("toolVersion").asText());
        assertTrue(json.path("crossReferences").isMissingNode());
        assertTrue(json.at("/files/0/caption").isMissingNode());
        assertTrue(json.at("/transitions/0/targetFile").isMissingNode());
        assertTrue(json.at("/transitions/0/modality").isMissingNode());

        Path manifestWithCrossRefs = LlmManifestWriter.writeManifest(temp, report, Map.of(), true);
        assertEquals(
                "cross_references.json",
                JSON.readTree(manifestWithCrossRefs.toFile()).path("crossReferences").asText());

        Path indexPath =
                LlmManifestWriter.writeIndex(
                        temp,
                        report,
                        Map.of(),
                        true,
                        true,
                        new CrossReferenceAnalyzer.CrossReferences(
                                List.of(), List.of(), List.of()));
        String md = Files.readString(indexPath);
        assertTrue(md.contains("- 生成ツール: `VB6Rosetta " + AppVersion.version() + "`"));
        assertFalse(md.contains("起動起点:"));
        assertTrue(md.contains("[transitions.md](transitions.md)"));
        assertTrue(md.contains("[cross_references.md](cross_references.md)"));
        assertTrue(md.contains("画面間データ契約 0 件・共有グローバル変数 0 件・共通プロシージャ参照 0 件"));
        assertTrue(md.contains("xaml_migration_report.md"));
        assertTrue(md.contains("画面警告 1 件: 未知のコントロール"));
        assertTrue(md.contains("診断 1 件: 壊れたフォーム"));
        assertTrue(md.contains("`skip.ctl` [skipped]"));

        ProjectReport empty =
                new ProjectReport(
                        "Empty.vbp",
                        "Empty",
                        null,
                        "regex",
                        "UTF-8",
                        new Summary(0, 0, 0, 0, 0, 0, null, 0, 0, 0, 0),
                        List.of(),
                        List.of(),
                        List.of());
        String emptyMd =
                LlmManifestWriter.renderMarkdown(
                        LlmManifestWriter.build(empty, Map.of()), empty, false, false);
        assertTrue(emptyMd.contains("移植対象の解析済みファイルはありません。"));
        assertTrue(emptyMd.contains("対象ファイルはありません。"));
        assertTrue(emptyMd.contains("検出された外部依存関係はありません。"));
        assertFalse(emptyMd.contains("AST 成功"));
        assertFalse(emptyMd.contains("注意事項・診断サマリー"));
        assertEquals("`` a`b ``", LlmManifestWriter.inlineCode("a`b"));
        assertEquals("``", LlmManifestWriter.inlineCode(null));
    }

    @Test
    void rendersProjectDependenciesWithReplacementHintsAndOptionalSourceColumn() {
        FileResult withSource =
                new FileResult(
                        "frmMain.frm",
                        "FORM",
                        1,
                        "frmMain",
                        "Main",
                        "ok",
                        "proleap-ast",
                        false,
                        1,
                        List.of(),
                        List.of(),
                        Map.of("ir", "ir/frmMain.ir.json", "source", "source/frmMain.frm"));
        List<ProjectInput.Dependency> deps =
                List.of(
                        new ProjectInput.Dependency(
                                "Reference",
                                "{1}",
                                "2.8",
                                "msado28.tlb",
                                "C:\\msado28.tlb",
                                "ADO",
                                "r1",
                                1),
                        new ProjectInput.Dependency(
                                "Reference",
                                "{2}",
                                "6.0",
                                "msxml6.dll",
                                "C:\\msxml6.dll",
                                "XML",
                                "r2",
                                2),
                        new ProjectInput.Dependency(
                                "Reference",
                                "{3}",
                                "1.0",
                                "scrrun.dll",
                                "C:\\scrrun.dll",
                                "SCR",
                                "r3",
                                3),
                        new ProjectInput.Dependency(
                                "Object", "{4}", "1.0", "MSFLXGRD.OCX", null, null, "o1", 4),
                        new ProjectInput.Dependency(
                                "Object", "{5}", "1.0", "TABCTL32.OCX", null, null, "o2", 5),
                        new ProjectInput.Dependency(
                                "Object", "{6}", "1.0", "MSCOMCTL.OCX", null, null, "o3", 6),
                        new ProjectInput.Dependency(
                                "Reference",
                                "{7}",
                                "1.0",
                                "custom.dll",
                                "C:\\custom.dll",
                                "Custom",
                                "r4",
                                7),
                        new ProjectInput.Dependency(
                                "Reference", null, null, null, null, null, "Reference=bad", 8),
                        new ProjectInput.Dependency("Object", null, " ", null, null, " ", "", 9));
        ProjectReport report =
                new ProjectReport(
                        "Hints.vbp",
                        "Hints",
                        null,
                        "hybrid",
                        "UTF-8",
                        new Summary(1, 1, 0, 0, 1, 1, 1.0, 0, 0, 0, 0),
                        List.of(withSource),
                        List.of(),
                        List.of(),
                        deps);
        Manifest manifest = LlmManifestWriter.build(report, Map.of());
        assertEquals(9, manifest.projectDependencies().size());
        String md = LlmManifestWriter.renderMarkdown(manifest, report, false, false);
        assertTrue(md.contains("| VB_Name | 元ファイル | 種別 | 状態 | IR | XAML | ロジック | ソース |"));
        assertTrue(md.contains("[source/frmMain.frm](source/frmMain.frm)"));
        assertTrue(md.contains("## プロジェクト参照（COM / ActiveX）"));
        assertTrue(md.contains("接続先に対応する ADO.NET プロバイダーを確認"));
        assertTrue(md.contains("HTTP は HttpClient、応答形式に応じたパーサーを使用"));
        assertTrue(md.contains("System.IO"));
        assertTrue(md.contains("WPF DataGrid"));
        assertTrue(md.contains("WPF TabControl"));
        assertTrue(md.contains("WPF ToolBar/StatusBar/TreeView/ListView"));
        assertTrue(md.contains("`custom.dll`"));
        assertTrue(md.contains("`Reference=bad`"));
        assertTrue(md.contains("| Object | - | - | - | - |"));
    }

    private static FileResult file(
            String sourceFile,
            String kind,
            String name,
            String status,
            String engine,
            boolean hasMain,
            int procedureCount) {
        return new FileResult(
                sourceFile,
                kind,
                1,
                name,
                null,
                status,
                engine,
                hasMain,
                procedureCount,
                List.of(),
                List.of(),
                Map.of());
    }

    private static Transition transition(
            String sourceFile, String sourceName, String targetFile, boolean resolved, String mod) {
        return new Transition(
                sourceFile,
                sourceName,
                targetFile,
                resolved,
                new CodeIr.Transition("Go", "Show", "Target", mod, 5, "ast"));
    }

    private static CodeIr codeWithFindings(String sourceFile, List<CodeIr.Finding> findings) {
        return new CodeIr(
                sourceFile, "hybrid", "proleap-ast", List.of(), List.of(), List.of(), findings, 0);
    }
}
