package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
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

    private static ScreenIr parse(String source) {
        return new FormParser().parse(source.lines().toList(), "Sample.frm");
    }
}
