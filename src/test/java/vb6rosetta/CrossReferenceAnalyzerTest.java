package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vb6rosetta.CrossReferenceAnalyzer.CrossReferences;
import vb6rosetta.CrossReferenceAnalyzer.GlobalSymbolRef;
import vb6rosetta.CrossReferenceAnalyzer.MemberAccess;
import vb6rosetta.CrossReferenceAnalyzer.ProcedureCallerRef;
import vb6rosetta.CrossReferenceAnalyzer.ScreenDataContract;
import vb6rosetta.CrossReferenceAnalyzer.Site;
import vb6rosetta.CrossReferenceAnalyzer.UnitSource;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.Summary;
import vb6rosetta.ProjectReport.Transition;

class CrossReferenceAnalyzerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path temp;

    @Test
    void extractsScreenDataContractsBeforeAndAfterShowInAstAndRegexModes() {
        List<String> salesLines =
                """
                Attribute VB_Name = "frmSales"
                Private m_total As Currency
                Private Sub cbPayment_Click()
                    While m_total > 0
                        Dim pay As New frmPayment
                        Dim other As New frmPayment
                        pay.TransactionAmount = m_total
                        pay.UpdateTotals
                        pay.Show vbModal
                        If pay.PaymentDone Then
                            Dim result As String
                            result = pay.GetReceipt()
                            MsgBox other.Note
                        End If
                    Wend
                End Sub
                Private Sub cbWith_Click()
                    Dim pay As frmPayment
                    Set pay = New frmPayment
                    With pay
                        .TransactionAmount = 100
                        .UpdateTotals
                        .Show vbModal
                        If .PaymentDone Then
                            MsgBox .TransactionAmount
                        End If
                    End With
                End Sub
                Private Sub cbLoad_Click()
                    frmPayment.TransactionAmount = 50
                    Load frmPayment
                    MsgBox frmPayment.PaymentDone
                End Sub
                Private Sub cbEmpty_Click()
                    frmPayment.Show
                End Sub
                """
                        .lines()
                        .toList();
        List<String> paymentLines =
                """
                Attribute VB_Name = "frmPayment"
                Public Note As String
                Private m_amount As Currency
                Private m_done As Boolean
                Property Get TransactionAmount() As Currency
                    TransactionAmount = m_amount
                End Property
                Property Let TransactionAmount(ByVal value As Currency)
                    m_amount = value
                End Property
                Property Get PaymentDone() As Boolean
                    PaymentDone = m_done
                End Property
                Property Get SavedAmount() As Boolean
                    SaveAmount = m_amount
                End Property
                Sub UpdateTotals()
                End Sub
                Function GetReceipt() As String
                    GetReceipt = Note
                End Function
                Private Sub Form_Load()
                End Sub
                Private Sub Form_Click()
                    Me.Hide
                End Sub
                """
                        .lines()
                        .toList();
        Map<String, String> aliases = Map.of("frmSales", "frmSales", "frmPayment", "frmPayment");

        for (String mode : List.of("strict", "regex")) {
            CodeIr salesCode =
                    CodeAnalyzer.analyze("frmSales.frm", salesLines, 1, mode, Set.of(), aliases);
            CodeIr paymentCode =
                    CodeAnalyzer.analyze(
                            "frmPayment.frm", paymentLines, 1, mode, Set.of(), aliases);
            assertEquals(List.of(), salesCode.diagnostics(), mode);
            assertEquals(List.of(), paymentCode.diagnostics(), mode);

            List<Transition> transitions =
                    salesCode.transitions().stream()
                            .map(
                                    t ->
                                            new Transition(
                                                    "frmSales.frm",
                                                    "frmSales",
                                                    "frmPayment.frm",
                                                    true,
                                                    t))
                            .toList();
            ProjectReport report =
                    new ProjectReport(
                            "Pos.vbp",
                            "Pos",
                            "frmSales",
                            mode,
                            "UTF-8",
                            new Summary(2, 2, 0, 0, 2, 2, 1.0, 0, 0, 0, 0),
                            List.of(),
                            List.of(),
                            transitions);
            CrossReferences refs =
                    CrossReferenceAnalyzer.analyze(
                            report,
                            List.of(
                                    new UnitSource(
                                            "frmSales.frm",
                                            "frmSales",
                                            "FORM",
                                            salesLines,
                                            1,
                                            salesCode),
                                    new UnitSource(
                                            "frmPayment.frm",
                                            "frmPayment",
                                            "FORM",
                                            paymentLines,
                                            1,
                                            paymentCode)));

            // Empty transition (cbEmpty_Click) should be excluded.
            assertEquals(3, refs.screenDataContracts().size(), () -> mode + ": " + refs);

            ScreenDataContract payContract =
                    refs.screenDataContracts().stream()
                            .filter(c -> "cbPayment_Click".equals(c.procedure()))
                            .findFirst()
                            .orElseThrow();
            assertEquals("frmSales", payContract.fromName());
            assertEquals("frmPayment", payContract.toName());
            assertEquals("Show", payContract.action());
            assertEquals("vbModal", payContract.modality());
            assertEquals("pay", payContract.receiver());
            assertEquals("While m_total > 0", payContract.flowContext().getFirst().statement());
            assertEquals("Hide", payContract.exitEvidence().getFirst().action());
            assertEquals(
                    List.of("TransactionAmount", "UpdateTotals"),
                    payContract.inputs().stream().map(MemberAccess::member).toList(),
                    mode);
            assertEquals("Currency", payContract.inputs().getFirst().memberType(), mode);
            assertEquals("Sub()", payContract.inputs().get(1).memberType(), mode);
            assertEquals(
                    List.of("PaymentDone", "GetReceipt"),
                    payContract.outputs().stream().map(MemberAccess::member).toList(),
                    mode);
            assertEquals("Boolean", payContract.outputs().getFirst().memberType(), mode);
            assertEquals("Function() As String", payContract.outputs().get(1).memberType(), mode);
            assertEquals("SaveAmount", refs.getterReviews().getFirst().assignedName());
            assertEquals("Currency", refs.getterReviews().getFirst().storageType());
            assertEquals("Boolean", refs.getterReviews().getFirst().declaredReturnType());
            assertFalse(refs.getterReviews().getFirst().assignsGetterName());

            ScreenDataContract withContract =
                    refs.screenDataContracts().stream()
                            .filter(c -> "cbWith_Click".equals(c.procedure()))
                            .findFirst()
                            .orElseThrow();
            assertEquals(
                    List.of("TransactionAmount", "UpdateTotals"),
                    withContract.inputs().stream().map(MemberAccess::member).toList(),
                    mode);
            assertTrue(
                    withContract.outputs().stream()
                            .anyMatch(a -> "TransactionAmount".equals(a.member())),
                    () -> mode + ": " + withContract.outputs());
            if ("regex".equals(mode)) {
                assertTrue(
                        withContract.outputs().stream()
                                .anyMatch(a -> "PaymentDone".equals(a.member())),
                        () -> mode + ": " + withContract.outputs());
            }

            ScreenDataContract loadContract =
                    refs.screenDataContracts().stream()
                            .filter(c -> "cbLoad_Click".equals(c.procedure()))
                            .findFirst()
                            .orElseThrow();
            assertEquals("Load", loadContract.action());
            assertEquals(null, loadContract.modality());
            assertEquals(
                    List.of("TransactionAmount"),
                    loadContract.inputs().stream().map(MemberAccess::member).toList(),
                    mode);
            assertEquals(
                    List.of("PaymentDone"),
                    loadContract.outputs().stream().map(MemberAccess::member).toList(),
                    mode);

            String logicMd = LogicRenderer.render(salesCode, salesLines, 1, false);
            assertTrue(logicMd.contains("画面メンバー設定"), logicMd);
            assertTrue(logicMd.contains("画面メンバー呼出"), logicMd);
            assertTrue(logicMd.contains("画面メンバー参照"), logicMd);
        }
    }

    @Test
    void resolvesBareFunctionExpressionsAndKeepsAmbiguousCallsOutOfCallerLists() {
        for (String mode : List.of("strict", "regex")) {
            UnitSource main =
                    analyzeModule(
                            "Main",
                            mode,
                            """
                    Public Function OpenConnection() As Object
                    End Function
                    Public Function IsReady() As Boolean
                    End Function
                    Public Sub Duplicate()
                    End Sub
                    """);
            UnitSource other =
                    analyzeModule(
                            "Other",
                            mode,
                            """
                    Public Sub Duplicate()
                    End Sub
                    """);
            UnitSource consumer =
                    analyzeModule(
                            "Consumer",
                            mode,
                            """
                    Public Sub Run()
                        Dim conn As Object
                        Set conn = OpenConnection
                        If IsReady Then
                            MsgBox IsReady
                        End If
                        Duplicate
                        Main.Duplicate
                        Missing
                    End Sub
                    Public Sub Shadowed()
                        Dim IsReady As Boolean
                        If IsReady Then
                            MsgBox "shadowed"
                        End If
                    End Sub
                    """);
            ProjectReport report =
                    new ProjectReport(
                            "Calls.vbp",
                            "Calls",
                            null,
                            mode,
                            "UTF-8",
                            new Summary(0, 3, 0, 0, 3, 3, 1.0, 0, 0, 3, 0),
                            List.of(),
                            List.of(),
                            List.of());
            CrossReferences refs =
                    CrossReferenceAnalyzer.analyze(report, List.of(main, other, consumer));
            assertEquals(List.of(3), callerLines(refs, "Main", "OpenConnection"), mode);
            assertEquals(List.of(4, 5), callerLines(refs, "Main", "IsReady"), mode);
            assertEquals(List.of(8), callerLines(refs, "Main", "Duplicate"), mode);
            assertEquals(List.of(), callerLines(refs, "Other", "Duplicate"), mode);
            assertTrue(
                    refs.procedureCallResolutions().stream()
                            .anyMatch(
                                    item ->
                                            item.caller().line() == 7
                                                    && item.status().equals("candidate")
                                                    && item.candidates().size() == 2),
                    mode);
            assertTrue(
                    refs.procedureCallResolutions().stream()
                            .anyMatch(
                                    item ->
                                            item.target().equals("Missing")
                                                    && item.status().equals("unresolved")),
                    mode);
        }
    }

    private static UnitSource analyzeModule(String name, String mode, String text) {
        String file = name + ".bas";
        List<String> lines = text.lines().toList();
        CodeIr code = CodeAnalyzer.analyze(file, lines, 1, mode, Set.of(), Map.of());
        assertEquals(List.of(), code.diagnostics(), name);
        return new UnitSource(file, name, "MODULE", lines, 1, code);
    }

    private static List<Integer> callerLines(
            CrossReferences refs, String module, String procedure) {
        return refs.moduleProcedureCallers().stream()
                .filter(ref -> module.equals(ref.moduleName()) && procedure.equals(ref.procedure()))
                .findFirst()
                .orElseThrow()
                .callers()
                .stream()
                .map(Site::line)
                .toList();
    }

    @Test
    void tracksGlobalSymbolReadWriteSitesAndIgnoresCommentsStringsAndObjMembers() {
        List<String> modLines =
                """
                Attribute VB_Name = "Globals"
                Public CurrentTicketID As Long
                Global Const TAX_RATE As Double = 0.1
                Private HiddenFlag As Boolean
                Public CurrentPOS As Object
                Public Sub ResetState()
                    CurrentTicketID = 0: CurrentPOS.POSID = "A"
                    ' CurrentTicketID = 999
                    MsgBox "CurrentTicketID = 123"
                    If CurrentTicketID = 0 Then CurrentTicketID = 1 Else MsgBox CurrentTicketID
                    obj.CurrentTicketID = 5
                    Dim x As Double
                    x = TAX_RATE
                End Sub
                """
                        .lines()
                        .toList();
        List<String> formLines =
                """
                Attribute VB_Name = "frmMain"
                Private Sub Form_Load()
                    Dim id As Long
                    id = CurrentTicketID
                    Set CurrentPOS = Nothing
                    MsgBox CurrentPOS.posId
                End Sub
                """
                        .lines()
                        .toList();
        CodeIr modCode =
                CodeAnalyzer.analyze("Globals.bas", modLines, 1, "strict", Set.of(), Map.of());
        CodeIr formCode =
                CodeAnalyzer.analyze("frmMain.frm", formLines, 1, "strict", Set.of(), Map.of());
        ProjectReport report =
                new ProjectReport(
                        "G.vbp",
                        "G",
                        null,
                        "strict",
                        "UTF-8",
                        new Summary(1, 2, 0, 0, 2, 2, 1.0, 0, 0, 1, 0),
                        List.of(),
                        List.of(),
                        List.of());
        CrossReferences refs =
                CrossReferenceAnalyzer.analyze(
                        report,
                        List.of(
                                new UnitSource(
                                        "Globals.bas", "Globals", "MODULE", modLines, 1, modCode),
                                new UnitSource(
                                        "frmMain.frm", "frmMain", "FORM", formLines, 1, formCode)));

        assertEquals(
                List.of("CurrentPOS", "CurrentTicketID", "TAX_RATE"),
                refs.globalSymbols().stream().map(GlobalSymbolRef::symbol).toList());

        GlobalSymbolRef ticket = refs.globalSymbols().get(1);
        assertEquals("Globals", ticket.definedInModule());
        assertEquals(2, ticket.line());
        assertEquals(
                List.of(
                        new Site("Globals.bas", "Globals", "ResetState", 7),
                        new Site("Globals.bas", "Globals", "ResetState", 10)),
                ticket.writers());
        assertEquals(List.of(new Site("frmMain.frm", "frmMain", "Form_Load", 4)), ticket.readers());

        GlobalSymbolRef pos = refs.globalSymbols().getFirst();
        assertEquals(1, pos.members().size());
        assertEquals("POSID", pos.members().getFirst().member());
        assertEquals(
                List.of(new Site("Globals.bas", "Globals", "ResetState", 7)),
                pos.members().getFirst().writers());
        assertEquals(
                List.of(new Site("frmMain.frm", "frmMain", "Form_Load", 6)),
                pos.members().getFirst().readers());
        assertEquals(
                List.of(
                        new Site("Globals.bas", "Globals", "ResetState", 7),
                        new Site("frmMain.frm", "frmMain", "Form_Load", 5)),
                pos.writers());
        assertEquals(List.of(new Site("frmMain.frm", "frmMain", "Form_Load", 6)), pos.readers());

        GlobalSymbolRef tax = refs.globalSymbols().get(2);
        assertEquals(List.of(), tax.writers());
        assertEquals(List.of(new Site("Globals.bas", "Globals", "ResetState", 13)), tax.readers());
    }

    @Test
    void resolvesQualifiedAndUnqualifiedModuleProcedureCallers() {
        List<String> utilLines =
                """
                Attribute VB_Name = "ModUtil"
                Public Function FormatCode(ByVal code As String) As String
                    FormatCode = UCase(code)
                End Function
                Sub DefaultPublic()
                    FormatCode "abc"
                End Sub
                Private Sub Secret()
                End Sub
                """
                        .lines()
                        .toList();
        List<String> otherLines =
                """
                Attribute VB_Name = "ModOther"
                Public Sub Run()
                    ModUtil.FormatCode "x"
                    Other.FormatCode "y"
                    Call DefaultPublic
                End Sub
                """
                        .lines()
                        .toList();
        CodeIr utilCode =
                CodeAnalyzer.analyze("ModUtil.bas", utilLines, 1, "strict", Set.of(), Map.of());
        CodeIr otherCode =
                CodeAnalyzer.analyze("ModOther.bas", otherLines, 1, "strict", Set.of(), Map.of());
        ProjectReport report =
                new ProjectReport(
                        "Callers.vbp",
                        "Callers",
                        null,
                        "strict",
                        "UTF-8",
                        new Summary(0, 2, 0, 0, 2, 2, 1.0, 0, 0, 2, 0),
                        List.of(),
                        List.of(),
                        List.of());
        CrossReferences refs =
                CrossReferenceAnalyzer.analyze(
                        report,
                        List.of(
                                new UnitSource(
                                        "ModUtil.bas", "ModUtil", "MODULE", utilLines, 1, utilCode),
                                new UnitSource(
                                        "ModOther.bas",
                                        "ModOther",
                                        "MODULE",
                                        otherLines,
                                        1,
                                        otherCode)));

        assertEquals(
                List.of("Run", "DefaultPublic", "FormatCode"),
                refs.moduleProcedureCallers().stream().map(ProcedureCallerRef::procedure).toList());

        ProcedureCallerRef formatCode = refs.moduleProcedureCallers().get(2);
        assertEquals(2, formatCode.callers().size(), () -> formatCode.callers().toString());
        assertTrue(
                formatCode
                        .callers()
                        .contains(new Site("ModUtil.bas", "ModUtil", "DefaultPublic", 6)));
        assertTrue(formatCode.callers().contains(new Site("ModOther.bas", "ModOther", "Run", 3)));

        ProcedureCallerRef defaultPublic = refs.moduleProcedureCallers().get(1);
        assertEquals(
                List.of(new Site("ModOther.bas", "ModOther", "Run", 5)), defaultPublic.callers());
    }

    @Test
    void writesJsonWithoutNullsAndEscapesMarkdownAndHandlesEmptySections() throws IOException {
        CrossReferences empty = new CrossReferences(List.of(), List.of(), List.of());
        String emptyMd = CrossReferenceAnalyzer.renderMarkdown(empty, "Empty | Proj");
        assertTrue(emptyMd.contains("# クロスリファレンス・画面間データ契約: Empty | Proj"));
        assertTrue(emptyMd.contains("画面間データ契約数: 0"));
        assertTrue(emptyMd.contains("該当項目なし。"));
        assertFalse(emptyMd.contains("| 遷移元 → 遷移先 |"));

        CrossReferences populated =
                new CrossReferences(
                        List.of(
                                new ScreenDataContract(
                                        "a.frm",
                                        "frm|A",
                                        "b.frm",
                                        "frm`B",
                                        null,
                                        "Show",
                                        null,
                                        10,
                                        List.of(
                                                new MemberAccess(
                                                        "FORM_MEMBER_WRITE",
                                                        "Val|1",
                                                        null,
                                                        8,
                                                        "x",
                                                        "ast")),
                                        List.of())),
                        List.of(
                                new GlobalSymbolRef(
                                        "g|Sym",
                                        "m.bas",
                                        "Mod`M",
                                        "Public As String",
                                        2,
                                        List.of(),
                                        List.of(new Site("a.frm", "frmA", null, 5)))),
                        List.of(
                                new ProcedureCallerRef(
                                        "ModM", "m.bas", "DoWork", "Sub DoWork()", 4, List.of())));
        Path jsonPath = CrossReferenceAnalyzer.writeJson(temp, populated);
        JsonNode json = JSON.readTree(jsonPath.toFile());
        assertTrue(json.at("/screenDataContracts/0/modality").isMissingNode());
        assertTrue(json.at("/screenDataContracts/0/inputs/0/memberType").isMissingNode());

        Path mdPath = CrossReferenceAnalyzer.writeMarkdown(temp, populated, "Escaped");
        String md = Files.readString(mdPath);
        assertTrue(md.contains("frm\\|A → frm\\`B"), md);
        assertTrue(md.contains("`g\\|Sym`"), md);
        assertTrue(md.contains("Mod\\`M (L2)"), md);
        assertTrue(md.contains("frmA (L5)"), md);
        assertTrue(md.contains("| `Sub DoWork()` |"), md);

        ProjectReport report =
                new ProjectReport(
                        "Escaped.vbp",
                        "Escaped",
                        null,
                        "strict",
                        "UTF-8",
                        new Summary(2, 2, 0, 0, 2, 2, 1.0, 0, 0, 0, 0),
                        List.of(
                                new FileResult(
                                        "a.frm",
                                        "FORM",
                                        1,
                                        "frmA",
                                        null,
                                        "ok",
                                        "proleap-ast",
                                        false,
                                        1,
                                        List.of(),
                                        List.of(),
                                        Map.of())),
                        List.of(),
                        List.of());
        String transitionsMd = ScreenRelationDiagram.renderMarkdown(report, populated);
        assertTrue(transitionsMd.contains("## 画面間データ受け渡し"), transitionsMd);
        assertTrue(transitionsMd.contains("Val\\|1"), transitionsMd);
    }

    @Test
    void rendersGetterReviewsModalEmptyContractMultipleShowsAndUntypedMembers() {
        List<String> callerLines =
                """
                Attribute VB_Name = "frmCaller"
                Private Sub cbFlow_Click()
                    Dim dialog As New frmMissing
                    dialog.Show vbModal
                    Dim f As New frmTarget
                    If True Then
                        f.Amount = 10
                        f.Show vbModal
                        Dim got
                        got = f.Flag
                        f.Amount = 20
                        f.Show
                        got = f.Label
                    End If
                End Sub
                Private Sub cbBare_Click(items() As String)
                    Dim v
                    v = OptFn
                    v = NoArgSub
                End Sub
                """
                        .lines()
                        .toList();
        List<String> targetLines =
                """
                Attribute VB_Name = "frmTarget"
                Private mAmount As Currency
                Public Property Get Amount() As Boolean
                    OtherName = mAmount
                End Property
                Public Property Let Untagged(ByVal x)
                End Property
                Public Property Set RefProp(ByVal obj)
                End Property
                Public Property Get Flag()
                End Property
                Public Property Get Label() As String
                    Label = "ok"
                End Property
                """
                        .lines()
                        .toList();
        List<String> helperLines =
                """
                Attribute VB_Name = "ModHelper"
                Public Function OptFn(Optional ByVal x As Integer = 1) As String
                    OptFn = "x"
                End Function
                Public Sub NoArgSub()
                End Sub
                Public Sub WithArray(ParamArray args() As Variant)
                End Sub
                """
                        .lines()
                        .toList();
        Map<String, String> aliases =
                Map.of(
                        "frmCaller", "frmCaller",
                        "frmTarget", "frmTarget",
                        "frmMissing", "frmMissing");
        CodeIr callerCode =
                CodeAnalyzer.analyze("frmCaller.frm", callerLines, 1, "regex", Set.of(), aliases);
        CodeIr targetCode =
                CodeAnalyzer.analyze("frmTarget.frm", targetLines, 1, "regex", Set.of(), aliases);
        CodeIr helperCode =
                CodeAnalyzer.analyze("ModHelper.bas", helperLines, 1, "regex", Set.of(), aliases);
        ProjectReport report =
                new ProjectReport(
                        "Review.vbp",
                        "Review",
                        null,
                        "regex",
                        "UTF-8",
                        new Summary(2, 3, 0, 0, 0, 0, 0.0, 3, 3, 0, 0),
                        List.of(),
                        List.of(),
                        List.of(
                                new Transition(
                                        "frmCaller.frm",
                                        "frmCaller",
                                        null,
                                        false,
                                        new CodeIr.Transition(
                                                "cbFlow_Click",
                                                "Show",
                                                "frmMissing",
                                                "vbModal",
                                                4,
                                                "regex",
                                                "dialog")),
                                new Transition(
                                        "frmCaller.frm",
                                        "frmCaller",
                                        "frmTarget.frm",
                                        true,
                                        new CodeIr.Transition(
                                                "cbFlow_Click",
                                                "Show",
                                                "frmTarget",
                                                "vbModal",
                                                8,
                                                "regex",
                                                "f")),
                                new Transition(
                                        "frmCaller.frm",
                                        "frmCaller",
                                        "frmTarget.frm",
                                        true,
                                        new CodeIr.Transition(
                                                "cbFlow_Click",
                                                "Show",
                                                "frmTarget",
                                                "",
                                                12,
                                                "regex",
                                                "f"))));
        CrossReferences refs =
                CrossReferenceAnalyzer.analyze(
                        report,
                        List.of(
                                new UnitSource(
                                        "frmCaller.frm",
                                        "frmCaller",
                                        "FORM",
                                        callerLines,
                                        1,
                                        callerCode),
                                new UnitSource(
                                        "frmTarget.frm",
                                        "frmTarget",
                                        "FORM",
                                        targetLines,
                                        1,
                                        targetCode),
                                new UnitSource(
                                        "ModHelper.bas",
                                        "ModHelper",
                                        "MODULE",
                                        helperLines,
                                        1,
                                        helperCode)));

        assertEquals(3, refs.screenDataContracts().size());
        assertEquals(1, refs.getterReviews().size());
        String md = CrossReferenceAnalyzer.renderMarkdown(refs, "Review");
        assertTrue(md.contains("## プロパティの戻り値確認"), md);
        assertTrue(md.contains("代入先がプロパティ名と異なる"), md);
        assertTrue(md.contains("格納元の型が戻り値の宣言型と異なる"), md);
        assertTrue(md.contains("got: Variant"), md);
        assertTrue(md.contains("Optional ByVal x As Integer"), md);
        assertTrue(md.contains("ParamArray args() As Variant"), md);

        String emptyMd =
                CrossReferenceAnalyzer.renderMarkdown(
                        new CrossReferences(List.of(), List.of(), List.of()), "Empty");
        assertTrue(emptyMd.contains("該当項目なし。"), emptyMd);
    }
}
