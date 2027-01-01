package vb6rosetta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vb6rosetta.CrossReferenceAnalyzer.UnitSource;

/** Static evidence about runtime services referenced by the input program. */
final class RuntimeMigrationFacts {
    private static final String ID = CodeFacts.IDENTIFIER;
    private static final String QUALIFIED = CodeFacts.QUALIFIED;
    private static final Pattern STRING = Pattern.compile("\"(?:[^\"\\r\\n]|\"\")*\"");
    private static final Pattern COMMENT = pattern("'|(?:^|(?<=[:\\s]))Rem(?=\\s|$)");
    private static final Pattern DECLARE =
            pattern("^(?:Public|Private|Global|Dim|Static)\\s+(.*)$");
    private static final Pattern VARIABLE =
            pattern("^(?:WithEvents\\s+)?(" + ID + ")\\s+As\\s+(?:New\\s+)?(" + QUALIFIED + ")$");
    private static final Pattern ASSIGN =
            pattern("^(?:Set\\s+|Let\\s+)?(" + QUALIFIED + ")\\s*=\\s*(.+)$");
    private static final Pattern NEW_OBJECT =
            pattern(
                    "^(?:New\\s+("
                            + QUALIFIED
                            + ")|CreateObject\\s*\\(\\s*\"("
                            + ID
                            + "(?:\\.[\\p{L}\\p{N}_]+)*"
                            + ")\"\\s*\\))$");
    private static final Pattern CALL =
            pattern("^(?:Call\\s+)?(" + QUALIFIED + ")(?=\\s|\\(|$)(.*)$");
    private static final Pattern PROFILE =
            pattern("\\bGetPrivateProfileString[AW]?\\s*\\((.*)\\)$");
    private static final Pattern CONVERT =
            pattern("^(CStr|CInt|CLng|CSng|CDbl|CCur|CDec|CBool|CDate|CByte|Val)\\s*\\((.*)\\)$");
    private static final Pattern SQL_SECRET =
            pattern("'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\"|--[^\\r\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)");
    private static final Pattern SQL_PARAMETER = pattern("(?<!@)@" + ID + "|\\?");
    private static final String SQL_NAME = "(?:" + ID + "|\\[" + ID + "\\])";
    private static final Pattern SQL_TABLE =
            pattern(
                    "(?:^UPDATE|\\b(?:FROM|JOIN|INTO|(?:CREATE|ALTER|DROP)\\s+TABLE))\\s+("
                            + SQL_NAME
                            + "(?:\\s*\\.\\s*"
                            + SQL_NAME
                            + ")*)(?![\\p{L}\\p{N}_])");
    private static final Pattern SQL_START =
            pattern("^(SELECT|INSERT|UPDATE|DELETE|EXEC(?:UTE)?|MERGE|CREATE|ALTER|DROP|WITH)\\b");
    private static final Pattern PROVIDER =
            pattern("(?:^|;)\\s*Provider\\s*=\\s*([\\p{Alnum}_.-]+)\\s*(?:;|$)");
    private static final Pattern STATUS =
            pattern("\\b(" + ID + ")\\s*\\.\\s*Status\\s*(=|<>|>=|<=|>|<)\\s*(\\d{3})\\b");
    private static final Pattern HANDLER = pattern("^On\\s+Error\\s+GoTo\\s+(" + ID + ")$");
    private static final Pattern INLINE_IF = pattern("^If\\b.*?\\bThen\\s+");
    private static final Pattern INLINE_ELSE = pattern("\\s+Else\\s+");
    private static final Pattern INI_PATH = pattern("[\\p{L}\\p{N}_. :/\\\\-]+\\.ini");
    private static final Set<String> HTTP_METHODS =
            Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "CONNECT", "TRACE");
    private static final Set<String> RETURNS =
            Set.of("SUCCESS", "FAILURE", "FAILED", "ERROR", "OK", "CANCELLED", "");

    private RuntimeMigrationFacts() {}

    record Contract(
            int schemaVersion,
            String analysis,
            List<Configuration> configuration,
            Database database,
            List<HttpRequest> httpRequests,
            List<FixedReturn> fixedReturnCandidates) {}

    record Evidence(
            String file,
            String unit,
            String procedure,
            int startLine,
            int endLine,
            String source,
            String confidence) {}

    record Configuration(
            String reader,
            String section,
            String key,
            String path,
            String pathExpression,
            String destination,
            String declaredType,
            String conversion,
            String valueStatus,
            Evidence readerEvidence,
            Evidence evidence,
            List<ConfigUse> uses) {}

    record ConfigUse(String kind, Evidence evidence) {}

    record Database(
            String schemaStatus,
            String bindingSemantics,
            List<Connection> connections,
            List<SqlStatement> statements,
            List<Transaction> transactions) {}

    record Connection(
            String object,
            String library,
            String operation,
            String valueOrigin,
            String provider,
            String providerStatus,
            Evidence evidence) {}

    record SqlStatement(
            String id,
            String object,
            String operation,
            String connection,
            String sqlText,
            String sqlStatus,
            String commandType,
            List<String> observedTableNames,
            List<String> placeholderOrder,
            List<Binding> bindings,
            String recordset,
            List<ResultField> resultFields,
            List<String> reviewNotes,
            Evidence sqlEvidence,
            Evidence executionEvidence) {}

    record Binding(
            int appendPosition,
            String name,
            String adoType,
            String direction,
            String size,
            String valueOrigin,
            String valueType,
            List<Integer> sqlPlaceholderPositions,
            Evidence evidence,
            Evidence creationEvidence) {}

    record ResultField(
            String selector, String destination, String destinationType, Evidence evidence) {}

    record Transaction(
            String object, Evidence begin, List<TransactionEdge> edges, String closureStatus) {}

    record TransactionEdge(
            String kind,
            String statementId,
            String callee,
            String label,
            Evidence evidence,
            Evidence calleeEvidence) {}

    record HttpRequest(
            String object,
            String library,
            String method,
            String urlExpression,
            String async,
            String endpointStatus,
            Evidence open,
            Evidence send,
            List<HttpStatus> statuses,
            List<ResponseField> responseKeys) {}

    record HttpStatus(String comparison, int code, Evidence evidence) {}

    record ResponseField(
            String accessor,
            String key,
            String destination,
            String destinationType,
            String numericArgument,
            Evidence evidence) {}

    record FixedReturn(String returnType, String value, String valueStatus, Evidence evidence) {}

    static Contract analyze(List<UnitSource> units) {
        return new Analyzer(units).analyze();
    }

    private static final class Analyzer {
        final List<Scope> scopes;
        final Map<String, List<Scope>> procedures = new LinkedHashMap<>();
        final List<Connection> connections = new ArrayList<>();
        final List<Execution> executions = new ArrayList<>();
        final List<Transaction> transactions = new ArrayList<>();
        final List<HttpRequest> requests = new ArrayList<>();
        final List<FixedReturn> fixedReturns = new ArrayList<>();
        final List<Configuration> configuration = new ArrayList<>();

        Analyzer(List<UnitSource> units) {
            scopes = units.stream().flatMap(unit -> scopes(unit).stream()).toList();
            for (Scope scope : scopes) {
                if (scope.procedure != null) {
                    procedures
                            .computeIfAbsent(
                                    key(scope.procedure.name()), ignored -> new ArrayList<>())
                            .add(scope);
                }
            }
        }

        Contract analyze() {
            for (Scope scope : scopes) {
                database(scope);
                http(scope);
                fixedReturn(scope);
            }
            for (Scope scope : scopes) {
                config(scope);
                transactions(scope);
            }
            List<SqlStatement> statements =
                    executions.stream().map(e -> e.fact(resultFields(e))).toList();
            return new Contract(
                    1,
                    "static_source_patterns",
                    List.copyOf(configuration),
                    new Database(
                            "unverified",
                            "observed_append_order_provider_binding_unverified",
                            List.copyOf(connections),
                            statements,
                            List.copyOf(transactions)),
                    List.copyOf(requests),
                    List.copyOf(fixedReturns));
        }

        private Scope procedure(Scope caller, String name) {
            List<Scope> matches = procedures.getOrDefault(key(tail(name)), List.of());
            if (name.contains(".")) {
                String unit = name.substring(0, name.lastIndexOf('.')).strip();
                return unique(
                        matches.stream()
                                .filter(scope -> same(scope.unit.unitName(), unit))
                                .toList());
            }
            List<Scope> local =
                    matches.stream().filter(scope -> scope.unit == caller.unit).toList();
            return local.isEmpty()
                    ? unique(
                            matches.stream()
                                    .filter(
                                            scope ->
                                                    same(scope.unit.kind(), "MODULE")
                                                            && !same(
                                                                    scope.procedure.scope(),
                                                                    "private"))
                                    .toList())
                    : unique(local);
        }

        private void config(Scope scope) {
            for (Line line : scope.lines) {
                Assignment assign = assignment(line.text);
                String expression = assign == null ? line.text : assign.value;
                Matcher conversion = CONVERT.matcher(expression);
                String conversionName = null;
                if (conversion.matches()) {
                    conversionName = conversion.group(1);
                    expression = conversion.group(2);
                }
                Invocation call = invocation(expression);
                if (call == null) {
                    continue;
                }
                Profile profile = profile(scope, line, call);
                if (profile == null) {
                    continue;
                }
                String destination =
                        profile.buffer == null && assign != null ? assign.target : profile.buffer;
                String type = scope.type(destination);
                if (conversionName == null && type != null && !same(type, "String")) {
                    conversionName = "implicit_assignment";
                }
                String path = literal(profile.path);
                configuration.add(
                        new Configuration(
                                call.name,
                                metadata(profile.section),
                                metadata(profile.key),
                                path != null && INI_PATH.matcher(path).matches() ? path : null,
                                path == null ? origin(profile.path) : null,
                                destination,
                                type,
                                conversionName,
                                "redacted",
                                profile.reader,
                                scope.evidence(line, "observed"),
                                configUses(scope, destination, line)));
            }
        }

        private Profile profile(Scope scope, Line line, Invocation call) {
            Matcher api = PROFILE.matcher(line.text);
            if (key(call.name).matches("getprivateprofilestring[aw]?") && call.args.size() == 6) {
                if (scope.procedure != null
                        && argumentIndex(scope, call.args.get(0)) >= 0
                        && argumentIndex(scope, call.args.get(1)) >= 0
                        && argumentIndex(scope, call.args.get(5)) >= 0) {
                    return null;
                }
                return new Profile(
                        call.args.get(0),
                        call.args.get(1),
                        call.args.get(5),
                        origin(call.args.get(3)),
                        scope.evidence(line, "observed"));
            }
            Scope helper = procedure(scope, call.name);
            if (helper == null || helper == scope) {
                return null;
            }
            for (Line inner : helper.lines) {
                api.reset(inner.text);
                if (api.find()) {
                    List<String> args = split(api.group(1), ',');
                    if (args.size() == 6) {
                        String section = forward(helper, call, args.get(0));
                        String key = forward(helper, call, args.get(1));
                        String path = forward(helper, call, args.get(5));
                        if (section != null && key != null && path != null) {
                            return new Profile(
                                    section, key, path, null, helper.evidence(inner, "observed"));
                        }
                    }
                }
            }
            return null;
        }

        private List<ConfigUse> configUses(Scope scope, String destination, Line origin) {
            if (destination == null) {
                return List.of();
            }
            Pattern reference = token(destination);
            String variable = key(destination);
            boolean shared =
                    scope.globals.containsKey(variable) && !scope.locals.containsKey(variable);
            List<ConfigUse> uses = new ArrayList<>();
            for (Scope candidate : scopes) {
                if (candidate != scope
                        && (!shared
                                || candidate.unit != scope.unit
                                || candidate.locals.containsKey(variable))) {
                    continue;
                }
                for (Line line : candidate.lines) {
                    if (line == origin
                            || DECLARE.matcher(line.text).matches()
                            || !reference.matcher(CodeFacts.maskStrings(line.text)).find()) {
                        continue;
                    }
                    Assignment assign = assignment(line.text);
                    if (assign == null || !same(assign.target, destination)) {
                        String kind = "reference";
                        if (assign != null && same(tail(assign.target), "ConnectionString")) {
                            kind = "database_connection_string";
                        }
                        Invocation call = invocation(line.text);
                        if (call != null
                                && same(tail(call.name), "Open")
                                && isHttp(candidate.type(receiver(call.name)))) {
                            kind = "http_endpoint";
                        }
                        uses.add(new ConfigUse(kind, candidate.evidence(line, "inferred")));
                    }
                }
            }
            return List.copyOf(uses);
        }

        private void database(Scope scope) {
            Map<String, Value> values = new LinkedHashMap<>();
            Map<String, Command> commands = new LinkedHashMap<>();
            for (Line line : scope.lines) {
                Assignment assign = assignment(line.text);
                Invocation call = invocation(assign == null ? line.text : assign.value);
                if (assign != null) {
                    String object = receiver(assign.target);
                    String member = key(tail(assign.target));
                    if (scope.is(object, "ADODB.Connection") && member.equals("connectionstring")) {
                        connections.add(
                                connection(
                                        scope,
                                        line,
                                        object,
                                        "connection_string",
                                        assign.value,
                                        values));
                    } else if (scope.is(object, "ADODB.Connection") && member.equals("provider")) {
                        connections.add(
                                connection(scope, line, object, "provider", assign.value, values));
                    } else if (scope.is(object, "ADODB.Command")) {
                        Command command =
                                commands.computeIfAbsent(key(object), ignored -> new Command());
                        switch (member) {
                            case "commandtext" -> command.sql = sql(assign.value, line, values);
                            case "activeconnection" -> command.connection = origin(assign.value);
                            case "commandtype" -> command.type = origin(assign.value);
                            default -> {
                                // Other properties do not identify a command or its connection.
                            }
                        }
                    } else if (object == null && NEW_OBJECT.matcher(assign.value).matches()) {
                        commands.remove(key(assign.target));
                    }
                }
                if (call != null && receiver(call.name) != null) {
                    databaseCall(scope, line, assign, call, commands, values);
                }
                if (assign != null && receiver(assign.target) == null) {
                    values.put(key(assign.target), new Value(assign.value, line));
                }
            }
        }

        private void databaseCall(
                Scope scope,
                Line line,
                Assignment assign,
                Invocation call,
                Map<String, Command> commands,
                Map<String, Value> values) {
            String object = receiver(call.name);
            String member = key(tail(call.name));
            boolean connection = scope.is(object, "ADODB.Connection");
            boolean command = scope.is(object, "ADODB.Command");
            boolean recordset = scope.is(object, "ADODB.Recordset");
            if (connection && member.equals("open")) {
                connections.add(connection(scope, line, object, "open", arg(call, 0), values));
            } else if (command && member.equals("execute")) {
                Command current = commands.get(key(object));
                execute(
                        scope,
                        line,
                        object,
                        "execute",
                        current == null ? null : current.connection,
                        assign == null ? null : assign.target,
                        current == null ? null : current.sql,
                        current);
            } else if (connection && member.equals("execute")) {
                execute(
                        scope,
                        line,
                        object,
                        "execute",
                        object,
                        assign == null ? null : assign.target,
                        sql(arg(call, 0), line, values),
                        null);
            } else if (recordset && member.equals("open")) {
                String source = arg(call, 0);
                Command current = commands.get(key(source));
                execute(
                        scope,
                        line,
                        object,
                        "recordset_open",
                        current == null ? origin(arg(call, 1)) : current.connection,
                        object,
                        current == null ? sql(source, line, values) : current.sql,
                        current);
            } else if (member.equals("append")) {
                String commandObject = receiver(object);
                if (scope.is(commandObject, "ADODB.Command") && same(tail(object), "Parameters")) {
                    Command current =
                            commands.computeIfAbsent(key(commandObject), ignored -> new Command());
                    String argument = arg(call, 0);
                    Value definition = values.get(key(argument));
                    Invocation creation =
                            invocation(definition == null ? argument : definition.expression);
                    boolean fromCommand =
                            creation != null
                                    && same(tail(creation.name), "CreateParameter")
                                    && scope.is(receiver(creation.name), "ADODB.Command");
                    current.bindings.add(
                            new ParameterSite(
                                    fromCommand ? creation.args : List.of(),
                                    line,
                                    fromCommand && definition != null ? definition.line : null));
                }
            }
        }

        private void execute(
                Scope scope,
                Line line,
                String object,
                String operation,
                String connection,
                String recordset,
                SqlSource sql,
                Command command) {
            executions.add(
                    new Execution(
                            "sql-" + (executions.size() + 1),
                            scope,
                            line,
                            object,
                            operation,
                            connection,
                            recordset,
                            sql,
                            command == null ? null : command.type,
                            command == null ? List.of() : List.copyOf(command.bindings)));
        }

        private List<ResultField> resultFields(Execution execution) {
            if (execution.recordset == null || !execution.recordset.matches(ID)) {
                return List.of();
            }
            List<ResultField> fields = new ArrayList<>();
            Scope scope = execution.scope;
            boolean returned =
                    scope.procedure != null && same(execution.recordset, scope.procedure.name());
            for (int i = scope.lines.indexOf(execution.line) + 1; i < scope.lines.size(); i++) {
                Line line = scope.lines.get(i);
                if (replaces(line, execution.recordset)) {
                    break;
                }
                Assignment assign = assignment(line.text);
                returned |=
                        scope.procedure != null
                                && assign != null
                                && same(assign.target, scope.procedure.name())
                                && same(assign.value, execution.recordset);
                readFields(scope, line, execution.recordset, fields, "observed");
            }
            if (returned) {
                for (Scope caller : scopes) {
                    callerFields(scope, caller, fields);
                }
            }
            return List.copyOf(fields);
        }

        private void callerFields(Scope callee, Scope caller, List<ResultField> fields) {
            String recordset = null;
            for (Line line : caller.lines) {
                if (recordset != null && replaces(line, recordset)) {
                    recordset = null;
                }
                Assignment assign = assignment(line.text);
                Invocation call = assign == null ? null : invocation(assign.value);
                if (call != null
                        && assign.target.matches(ID)
                        && procedure(caller, call.name) == callee) {
                    recordset = assign.target;
                }
                if (recordset != null) {
                    readFields(caller, line, recordset, fields, "inferred");
                }
            }
        }

        private void transactions(Scope scope) {
            Map<String, Deque<TransactionBuilder>> active = new LinkedHashMap<>();
            String handler = null;
            String label = null;
            for (Line line : scope.lines) {
                if (line.label) {
                    label = line.text;
                    continue;
                }
                Matcher error = HANDLER.matcher(line.text);
                if (error.matches()) {
                    handler = error.group(1);
                } else if (same(line.text, "On Error GoTo 0")
                        || same(line.text, "On Error Resume Next")) {
                    handler = null;
                }
                Assignment assign = assignment(line.text);
                Invocation call = invocation(assign == null ? line.text : assign.value);
                if (call != null && scope.is(receiver(call.name), "ADODB.Connection")) {
                    String object = receiver(call.name);
                    Deque<TransactionBuilder> stack =
                            active.computeIfAbsent(key(object), ignored -> new ArrayDeque<>());
                    switch (key(tail(call.name))) {
                        case "begintrans" ->
                                stack.push(
                                        new TransactionBuilder(
                                                object, scope.evidence(line, "observed"), handler));
                        case "committrans", "rollbacktrans" ->
                                finishTransaction(scope, line, call, label, stack);
                        default -> {
                            // Executions are linked by their connection below.
                        }
                    }
                }
                for (Deque<TransactionBuilder> stack : active.values()) {
                    if (!stack.isEmpty() && !stack.peek().committed) {
                        transactionWork(scope, line, call, label, stack.peek());
                    }
                }
            }
            active.values()
                    .forEach(stack -> stack.forEach(builder -> transactions.add(builder.fact())));
        }

        private void finishTransaction(
                Scope scope,
                Line line,
                Invocation call,
                String label,
                Deque<TransactionBuilder> stack) {
            boolean commit = same(tail(call.name), "CommitTrans");
            String kind = commit ? "commit" : "rollback";
            if (stack.isEmpty()) {
                transactions.add(
                        new Transaction(
                                receiver(call.name),
                                null,
                                List.of(
                                        new TransactionEdge(
                                                kind,
                                                null,
                                                null,
                                                label,
                                                scope.evidence(line, "unresolved"),
                                                null)),
                                "begin_unresolved"));
                return;
            }
            TransactionBuilder builder = stack.peek();
            builder.edges.add(
                    new TransactionEdge(
                            kind, null, null, label, scope.evidence(line, "observed"), null));
            if (commit && builder.handler != null && !same(label, builder.handler)) {
                builder.committed = true;
            } else {
                transactions.add(stack.pop().fact());
            }
        }

        private void transactionWork(
                Scope scope,
                Line line,
                Invocation call,
                String label,
                TransactionBuilder transaction) {
            for (Execution execution : executions) {
                if (execution.scope == scope
                        && execution.line == line
                        && same(execution.connection, transaction.object)) {
                    transaction.edges.add(
                            new TransactionEdge(
                                    "statement",
                                    execution.id,
                                    null,
                                    label,
                                    scope.evidence(line, "inferred"),
                                    null));
                }
            }
            Scope callee = call == null ? null : procedure(scope, call.name);
            if (callee != null) {
                List<CodeIr.Parameter> params = callee.procedure.params();
                for (int i = 0; i < params.size(); i++) {
                    CodeIr.Parameter parameter = params.get(i);
                    if (same(parameter.type(), "ADODB.Connection")
                            && same(arg(call, i), transaction.object)) {
                        transaction.edges.add(
                                new TransactionEdge(
                                        "call_with_connection",
                                        null,
                                        callee.unit.unitName() + "." + callee.procedure.name(),
                                        label,
                                        scope.evidence(line, "inferred"),
                                        callee.signature()));
                        for (Execution execution : executions) {
                            if (execution.scope == callee
                                    && same(execution.connection, parameter.name())) {
                                transaction.edges.add(
                                        new TransactionEdge(
                                                "callee_statement",
                                                execution.id,
                                                callee.unit.unitName()
                                                        + "."
                                                        + callee.procedure.name(),
                                                label,
                                                scope.evidence(line, "inferred"),
                                                callee.evidence(execution.line, "observed")));
                            }
                        }
                    }
                }
            }
        }

        private void http(Scope scope) {
            Map<String, Request> current = new LinkedHashMap<>();
            Map<String, Value> values = new LinkedHashMap<>();
            for (Line line : scope.lines) {
                Invocation call = invocation(line.text);
                if (call != null && isHttp(scope.type(receiver(call.name)))) {
                    String object = receiver(call.name);
                    if (same(tail(call.name), "Open")) {
                        Request previous =
                                current.put(key(object), new Request(scope, line, call, values));
                        if (previous != null) {
                            requests.add(previous.fact());
                        }
                    } else if (same(tail(call.name), "Send") && current.containsKey(key(object))) {
                        current.get(key(object)).send = scope.evidence(line, "observed");
                    }
                }
                Matcher status = STATUS.matcher(CodeFacts.maskStrings(line.text));
                while (status.find()) {
                    Request request = current.get(key(status.group(1)));
                    if (request != null) {
                        request.statuses.add(
                                new HttpStatus(
                                        status.group(2),
                                        Integer.parseInt(status.group(3)),
                                        scope.evidence(line, "observed")));
                    }
                }
                Assignment assign = assignment(line.text);
                if (assign != null) {
                    responseKey(scope, line, assign, values, current);
                    values.put(key(assign.target), new Value(assign.value, line));
                }
            }
            current.values().forEach(request -> requests.add(request.fact()));
        }

        private void responseKey(
                Scope scope,
                Line line,
                Assignment assign,
                Map<String, Value> values,
                Map<String, Request> current) {
            Matcher conversion = CONVERT.matcher(assign.value);
            Invocation accessor =
                    invocation(conversion.matches() ? conversion.group(2) : assign.value);
            if (accessor == null || accessor.args.size() < 2) {
                return;
            }
            String field = metadata(arg(accessor, 0));
            String response = resolved(arg(accessor, 1), values);
            if (field != null && same(tail(response), "responseText")) {
                Request request = current.get(key(receiver(response)));
                if (request != null) {
                    request.fields.add(
                            new ResponseField(
                                    accessor.name,
                                    field,
                                    assign.target,
                                    scope.type(assign.target),
                                    bool(arg(accessor, 2)),
                                    scope.evidence(line, "inferred")));
                }
            }
        }

        private void fixedReturn(Scope scope) {
            if (scope.procedure == null || !same(scope.procedure.kind(), "Function")) {
                return;
            }
            List<Line> body =
                    scope.lines.stream()
                            .filter(
                                    line ->
                                            !line.label
                                                    && !key(line.text).startsWith("attribute ")
                                                    && !DECLARE.matcher(line.text).matches())
                            .toList();
            if (body.isEmpty() || body.size() > 2 || body.stream().anyMatch(Line::conditional)) {
                return;
            }
            Assignment result = assignment(body.getLast().text);
            if (result == null || !same(result.target, scope.procedure.name())) {
                return;
            }
            if (body.size() == 2) {
                Assignment initial = assignment(body.getFirst().text);
                if (initial == null
                        || !initial.target.matches(ID)
                        || !same(initial.target, result.value)) {
                    return;
                }
                result = initial;
            }
            String literal = literal(result.value);
            String value =
                    literal == null
                            ? bool(result.value)
                            : RETURNS.contains(literal) ? literal : null;
            if (literal != null || value != null || result.value.matches("[+-]?\\d+(?:\\.\\d+)?")) {
                fixedReturns.add(
                        new FixedReturn(
                                scope.procedure.returnType(),
                                value,
                                value == null ? "redacted" : "observed",
                                scope.evidence(
                                        body.getFirst().start, body.getLast().end, "inferred")));
            }
        }
    }

    private record Line(String text, int start, int end, boolean label, boolean conditional) {}

    private record Assignment(String target, String value) {}

    private record Invocation(String name, List<String> args) {}

    private record Profile(
            String section, String key, String path, String buffer, Evidence reader) {}

    private record Value(String expression, Line line) {}

    private record SqlSource(String text, String status, Line line) {}

    private record ParameterSite(List<String> args, Line line, Line creation) {}

    private static final class Command {
        final List<ParameterSite> bindings = new ArrayList<>();
        SqlSource sql;
        String connection;
        String type;
    }

    private record Execution(
            String id,
            Scope scope,
            Line line,
            String object,
            String operation,
            String connection,
            String recordset,
            SqlSource sql,
            String type,
            List<ParameterSite> parameterSites) {
        SqlStatement fact(List<ResultField> fields) {
            String text = sql == null ? null : sql.text;
            List<String> placeholders =
                    text == null
                            ? List.of()
                            : SQL_PARAMETER
                                    .matcher(text)
                                    .results()
                                    .map(match -> match.group())
                                    .toList();
            List<Binding> bindings = new ArrayList<>();
            List<String> review = new ArrayList<>();
            for (ParameterSite site : parameterSites) {
                List<String> args = site.args;
                String name = metadata(at(args, 0));
                String value = at(args, 4);
                List<Integer> positions = new ArrayList<>();
                for (int i = 0; i < placeholders.size(); i++) {
                    if (name != null
                            && same(
                                    name.replaceFirst("^@", ""),
                                    placeholders.get(i).replaceFirst("^@", ""))) {
                        positions.add(i + 1);
                    }
                }
                int position = bindings.size() + 1;
                String valueOrigin = origin(value);
                bindings.add(
                        new Binding(
                                position,
                                name,
                                origin(at(args, 1)),
                                origin(at(args, 2)),
                                size(at(args, 3)),
                                valueOrigin,
                                scope.type(value),
                                List.copyOf(positions),
                                scope.evidence(
                                        site.line, args.isEmpty() ? "unresolved" : "observed"),
                                site.creation == null
                                        ? null
                                        : scope.evidence(site.creation, "observed")));
                if (name != null
                        && name.startsWith("@")
                        && value != null
                        && value.matches(ID)
                        && !same(name.substring(1), value)) {
                    review.add("parameter_name_differs_from_value_origin:" + name);
                }
                if (positions.stream().anyMatch(index -> index != position)) {
                    review.add("placeholder_order_differs_from_append_order:" + name);
                }
            }
            String status = sql == null ? "unresolved" : sql.status;
            return new SqlStatement(
                    id,
                    object,
                    operation,
                    connection,
                    text,
                    status,
                    type,
                    text == null
                            ? List.of()
                            : SQL_TABLE
                                    .matcher(text)
                                    .results()
                                    .map(match -> match.group(1))
                                    .distinct()
                                    .toList(),
                    placeholders,
                    List.copyOf(bindings),
                    recordset,
                    fields,
                    List.copyOf(review),
                    sql == null
                            ? null
                            : scope.evidence(sql.line, text == null ? "unresolved" : "observed"),
                    scope.evidence(line, "observed"));
        }
    }

    private static final class TransactionBuilder {
        final String object;
        final Evidence begin;
        final String handler;
        final List<TransactionEdge> edges = new ArrayList<>();
        boolean committed;

        TransactionBuilder(String object, Evidence begin, String handler) {
            this.object = object;
            this.begin = begin;
            this.handler = handler;
        }

        Transaction fact() {
            boolean hasBoundary =
                    edges.stream()
                            .anyMatch(edge -> Set.of("commit", "rollback").contains(edge.kind));
            return new Transaction(
                    object, begin, List.copyOf(edges), hasBoundary ? "observed" : "end_unresolved");
        }
    }

    private static final class Request {
        final String object;
        final String library;
        final String method;
        final String url;
        final String async;
        final Evidence open;
        final List<HttpStatus> statuses = new ArrayList<>();
        final List<ResponseField> fields = new ArrayList<>();
        Evidence send;

        Request(Scope scope, Line line, Invocation call, Map<String, Value> values) {
            object = receiver(call.name);
            library = scope.type(object);
            String verb = literal(resolved(arg(call, 0), values));
            verb = verb == null ? "" : verb.toUpperCase(Locale.ROOT);
            method = HTTP_METHODS.contains(verb) ? verb : null;
            String endpoint = arg(call, 1);
            String resolvedEndpoint = resolved(endpoint, values);
            url = endpoint == null ? null : origin(resolvedEndpoint);
            async = bool(arg(call, 2));
            open = scope.evidence(line, "observed");
        }

        HttpRequest fact() {
            return new HttpRequest(
                    object,
                    library,
                    method,
                    url,
                    async,
                    "unverified",
                    open,
                    send,
                    List.copyOf(statuses),
                    List.copyOf(fields));
        }
    }

    private record Scope(
            UnitSource unit,
            CodeIr.Procedure procedure,
            List<Line> lines,
            Map<String, String> globals,
            Map<String, String> locals) {
        String type(String name) {
            return name == null ? null : locals.getOrDefault(key(name), globals.get(key(name)));
        }

        boolean is(String name, String type) {
            return same(type(name), type);
        }

        Evidence evidence(Line line, String confidence) {
            return evidence(line.start, line.end, confidence);
        }

        Evidence evidence(int start, int end, String confidence) {
            return new Evidence(
                    unit.sourceFile(),
                    unit.unitName(),
                    procedure == null ? null : procedure.name(),
                    start,
                    end,
                    "source_pattern",
                    confidence);
        }

        Evidence signature() {
            return new Evidence(
                    unit.sourceFile(),
                    unit.unitName(),
                    procedure.name(),
                    procedure.lineStart(),
                    procedure.lineStart(),
                    procedure.source(),
                    "observed");
        }
    }

    private static List<Scope> scopes(UnitSource unit) {
        List<Line> statements = statements(unit);
        List<CodeIr.Procedure> procedures = unit.code().procedures();
        Map<String, String> globals = new LinkedHashMap<>();
        List<Line> moduleLines =
                statements.stream()
                        .filter(
                                line ->
                                        procedures.stream()
                                                .noneMatch(
                                                        p ->
                                                                line.start >= p.lineStart()
                                                                        && line.start
                                                                                <= p.lineEnd()))
                        .toList();
        if (procedures.isEmpty()
                && unit.code().parseMode().equals("strict")
                && !unit.code().diagnostics().isEmpty()) {
            return List.of();
        }
        moduleLines.forEach(line -> declare(line, globals));
        List<Scope> scopes = new ArrayList<>();
        scopes.add(new Scope(unit, null, moduleLines, globals, Map.of()));
        for (CodeIr.Procedure procedure : procedures) {
            List<Line> body =
                    statements.stream()
                            .filter(
                                    line ->
                                            line.start > procedure.lineStart()
                                                    && line.start < procedure.lineEnd())
                            .toList();
            Map<String, String> types = new LinkedHashMap<>();
            procedure.params().forEach(param -> types.put(key(param.name()), param.type()));
            types.put(key(procedure.name()), procedure.returnType());
            body.forEach(line -> declare(line, types));
            scopes.add(new Scope(unit, procedure, body, globals, types));
        }
        return List.copyOf(scopes);
    }

    private static void declare(Line line, Map<String, String> types) {
        Matcher declaration = DECLARE.matcher(line.text);
        if (declaration.matches()) {
            for (String part : split(declaration.group(1), ',')) {
                Matcher variable = VARIABLE.matcher(part);
                if (variable.matches()) {
                    types.put(key(variable.group(1)), compact(variable.group(2)));
                } else if (part.matches(ID)) {
                    types.put(key(part), null);
                }
            }
        }
        Assignment assignment = assignment(line.text);
        if (assignment != null) {
            Matcher factory = NEW_OBJECT.matcher(assignment.value);
            String declared = types.get(key(assignment.target));
            if (factory.matches()
                    && (declared == null
                            || same(declared, "Object")
                            || same(declared, "Variant"))) {
                types.put(
                        key(assignment.target),
                        factory.group(1) == null ? factory.group(2) : factory.group(1));
            }
        }
    }

    private static List<Line> statements(UnitSource unit) {
        List<Line> result = new ArrayList<>();
        StringBuilder logical = new StringBuilder();
        Deque<String> with = new ArrayDeque<>();
        int start = unit.firstLine();
        for (int i = 0; i < unit.codeLines().size(); i++) {
            String text = unit.codeLines().get(i);
            Matcher comment = COMMENT.matcher(CodeFacts.maskStrings(text));
            String physical = (comment.find() ? text.substring(0, comment.start()) : text).strip();
            int line = unit.firstLine() + i;
            if (logical.isEmpty()) {
                start = line;
            }
            if (physical.endsWith(" _")) {
                logical.append(physical, 0, physical.length() - 1);
            } else {
                logical.append(physical);
                addStatements(result, logical.toString(), start, line, with);
                logical.setLength(0);
            }
        }
        if (!logical.isEmpty()) {
            addStatements(
                    result,
                    logical.toString(),
                    start,
                    unit.firstLine() + unit.codeLines().size() - 1,
                    with);
        }
        return List.copyOf(result);
    }

    private static void addStatements(
            List<Line> result, String logical, int start, int end, Deque<String> with) {
        List<String> pieces = split(logical, ':');
        for (int i = 0; i < pieces.size(); i++) {
            String piece = pieces.get(i);
            if (piece.isEmpty()) {
                continue;
            }
            boolean label = i == 0 && pieces.size() > 1 && piece.matches(ID);
            Matcher inline = INLINE_IF.matcher(CodeFacts.maskStrings(piece));
            if (inline.find()) {
                result.add(
                        new Line(
                                piece.substring(0, inline.end()).strip(), start, end, false, true));
                String body = piece.substring(inline.end());
                Matcher otherwise = INLINE_ELSE.matcher(CodeFacts.maskStrings(body));
                if (otherwise.find()) {
                    result.add(
                            normalize(
                                    body.substring(0, otherwise.start()),
                                    start,
                                    end,
                                    false,
                                    true,
                                    with));
                    body = body.substring(otherwise.end());
                }
                result.add(normalize(body, start, end, false, true, with));
            } else {
                result.add(normalize(piece, start, end, label, false, with));
            }
        }
    }

    private static Line normalize(
            String piece,
            int start,
            int end,
            boolean label,
            boolean conditional,
            Deque<String> with) {
        String text = piece.strip();
        String lower = key(text);
        if (lower.startsWith("with ")) {
            String receiver = text.substring(5).strip();
            if (receiver.startsWith(".") && !with.isEmpty()) {
                receiver = with.peek() + receiver;
            }
            with.push(receiver);
        } else if (lower.equals("end with") && !with.isEmpty()) {
            with.pop();
        } else if (!with.isEmpty()) {
            Matcher implicit =
                    pattern("^((?:Set\\s+|Let\\s+|Call\\s+)?)\\.(?=" + ID + ")").matcher(text);
            if (implicit.find() && with.peek().matches(QUALIFIED)) {
                text = implicit.group(1) + with.peek() + "." + text.substring(implicit.end());
            }
        }
        return new Line(text, start, end, label, conditional);
    }

    private static Assignment assignment(String text) {
        Matcher matcher = ASSIGN.matcher(text);
        return matcher.matches()
                ? new Assignment(compact(matcher.group(1)), matcher.group(2))
                : null;
    }

    private static Invocation invocation(String expression) {
        if (expression == null) {
            return null;
        }
        Matcher matcher = CALL.matcher(expression.strip());
        if (!matcher.matches()) {
            return null;
        }
        String args = matcher.group(2).strip();
        if (args.startsWith("(") && args.endsWith(")")) {
            args = args.substring(1, args.length() - 1);
        }
        return new Invocation(
                compact(matcher.group(1)), args.isBlank() ? List.of() : split(args, ','));
    }

    private static List<String> split(String text, char delimiter) {
        String masked = CodeFacts.maskStrings(text);
        List<String> pieces = new ArrayList<>();
        int offset = 0;
        int depth = 0;
        for (int i = 0; i < masked.length(); i++) {
            char current = masked.charAt(i);
            if (current == '(') {
                depth++;
            } else if (current == ')') {
                depth--;
            } else if (depth == 0
                    && current == delimiter
                    && (delimiter != ':'
                            || i + 1 == masked.length()
                            || masked.charAt(i + 1) != '=')) {
                pieces.add(text.substring(offset, i).strip());
                offset = i + 1;
            }
        }
        pieces.add(text.substring(offset).strip());
        return List.copyOf(pieces);
    }

    private static int argumentIndex(Scope helper, String expression) {
        String name = expression.replaceFirst("(?i)^ByVal\\s+", "");
        List<CodeIr.Parameter> params = helper.procedure.params();
        for (int i = 0; i < params.size(); i++) {
            if (same(params.get(i).name(), name)) {
                return i;
            }
        }
        return -1;
    }

    private static String forward(Scope helper, Invocation call, String expression) {
        int index = argumentIndex(helper, expression);
        return index < 0 ? (literal(expression) == null ? null : expression) : arg(call, index);
    }

    private static boolean replaces(Line line, String recordset) {
        Assignment assignment = assignment(line.text);
        Invocation call = invocation(line.text);
        return (assignment != null && same(assignment.target, recordset))
                || (call != null
                        && same(receiver(call.name), recordset)
                        && (same(tail(call.name), "Open") || same(tail(call.name), "Close")));
    }

    private static void readFields(
            Scope scope, Line line, String recordset, List<ResultField> fields, String confidence) {
        Pattern read =
                pattern(
                        "(?<![\\p{L}\\p{N}_.])"
                                + Pattern.quote(recordset)
                                + "\\s*(?:(?:\\.\\s*Fields\\s*(?:\\.\\s*Item\\s*)?)?\\(\\s*("
                                + STRING.pattern()
                                + "|\\d+)\\s*\\)|!\\s*("
                                + ID
                                + "))");
        String masked = CodeFacts.maskStrings(line.text);
        Matcher match = read.matcher(line.text);
        while (match.find()) {
            if (Character.isWhitespace(masked.charAt(match.start()))) {
                continue;
            }
            String selector = match.group(1);
            if (selector == null) {
                selector = match.group(2);
            } else if (literal(selector) != null) {
                selector = metadata(selector);
            }
            if (selector != null) {
                Assignment assign = assignment(line.text);
                String target = assign == null ? null : assign.target;
                fields.add(
                        new ResultField(
                                selector,
                                target,
                                scope.type(target),
                                scope.evidence(line, confidence)));
            }
        }
    }

    private static Connection connection(
            Scope scope,
            Line line,
            String object,
            String operation,
            String expression,
            Map<String, Value> values) {
        String value = literal(resolved(expression, values));
        String provider = null;
        if (value != null) {
            Matcher matcher = PROVIDER.matcher(value);
            if (operation.equals("provider") && value.matches("[\\p{Alnum}_.-]+")) {
                provider = value;
            } else if (matcher.find()) {
                provider = matcher.group(1);
            }
        }
        return new Connection(
                object,
                scope.type(object),
                operation,
                origin(expression),
                provider,
                provider == null ? "unresolved" : "observed",
                scope.evidence(line, "observed"));
    }

    private static SqlSource sql(String expression, Line line, Map<String, Value> values) {
        if (expression == null) {
            return null;
        }
        Value stored = values.get(key(expression));
        String effective = stored == null ? expression : stored.expression;
        Line sourceLine = stored == null ? line : stored.line;
        List<String> segments = split(effective, '&');
        StringBuilder text = new StringBuilder();
        boolean dynamic = false;
        for (String segment : segments) {
            String value = literal(segment);
            if (value == null) {
                text.append("<expression>");
                dynamic = true;
            } else {
                text.append(value);
            }
        }
        String candidate = text.toString().strip();
        if (!SQL_START.matcher(candidate).find()) {
            return new SqlSource(null, "unresolved", sourceLine);
        }
        String redacted = SQL_SECRET.matcher(candidate).replaceAll("<redacted>");
        return new SqlSource(
                redacted,
                dynamic
                        ? "dynamic_template"
                        : candidate.equals(redacted) ? "observed" : "literals_redacted",
                sourceLine);
    }

    private static String resolved(String expression, Map<String, Value> values) {
        Value value = values.get(key(expression));
        return value == null ? expression : value.expression;
    }

    private static String origin(String expression) {
        if (expression == null) {
            return null;
        }
        String redacted = STRING.matcher(expression).replaceAll("<redacted>");
        if (redacted.matches("[+-]?\\d+(?:\\.\\d+)?")) {
            return "<numeric_literal>";
        }
        return redacted;
    }

    private static String metadata(String expression) {
        String value = literal(expression);
        return value != null && value.matches("[@\\p{L}\\p{N}_. -]{1,200}") ? value : null;
    }

    private static String literal(String expression) {
        return expression != null && STRING.matcher(expression).matches()
                ? expression.substring(1, expression.length() - 1).replace("\"\"", "\"")
                : null;
    }

    private static String size(String expression) {
        return expression != null && expression.matches("\\d+") ? expression : origin(expression);
    }

    private static String bool(String expression) {
        return same(expression, "True") || same(expression, "False") ? key(expression) : null;
    }

    private static boolean isHttp(String type) {
        return key(type)
                .matches(
                        "(?:(?:msxml2?|microsoft)\\.(?:server)?xmlhttp[\\w.]*|winhttp\\.winhttprequest[\\w.]*)");
    }

    private static String arg(Invocation call, int index) {
        return at(call.args, index);
    }

    private static String at(List<String> list, int index) {
        return index < list.size() && !list.get(index).isBlank() ? list.get(index) : null;
    }

    private static <T> T unique(List<T> values) {
        return values.size() == 1 ? values.getFirst() : null;
    }

    private static String receiver(String member) {
        int dot = member == null ? -1 : member.lastIndexOf('.');
        return dot < 0 ? null : compact(member.substring(0, dot));
    }

    private static String tail(String member) {
        return member == null ? null : member.substring(member.lastIndexOf('.') + 1).strip();
    }

    private static String compact(String name) {
        return name.replaceAll("\\s*\\.\\s*", ".");
    }

    private static String key(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && a.equalsIgnoreCase(b);
    }

    private static Pattern token(String name) {
        return pattern("(?<![\\p{L}\\p{N}_.])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}_])");
    }

    private static Pattern pattern(String regex) {
        return CodeFacts.pattern(regex);
    }
}
