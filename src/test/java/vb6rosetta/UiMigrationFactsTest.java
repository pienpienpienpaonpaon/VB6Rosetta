package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vb6rosetta.CrossReferenceAnalyzer.UnitSource;
import vb6rosetta.UiMigrationFacts.ControlContract;

class UiMigrationFactsTest {
    @Test
    void linksInstancesAndGridAccessesToDesignerAndCodeEvidence(@TempDir Path directory)
            throws Exception {
        List<String> form =
                """
                Begin VB.Form Checkout
                    ClientWidth = 6000
                    BackColor = &H00FFFFFF&
                    Begin Widgets.AmountPad tender
                        Left = 300
                        Width = 2400
                    End
                    Begin Widgets.AmountPad preview
                        Left = 300
                        Width = 2400
                    End
                    Begin MSFlexGridLib.MSFlexGrid entries
                        Left = 600
                        Width = 3000
                        _Cols = 3
                    End
                End
                Attribute VB_Name = "Checkout"
                Private paid As Currency
                Private Sub tender_Entered(ByVal Value As String)
                    entries.TextMatrix(0, 0) = "Total: paid"
                    If paid >= 10 Then
                        Me.entries.TextMatrix(row, 2) = Value
                        result.Amount = CCur(entries.TextMatrix(row, 2))
                    End If
                    If paid > 10 Then tender.Visible = False Else tender.Visible = True
                End Sub
                """
                        .lines()
                        .toList();
        String userControl =
                """
                Public Event Entered(ByVal Value As String)
                Private Sub txtValue_KeyPress(ByVal KeyAscii As Integer)
                    RaiseEvent Entered(txtValue.Text)
                End Sub
                """;
        var parsed = new FormParser().parse(form, "Checkout.frm", null);
        var unit =
                analyze(
                        "Checkout.frm",
                        "Checkout",
                        "FORM",
                        form.subList(parsed.codeStartLine() - 1, form.size()),
                        parsed.codeStartLine(),
                        Set.of("tender", "preview", "entries"));
        var pad =
                analyze(
                        "widgets/AmountPad.ctl",
                        "AmountPad",
                        "USERCONTROL",
                        userControl.lines().toList(),
                        100,
                        Set.of("txtValue"));
        var mappings = new LinkedHashMap<Integer, XamlRenderer.ControlMapping>();
        XamlRenderer.render(
                parsed.screen(),
                directory.resolve("Checkout.xaml"),
                Map.of("amountpad", "xaml/AmountPad.xaml"),
                mappings);

        var contract =
                UiMigrationFacts.extract(parsed.screen(), unit, List.of(unit, pad), mappings, form);
        assertEquals("static_source", contract.basis());
        assertEquals("400", contract.rootCanvas().attributes().get("Width"));
        var color =
                contract.root().designerProperties().stream()
                        .filter(property -> "BackColor".equals(property.property()))
                        .findFirst()
                        .orElseThrow();
        assertEquals("&H00FFFFFF&", color.value());
        assertEquals(3, color.evidence().lineStart());
        assertEquals("no_explicit_attribute", color.xamlStatus());

        var tender = control(contract, "tender");
        var preview = control(contract, "preview");
        var binding = tender.userControlEvents().getFirst();
        assertEquals("placeholder", tender.layout().xamlStatus());
        assertEquals("tender", tender.layout().xaml().name());
        assertEquals("20", tender.layout().xaml().attributes().get("Canvas.Left"));
        assertEquals("widgets/AmountPad.ctl", tender.userControlFile());
        assertEquals("Public Event (ByVal Value As String)", binding.publisher().signature());
        assertEquals(100, binding.publisher().evidence().lineStart());
        assertEquals("(txtValue.Text)", binding.publisher().raises().getFirst().arguments());
        assertEquals("tender_Entered", binding.subscribers().getFirst().procedure().name());
        assertEquals("subscriber_not_found", preview.userControlEvents().getFirst().status());

        var grid = control(contract, "entries");
        assertEquals("DataGrid", grid.layout().xaml().element());
        assertEquals("False", grid.layout().xaml().attributes().get("AutoGenerateColumns"));
        assertEquals(List.of("Total: paid"), grid.grid().columns().getFirst().headings());
        var internal = grid.grid().columns().get(1);
        assertEquals(2, internal.index());
        assertEquals("data_without_observed_heading", internal.role());
        assertEquals(
                List.of("write", "read"),
                internal.accesses().stream().map(UiMigrationFacts.Access::operation).toList());
        var read = internal.accesses().get(1);
        assertEquals("CCur", read.conversion());
        assertEquals("result.Amount", read.assignmentTarget());
        assertEquals(List.of(22), read.guardLines());
        assertEquals(24, read.evidence().lineStart());

        var scenario = contract.scenarios().getFirst();
        assertEquals("event_entry", scenario.kind());
        assertEquals(
                List.of("paid >= 10", "paid > 10", ""),
                scenario.conditions().stream()
                        .map(UiMigrationFacts.Condition::expression)
                        .toList());
        assertEquals(List.of(">= 10"), scenario.conditions().getFirst().numericComparisonCues());
        assertEquals(List.of("> 10"), scenario.conditions().get(1).numericComparisonCues());
        assertTrue(
                scenario.effects().stream()
                        .anyMatch(
                                e -> "Me.entries.TextMatrix(row, 2)".equalsIgnoreCase(e.target())));
        assertEquals("paid", contract.declaredState().getFirst().name());
    }

