package vb6rosetta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CodeFacts {
    static final String IDENTIFIER = "[\\p{L}_][\\p{L}\\p{N}_]*";
    static final String QUALIFIED = IDENTIFIER + "(?:\\s*\\.\\s*" + IDENTIFIER + ")*";
    private static final String MEMBER = "\\.?\\s*" + QUALIFIED;
    private static final String RECEIVER = QUALIFIED + "(?:\\([^)]*\\))?";
    private static final String COM_TYPE =
            "(?:ADODB|DAO|RDO|MSXML2?|WinHttp|Scripting)\\." + IDENTIFIER;
    private static final Pattern EXTERNAL = pattern("\\b" + COM_TYPE + "\\b");
    private static final Pattern BINDING =
            pattern(
                    "\\b("
                            + IDENTIFIER
                            + ")(?:\\s+As\\s+(?:New\\s+)?|\\s*=\\s*New\\s+)("
                            + QUALIFIED
                            + ")");
    private static final Pattern DYNAMIC =
            pattern(
                    "^(?:Let\\s+|Set\\s+)?(?:(?<receiver>"
                            + RECEIVER
                            + ")?\\s*\\.)"
                            + "(?<member>TextMatrix|ColWidth|ColAlignment|Rows|Cols|FixedRows|FixedCols|Visible|"
                            + "Enabled|Caption|Text|Top|Left|Width|Height|Tab|Move|AddItem|RemoveItem|Clear)\\b"
                            + "(?<operation>.*)");
    private static final Pattern SHOW =
            pattern(
                    "^(?:Call\\s+)?(?:(?<receiver>"
                            + RECEIVER
                            + ")?\\s*\\.)"
                            + "(?<action>Show|Hide)\\b\\s*(?:\\(\\s*)?(?<mode>(?:vbModal|vbModeless|[01])\\b)?");
    private static final Pattern LOAD =
            pattern("^(?<action>Load|Unload)\\s+(?<receiver>" + RECEIVER + ")$");
    private static final Pattern CALL = pattern("^(?:Call\\s+)?(" + MEMBER + ")\\b");
    private static final Pattern EXPRESSION_REFERENCE =
            pattern("(?<![\\p{L}\\p{N}_.])(" + MEMBER + ")(?![\\p{L}\\p{N}_])");
    private static final Pattern NON_VALUE_PREFIX = pattern("\\b(?:AddressOf|New)\\s*$");
    private static final Pattern FILE =
            pattern(
                    "^(Open\\b.*?\\bFor\\s+(Append|Binary|Input|Output|Random)\\b"
                            + "|Close\\b|Line\\s+Input\\b|Input\\b|Print\\b|Write\\b|Get\\b|Put\\b"
                            + "|ChDir\\b|ChDrive\\b|FileCopy\\b|Kill\\b|MkDir\\b|RmDir\\b|Reset\\b|Seek\\b"
                            + "|SetAttr\\b|SavePicture\\b|Lock\\b|Unlock\\b|Name\\b.*?\\bAs\\b)");
    private static final Pattern ERROR =
            pattern(
                    "^(On\\s+(?:Local\\s+)?Error\\s+(?:GoTo|Resume\\s+Next)|"
                            + "GoTo|GoSub|Resume)\\b");
    private static final Pattern DECLARATION =
            pattern(
                    "^(?:(Public|Private|Friend|Global|Dim|Static)\\s+)?(?:(Const)\\s+)?"
                            + "(?:WithEvents\\s+)?("
                            + IDENTIFIER
                            + ")\\b(?:\\s+As\\s+(?:New\\s+)?("
                            + QUALIFIED
                            + "))?");
    private static final Pattern API =
            pattern(
                    "^(?:(Public|Private|Friend|Global)\\s+)?Declare\\s+(?:PtrSafe\\s+)?(Function|Sub)\\s+("
                            + IDENTIFIER
                            + ")\\b");
    private static final Pattern EVENT_DECLARATION =
            pattern("^(?:(Public|Private|Friend)\\s+)?Event\\s+(" + IDENTIFIER + ")\\b\\s*(.*)$");
    private static final Pattern EVENT_RAISE =
            pattern("^RaiseEvent\\s+(" + IDENTIFIER + ")\\b\\s*(.*)$");
    private static final Pattern SQL_START =
            pattern("^\\s*(?:SELECT|INSERT|UPDATE|DELETE|EXEC(?:UTE)?|CREATE|ALTER|DROP|WITH)\\b");
    private static final Pattern CLEAR_SQL =
            pattern(
                    "^(?:SELECT\\b.+\\bFROM\\b|INSERT\\s+INTO\\b|"
                            + "UPDATE\\s+\\S+\\s+SET\\b|DELETE\\s+FROM\\b|EXEC(?:UTE)?\\s+\\S+)");
    private static final Pattern FILE_MODE =
            pattern("\\bFor\\s+(?:Append|Binary|Input|Output|Random)\\b");
    private static final Pattern NAME_AS = pattern("^Name\\b.*?\\bAs\\b");
    private static final Pattern STRING = Pattern.compile("\"(?:[^\"\\r\\n]|\"\")*\"");
    private static final Pattern OBJECT_FACTORY =
            pattern("\\b(?:CreateObject|GetObject)\\s*\\(\\s*\"(" + COM_TYPE + ")\"");
    private static final Pattern VARIANT = pattern("\\bVariant\\b");
    private static final Pattern ONE_BASED = pattern("\\b(?:Option\\s+Base\\s+1|1\\s+To)\\b");
    private static final Pattern FORM_NAME = pattern("(?:frm|form)[\\p{L}\\p{N}_]+");
    private static final Pattern FORM_MEMBER =
            pattern(
                    "(?:(?<![\\p{L}\\p{N}_.])(?<base>"
                            + IDENTIFIER
                            + ")(?:\\([^)]*\\))?(?<chain>\\.\\s*"
                            + IDENTIFIER
                            + "(?:\\s*\\.\\s*"
                            + IDENTIFIER
                            + ")*)|(?<![\\p{L}\\p{N}_.])\\.(?<withmember>"
                            + IDENTIFIER
                            + "))");
    private static final Pattern ASSIGNMENT_PREFIX = pattern("^(?:Let|Set)\\s+");
    private static final Pattern ASSIGNABLE =
            pattern("^(?:(?:Let|Set)\\s+)?" + MEMBER + "(?:\\s*\\([^)]*\\))*$");
    private static final Set<String> FORM_LIFECYCLE = Set.of("show", "hide", "load", "unload");
    private static final int MAX_DETAIL_LENGTH = 120;
    private static final Set<String> FORM_EVENTS =
            Set.of(
                    "activate",
                    "click",
                    "dblclick",
                    "deactivate",
                    "dragdrop",
                    "dragover",
                    "initialize",
                    "keydown",
                    "keypress",
                    "keyup",
                    "load",
                    "mousedown",
                    "mousemove",
                    "mouseup",
                    "olecompletedrag",
                    "oledragdrop",
                    "oledragover",
                    "olegivefeedback",
                    "olestartdrag",
                    "olesetdata",
                    "paint",
                    "queryunload",
                    "resize",
                    "terminate",
                    "unload");
    private static final Set<String> USERCONTROL_EVENTS =
            Set.of(
                    "initialize",
                    "initproperties",
                    "readproperties",
                    "writeproperties",
                    "resize",
                    "show",
                    "hide",
                    "terminate",
                    "paint",
                    "enterfocus",
                    "exitfocus",
                    "click",
                    "dblclick",
                    "keydown",
                    "keypress",
                    "keyup",
                    "mousedown",
                    "mousemove",
                    "mouseup",
                    "gotfocus",
                    "lostfocus",
                    "ambientchanged",
                    "accesskeypress");
    private static final Set<String> REGISTRY =
            Set.of("getsetting", "getallsettings", "savesetting", "deletesetting");
    private static final Set<String> GRID_MEMBERS =
            Set.of(
                    "textmatrix",
                    "colwidth",
                    "colalignment",
                    "rows",
                    "cols",
                    "fixedrows",
                    "fixedcols");
    private static final Set<String> NON_CALLS =
            Set.of(
                    "and",
                    "attribute",
                    "case",
                    "dim",
                    "do",
                    "else",
                    "elseif",
                    "end",
                    "exit",
                    "for",
                    "friend",
                    "global",
                    "if",
                    "implements",
                    "loop",
                    "next",
                    "on",
                    "option",
                    "or",
                    "private",
                    "public",
                    "redim",
                    "rem",
                    "select",
                    "set",
                    "static",
                    "then",
                    "wend",
                    "while",
                    "with");

    final List<CodeIr.Procedure> procedures = new ArrayList<>();
    final Set<CodeIr.Transition> transitions = new LinkedHashSet<>();
    final Set<CodeIr.Finding> findings = new LinkedHashSet<>();
    final Set<CodeIr.ExpressionReference> expressionReferences = new LinkedHashSet<>();
    private final Map<String, String> formAliases = new HashMap<>();
    private final Map<String, String> controls = new HashMap<>();
    private final Map<String, String> moduleTypes = new HashMap<>();
    private final Map<String, String> localTypes = new HashMap<>();
    private final Set<String> eventSources = new HashSet<>();
    private final Set<String> declaredProcedures = new HashSet<>();
    private final Deque<String> withTargets = new ArrayDeque<>();
    private final String source;
    private final String self;
    private final String selfEvent;
    private String procedure;

    CodeFacts(
            String source,
            String sourceFile,
            String moduleName,
            Set<String> controlNames,
            Map<String, String> aliases) {
        this.source = source;
        String extension = sourceFile.substring(sourceFile.lastIndexOf('.') + 1);
        self = moduleName;
        selfEvent =
                switch (key(extension)) {
                    case "frm" -> "Form";
                    case "ctl" -> "UserControl";
                    case "cls" -> "Class";
                    default -> "";
                };
        aliases.forEach((alias, name) -> formAliases.put(key(alias), name));
        if (selfEvent.equals("Form")) {
            formAliases.putIfAbsent(key(self), self);
        }
        controlNames.forEach(control -> controls.put(key(control), control));
    }

    void registerDeclaredProcedures(Set<String> names) {
        for (String name : names) {
            if (name != null && !name.isBlank()) {
                declaredProcedures.add(key(name));
            }
        }
    }

    void startProcedure(String name) {
        procedure = name;
        localTypes.clear();
    }

    void finishProcedure(
            String kind,
            String scope,
            List<CodeIr.Parameter> params,
            String returnType,
            int first,
            int last) {
        String eventControl = null;
        String eventName = null;
        int separator = procedure.lastIndexOf('_');
        if (kind.equalsIgnoreCase("Sub") && separator > 0 && separator < procedure.length() - 1) {
            String prefix = procedure.substring(0, separator);
            String suffix = procedure.substring(separator + 1);
            if (isSelfEvent(prefix, suffix)) {
                eventControl = prefix;
            } else if (controls.containsKey(key(prefix))) {
                eventControl = controls.get(key(prefix));
            } else if (eventSources.contains(key(prefix))) {
                eventControl = prefix;
            }
            if (eventControl != null) {
                eventName = suffix;
            }
        }
        procedures.add(
                new CodeIr.Procedure(
                        procedure,
                        kind,
                        scope,
                        List.copyOf(params),
                        returnType,
                        eventControl != null,
                        eventControl,
                        eventName,
                        first,
                        last,
                        source));
        procedure = null;
        withTargets.clear();
    }

    void parameter(CodeIr.Parameter parameter, int line) {
        localTypes.put(
                key(parameter.name()), parameter.type() == null ? "Variant" : parameter.type());
        if (parameter.type() != null) {
            risks(parameter.type(), line);
        }
        if (parameter.passing().equals("implicit ByRef")) {
            add("MIGRATION_RISK", parameter.name(), "暗黙の ByRef", line);
        }
    }

    void signatureType(String type, int line) {
        if (type != null) {
            typesAndRisks(type, line);
        }
    }

    void eventDeclaration(String original, int line) {
        Matcher matcher = EVENT_DECLARATION.matcher(original.strip());
        if (matcher.find()) {
            String args = matcher.group(3).strip();
            String detail = scope(matcher.group(1)) + " Event" + (args.isEmpty() ? "" : " " + args);
            add("EVENT_DECLARATION", matcher.group(2), detail, line);
            expression(original, line);
        }
    }

    void eventRaise(String original, int line) {
        String raw = original.strip();
        Matcher matcher = EVENT_RAISE.matcher(raw);
        if (matcher.find()) {
            String args = matcher.group(2).strip();
            String detail = args.isEmpty() ? "RaiseEvent" : "RaiseEvent " + args;
            add("EVENT_RAISE", matcher.group(1), detail, line);
            expression(raw, line);
        }
    }

    void declare(String original, int line) {
        Matcher api = API.matcher(original);
        if (api.find()) {
            add(
                    "API_DECLARATION",
                    api.group(3),
                    scope(api.group(1)) + " Declare " + api.group(2),
                    line);
            add("MIGRATION_RISK", api.group(3), "Win32 API", line);
            return;
        }
        Matcher declaration = DECLARATION.matcher(original);
        if (declaration.find() && (declaration.group(1) != null || declaration.group(2) != null)) {
            String detail = scope(declaration.group(1));
            if (declaration.group(2) != null) {
                detail += " Const";
            }
            if (declaration.group(4) != null) {
                String type = declaration.group(4);
                detail +=
                        pattern("\\bAs\\s+New\\b").matcher(declaration.group()).find()
                                ? " As New " + type
                                : " As " + type;
            }
            String name = declaration.group(3);
            add(procedure == null ? "MODULE_DECLARATION" : "LOCAL_DECLARATION", name, detail, line);
            if (declaration.group(4) == null) {
                (procedure == null ? moduleTypes : localTypes).putIfAbsent(key(name), "Variant");
            }
            if (pattern("\\bWithEvents\\b").matcher(original).find()) {
                eventSources.add(key(declaration.group(3)));
            }
        }
        expression(original, line);
    }

    void openWith(String target) {
        String clean = target.strip();
        withTargets.push(clean.startsWith(".") ? withTarget() + clean : clean);
    }

    void closeWith() {
        withTargets.poll();
    }

    void reference(String name, int line) {
        String control = controls.get(key(name));
        if (control != null && procedure != null) {
            add("CONTROL_REFERENCE", control, "参照", line);
        }
    }

    void regexReferences(String text, int line) {
        Matcher identifiers = pattern(IDENTIFIER).matcher(maskStrings(text));
        while (identifiers.find()) {
            reference(identifiers.group(), line);
        }
    }

    void expression(String text, int line) {
        String unquoted = maskStrings(text);
        Matcher binding = BINDING.matcher(unquoted);
        while (binding.find()) {
            Map<String, String> types = procedure == null ? moduleTypes : localTypes;
            types.put(key(binding.group(1)), binding.group(2));
        }
        typesAndRisks(unquoted, line);
        Matcher factory = OBJECT_FACTORY.matcher(text);
        if (factory.find() && !unquoted.substring(factory.start(), factory.start(1)).isBlank()) {
            externalType(factory.group(1), line);
        }
    }

    void assignment(String original, int line) {
        expression(original, line);
        Matcher dynamic = DYNAMIC.matcher(original);
        if (dynamic.matches()) {
            uiMutation(dynamic, line);
        }
        AssignmentParts parts = splitAssignment(original);
        if (parts != null) {
            recordFormMemberWrite(parts.lhs(), parts.rhs(), line);
            formMemberReads(parts.rhs(), line);
        }
        String text = maskStrings(original);
        if (pattern("\\.CommandText\\s*=|^\\s*(?:Let\\s+)?\\w*sql\\w*\\s*=").matcher(text).find()) {
            sql(parts != null ? parts.rhs() : original, line);
        } else if (parts != null) {
            for (String query : extractSqlQueries(parts.rhs())) {
                if (CLEAR_SQL.matcher(query).find()) {
                    add("DB_QUERY", null, query, line);
                }
            }
        }
    }

    void transfer(String original, int line) {
        Matcher matcher = LOAD.matcher(original.strip());
        if (matcher.matches()) {
            transition(matcher.group("receiver"), matcher.group("action"), "", line);
        }
    }

    void errorHandling(String statement, int line) {
        Matcher matcher = ERROR.matcher(statement);
        if (matcher.find()) {
            add("MIGRATION_RISK", null, matcher.group(1).replaceAll("\\s+", " "), line);
        }
    }

    void fileOperation(String statement, int line) {
        String masked = maskStrings(statement);
        Matcher matcher = FILE.matcher(masked);
        if (matcher.find()) {
            String operation =
                    matcher.group(2) == null ? matcher.group(1) : "Open For " + matcher.group(2);
            String leading = key(operation.strip());
            if (matcher.group(2) == null
                    && declaredProcedures.contains(leading)
                    && !hasFileSyntax(leading, masked)) {
                recordCall(operation.strip(), statement.strip(), line);
                return;
            }
            add("FILE_IO", null, operation, line);
        }
    }

    private static boolean hasFileSyntax(String leading, String masked) {
        if (masked.indexOf('#') >= 0 || FILE_MODE.matcher(masked).find()) {
            return true;
        }
        return leading.equals("name") && NAME_AS.matcher(masked).find();
    }

    void call(String statement, int line) {
        String raw = statement.strip();
        Matcher show = SHOW.matcher(raw);
        if (show.find()) {
            String target = receiver(show.group("receiver"));
            if (transition(target, show.group("action"), show.group("mode"), line)) {
                return;
            }
        }
        Matcher dynamic = DYNAMIC.matcher(raw);
        if (dynamic.matches()) {
            uiMutation(dynamic, line);
        }
        Matcher call = CALL.matcher(maskStrings(raw));
        if (call.find()) {
            recordCall(call.group(1), raw, line);
            if (call.end() < raw.length()) {
                formMemberReads(raw.substring(call.end()), line);
            }
        }
    }

    void expressionCall(String name, int line) {
        recordFormMemberRead(name, line);
        recordCall(name, "", line, false);
    }

    void expressionReference(String name, int line) {
        String reference = name.replaceAll("\\s+", "");
        String target = reference.startsWith(".") ? withTarget() + reference : reference;
        String folded = key(target);
        if (procedure == null
                || NON_CALLS.contains(folded)
                || controls.containsKey(folded)
                || typeOf(baseName(target)) != null
                || target.equalsIgnoreCase(procedure)) {
            return;
        }
        expressionReferences.add(new CodeIr.ExpressionReference(procedure, target, line, source));
        if (declaredProcedures.contains(folded)) {
            expressionCall(target, line);
        }
    }

    void regexExpressionReferences(String text, int line) {
        String masked = maskStrings(text);
        Matcher references = EXPRESSION_REFERENCE.matcher(masked);
        while (references.find()) {
            if (NON_VALUE_PREFIX.matcher(masked.substring(0, references.start(1))).find()
                    || masked.substring(references.end(1)).stripLeading().startsWith(":=")) {
                continue;
            }
            expressionReference(references.group(1).strip(), line);
        }
    }

    void formMemberReads(String text, int line) {
        if (procedure == null || text == null || text.isBlank()) {
            return;
        }
        String unquoted = maskStrings(text);
        Matcher matcher = FORM_MEMBER.matcher(unquoted);
        while (matcher.find()) {
            String withMember = matcher.group("withmember");
            if (withMember != null) {
                recordFormMemberRead("." + withMember, line);
            } else {
                String base = matcher.group("base");
                String chain = matcher.group("chain").replaceAll("\\s+", "");
                recordFormMemberRead(base + chain, line);
            }
        }
    }

    void regexStatement(String original, int line) {
        String text = maskStrings(original);
        if (EVENT_DECLARATION.matcher(text).find()) {
            eventDeclaration(original, line);
        } else if (EVENT_RAISE.matcher(text).find()) {
            eventRaise(original, line);
        } else if (API.matcher(text).find()
                || pattern("^(?:Dim|Static|Private|Public|Friend|Global|Const)\\b")
                        .matcher(text)
                        .find()) {
            declare(original, line);
        } else {
            errorHandling(original, line);
            transfer(original, line);
            fileOperation(original, line);
            if (pattern("(?<![:<>])=(?!=)").matcher(text).find()) {
                AssignmentParts parts = splitAssignment(original);
                if (parts != null && ASSIGNABLE.matcher(parts.lhs()).matches()) {
                    assignment(original, line);
                    regexExpressionReferences(parts.rhs(), line);
                } else {
                    expression(original, line);
                    formMemberReads(original, line);
                    regexExpressionReferences(original, line);
                }
            } else {
                expression(original, line);
                if (!LOAD.matcher(text).matches()
                        && !FILE.matcher(text).find()
                        && !ERROR.matcher(text).find()) {
                    call(original, line);
                }
                formMemberReads(original, line);
                regexExpressionReferences(original, line);
            }
        }
        regexReferences(original, line);
    }

    private boolean isSelfEvent(String prefix, String suffix) {
        String event = key(suffix);
        if (selfEvent.equals("UserControl")) {
            return prefix.equalsIgnoreCase("UserControl") && USERCONTROL_EVENTS.contains(event);
        }
        return (prefix.equalsIgnoreCase(selfEvent)
                        || (selfEvent.equals("Form") && prefix.equalsIgnoreCase("MDIForm")))
                && FORM_EVENTS.contains(event);
    }

    private void recordCall(String name, String raw, int line) {
        recordCall(name, raw, line, true);
    }

    private void recordCall(String name, String raw, int line, boolean statementCall) {
        String reference = name.replaceAll("\\s+", "");
        String qualified = reference.startsWith(".") ? withTarget() + reference : reference;
        String folded = key(qualified);
        if (procedure == null || NON_CALLS.contains(folded) || controls.containsKey(folded)) {
            return;
        }
        add("CALL", qualified, "呼び出し候補", line);
        if (statementCall) {
            recordFormMemberCall(qualified, line);
        }
        int dot = folded.lastIndexOf('.');
        String member = folded.substring(dot + 1);
        if (REGISTRY.contains(member) || folded.startsWith("printer.")) {
            add("EXTERNAL_IO", qualified, REGISTRY.contains(member) ? "レジストリ" : "印刷", line);
        }
        if (dot >= 0) {
            String type = typeOf(qualified.substring(0, dot));
            if (type != null && EXTERNAL.matcher(type).matches()) {
                add(externalCategory(type), qualified, type, line);
            }
        }
        if (Set.of("open", "execute", "executesql", "openrecordset").contains(member)) {
            sql(raw, line);
        }
        expression(raw, line);
    }

    private void uiMutation(Matcher matcher, int line) {
        String target = receiver(matcher.group("receiver"));
        String operation = matcher.group("operation");
        String member = matcher.group("member");
        boolean grid = GRID_MEMBERS.contains(key(member));
        if (!target.isEmpty()
                && (grid
                        || controls.containsKey(key(baseName(target)))
                        || target.equalsIgnoreCase("Me")
                        || target.equalsIgnoreCase(self))) {
            add(grid ? "GRID_UPDATE" : "DYNAMIC_UI", target, member + operation, line);
            reference(baseName(target), line);
        }
    }

    private boolean transition(String target, String action, String mode, int line) {
        String resolved = resolveForm(target);
        if (resolved == null) {
            return false;
        }
        String modality =
                mode == null
                        ? ""
                        : switch (key(mode)) {
                            case "1", "vbmodal" -> "vbModal";
                            default -> "vbModeless";
                        };
        String normalized =
                action.substring(0, 1).toUpperCase(Locale.ROOT) + key(action.substring(1));
        transitions.add(
                new CodeIr.Transition(
                        procedure,
                        normalized,
                        resolved,
                        modality,
                        line,
                        source,
                        target.replaceAll("\\s+", "")));
        return true;
    }

    private void recordFormMemberWrite(String lhs, String rhs, int line) {
        if (procedure == null) {
            return;
        }
        String target = ASSIGNMENT_PREFIX.matcher(lhs.strip()).replaceFirst("");
        FormMember member = resolveFormMember(target);
        if (member == null) {
            return;
        }
        String detail = rhs.strip().replaceAll("\\s+", " ");
        if (detail.length() > MAX_DETAIL_LENGTH) {
            detail = detail.substring(0, MAX_DETAIL_LENGTH - 3) + "...";
        }
        formMemberFinding("FORM_MEMBER_WRITE", member, detail.isEmpty() ? "設定" : detail, line);
    }

    private void recordFormMemberCall(String qualified, int line) {
        FormMember member = resolveFormMember(qualified);
        if (member == null || procedure == null) {
            return;
        }
        String target = member.qualified();
        findings.removeIf(
                existing ->
                        existing.kind().equals("FORM_MEMBER_READ")
                                && java.util.Objects.equals(existing.procedure(), procedure)
                                && existing.line() == line
                                && member.receiver().equalsIgnoreCase(existing.receiver())
                                && target.equalsIgnoreCase(existing.target()));
        formMemberFinding("FORM_MEMBER_CALL", member, "呼び出し", line);
    }

    private void recordFormMemberRead(String qualified, int line) {
        FormMember member = resolveFormMember(qualified);
        if (member == null || procedure == null) {
            return;
        }
        String target = member.qualified();
        boolean alreadyCalled =
                findings.stream()
                        .anyMatch(
                                existing ->
                                        existing.kind().equals("FORM_MEMBER_CALL")
                                                && java.util.Objects.equals(
                                                        existing.procedure(), procedure)
                                                && existing.line() == line
                                                && member.receiver()
                                                        .equalsIgnoreCase(existing.receiver())
                                                && target.equalsIgnoreCase(existing.target()));
        if (!alreadyCalled) {
            formMemberFinding("FORM_MEMBER_READ", member, "参照", line);
        }
    }

    private void formMemberFinding(String kind, FormMember member, String detail, int line) {
        findings.add(
                new CodeIr.Finding(
                        kind,
                        procedure,
                        member.qualified(),
                        detail,
                        line,
                        source,
                        member.receiver()));
    }

    private FormMember resolveFormMember(String raw) {
        String clean = raw.replaceAll("\\s+", "");
        if (clean.startsWith(".")) {
            if (withTarget().isEmpty()) {
                return null;
            }
            clean = withTarget() + clean;
        }
        int dot = clean.indexOf('.');
        if (dot <= 0 || dot >= clean.length() - 1) {
            return null;
        }
        String receiver = clean.substring(0, dot);
        String form = resolveKnownForm(receiver);
        if (form == null) {
            return null;
        }
        String rest = clean.substring(dot + 1);
        int nextDot = rest.indexOf('.');
        String member = nextDot < 0 ? rest : rest.substring(0, nextDot);
        int paren = member.indexOf('(');
        if (paren >= 0) {
            member = member.substring(0, paren);
        }
        if (member.isEmpty() || FORM_LIFECYCLE.contains(key(member))) {
            return null;
        }
        return new FormMember(form, member, receiver);
    }

    private String resolveKnownForm(String target) {
        if (target.isEmpty() || target.equalsIgnoreCase("Me")) {
            return null;
        }
        String base = baseName(target);
        if (controls.containsKey(key(base))) {
            return null;
        }
        String type = typeOf(base);
        String candidate = type == null ? base : type;
        String alias = formAliases.get(key(candidate));
        if (alias == null || alias.equalsIgnoreCase(self)) {
            return null;
        }
        return alias;
    }

    private static AssignmentParts splitAssignment(String original) {
        String masked = maskStrings(original);
        int level = 0;
        for (int index = 0; index < masked.length(); index++) {
            char ch = masked.charAt(index);
            if (ch == '(') {
                level++;
            } else if (ch == ')' && level > 0) {
                level--;
            } else if (ch == '=' && level == 0) {
                char prev = index > 0 ? masked.charAt(index - 1) : ' ';
                char next = index + 1 < masked.length() ? masked.charAt(index + 1) : ' ';
                if (prev != ':' && prev != '<' && prev != '>' && next != '=') {
                    return new AssignmentParts(
                            original.substring(0, index).strip(),
                            original.substring(index + 1).strip());
                }
            }
        }
        return null;
    }

    private record FormMember(String form, String member, String receiver) {
        String qualified() {
            return form + "." + member;
        }
    }

    private record AssignmentParts(String lhs, String rhs) {}

    private String resolveForm(String target) {
        if (target.equalsIgnoreCase("Me") && selfEvent.equals("Form")) {
            return self;
        }
        String base = baseName(target);
        String type = typeOf(base);
        String candidate = type == null ? base : type;
        String alias = formAliases.get(key(candidate));
        if (alias != null) {
            return alias;
        }
        if (FORM_NAME.matcher(candidate).matches() && !controls.containsKey(key(base))) {
            return candidate;
        }
        return null;
    }

    private String typeOf(String variable) {
        return localTypes.getOrDefault(key(variable), moduleTypes.get(key(variable)));
    }

    private void sql(String text, int line) {
        for (String query : extractSqlQueries(text)) {
            add("DB_QUERY", null, query, line);
        }
    }

    static List<String> extractSqlQueries(String text) {
        List<String> queries = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            if (text.charAt(index) != '"') {
                index++;
                continue;
            }
            int end = readStringEnd(text, index);
            String literal = unquote(text, index, end);
            if (!SQL_START.matcher(literal).find()) {
                index = end;
                continue;
            }
            StringBuilder query = new StringBuilder(literal);
            int cursor = skipSpaces(text, end);
            while (cursor < text.length()
                    && (text.charAt(cursor) == '&' || text.charAt(cursor) == '+')) {
                cursor = skipSpaces(text, cursor + 1);
                if (cursor < text.length() && text.charAt(cursor) == '"') {
                    int nextEnd = readStringEnd(text, cursor);
                    query.append(unquote(text, cursor, nextEnd));
                    cursor = skipSpaces(text, nextEnd);
                } else {
                    int operandEnd = readOperandEnd(text, cursor);
                    if (!text.substring(cursor, operandEnd).isBlank()) {
                        query.append("<expr>");
                    }
                    cursor = skipSpaces(text, operandEnd);
                }
            }
            queries.add(query.toString().strip());
            index = cursor;
        }
        return queries;
    }

    private static String unquote(String text, int start, int end) {
        int close = end > start + 1 && text.charAt(end - 1) == '"' ? end - 1 : end;
        return text.substring(start + 1, close).replace("\"\"", "\"");
    }

    private static int readStringEnd(String text, int start) {
        int index = start + 1;
        while (index < text.length()) {
            if (text.charAt(index) == '"') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '"') {
                    index += 2;
                    continue;
                }
                return index + 1;
            }
            index++;
        }
        return text.length();
    }

    private static int readOperandEnd(String text, int start) {
        int index = start;
        int depth = 0;
        while (index < text.length()) {
            char ch = text.charAt(index);
            if (ch == '"') {
                index = readStringEnd(text, index);
                continue;
            }
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                if (depth == 0) {
                    break;
                }
                depth--;
            } else if (depth == 0 && (ch == '&' || ch == '+' || ch == ',' || ch == ':')) {
                break;
            }
            index++;
        }
        return index;
    }

    private static int skipSpaces(String text, int start) {
        int index = start;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private void typesAndRisks(String type, int line) {
        Matcher matcher = EXTERNAL.matcher(type);
        while (matcher.find()) {
            externalType(matcher.group(), line);
        }
        risks(type, line);
    }

    private void risks(String text, int line) {
        if (VARIANT.matcher(text).find()) {
            add("MIGRATION_RISK", null, "Variant", line);
        }
        if (ONE_BASED.matcher(text).find()) {
            add("MIGRATION_RISK", null, "1 始まりの配列", line);
        }
    }

    private void externalType(String type, int line) {
        add(externalCategory(type), type, "型・COM 依存", line);
        add("MIGRATION_RISK", type, type, line);
    }

    private void add(String kind, String target, String detail, int line) {
        findings.add(new CodeIr.Finding(kind, procedure, target, detail, line, source));
    }

    private String receiver(String explicit) {
        return explicit == null ? withTarget() : explicit.strip();
    }

    private String withTarget() {
        return withTargets.isEmpty() ? "" : withTargets.peek();
    }

    private static String baseName(String expression) {
        int parentheses = expression.indexOf('(');
        return (parentheses < 0 ? expression : expression.substring(0, parentheses)).strip();
    }

    static String maskStrings(String text) {
        return STRING.matcher(text).replaceAll(match -> " ".repeat(match.group().length()));
    }

    static String scope(String scope) {
        return scope == null ? "既定" : scope;
    }

    static Pattern pattern(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    }

    private static String externalCategory(String type) {
        return key(type).matches("^(adodb|dao|rdo)\\..*") ? "DB_IO" : "EXTERNAL_IO";
    }

    private static String key(String text) {
        return text.toLowerCase(Locale.ROOT);
    }
}
