package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vb6rosetta.CrossReferenceAnalyzer.UnitSource;
import vb6rosetta.RuntimeMigrationFacts.SqlStatement;
import vb6rosetta.RuntimeMigrationFacts.TransactionEdge;

class RuntimeMigrationFactsTest {
    @Test
    void tracesConfigurationAndHttpWithoutValuesOrAuthentication() {
        var contract =
                RuntimeMigrationFacts.analyze(
                        List.of(
                                unit(
                                        "Config",
                                        1,
                                        """
                        Public Function ReadSetting(section As String, setting As String, file As String) As String
                            Dim buffer As String
                            length = GetPrivateProfileString(section, setting, "private default", buffer, 255, file)
                            ReadSetting = Left(buffer, length)
                        End Function
                        """),
                                unit(
                                        "Main",
                                        100,
                                        """
                        Dim baseUrl As String
                        Dim floor As Integer
                        Sub Init()
                            baseUrl = ReadSetting("Products", "ApiUrl", ".\\app.ini")
                            floor = CInt(ReadSetting("Register", "Floor", App.Path & "\\app.ini"))
                        End Sub
                        Function Fetch(code As String, ByRef price As Currency) As Boolean
                            Dim req As New MSXML2.ServerXMLHTTP60
                            req.Open "GET", baseUrl & code, False, "private account", "private password"
                            req.Send
                            If req.Status <> 200 Then Exit Function
                            response = req.responseText
                            price = ReadJson("price", response, True)
                        End Function
                        Function Payment() As String
                            result = "SUCCESS"
                            Payment = result
                        End Function
                        Function Other() As String
                            Other = "private return"
                        End Function
                        """)));
        assertEquals(2, contract.configuration().size());
        var url = contract.configuration().getFirst();
        assertEquals(".\\app.ini", url.path());
        assertEquals("Products", url.section());
        assertEquals("ApiUrl", url.key());
        assertEquals("String", url.declaredType());
        assertEquals(103, url.evidence().startLine());
        assertEquals(3, url.readerEvidence().startLine());
        assertEquals("http_endpoint", url.uses().getFirst().kind());
        assertEquals("CInt", contract.configuration().getLast().conversion());
        assertEquals("App.Path & <redacted>", contract.configuration().getLast().pathExpression());
        var request = contract.httpRequests().getFirst();
        assertEquals("GET", request.method());
        assertEquals("baseUrl & code", request.urlExpression());
        assertEquals("false", request.async());
        assertEquals(109, request.send().startLine());
        assertEquals("<>", request.statuses().getFirst().comparison());
        assertEquals(200, request.statuses().getFirst().code());
        assertEquals("price", request.responseKeys().getFirst().key());
        assertEquals("Currency", request.responseKeys().getFirst().destinationType());
        assertEquals("SUCCESS", contract.fixedReturnCandidates().getFirst().value());
        assertEquals("redacted", contract.fixedReturnCandidates().getLast().valueStatus());
        assertFalse(new ObjectMapper().valueToTree(contract).toString().contains("private "));
    }

