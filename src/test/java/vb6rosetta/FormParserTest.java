package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FormParserTest {
    @Test
    void diagnosesInvalidTabReferencesAndKeepsTheFirstValidAssignment() {
        ScreenIr ir =
                parse(
                        """
                        Begin VB.Form Sample
                            Begin TabDlg.SSTab MainTabs
                                Tabs = 0
                                Tab = -1
                                Width = 3000
                                TabCaption(999999999999) = "Outside"
                                TabCaption(2) = "Third"
                                Tab(2).Control(0) = "Assigned"
                                Tab(0).Control(0) = "Assigned"
                                Tab(0).Control(1) = "Missing"
                                Begin VB.Label Assigned
                                    Left = -80000
                                End
                                Begin VB.Label Unassigned
                                    Left = -75000
                                End
                            End
                        End
                        """);

        ScreenIr.Control tabs = ir.controls().getFirst();
        assertEquals(new ScreenIr.Tabs(0, List.of("タブ 1", "タブ 2", "Third")), tabs.tabs());
        assertEquals(2, tabs.children().getFirst().tabPage());
        assertEquals(-80000, tabs.children().getFirst().boundsTwips().left());
        assertNull(tabs.children().getLast().tabPage());
        assertEquals(-75000, tabs.children().getLast().boundsTwips().left());
        assertEquals(
                List.of(3, 6, 9, 10, 14),
                ir.meta().warnings().stream().map(ScreenIr.Warning::line).toList());
        assertEquals("Unassigned", ir.meta().warnings().getLast().target());
    }

    @ParameterizedTest
    @CsvSource({
        "Begin VB.Frame Root, L1",
        "Begin VB.Form, L1",
        "Attribute VB_Name = Sample, VB.Form"
    })
    void rejectsMalformedOrMissingRootDefinitions(String source, String diagnostic) {
        var error = assertThrows(IllegalArgumentException.class, () -> parse(source));
        assertTrue(error.getMessage().contains(diagnostic));
    }

    @Test
    void reportsTheLineWhereAnUnclosedPropertyBlockReachesEnd() {
        var error =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                parse(
                                        """
                                        Begin VB.Form Sample
                                            BeginProperty Font
                                                Name = "Example"
                                        End
                                        """));
        assertTrue(error.getMessage().startsWith("L4"));
        assertTrue(error.getMessage().contains("BeginProperty"));
    }

    @Test
    void preservesTheDesignerBoundsAndExposesTheRuntimeScale() {
        ScreenIr ir =
                parse(
                        """
                Begin VB.Form Pixels
                    MDIChild = -1
                    ScaleMode = 3
                    ScaleWidth = 280
                    ScaleLeft = -1.5
                    Begin VB.Frame Group
                        Left = 570
                        Begin VB.Label Caption
                            Left = 615
                            Top = 150
                        End
                    End
                End
                """);

        assertTrue(ir.form().mdiChild());
        assertEquals(
                new ScreenIr.RuntimeScale(3, "pixels", "-1.5", null, "280", null),
                ir.form().runtimeScale());
        var frame = ir.controls().getFirst();
        assertEquals(6, frame.line());
        assertEquals(12, frame.endLine());
        assertEquals(570, frame.boundsTwips().left());
        var label = frame.children().getFirst();
        assertEquals(8, label.line());
        assertEquals(11, label.endLine());
        assertEquals(new ScreenIr.Bounds(615, 150, null, null), label.boundsTwips());
        assertTrue(ir.meta().warnings().isEmpty());
    }

    @Test
    void readsMdiMenusAndReturnsTheFirstOriginalCodeLine() {
        var parsed =
                new FormParser()
                        .parse(
                                """
                VERSION 5.00
                Begin VB.MDIForm Main
                    Begin VB.Menu File
                        Caption = "&File"
                        Begin VB.Menu Recent
                            Index = 2
                            Enabled = 0
                            Visible = False
                            Checked = True
                        End
                    End
                End
                Attribute VB_Name = "Main"
                """
                                        .lines()
                                        .toList(),
                                "main.frm",
                                null);

        assertEquals(13, parsed.codeStartLine());
        assertEquals("VB.MDIForm", parsed.screen().form().type());
        assertTrue(parsed.screen().controls().isEmpty());
        var menu = parsed.screen().form().menus().getFirst();
        assertEquals("&File", menu.caption());
        assertEquals(
                new ScreenIr.Menu("Recent", "Recent", 2, 5, false, false, true, List.of()),
                menu.children().getFirst());
        assertTrue(parsed.screen().meta().warnings().isEmpty());
    }

    @Test
    void distinguishesVbaGuidRootFromARegularVb6Form() {
        var error =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                parse(
                                        """
                VERSION 5.00
                Begin {C62A69F0-16DC-11CE-9E98-00AA00574A4F} UserForm1
                End
                """));

        assertTrue(error.getMessage().startsWith("L2"));
        assertTrue(error.getMessage().contains("VBA UserForm"));
    }

    @Test
    void distinguishesTabAvailabilityMemberStateAndInactivePaneBookkeeping() {
        ScreenIr ir =
                parse(
                        """
                Begin VB.Form Sample
                    Begin TabDlg.SSTab Pages
                        Tabs = 3
                        Width = 5000
                        Tab(0).ControlEnabled = -1
                        Tab(0).Control(0) = "Locked"
                        Tab(0).Control(0).Enabled = 0
                        Tab(1).ControlEnabled = 0
                        Tab(1).Control(0) = "Available"
                        Tab(1).Control(0).Enabled = True
                        TabEnabled(2) = 0
                        Tab(2).Control(0) = "Unavailable"
                        Begin VB.TextBox Locked
                            Left = 120
                        End
                        Begin VB.TextBox Available
                            Left = -74760
                        End
                        Begin VB.TextBox Unavailable
                            Left = -74600
                        End
                    End
                End
                """);

        var tabs = ir.controls().getFirst();
        assertEquals(List.of(true, true, false), tabs.tabs().enabled());
        assertTrue(tabs.tabs().savedControlEnabled().get(0));
        assertFalse(tabs.tabs().savedControlEnabled().get(1));
        assertNull(tabs.tabs().savedControlEnabled().get(2));
        assertFalse(tabs.children().getFirst().tabMemberEnabled());
        assertFalse(tabs.children().getFirst().previewEnabled());
        assertTrue(tabs.children().get(1).previewEnabled());
        assertEquals(240, tabs.children().get(1).boundsTwips().left());
        assertFalse(tabs.children().getLast().previewEnabled());
    }

    @Test
    void tracksPresentAndMissingFrxAndResolvesLocalDataBindings(@TempDir Path directory)
            throws IOException {
        Files.write(directory.resolve("Assets.FRX"), new byte[0]);
        String source =
                """
                Begin VB.Form Sample
                    Icon = "assets.frx":0000
                    Begin VB.ComboBox Choice
                        List = "missing.frx":&H001A
                        DataSource = "Sample.Lookup"
                        DataField = "Item"
                    End
                    Begin VB.TextBox Broken
                        DataSource = "Other.Lookup"
                    End
                    Begin MSAdodcLib.Adodc lookup
                        BeginProperty Font
                            Name = "ＭＳ Ｐゴシック"
                            Size = 9.5
                            Weight = 700
                            Italic = -1
                        EndProperty
                    End
                End
                """;
        var parsed =
                new FormParser()
                        .parse(
                                source.lines().toList(),
                                "Sample.frm",
                                directory.resolve("Sample.frm"));
        ScreenIr ir = parsed.screen();
        var choice = ir.controls().getFirst();
        var ado = ir.controls().getLast();

        assertEquals(
                new ScreenIr.ResourceReference("icon", "assets.frx", "0000", 2, true),
                ir.form().resourceReferences().getFirst());
        assertEquals(
                new ScreenIr.ResourceReference("list", "missing.frx", "&H001A", 4, false),
                choice.resourceReferences().getFirst());
        assertEquals(
                new ScreenIr.DataBinding(
                        "Sample.Lookup", "Item", 5, "lookup", "MSAdodcLib.Adodc", 11),
                choice.dataBinding());
        assertNull(ir.controls().get(1).dataBinding().target());
        assertEquals(new ScreenIr.Font("ＭＳ Ｐゴシック", 9.5, null, 700, null, true, null), ado.font());
        assertEquals(
                List.of(2, 4, 9),
                ir.meta().warnings().stream().map(ScreenIr.Warning::line).toList());
        assertTrue(ir.meta().warnings().get(1).message().contains("見つかりません"));
    }

    @Test
    void parsesUserControlRootAndCtxResources(@TempDir Path directory) throws IOException {
        Files.write(directory.resolve("Pad.ctx"), new byte[0]);
        String source =
                """
                Begin VB.UserControl ucPad
                    ClientWidth = 3000
                    ClientHeight = 1800
                    ToolboxBitmap = "Pad.ctx":0000
                    Begin VB.CommandButton btnKey
                        Picture = "missing.ctx":0010
                    End
                End
                """;
        var parsed =
                new FormParser()
                        .parse(
                                source.lines().toList(),
                                "ucPad.ctl",
                                directory.resolve("ucPad.ctl"));
        ScreenIr ir = parsed.screen();
        assertEquals("VB.UserControl", ir.form().type());
        assertEquals("ucPad", ir.form().name());
        assertEquals(
                new ScreenIr.ResourceReference("toolboxbitmap", "Pad.ctx", "0000", 4, true),
                ir.form().resourceReferences().getFirst());
        assertEquals(
                new ScreenIr.ResourceReference("picture", "missing.ctx", "0010", 6, false),
                ir.controls().getFirst().resourceReferences().getFirst());
        assertEquals(2, ir.meta().warnings().size());
        assertTrue(ir.meta().warnings().getFirst().message().contains("CTX 参照を代替表示します"));
        assertTrue(ir.meta().warnings().getLast().message().contains("CTX ファイルが見つかりません"));
    }

    private static ScreenIr parse(String source) {
        return new FormParser().parse(source.lines().toList(), "Sample.frm");
    }
}