    @Test
    void retainsCodeEvidenceWithoutGeneratingXaml() {
        List<String> form =
                """
                Begin VB.Form Editor
                    Begin VB.TextBox txtItem
                        Index = 0
                        Left = 150
                    End
                    Begin VB.TextBox txtItem
                        Index = 1
                        Left = 225
                    End
                End
                Private Sub txtItem_Change(Index As Integer)
                    txtItem(1).Visible = False
                    txtItem(Index).Enabled = True
                End Sub
                """
                        .lines()
                        .toList();
        var parsed = new FormParser().parse(form, "Editor.frm", null);
        var unit =
                analyze(
                        "Editor.frm",
                        "Editor",
                        "FORM",
                        form.subList(parsed.codeStartLine() - 1, form.size()),
                        parsed.codeStartLine(),
                        Set.of("txtItem"));
        var contract =
                UiMigrationFacts.extract(parsed.screen(), unit, List.of(unit), Map.of(), form);

        assertNull(contract.rootCanvas());
        var first = contract.controls().getFirst();
        assertEquals("not_requested", first.layout().xamlStatus());
        assertNull(first.layout().xaml());
        assertEquals("control_array", first.handlers().getFirst().dispatch());
        assertFalse(
                first.runtimeAccesses().stream()
                        .anyMatch(access -> "Visible".equals(access.member())));
        assertEquals("inferred", first.runtimeAccesses().getFirst().evidence().status());
        assertTrue(
                contract.controls().get(1).runtimeAccesses().stream()
                        .anyMatch(
                                access ->
                                        "Visible".equals(access.member())
                                                && "write".equals(access.operation())));
    }