    @Test
    void groupsAdoExecutionFieldsBindingsAndTransactionBranches() {
        var contract =
                RuntimeMigrationFacts.analyze(
                        List.of(
                                unit(
                                        "Store",
                                        10,
                                        """
                Public Function GetCustomer(id As Long) As ADODB.Recordset
                    Dim cn As New ADODB.Connection
                    cn.Open "Provider=Example.Provider;Password=secret;Data Source=private"
                    Dim cmd As New ADODB.Command
                    With cmd
                        .ActiveConnection = cn
                        .CommandText = "SELECT Name FROM Customers " & _
                            "WHERE ID = @ID AND Code = 'private literal'"
                        .CommandType = adCmdText
                        .Parameters.Append cmd.CreateParameter("@ID", adInteger, adParamInput, , id)
                    End With
                    Dim rs As New ADODB.Recordset
                    rs.Open cmd
                    Set GetCustomer = rs
                End Function
                Public Sub ReadCustomer(id As Long)
                    Dim rs As ADODB.Recordset
                    Set rs = GetCustomer(id)
                    customer = rs.Fields("Name").Value
                End Sub
                Public Sub Complete(cn As ADODB.Connection, userId As Long)
                    Dim cmd As New ADODB.Command
                    cmd.ActiveConnection = cn
                    cmd.CommandText = "UPDATE Tickets SET Status = 0 WHERE TicketID = @TicketID"
                    Set param = cmd.CreateParameter("@TicketID", adVarChar, adParamInput, 100, userId)
                    cmd.Parameters.Append param
                    cmd.Execute
                End Sub
                Public Sub Save(id As Long)
                    Dim cn As New ADODB.Connection
                    cn.ConnectionString = configConnection
                    cn.Open
                    On Error GoTo SaveError
                    cn.BeginTrans
                    Complete cn, id
                    cn.CommitTrans
                    Exit Sub
                SaveError:
                    cn.RollbackTrans
                End Sub
                Public Sub Identity()
                    Dim cn As New ADODB.Connection
                    Set rs = cn.Execute("SELECT @@identity")
                    result = rs(0)
                End Sub
                """)));
        assertEquals("Example.Provider", contract.database().connections().getFirst().provider());
        assertEquals("unresolved", contract.database().connections().getLast().providerStatus());
        assertEquals("unverified", contract.database().schemaStatus());

        SqlStatement select = contract.database().statements().getFirst();
        assertEquals("recordset_open", select.operation());
        assertEquals("adCmdText", select.commandType());
        assertEquals("literals_redacted", select.sqlStatus());
        assertEquals(List.of("Customers"), select.observedTableNames());
        assertEquals(16, select.sqlEvidence().startLine());
        assertEquals(17, select.sqlEvidence().endLine());
        assertEquals(List.of("@ID"), select.placeholderOrder());
        assertEquals(List.of(1), select.bindings().getFirst().sqlPlaceholderPositions());
        assertEquals("Long", select.bindings().getFirst().valueType());
        assertEquals("Name", select.resultFields().getFirst().selector());
        assertEquals("ReadCustomer", select.resultFields().getFirst().evidence().procedure());

        SqlStatement update = contract.database().statements().get(1);
        assertEquals(List.of("Tickets"), update.observedTableNames());
        assertEquals("userId", update.bindings().getFirst().valueOrigin());
        assertEquals("adVarChar", update.bindings().getFirst().adoType());
        assertEquals("100", update.bindings().getFirst().size());
        assertTrue(
                update.reviewNotes()
                        .contains("parameter_name_differs_from_value_origin:@TicketID"));
        assertEquals(34, update.bindings().getFirst().creationEvidence().startLine());
        assertEquals(
                List.of("call_with_connection", "callee_statement", "commit", "rollback"),
                contract.database().transactions().getFirst().edges().stream()
                        .map(TransactionEdge::kind)
                        .toList());
        assertEquals(
                "SaveError",
                contract.database().transactions().getFirst().edges().getLast().label());
        SqlStatement identity = contract.database().statements().getLast();
        assertEquals("0", identity.resultFields().getFirst().selector());
        assertTrue(identity.placeholderOrder().isEmpty());
        assertNull(identity.commandType());
        String json = new ObjectMapper().valueToTree(contract).toString();
        assertFalse(json.contains("secret"));
        assertFalse(json.contains("private"));
    }

    @Test
    void leavesLateBoundRuntimeValuesAndUnpairedTransactionEndpointsUnresolved() {
        var contract =
                RuntimeMigrationFacts.analyze(
                        List.of(
                                unit(
                                        "Service",
                                        1,
                                        """
                Sub Request()
                    Dim req As Object
                    Set req = CreateObject("WinHttp.WinHttpRequest.5.1")
                    req.Open verb, "https://internal.example/?token=secret"
                    req.Send
                End Sub
                Sub Query(filter As String, opaque As Object)
                    Dim connection As Object
                    Set connection = CreateObject("ADODB.Connection")
                    connection.Provider = "Local.Provider"
                    connection.Open customConnectionString
                    connection.CommitTrans
                    Dim command As New ADODB.Command
                    command.ActiveConnection = connection
                    command.CommandText = "SELECT id FROM [Details] WHERE " & filter
                    command.Parameters.Append opaque
                    command.Execute
                    connection.BeginTrans
                    connection.Execute dynamicSource
                End Sub
                Function Mixed(flag As Boolean) As String
                    If flag Then Mixed = "SUCCESS"
                End Function
                """)));
        var request = contract.httpRequests().getFirst();
        assertEquals("WinHttp.WinHttpRequest.5.1", request.library());
        assertNull(request.method());
        assertEquals("<redacted>", request.urlExpression());
        assertEquals("Local.Provider", contract.database().connections().getFirst().provider());
        assertEquals(
                List.of("begin_unresolved", "end_unresolved"),
                contract.database().transactions().stream()
                        .map(RuntimeMigrationFacts.Transaction::closureStatus)
                        .toList());
        var dynamic = contract.database().statements().getFirst();
        assertEquals("dynamic_template", dynamic.sqlStatus());
        assertEquals(List.of("[Details]"), dynamic.observedTableNames());
        assertEquals("unresolved", dynamic.bindings().getFirst().evidence().confidence());
        assertEquals("unresolved", contract.database().statements().getLast().sqlStatus());
        assertTrue(contract.fixedReturnCandidates().isEmpty());
    }

