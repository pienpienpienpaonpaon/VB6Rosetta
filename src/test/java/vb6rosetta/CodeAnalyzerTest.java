package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CodeAnalyzerTest {
    @Test
    void extractsAstStatementsAtTheirOriginalLines() throws IOException {
        Fixture fixture = fixture("frmJpNormal.frm");
        CodeIr code = analyze(fixture, "hybrid");
        assertEquals(List.of(), code.diagnostics());
        assertEquals("proleap-ast", code.codeParseEngine());
        assertEquals(0, code.fallbackCount());
        assertEquals(
                List.of("Form_Load", "cmdSearch_Click"),
                code.procedures().stream().map(CodeIr.Procedure::name).toList());
        assertTrue(code.procedures().stream().allMatch(CodeIr.Procedure::event));
        assertTrue(code.procedures().stream().allMatch(item -> item.source().equals("ast")));
        verifyFinding(code, fixture, "GRID_UPDATE", "grdDetail", ".TextMatrix", "商品コード");
        verifyFinding(code, fixture, "GRID_UPDATE", "grdDetail", ".ColWidth", "1800");
        verifyFinding(code, fixture, "DB_IO", "ADODB.Recordset", "Dim rs As", "COM");
        verifyFinding(code, fixture, "MIGRATION_RISK", null, "On Error", "On Error GoTo");
        CodeIr.Transition transition = code.transitions().getFirst();
        assertEquals("frmItemDetail", transition.target());
        assertEquals("vbModal", transition.modality());
        assertEquals(fixture.lineOf("frmDetail.Show"), transition.line());

        String defaultMarkdown =
                LogicRenderer.render(code, fixture.lines(), fixture.firstLine(), false);
        String sourceMarkdown =
                LogicRenderer.render(code, fixture.lines(), fixture.firstLine(), true);
        assertTrue(defaultMarkdown.contains("TextMatrix"));
        assertTrue(defaultMarkdown.contains("frmItemDetail.Show vbModal"));
        assertTrue(defaultMarkdown.contains("ADODB.Recordset"));
        assertTrue(defaultMarkdown.contains("On Error GoTo"));
        assertFalse(defaultMarkdown.contains("合成データ"));
        assertFalse(defaultMarkdown.contains("~~~vb"));
        assertTrue(sourceMarkdown.contains("~~~vb"));
        assertTrue(sourceMarkdown.contains(fixture.lineOf("合成データ") + "      ' 合成データ"));
    }

    @Test
    void distinguishesStrictRegexAndHybridRecovery() throws IOException {
        Fixture fixture = fixture("frmJpBroken.frm");
        CodeIr strict = analyze(fixture, "strict");
        assertEquals("proleap-ast", strict.codeParseEngine());
        assertTrue(
                strict.diagnostics().stream()
                        .anyMatch(item -> item.severity().equals("error") && item.line() == 27));
        assertTrue(strict.procedures().isEmpty());
        assertEquals(0, strict.fallbackCount());
        CodeIr hybrid = analyze(fixture, "hybrid");
        assertEquals("regex-fallback", hybrid.codeParseEngine());
        assertTrue(
                hybrid.diagnostics().stream().allMatch(item -> item.severity().equals("warning")));
        assertTrue(hybrid.fallbackCount() >= 3);
        assertEquals("regex_fallback", hybrid.procedures().getLast().source());
        assertEquals("regex_fallback", hybrid.transitions().getFirst().source());
        assertEquals("cmdRetry_Click", hybrid.procedures().getLast().name());
        assertTrue(hybrid.procedures().getLast().event());
        CodeIr regex = analyze(fixture, "regex");
        assertEquals("regex", regex.codeParseEngine());
        assertEquals(List.of(), regex.diagnostics());
        assertEquals(0, regex.fallbackCount());
        assertEquals("regex", regex.procedures().getFirst().source());
    }

    @Test
    void extractsModulesClassesAliasesAndExternalOperations() {
        String text =
                """
                VERSION 1.0 CLASS
                BEGIN
                  MultiUse = -1
                END
                Attribute VB_Name = "MyClass"
                Option Explicit
                Option Base 1
                Private status As Variant
                Private WithEvents source As EventSource
                Private Declare Function Api Lib "sample" () As Long
                Private Sub Class_Initialize()
                    Dim client As New MSXML2.ServerXMLHTTP60
                    Dim dlg As New PaymentDisplay
                    Dim rs As ADODB.Recordset
                    rs.Open "SELECT id FROM demo"
                    client.Open "GET", url
                    Open path For Input As #1
                    Close #1
                    If ready Then dlg.Show vbModal Else Load PaymentDisplay
                    With dlg
                        .Hide
                    End With
                    Unload dlg
                    Call ModMain.Work
                    On Error Resume Next
                End Sub
                Private Sub source_Ready()
                End Sub
                Public Function ReadItem(ByVal idx As Long, Optional name As String = "") As Long
                    ReadItem = ModMain.Lookup(idx)
                End Function
                """;
        List<String> lines = text.lines().toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code =
                    CodeAnalyzer.analyze(
                            "Sample.cls",
                            lines,
                            2,
                            mode,
                            Set.of(),
                            Map.of("PaymentDisplay", "frmPayment"));
            assertEquals(List.of(), code.diagnostics());
            assertEquals(
                    List.of("Show", "Load", "Hide", "Unload"),
                    code.transitions().stream().map(CodeIr.Transition::action).toList());
            assertTrue(
                    code.transitions().stream()
                            .allMatch(item -> item.target().equals("frmPayment")));
            assertEquals(
                    List.of("Class", "source"),
                    code.procedures().stream()
                            .filter(CodeIr.Procedure::event)
                            .map(CodeIr.Procedure::eventControl)
                            .toList());
            CodeIr.Procedure function = code.procedures().getLast();
            assertEquals("Long", function.returnType());
            assertEquals("ByVal", function.params().getFirst().passing());
            assertEquals("implicit ByRef", function.params().getLast().passing());
            assertTrue(function.params().getLast().optional());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("EXTERNAL_IO")
                                                    && "client.Open".equals(item.target())));
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("DB_QUERY")
                                                    && item.detail()
                                                            .equals("SELECT id FROM demo")));
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("FILE_IO")
                                                    && item.detail()
                                                            .equalsIgnoreCase("Open For Input")));
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            "Api".equals(item.target())
                                                    && item.kind().equals("API_DECLARATION")));
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            "ModMain.Work".equals(item.target())
                                                    && item.kind().equals("CALL")));
        }
    }

    @Test
    void ignoresCommentsAndStringContentsAndJoinsContinuationLines() {
        List<String> lines =
                List.of(
                        "Attribute VB_Name = \"ModMain\"",
                        "Public Sub Main()",
                        "    Rem frmFake.Show",
                        "    ' Load frmFake",
                        "    MsgBox \"frmFake.Show ADODB.Recordset On Error GoTo <script>\"",
                        "    Call ModDependency.DoWork( _",
                        "        \"it''s a literal: Load frmFake\")",
                        "    Load frmReal: frmReal.Show 1",
                        "End Sub");
        for (String mode : List.of("strict", "regex")) {
            CodeIr code = CodeAnalyzer.analyze("Main.bas", lines, 1, mode, Set.of(), Map.of());
            assertEquals(List.of(), code.diagnostics());
            assertEquals(
                    List.of("frmReal", "frmReal"),
                    code.transitions().stream().map(CodeIr.Transition::target).toList());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            "ModDependency.DoWork".equals(item.target())
                                                    && item.line() == 6));
            assertTrue(code.findings().stream().noneMatch(item -> item.kind().equals("DB_IO")));
            String markdown = LogicRenderer.render(code, lines, 1, false);
            assertFalse(markdown.contains("<script>"));
        }
    }

    @Test
    void extractsPropertyProceduresAndStructuredUiAndIoFacts() {
        List<String> lines =
                """
                Option Explicit
                Option Base 1
                Private Const MaxCount As Long = 3
                Private m_data(1 To 3) As Variant
                Private m_controller As Object

                Private Sub MDIForm_Load()
                    Dim path As String
                    Dim fs As Object
                    Set fs = CreateObject("Scripting.FileSystemObject")
                    With grdData
                        .Visible = False
                        .AddItem "row"
                        With .Font
                            .Bold = True
                        End With
                        .ColAlignment(0) = 1
                    End With
                    cmdRefresh.Enabled = True
                    Printer.Print path
                    SaveSetting "App", "View", "Visible", "1"
                    path = GetSetting("App", "View", "Path", "data")
                    Open path For Binary As #1
                    Put #1, , path
                    Close #1
                    On Error GoTo Failure
                    GoTo ExitHandler
                Failure:
                    Resume ExitHandler
                ExitHandler:
                    Me.Hide
                    FormPreview.Show 0
                End Sub

                Public Property Get Item(ByVal index As Long) As Variant
                    Item = m_data(index)
                End Property

                Public Property Let Item(ByVal index As Long, ByVal value As Variant)
                    m_data(index) = value
                End Property

                Public Property Set Controller(ByVal controller As Object)
                    Set m_controller = controller
                End Property
                """
                        .lines()
                        .toList();
        CodeIr code =
                CodeAnalyzer.analyze(
                        "views\\Parent.frm",
                        lines,
                        20,
                        "strict",
                        Set.of("grdData", "cmdRefresh"),
                        Map.of());
        assertEquals(List.of(), code.diagnostics());
        assertEquals(
                List.of("Sub", "Property Get", "Property Let", "Property Set"),
                code.procedures().stream().map(CodeIr.Procedure::kind).toList());
        assertEquals("MDIForm", code.procedures().getFirst().eventControl());
        assertEquals(
                List.of("Parent", "FormPreview"),
                code.transitions().stream().map(CodeIr.Transition::target).toList());
        assertEquals("vbModeless", code.transitions().getLast().modality());
        String markdown = LogicRenderer.render(code, lines, 20, false);
        for (String expected :
                List.of(
                        "MaxCount",
                        "Scripting.FileSystemObject",
                        "cmdRefresh",
                        "ColAlignment",
                        "Open For Binary",
                        "Printer.Print",
                        "レジストリ",
                        "Variant",
                        "1 始まりの配列",
                        "GoTo",
                        "Resume",
                        "Property Set")) {
            assertTrue(
                    markdown.contains(expected), () -> "Missing " + expected + " in " + markdown);
        }
    }

    @Test
    void regexRecoversJapaneseIdentifiersAndUnfinishedProcedures() {
        List<String> lines =
                List.of(
                        "Private Sub Form_Load()",
                        "    Dim 表示先 As SearchDialog",
                        "    表示先.Show",
                        "    If flag Then Call Other.Run(1) Else Call Other.Run(2)",
                        "    MsgBox _",
                        "      \"quoted ' Rem: Load frmFake\"",
                        "End Sub",
                        "Private Function Receive(Optional values() As Variant) As Integer",
                        "    Open path For Output As #1",
                        "    Broken = _");
        CodeIr hybrid =
                CodeAnalyzer.analyze(
                        "Search.frm",
                        lines,
                        10,
                        "hybrid",
                        Set.of(),
                        Map.of("searchdialog", "frmSearch"));
        assertEquals("regex-fallback", hybrid.codeParseEngine());
        assertTrue(hybrid.diagnostics().stream().allMatch(item -> item.line() <= 19));
        assertEquals(10, hybrid.procedures().getFirst().lineStart());
        assertEquals(19, hybrid.procedures().getLast().lineEnd());
        assertEquals("frmSearch", hybrid.transitions().getFirst().target());
        CodeIr.Parameter values = hybrid.procedures().getLast().params().getFirst();
        assertTrue(values.array());
        assertTrue(values.optional());
        assertEquals("Integer", hybrid.procedures().getLast().returnType());
        assertTrue(
                hybrid.findings().stream()
                        .anyMatch(
                                item ->
                                        item.kind().equals("FILE_IO")
                                                && item.detail().equals("Open For Output")));
        assertTrue(LogicRenderer.render(hybrid, lines, 10, false).contains("解析診断"));
    }

    @Test
    void includesModuleHeaderDeclarationsAndProcedureLessClassesOnlyWhenRequested() {
        List<String> withHeader =
                List.of(
                        "Attribute VB_Name = \"modHeader\"",
                        "Option Explicit",
                        "' モジュールヘッダーコメント",
                        "Private Const VERSION As String = \"1.0\"",
                        "Private Sub Helper()",
                        "    MsgBox VERSION",
                        "End Sub");
        CodeIr headerCode =
                CodeAnalyzer.analyze("modHeader.bas", withHeader, 5, "strict", Set.of(), Map.of());
        String withoutSource = LogicRenderer.render(headerCode, withHeader, 5, false);
        String withSource = LogicRenderer.render(headerCode, withHeader, 5, true);
        assertFalse(withoutSource.contains("~~~vb"));
        assertFalse(withoutSource.contains("モジュールヘッダーコメント"));
        int headerSection = withSource.indexOf("## モジュール変数・定数・API 宣言");
        int eventSection = withSource.indexOf("## 画面遷移・外部依存");
        String declSection = withSource.substring(headerSection, eventSection);
        assertTrue(declSection.contains("~~~vb"));
        assertTrue(declSection.contains("7  ' モジュールヘッダーコメント"));
        assertTrue(declSection.contains("8  Private Const VERSION As String = \"1.0\""));
        assertFalse(declSection.contains("9  Private Sub Helper()"));

        List<String> blankHeader = List.of("", "   ", "Private Sub Only()", "End Sub");
        CodeIr blankCode =
                CodeAnalyzer.analyze("Blank.bas", blankHeader, 1, "strict", Set.of(), Map.of());
        String blankMd = LogicRenderer.render(blankCode, blankHeader, 1, true);
        int blankDeclStart = blankMd.indexOf("## モジュール変数・定数・API 宣言");
        int blankDeclEnd = blankMd.indexOf("## 画面遷移・外部依存");
        assertFalse(blankMd.substring(blankDeclStart, blankDeclEnd).contains("~~~vb"));

        List<String> dtoLines =
                List.of(
                        "Attribute VB_Name = \"Payment\"",
                        "' DTO 説明コメント",
                        "Public Id As Long",
                        "Public Total As Currency");
        CodeIr dtoCode =
                CodeAnalyzer.analyze("Payment.cls", dtoLines, 1, "strict", Set.of(), Map.of());
        assertTrue(dtoCode.procedures().isEmpty());
        assertFalse(LogicRenderer.render(dtoCode, dtoLines, 1, false).contains("~~~vb"));
        String dtoWithSource = LogicRenderer.render(dtoCode, dtoLines, 1, true);
        assertTrue(dtoWithSource.contains("~~~vb"));
        assertTrue(dtoWithSource.contains("2  ' DTO 説明コメント"));
        assertTrue(dtoWithSource.contains("3  Public Id As Long"));
        assertTrue(dtoWithSource.contains("4  Public Total As Currency"));
    }

    @Test
    void extractsUserControlEventsEventDeclarationsAndRaiseEventInAstAndRegexModes() {
        List<String> lines =
                """
                Attribute VB_Name = "ucPad"
                Public Event OnEnter(ByVal Text As String)
                Public Event OnBack()
                Private Sub UserControl_Initialize()
                    RaiseEvent OnBack
                End Sub
                Private Sub cmdEnter_Click()
                    RaiseEvent OnEnter(txtValue.Text)
                End Sub
                """
                        .lines()
                        .toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code =
                    CodeAnalyzer.analyze(
                            "ucPad.ctl", lines, 1, mode, Set.of("cmdEnter", "txtValue"), Map.of());
            assertEquals(List.of(), code.diagnostics(), mode);
            CodeIr.Procedure init = code.procedures().getFirst();
            assertTrue(init.event(), mode);
            assertEquals("UserControl", init.eventControl(), mode);
            assertEquals("Initialize", init.eventName(), mode);
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("EVENT_DECLARATION")
                                                    && "OnEnter".equals(item.target())
                                                    && item.line() == 2),
                    () -> mode + ": " + code.findings());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("EVENT_DECLARATION")
                                                    && "OnBack".equals(item.target())
                                                    && item.line() == 3),
                    () -> mode + ": " + code.findings());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("EVENT_RAISE")
                                                    && "OnBack".equals(item.target())
                                                    && "UserControl_Initialize"
                                                            .equals(item.procedure())),
                    () -> mode + ": " + code.findings());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("EVENT_RAISE")
                                                    && "OnEnter".equals(item.target())
                                                    && "cmdEnter_Click".equals(item.procedure())),
                    () -> mode + ": " + code.findings());
            String markdown = LogicRenderer.render(code, lines, 1, false);
            int declStart = markdown.indexOf("## モジュール変数・定数・API 宣言");
            int declEnd = markdown.indexOf("## 画面遷移・外部依存");
            String declSection = markdown.substring(declStart, declEnd);
            assertTrue(declSection.contains("イベント宣言 `OnEnter`"), declSection);
            assertTrue(markdown.contains("イベント発行 `OnEnter`"), markdown);
        }
    }

    @Test
    void distinguishesDeclaredProcedureResetFromFileIoInAstAndRegexModes() {
        List<String> declared =
                """
                Attribute VB_Name = "frmReset"
                Private Sub Form_Load()
                    Reset
                    Close #1
                End Sub
                Public Sub Reset()
                End Sub
                Public Sub Close()
                End Sub
                """
                        .lines()
                        .toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code =
                    CodeAnalyzer.analyze("frmReset.frm", declared, 1, mode, Set.of(), Map.of());
            assertEquals(List.of(), code.diagnostics(), mode);
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("CALL")
                                                    && "Reset".equals(item.target())
                                                    && item.line() == 3),
                    () -> mode + ": " + code.findings());
            assertTrue(
                    code.findings().stream()
                            .noneMatch(
                                    item ->
                                            item.kind().equals("FILE_IO")
                                                    && item.detail().equalsIgnoreCase("Reset")),
                    () -> mode + ": " + code.findings());
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("FILE_IO")
                                                    && item.detail().startsWith("Close")),
                    () -> mode + ": " + code.findings());
        }

        List<String> undefined =
                """
                Attribute VB_Name = "frmFileReset"
                Private Sub Form_Load()
                    Reset
                End Sub
                """
                        .lines()
                        .toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code =
                    CodeAnalyzer.analyze(
                            "frmFileReset.frm", undefined, 1, mode, Set.of(), Map.of());
            assertEquals(List.of(), code.diagnostics(), mode);
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("FILE_IO")
                                                    && item.detail().equalsIgnoreCase("Reset")),
                    () -> mode + ": " + code.findings());
        }

        List<String> nameFileOp =
                """
                Attribute VB_Name = "modFile"
                Private Sub Run()
                    Name "a.txt" As "b.txt"
                End Sub
                Public Sub Name()
                End Sub
                """
                        .lines()
                        .toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code =
                    CodeAnalyzer.analyze("modFile.bas", nameFileOp, 1, mode, Set.of(), Map.of());
            assertEquals(List.of(), code.diagnostics(), mode);
            assertTrue(
                    code.findings().stream()
                            .anyMatch(
                                    item ->
                                            item.kind().equals("FILE_IO")
                                                    && item.detail().startsWith("Name")),
                    () -> mode + ": " + code.findings());
        }
    }

    @Test
    void extractsMultilineConcatenatedAndVariableAssignedSqlInAstAndRegexModes() {
        List<String> lines =
                """
                Attribute VB_Name = "modDb"
                Public Sub RunQueries(itemId As Long)
                    Dim conn As ADODB.Connection
                    Dim cmd As New ADODB.Command
                    cmd.CommandText = "Insert into Tickets(ID, Status) " & _
                        "values (@ID, 1)"
                    cmd.CommandText = "Update Tickets set Total = @Total " & _
                        "Where POSID = @POSID"
                    Dim query As String
                    query = "select * from Customers where LastName = @keyword " & _
                        "Union " & _
                        "Select * from Customers where FirstName = @keyword"
                    Dim dyn As String
                    dyn = "SELECT * FROM Items WHERE ID = " & itemId & " AND Name = ""A\"""
                    Dim msg As String
                    msg = "Hello " & itemId
                End Sub
                """
                        .lines()
                        .toList();
        for (String mode : List.of("strict", "regex")) {
            CodeIr code = CodeAnalyzer.analyze("modDb.bas", lines, 1, mode, Set.of(), Map.of());
            assertEquals(List.of(), code.diagnostics(), mode);
            List<String> queries =
                    code.findings().stream()
                            .filter(item -> item.kind().equals("DB_QUERY"))
                            .map(CodeIr.Finding::detail)
                            .toList();
            assertTrue(
                    queries.stream()
                            .anyMatch(
                                    q ->
                                            q.contains("Insert into Tickets(ID, Status)")
                                                    && q.contains("values (@ID, 1)")),
                    () -> mode + ": " + queries);
            assertTrue(
                    queries.stream()
                            .anyMatch(
                                    q ->
                                            q.contains("Update Tickets set Total = @Total")
                                                    && q.contains("Where POSID = @POSID")),
                    () -> mode + ": " + queries);
            assertTrue(
                    queries.stream()
                            .anyMatch(
                                    q ->
                                            q.contains("Customers")
                                                    && q.contains("LastName")
                                                    && q.contains("FirstName")),
                    () -> mode + ": " + queries);
            assertTrue(
                    queries.stream()
                            .anyMatch(
                                    q ->
                                            q.contains("SELECT * FROM Items WHERE ID = <expr>")
                                                    && q.contains("Name = \"A\"")),
                    () -> mode + ": " + queries);
            assertTrue(
                    queries.stream().noneMatch(q -> q.contains("Hello")), () -> queries.toString());
        }
        assertEquals(
                List.of("SELECT a FROM t WHERE x = <expr> AND y = 1"),
                CodeFacts.extractSqlQueries(
                        "\"SELECT a FROM t \" + \"WHERE x = \" & Fn(\"ignored\") & \" AND y = 1\""));
    }

    @Test
    void compressesLogicMarkdownAndUsesExtensionSpecificHeadings() {
        List<String> lines =
                """
                Attribute VB_Name = "frmSample"
                Public Sub SaveItem(conn As ADODB.Connection, id As Long, name As String)
                    Dim cmd As New ADODB.Command
                    cmd.Parameters.Append cmd.CreateParameter("@id")
                    cmd.Parameters.Append cmd.CreateParameter("@name")
                    cmd.Parameters.Append cmd.CreateParameter("@flag")
                    cmd.Execute
                    fgItems.Rows = 1
                    fgItems.Cols = 2
                    fgItems.TextMatrix(0, 0) = "x"
                    Dim rs As ADODB.Recordset
                End Sub
                Public Sub SingleParam(x As Long)
                    Dim cmd As New ADODB.Command
                    cmd.Parameters.Append cmd.CreateParameter("@x")
                    cmd.Execute
                End Sub
                """
                        .lines()
                        .toList();
        CodeIr frm =
                CodeAnalyzer.analyze(
                        "frmSample.frm", lines, 1, "strict", Set.of("fgItems"), Map.of());
        String frmMd = LogicRenderer.render(frm, lines, 1, false);
        assertTrue(frmMd.startsWith("# 画面ロジック仕様書\n"));
        assertTrue(
                frmMd.contains(
                        "- 暗黙の ByRef（合計 4 引数）: SaveItem(conn, id, name) (L2), SingleParam(x) (L13)"),
                frmMd);
        assertTrue(frmMd.contains("- COM/型依存 `ADODB.Command`"), frmMd);
        assertTrue(frmMd.contains("- DB `ADODB.Command` 型・COM 依存"), frmMd);
        assertTrue(frmMd.contains("`cmd.CreateParameter` ×3 (L4–L6, `ast`, `SaveItem`)"), frmMd);
        assertTrue(frmMd.contains("`cmd.CreateParameter` ×3 (L4–L6, `ast`)"), frmMd);
        assertTrue(frmMd.contains("`cmd.Parameters.Append` ×3 (L4–L6, `ast`)"), frmMd);
        assertTrue(frmMd.contains("- コントロール参照 `fgItems` (L8, L9, L10)"), frmMd);
        int procSection = frmMd.indexOf("## プロシージャ");
        String procBody = frmMd.substring(procSection);
        assertFalse(procBody.contains("暗黙の ByRef"), procBody);
        assertFalse(procBody.contains("移植リスク `ADODB.Command`"), procBody);
        assertFalse(procBody.contains("呼び出し `cmd.Execute`"), procBody);
        assertFalse(procBody.contains("呼び出し `cmd.CreateParameter`"), procBody);

        for (Map.Entry<String, String> entry :
                Map.of(
                                "pad.ctl", "# ユーザーコントロール仕様書",
                                "mod.bas", "# モジュールロジック仕様書",
                                "dto.cls", "# クラス仕様書",
                                "noext", "# 画面ロジック仕様書")
                        .entrySet()) {
            CodeIr empty =
                    new CodeIr(
                            entry.getKey(),
                            "strict",
                            "proleap-ast",
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            0);
            assertTrue(
                    LogicRenderer.render(empty, List.of(), 1, false).startsWith(entry.getValue()),
                    entry.getKey());
        }
    }

    @Test
    void parsesExtendedVb6ConstructsInStrictAstMode() {
        List<String> lines =
                """
                Attribute VB_Name = "frmCompat"
                Option Explicit
                Implements OLEGuids.IObjectSafety
                #Const USE_API = 1
                #If VBA7 Then
                Private Declare PtrSafe Function GetTick Lib "kernel32" _
                Alias "GetTickCount" () As LongPtr
                #ElseIf USE_API = 1 Then
                Private Declare Function GetTick Lib _
                "kernel32" Alias "GetTickCount" () As Long
                #End If
                #If VBA7 Then
                Public Function Command$()
                #Else
                Public Function Command$()
                #End If
                    Dim i As Long, j As Long:
                    Dim 表示先 As String
                10  On Error GoTo ProcExit:
                    If i > 0 Then GoTo ProcExit:
                    If i > 0 Then Else j = 1
                    If i > 0 Then i = 1: j = 2 Else i = 3: j = 4
                    If i > 0 Then: i = 5
                    i = 1: Helper: j = 2
                    Call Helper()
                    Call Me.Word連携_印刷()
                    Print "ラベル出力"
                    Print Spc(4); "****"
                    Print #1, "file output"
                    For i = 0 To 2
                        For j = 0 To 2
                            表示先 = "ok"
                        Next j, i
                ProcExit:
                    Exit Function
                Error:
                    Resume 10
                ErrTail:
                    Resume ProcExit:
                End Function
                Private Sub Helper()
                End Sub
                Private Sub Word連携_印刷()
                End Sub
                """
                        .lines()
                        .toList();
        CodeIr code = CodeAnalyzer.analyze("frmCompat.frm", lines, 1, "strict", Set.of(), Map.of());
        assertEquals(List.of(), code.diagnostics(), () -> code.diagnostics().toString());
        assertEquals(
                List.of("Command", "Helper", "Word連携_印刷"),
                code.procedures().stream().map(CodeIr.Procedure::name).toList());
        assertTrue(
                code.findings().stream()
                        .anyMatch(
                                item ->
                                        item.kind().equals("API_DECLARATION")
                                                && "GetTick".equals(item.target())
                                                && item.line() == 9),
                () -> code.findings().toString());
        assertTrue(
                code.findings().stream()
                        .noneMatch(
                                item ->
                                        item.kind().equals("CALL")
                                                && "ProcExit".equals(item.target())),
                () -> code.findings().toString());
        assertTrue(
                code.findings().stream()
                        .anyMatch(
                                item ->
                                        item.kind().equals("CALL")
                                                && "Helper".equals(item.target())),
                () -> code.findings().toString());
        assertTrue(
                code.findings().stream()
                        .anyMatch(
                                item ->
                                        item.kind().equals("CALL")
                                                && "Me.Word連携_印刷".equals(item.target())),
                () -> code.findings().toString());
        assertEquals(
                1L,
                code.findings().stream().filter(item -> item.kind().equals("FILE_IO")).count(),
                () -> code.findings().toString());
    }

    @Test
    void supportsConditionalHeaderSplitInStrictAstMode() {
        List<String> lines =
                """
                Attribute VB_Name = "modCond"
                #If FLAG = 1 Then
                Public Sub Work(ByVal x As LongPtr)
                #Else
                Public Sub Work(ByVal x As Long)
                #End If
                    Dim y As Long
                End Sub
                """
                        .lines()
                        .toList();
        CodeIr code =
                CodeAnalyzer.analyze(
                        "modCond.bas", lines, 1, "strict", Set.of(), Map.of(), Map.of("flag", 0L));
        assertEquals(List.of(), code.diagnostics(), () -> code.diagnostics().toString());
        assertEquals("Long", code.procedures().getFirst().params().getFirst().type());
        assertEquals(5, code.procedures().getFirst().lineStart());
        assertEquals(8, code.procedures().getFirst().lineEnd());
    }

    private static void verifyFinding(
            CodeIr code,
            Fixture fixture,
            String kind,
            String target,
            String sourceLine,
            String detail) {
        assertTrue(
                code.findings().stream()
                        .anyMatch(
                                item ->
                                        item.kind().equals(kind)
                                                && java.util.Objects.equals(item.target(), target)
                                                && item.line() == fixture.lineOf(sourceLine)
                                                && item.detail().contains(detail)),
                () -> code.findings().toString());
    }

    private static Fixture fixture(String filename) throws IOException {
        List<String> physical =
                Files.readAllLines(
                        Path.of("src/test/resources/fixtures", filename),
                        Charset.forName("windows-31j"));
        int start =
                physical.indexOf(
                        physical.stream()
                                .filter(line -> line.startsWith("Attribute VB_Name"))
                                .findFirst()
                                .orElseThrow());
        return new Fixture(filename, physical.subList(start, physical.size()), start + 1);
    }

    private static CodeIr analyze(Fixture fixture, String mode) {
        return CodeAnalyzer.analyze(
                fixture.name(),
                fixture.lines(),
                fixture.firstLine(),
                mode,
                Set.of("cmdSearch", "cmdRetry", "grdDetail"),
                Map.of("frmDetail", "frmItemDetail"));
    }

    private record Fixture(String name, List<String> lines, int firstLine) {
        int lineOf(String text) {
            return firstLine
                    + lines.indexOf(
                            lines.stream()
                                    .filter(line -> line.contains(text))
                                    .findFirst()
                                    .orElseThrow());
        }
    }
}