    @Test
    void coversControlFlowGridPropertiesCallsAndSecretRedaction() {
        List<String> form =
                """
                Begin VB.Form FlowForm
                    Begin MSFlexGridLib.MSFlexGrid grid
                        Left = 150
                        _Cols = 4
                    End
                    Begin VB.ListBox lstItems
                        Left = 150
                    End
                    Begin VB.TextBox txtPassword
                        Left = 150
                    End
                    Begin VB.TextBox txtName
                        Left = 150
                    End
                End
                Private Sub Helper_Run(ByVal flag As Integer)
                    Dim password As String
                    Dim count As Integer
                    Rem ignore comment
                    If flag = 1 Then
                        grid.ColWidth(1) = 1200: grid.ColAlignment(2) = 1: grid.ColData(3) = 5
                    ElseIf flag = 2 Then
                        Call lstItems.AddItem(Value:="a")
                    Else
                        txtName.SetFocus
                    End If
                    Select Case flag
                        Case 1
                            txtPassword.Text = "secret"
                        Case 2
                            If password = "secret" Then txtName.Text = "ok" Else txtName.Text = "ng"
                    End Select
                    For count = 1 To 2
                        grid.TextMatrix(count, 1) = _
                            "row"
                    Next count
                    While count > 0
                        count = count - 1
                    Wend
                    Do
                        count = count + 1
                    Loop While count < 2
                    If flag = 0 Then txtName.Text = "zero"
                    frmOther.Show vbModal
                    SaveSetting "App", "Sec", "Key", "Val"
                End Sub
                Private Sub Idle()
                End Sub
                Private Sub cmdGo_Click()
                    Helper_Run 1
                End Sub
                """
                        .lines()
                        .toList();
        var parsed = new FormParser().parse(form, "FlowForm.frm", null);
        var unit =
                new UnitSource(
                        "FlowForm.frm",
                        "FlowForm",
                        "FORM",
                        form.subList(parsed.codeStartLine() - 1, form.size()),
                        parsed.codeStartLine(),
                        CodeAnalyzer.analyze(
                                "FlowForm.frm",
                                form.subList(parsed.codeStartLine() - 1, form.size()),
                                parsed.codeStartLine(),
                                "regex",
                                Set.of("grid", "lstItems", "txtPassword", "txtName"),
                                Map.of("frmOther", "frmOther")));
        var contract =
                UiMigrationFacts.extract(parsed.screen(), unit, List.of(unit), Map.of(), form);

        var grid = control(contract, "grid");
        var gridAccesses =
                grid.grid().columns().stream()
                        .flatMap(column -> column.accesses().stream())
                        .toList();
        assertTrue(
                gridAccesses.stream()
                        .anyMatch(
                                access ->
                                        "ColWidth".equals(access.member())
                                                && Integer.valueOf(1)
                                                        .equals(access.columnIndex())));
        assertTrue(
                gridAccesses.stream()
                        .anyMatch(
                                access ->
                                        "ColAlignment".equals(access.member())
                                                && Integer.valueOf(2)
                                                        .equals(access.columnIndex())));
        assertTrue(
                gridAccesses.stream()
                        .anyMatch(
                                access ->
                                        "ColData".equals(access.member())
                                                && Integer.valueOf(3)
                                                        .equals(access.columnIndex())));

        var list = control(contract, "lstItems");
        assertTrue(
                list.runtimeAccesses().stream()
                        .anyMatch(
                                access ->
                                        "AddItem".equals(access.member())
                                                && "call_candidate".equals(access.operation())));
        var nameBox = control(contract, "txtName");
        assertTrue(
                nameBox.runtimeAccesses().stream()
                        .anyMatch(
                                access ->
                                        "SetFocus".equals(access.member())
                                                && "call_candidate".equals(access.operation())));

        var password = control(contract, "txtPassword");
        assertEquals("[redacted]", password.runtimeAccesses().getFirst().expression());

        assertTrue(
                contract.scenarios().stream()
                        .noneMatch(scenario -> "Idle".equals(scenario.entry().name())));
        var helper =
                contract.scenarios().stream()
                        .filter(scenario -> "Helper_Run".equals(scenario.entry().name()))
                        .findFirst()
                        .orElseThrow();
        assertEquals("supporting_procedure", helper.kind());
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(condition -> "elseif".equals(condition.kind())));
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(condition -> "inline_else".equals(condition.kind())));
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(condition -> "select case".equals(condition.kind())));
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(condition -> "case".equals(condition.kind())));
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(condition -> "loop".equals(condition.kind())));
        assertTrue(
                helper.conditions().stream()
                        .anyMatch(
                                condition ->
                                        "if".equals(condition.kind())
                                                && condition.expression().contains("[redacted]")));
        assertTrue(
                helper.effects().stream()
                        .anyMatch(effect -> "screen_transition".equals(effect.kind())));
        assertTrue(
                helper.effects().stream().anyMatch(effect -> "external_io".equals(effect.kind())));
    }

    private static UnitSource analyze(
            String file,
            String name,
            String kind,
            List<String> lines,
            int firstLine,
            Set<String> controls) {
        return new UnitSource(
                file,
                name,
                kind,
                lines,
                firstLine,
                CodeAnalyzer.analyze(file, lines, firstLine, "regex", controls, Map.of()));
    }

    private static ControlContract control(UiMigrationFacts.Contract contract, String name) {
        return contract.controls().stream()
                .filter(c -> name.equals(c.layout().vbName()))
                .findFirst()
                .orElseThrow();
    }
}