    @Test
    void coversDirectProfileConfigUsesDirectRecordsetAndHttpPost() {
        var contract =
                RuntimeMigrationFacts.analyze(
                        List.of(
                                unit(
                                        "Direct",
                                        1,
                                        """
                        Dim cfgConn As String
                        Dim retryCount As Long
                        Public Function ReadIni(sec As String, keyName As String, path As String) As String
                            Dim b As String
                            n = GetPrivateProfileString(sec, keyName, "def", b, 255, path)
                            ReadIni = Left(b, n)
                        End Function
                        Sub LoadConfig()
                            Dim buf As String
                            GetPrivateProfileStringA "Db", "Conn", "def", buf, 255, "cfg.ini"
                            cfgConn = buf
                            retryCount = ReadIni("Db", "Retries", "cfg.ini")
                            Dim cn As New ADODB.Connection
                            cn.ConnectionString = cfgConn
                            MsgBox cfgConn
                        End Sub
                        Sub Shadowed()
                            Dim cfgConn As String
                            MsgBox cfgConn
                        End Sub
                        Sub Queries()
                            Dim cn As New ADODB.Connection
                            Dim rs As New ADODB.Recordset
                            rs.Open "SELECT id, title FROM Items", cn
                            a = rs!title
                            b = rs("id")
                            rs.Close
                            c = rs!ignored
                            Set rs = New ADODB.Recordset
                            Set rs = Nothing
                            Dim cmd As New ADODB.Command
                            cmd.Execute
                        End Sub
                        Function LoadItems() As ADODB.Recordset
                            Dim cn As New ADODB.Connection
                            Set LoadItems = cn.Execute("SELECT id FROM Items")
                        End Function
                        Sub CallLoadItems()
                            Dim rs As ADODB.Recordset
                            Set rs = LoadItems()
                            x = rs!id
                        End Sub
                        Sub PostOnly()
                            Dim req As New MSXML2.ServerXMLHTTP60
                            req.Open "POST", "https://example.invalid/items", True
                            If req.Status = 200 Then Exit Sub
                        End Sub
                        Function DirectLiteral() As String
                            DirectLiteral = "SUCCESS"
                        End Function
                        Function DirectExpr(flag As String) As String
                            DirectExpr = flag
                        End Function
                        Function DirectNumber() As Integer
                            DirectNumber = 42
                        End Function
                        Function MultiLineNonAlias() As String
                            Dim x As String
                            x = "SUCCESS"
                            MultiLineNonAlias = "OK"
                        End Function
                        """)));
        assertEquals(2, contract.configuration().size());
        var connConfig = contract.configuration().getFirst();
        assertEquals("cfg.ini", connConfig.path());
        assertEquals("buf", connConfig.destination());
        assertTrue(connConfig.uses().stream().anyMatch(use -> "reference".equals(use.kind())));
        var retryConfig = contract.configuration().get(1);
        assertEquals("implicit_assignment", retryConfig.conversion());
        assertEquals("Long", retryConfig.declaredType());

        assertTrue(
                contract.database().statements().stream()
                        .anyMatch(statement -> "recordset_open".equals(statement.operation())));
        assertTrue(
                contract.database().statements().stream()
                        .anyMatch(
                                statement ->
                                        statement.resultFields().stream()
                                                .anyMatch(
                                                        field ->
                                                                "title".equals(field.selector()))));
        assertTrue(
                contract.database().statements().stream()
                        .anyMatch(
                                statement ->
                                        statement.resultFields().stream()
                                                .anyMatch(field -> "id".equals(field.selector()))));
        assertTrue(
                contract.database().statements().stream()
                        .anyMatch(
                                statement ->
                                        statement.resultFields().stream()
                                                .anyMatch(
                                                        field ->
                                                                "CallLoadItems"
                                                                        .equals(
                                                                                field.evidence()
                                                                                        .procedure()))));

        var post = contract.httpRequests().getFirst();
        assertEquals("POST", post.method());
        assertEquals("true", post.async());
        assertNull(post.send());
        assertEquals(200, post.statuses().getFirst().code());

        assertTrue(
                contract.fixedReturnCandidates().stream()
                        .anyMatch(item -> "SUCCESS".equals(item.value())));
        assertTrue(
                contract.fixedReturnCandidates().stream()
                        .anyMatch(item -> "redacted".equals(item.valueStatus())));
    }

    private static UnitSource unit(String name, int start, String text) {
        List<String> lines = text.lines().toList();
        String file = name + ".bas";
        CodeIr code = CodeAnalyzer.analyze(file, lines, start, "regex", Set.of(), Map.of());
        return new UnitSource(file, name, "MODULE", lines, start, code);
    }
}
