package vb6rosetta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vb6rosetta.CodeIr.Procedure;
import vb6rosetta.CrossReferenceAnalyzer.UnitSource;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.Menu;
import vb6rosetta.XamlRenderer.ControlMapping;

final class UiMigrationFacts {
    private static final String ID = "[\\p{L}_][\\p{L}\\p{N}_]*";
    private static final Pattern BEGIN = pattern("^Begin\\s+\\S+\\s+" + ID + "\\s*$");
    private static final Pattern DESIGN_PROPERTY = pattern("^([\\w.()]+)\\s*=\\s*(.+)$");
    private static final Pattern IF = pattern("^(If|ElseIf)\\s+(.+?)\\b(Then)\\b");
    private static final Pattern ELSE = pattern("\\bElse\\b");
    private static final Pattern BRANCH =
            pattern("^(Select\\s+Case|Case|For|Do|While|Loop)\\b\\s*(.*)$");
    private static final Pattern COMPARISON =
            pattern("(<=|>=|<>|=|<|>)\\s*(-?\\d+(?:\\.\\d+)?)(?![\\w.])");
    private static final Pattern CONTROL_MEMBER =
            pattern(
                    "(?<![\\w.])(?:Me\\s*\\.\\s*)?("
                            + ID
                            + ")(?:\\s*\\(\\s*([^()]*)\\s*\\))?\\s*\\.\\s*("
                            + ID
                            + ")");
    private static final Pattern CONVERSION =
            pattern(
                    "\\b(CBool|CByte|CCur|CDate|CDbl|CDec|CInt|CLng|CSng|CStr|CVar|CVErr|Val)\\s*\\(\\s*$");
    private static final Pattern ASSIGNABLE =
            pattern("^\\.?\\s*" + ID + "(?:\\s*\\.\\s*" + ID + ")*[$%&!#@]?$");
    private static final Pattern SECRET_ASSIGNMENT =
            pattern(
                    "(?:password|passwd|pwd|secret|apikey|accesskey|credential|token|authorization|connectionstring)\\b");
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:\"\"|[^\"])*)\"");
    private static final Set<String> GRID_MEMBERS =
            Set.of(
                    "textmatrix",
                    "colwidth",
                    "colalignment",
                    "formatstring",
                    "rows",
                    "cols",
                    "fixedrows",
                    "fixedcols",
                    "row",
                    "col",
                    "rowsel",
                    "colsel",
                    "rowdata",
                    "coldata",
                    "text",
                    "cell",
                    "additem",
                    "removeitem",
                    "clear",
                    "editable",
                    "allowuserediting",
                    "selectionmode");
    private static final Set<String> DESIGN_FIELDS =
            Set.of(
                    "left",
                    "top",
                    "height",
                    "width",
                    "clientleft",
                    "clienttop",
                    "clientheight",
                    "clientwidth",
                    "backcolor",
                    "forecolor",
                    "backstyle",
                    "borderstyle",
                    "appearance",
                    "alignment",
                    "startupposition",
                    "windowstate",
                    "scalemode",
                    "scaleleft",
                    "scaletop",
                    "scalewidth",
                    "scaleheight",
                    "caption",
                    "visible",
                    "enabled",
                    "tabindex",
                    "tabstop",
                    "index",
                    "passwordchar",
                    "multiline",
                    "locked",
                    "maxlength",
                    "default",
                    "cancel",
                    "checked",
                    "value",
                    "formatstring",
                    "cols",
                    "rows",
                    "fixedrows",
                    "fixedcols",
                    "selectionmode",
                    "editable",
                    "allowuserediting",
                    "_rows",
                    "_cols",
                    "_fixedrows",
                    "_fixedcols");
    private static final Map<String, List<String>> XAML_FIELDS =
            Map.ofEntries(
                    Map.entry("left", List.of("Canvas.Left")),
                    Map.entry("top", List.of("Canvas.Top")),
                    Map.entry("width", List.of("Width")),
                    Map.entry("height", List.of("Height")),
                    Map.entry("caption", List.of("Title", "Header", "Content")),
                    Map.entry("enabled", List.of("IsEnabled")),
                    Map.entry("visible", List.of("Visibility")),
                    Map.entry("tabindex", List.of("TabIndex", "KeyboardNavigation.TabIndex")),
                    Map.entry("tabstop", List.of("IsTabStop", "KeyboardNavigation.IsTabStop")),
                    Map.entry("index", List.of("Tag")),
                    Map.entry("value", List.of("IsChecked")),
                    Map.entry("checked", List.of("IsChecked")),
                    Map.entry("passwordchar", List.of("PasswordChar")),
                    Map.entry("locked", List.of("IsReadOnly")),
                    Map.entry("maxlength", List.of("MaxLength")),
                    Map.entry("multiline", List.of("AcceptsReturn", "TextWrapping")),
                    Map.entry("default", List.of("IsDefault")),
                    Map.entry("cancel", List.of("IsCancel")));
    private static final Set<String> SCENARIO_FINDINGS =
            Set.of(
                    "CALL",
                    "DB_IO",
                    "EXTERNAL_IO",
                    "ERROR_HANDLING",
                    "EVENT_RAISE",
                    "FORM_MEMBER_READ",
                    "FORM_MEMBER_WRITE",
                    "FORM_MEMBER_CALL",
                    "DYNAMIC_UI",
                    "GRID_UPDATE");

    private UiMigrationFacts() {}

    record Evidence(String file, int lineStart, int lineEnd, String extraction, String status) {}

    record DesignerValue(
            String property,
            String value,
            String xamlStatus,
            Map<String, String> xamlAttributes,
            Evidence evidence) {}

    record Layout(
            String vbName,
            String vbType,
            Integer arrayIndex,
            Integer parentLine,
            Integer tabPage,
            ScreenIr.Bounds boundsTwips,
            ControlMapping xaml,
            String xamlStatus,
            List<DesignerValue> designerProperties,
            ScreenIr.Font font,
            List<ScreenIr.ResourceReference> resourceReferences,
            Evidence evidence) {}

    record Handler(String event, String dispatch, Procedure procedure, Evidence evidence) {}

    record Raise(String procedure, String arguments, Evidence evidence) {}

    record EventDefinition(String name, String signature, List<Raise> raises, Evidence evidence) {}

    record EventBinding(EventDefinition publisher, List<Handler> subscribers, String status) {}

    record Access(
            String control,
            String controlIndexExpression,
            String member,
            String operation,
            String rowExpression,
            String columnExpression,
            Integer columnIndex,
            String expression,
            String assignmentTarget,
            String conversion,
            List<Integer> guardLines,
            String procedure,
            Evidence evidence) {}

    record Column(int index, String role, List<String> headings, List<Access> accesses) {}

    record Grid(List<Column> columns, List<Access> otherAccesses) {}

    record ControlContract(
            Layout layout,
            List<Handler> handlers,
            String userControlFile,
            List<String> userControlCandidates,
            List<EventBinding> userControlEvents,
            List<Access> runtimeAccesses,
            Grid grid) {}

    record Condition(
            String kind,
            String expression,
            List<String> numericComparisonCues,
            Evidence evidence) {}

    record Effect(
            String kind,
            String target,
            String expression,
            List<Integer> guardLines,
            Evidence evidence) {}

    record Scenario(
            String kind,
            Procedure entry,
            List<Condition> conditions,
            List<Effect> effects,
            Evidence evidence) {}

    record StateDeclaration(String name, String declaration, Evidence evidence) {}

    record Contract(
            String sourceFile,
            String screenName,
            String basis,
            String placementConversion,
            ScreenIr.RuntimeScale runtimeScale,
            Layout root,
            ControlMapping rootCanvas,
            List<ControlContract> controls,
            List<StateDeclaration> declaredState,
            List<EventDefinition> publishedEvents,
            List<Scenario> scenarios) {}

    static Contract extract(
            ScreenIr screen,
            UnitSource unit,
            List<UnitSource> sources,
            Map<Integer, ControlMapping> xamlMappings,
            List<String> rawLines) {
        var designer = designer(rawLines, Math.max(0, unit.firstLine() - 1));
        boolean xamlGenerated = xamlMappings.containsKey(0);
        var rootDefinition = designer.isEmpty() ? null : designer.entrySet().iterator().next();
        int rootLine = rootDefinition == null ? 0 : rootDefinition.getKey();
        var form = screen.form();
        var root =
                new Layout(
                        form.name(),
                        form.type(),
                        null,
                        null,
                        null,
                        new ScreenIr.Bounds(
                                null, null, form.clientWidthTwips(), form.clientHeightTwips()),
                        xamlMappings.get(0),
                        xamlGenerated ? "layout" : "not_requested",
                        designerValues(
                                rootDefinition == null ? null : rootDefinition.getValue(),
                                xamlMappings.get(0),
                                xamlGenerated,
                                unit.sourceFile()),
                        form.font(),
                        form.resourceReferences(),
                        evidence(unit, rootLine, rootLine, "designer", "observed"));
        var nodes = new ArrayList<Node>();
        collectControls(nodes, screen.controls(), null);
        collectMenus(nodes, form.menus(), null);
        var nodesByName = new LinkedHashMap<String, List<Node>>();
        nodes.forEach(
                node ->
                        nodesByName
                                .computeIfAbsent(key(node.name()), ignored -> new ArrayList<>())
                                .add(node));
        var runtime = inspect(unit, nodesByName);
        var userControls = new LinkedHashMap<String, Set<UnitSource>>();
        for (UnitSource source : sources) {
            if ("USERCONTROL".equals(source.kind())) {
                String path = source.sourceFile().replace('\\', '/');
                String stem = ProjectInput.stem(path.substring(path.lastIndexOf('/') + 1));
                userControls
                        .computeIfAbsent(key(stem), ignored -> new LinkedHashSet<>())
                        .add(source);
                userControls
                        .computeIfAbsent(key(source.unitName()), ignored -> new LinkedHashSet<>())
                        .add(source);
            }
        }
        var contracts = new ArrayList<ControlContract>();
        for (Node node : nodes) {
            ControlMapping mapping = xamlMappings.get(node.line());
            String status =
                    !xamlGenerated
                            ? "not_requested"
                            : mapping == null ? "omitted" : mapping.status();
            var layout =
                    new Layout(
                            node.name(),
                            node.type(),
                            node.index(),
                            node.parentLine(),
                            node.tabPage(),
                            node.bounds(),
                            mapping,
                            status,
                            designerValues(
                                    designer.get(node.line()),
                                    mapping,
                                    xamlGenerated,
                                    unit.sourceFile()),
                            node.font(),
                            node.resources(),
                            evidence(unit, node.line(), node.line(), "designer", "observed"));
            List<Handler> handlers =
                    unit.code().procedures().stream()
                            .filter(
                                    p ->
                                            p.event()
                                                    && node.name()
                                                            .equalsIgnoreCase(p.eventControl()))
                            .map(
                                    p ->
                                            new Handler(
                                                    p.eventName(),
                                                    node.index() == null
                                                            ? "named_control"
                                                            : "control_array",
                                                    p,
                                                    evidence(
                                                            unit,
                                                            p.lineStart(),
                                                            p.lineEnd(),
                                                            p.source(),
                                                            "observed")))
                            .toList();
            Set<UnitSource> candidates =
                    !node.grid() && !key(node.type()).startsWith("vb.")
                            ? userControls.getOrDefault(className(node.type()), Set.of())
                            : Set.of();
            UnitSource publisher = candidates.size() == 1 ? candidates.iterator().next() : null;
            List<EventBinding> bindings =
                    publisher == null
                            ? List.of()
                            : publishedEvents(publisher).stream()
                                    .map(
                                            event -> {
                                                List<Handler> subscribers =
                                                        handlers.stream()
                                                                .filter(
                                                                        handler ->
                                                                                event.name()
                                                                                        .equalsIgnoreCase(
                                                                                                handler
                                                                                                        .event()))
                                                                .toList();
                                                String bindingStatus =
                                                        subscribers.isEmpty()
                                                                ? "subscriber_not_found"
                                                                : node.index() == null
                                                                        ? "matched_by_instance_and_event_name"
                                                                        : "array_dispatch_candidate";
                                                return new EventBinding(
                                                        event, subscribers, bindingStatus);
                                            })
                                    .toList();
            List<Access> accesses = runtime.accesses().getOrDefault(node.line(), List.of());
            contracts.add(
                    new ControlContract(
                            layout,
                            handlers,
                            publisher == null ? null : publisher.sourceFile(),
                            candidates.stream().map(UnitSource::sourceFile).toList(),
                            bindings,
                            accesses.stream()
                                    .filter(
                                            access ->
                                                    !node.grid()
                                                            || !GRID_MEMBERS.contains(
                                                                    key(access.member())))
                                    .toList(),
                            node.grid() ? grid(accesses) : null));
        }
        var declaredState =
                unit.code().findings().stream()
                        .filter(finding -> "MODULE_DECLARATION".equals(finding.kind()))
                        .map(
                                finding ->
                                        new StateDeclaration(
                                                finding.target(),
                                                finding.detail(),
                                                evidence(
                                                        unit,
                                                        finding.line(),
                                                        finding.line(),
                                                        finding.source(),
                                                        "observed")))
                        .toList();
        return new Contract(
                unit.sourceFile(),
                form.name(),
                "static_source",
                "1 DIP = 15 design-time twips when rendered",
                form.runtimeScale(),
                root,
                xamlMappings.get(-1),
                contracts,
                declaredState,
                publishedEvents(unit),
                runtime.scenarios());
    }

    private static Grid grid(List<Access> accesses) {
        var byIndex = new TreeMap<Integer, List<Access>>();
        var other = new ArrayList<Access>();
        for (Access access : accesses) {
            if (access.columnIndex() != null) {
                byIndex.computeIfAbsent(access.columnIndex(), ignored -> new ArrayList<>())
                        .add(access);
            } else if (GRID_MEMBERS.contains(key(access.member()))) {
                other.add(access);
            }
        }
        List<Column> columns =
                byIndex.entrySet().stream()
                        .map(
                                entry -> {
                                    var headings = new LinkedHashSet<String>();
                                    boolean data = false;
                                    for (Access access : entry.getValue()) {
                                        if ("header_candidate".equals(access.operation())) {
                                            Matcher literal =
                                                    STRING_LITERAL.matcher(access.expression());
                                            if (literal.matches()) {
                                                headings.add(
                                                        literal.group(1).replace("\"\"", "\""));
                                            }
                                        } else if ("read".equals(access.operation())
                                                || "write".equals(access.operation())) {
                                            data |= "textmatrix".equalsIgnoreCase(access.member());
                                        }
                                    }
                                    String role =
                                            !headings.isEmpty()
                                                    ? "heading_candidate"
                                                    : data
                                                            ? "data_without_observed_heading"
                                                            : "usage_observed";
                                    return new Column(
                                            entry.getKey(),
                                            role,
                                            List.copyOf(headings),
                                            entry.getValue());
                                })
                        .toList();
        return new Grid(columns, other);
    }

    private static List<EventDefinition> publishedEvents(UnitSource unit) {
        var declarations =
                unit.code().findings().stream()
                        .filter(f -> "EVENT_DECLARATION".equals(f.kind()))
                        .toList();
        var raises =
                unit.code().findings().stream()
                        .filter(f -> "EVENT_RAISE".equals(f.kind()))
                        .toList();
        return declarations.stream()
                .map(
                        d ->
                                new EventDefinition(
                                        d.target(),
                                        d.detail(),
                                        raises.stream()
                                                .filter(
                                                        r ->
                                                                d.target()
                                                                        .equalsIgnoreCase(
                                                                                r.target()))
                                                .map(
                                                        r ->
                                                                new Raise(
                                                                        r.procedure(),
                                                                        r.detail()
                                                                                .replaceFirst(
                                                                                        "(?i)^RaiseEvent\\s*",
                                                                                        ""),
                                                                        evidence(
                                                                                unit,
                                                                                r.line(),
                                                                                r.line(),
                                                                                r.source(),
                                                                                "observed")))
                                                .toList(),
                                        evidence(unit, d.line(), d.line(), d.source(), "observed")))
                .toList();
    }

    private static void collectControls(List<Node> nodes, List<Control> controls, Integer parent) {
        for (Control control : controls) {
            nodes.add(
                    new Node(
                            control.name(),
                            control.type(),
                            control.index(),
                            control.line(),
                            parent,
                            control.tabPage(),
                            control.boundsTwips(),
                            control.font(),
                            control.resourceReferences(),
                            XamlRenderer.isGridType(className(control.type()))));
            collectControls(nodes, control.children(), control.line());
        }
    }

    private static void collectMenus(List<Node> nodes, List<Menu> menus, Integer parent) {
        for (Menu menu : menus) {
            nodes.add(
                    new Node(
                            menu.name(),
                            "VB.Menu",
                            menu.index(),
                            menu.line(),
                            parent,
                            null,
                            null,
                            null,
                            List.of(),
                            false));
            collectMenus(nodes, menu.children(), menu.line());
        }
    }

    private static Map<Integer, List<PropertyValue>> designer(List<String> lines, int limit) {
        var byLine = new LinkedHashMap<Integer, List<PropertyValue>>();
        var controls = new ArrayDeque<Integer>();
        int propertyDepth = 0;
        for (int i = 0; i < Math.min(lines.size(), limit); i++) {
            String text = stripComment(lines.get(i)).strip();
            if (key(text).startsWith("beginproperty ")) {
                propertyDepth++;
                continue;
            }
            if ("EndProperty".equalsIgnoreCase(text)) {
                propertyDepth = Math.max(0, propertyDepth - 1);
                continue;
            }
            if (propertyDepth > 0) {
                continue;
            }
            if (BEGIN.matcher(text).matches()) {
                controls.push(i + 1);
                byLine.put(i + 1, new ArrayList<>());
            } else if (!controls.isEmpty() && "End".equalsIgnoreCase(text)) {
                controls.pop();
            } else if (!controls.isEmpty()) {
                Matcher assignment = DESIGN_PROPERTY.matcher(text);
                if (assignment.matches() && DESIGN_FIELDS.contains(key(assignment.group(1)))) {
                    byLine.get(controls.peek())
                            .add(
                                    new PropertyValue(
                                            assignment.group(1), assignment.group(2), i + 1));
                }
            }
        }
        return byLine;
    }

    private static List<DesignerValue> designerValues(
            List<PropertyValue> values,
            ControlMapping mapping,
            boolean xamlGenerated,
            String file) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .map(
                        value -> {
                            var attributes = new LinkedHashMap<String, String>();
                            String property = key(value.property());
                            if (mapping != null) {
                                for (String attribute :
                                        XAML_FIELDS.getOrDefault(property, List.of())) {
                                    if (mapping.attributes().containsKey(attribute)) {
                                        attributes.put(
                                                attribute, mapping.attributes().get(attribute));
                                    }
                                }
                            }
                            String status =
                                    !xamlGenerated
                                            ? "not_requested"
                                            : !attributes.isEmpty()
                                                    ? "attribute_emitted"
                                                    : mapping == null
                                                            ? "control_omitted"
                                                            : "no_explicit_attribute";
                            return new DesignerValue(
                                    value.property(),
                                    value.value(),
                                    status,
                                    attributes,
                                    new Evidence(
                                            file,
                                            value.line(),
                                            value.line(),
                                            "designer",
                                            "observed"));
                        })
                .toList();
    }

    private record Node(
            String name,
            String type,
            Integer index,
            int line,
            Integer parentLine,
            Integer tabPage,
            ScreenIr.Bounds bounds,
            ScreenIr.Font font,
            List<ScreenIr.ResourceReference> resources,
            boolean grid) {}

    private record PropertyValue(String property, String value, int line) {}

    private record CodeSpan(String text, int start, int end) {}

    private record RuntimeFacts(Map<Integer, List<Access>> accesses, List<Scenario> scenarios) {}

    private static RuntimeFacts inspect(UnitSource unit, Map<String, List<Node>> nodes) {
        var accesses = new LinkedHashMap<Integer, List<Access>>();
        var scenarios = new ArrayList<Scenario>();
        for (Procedure procedure : unit.code().procedures()) {
            var inspector = new ProcedureInspector(unit, procedure, nodes, accesses);
            for (CodeSpan line : codeLines(unit, procedure)) {
                inspector.inspect(line);
            }
            Scenario scenario = inspector.scenario();
            if (procedure.event()
                    || !scenario.conditions().isEmpty()
                    || !scenario.effects().isEmpty()) {
                scenarios.add(scenario);
            }
        }
        return new RuntimeFacts(accesses, scenarios);
    }

    private static List<CodeSpan> codeLines(UnitSource unit, Procedure procedure) {
        var lines = new ArrayList<CodeSpan>();
        var joined = new StringBuilder();
        int start = 0;
        for (int line = Math.max(procedure.lineStart() + 1, unit.firstLine());
                line <= procedure.lineEnd() && line - unit.firstLine() < unit.codeLines().size();
                line++) {
            String part = stripComment(unit.codeLines().get(line - unit.firstLine())).strip();
            if (joined.isEmpty()) {
                start = line;
            }
            if (part.isEmpty()) {
                continue;
            }
            if (part.endsWith(" _")) {
                joined.append(part, 0, part.length() - 1);
            } else {
                joined.append(part);
                lines.add(new CodeSpan(joined.toString(), start, line));
                joined.setLength(0);
            }
        }
        return lines;
    }

    private static final class ProcedureInspector {
        private final UnitSource unit;
        private final Procedure procedure;
        private final Map<String, List<Node>> nodes;
        private final Map<Integer, List<Access>> accesses;
        private final List<Condition> conditions = new ArrayList<>();
        private final List<Effect> effects = new ArrayList<>();
        private final Map<Integer, List<Integer>> lineGuards = new LinkedHashMap<>();
        private final ArrayDeque<Guard> blocks = new ArrayDeque<>();

        ProcedureInspector(
                UnitSource unit,
                Procedure procedure,
                Map<String, List<Node>> nodes,
                Map<Integer, List<Access>> accesses) {
            this.unit = unit;
            this.procedure = procedure;
            this.nodes = nodes;
            this.accesses = accesses;
        }

        void inspect(CodeSpan line) {
            Guard inline = null;
            for (String part : splitAt(line.text(), ':')) {
                String text = part.strip();
                String masked = CodeFacts.maskStrings(text);
                if (text.isEmpty() || text.matches("(?i)^Rem(?:\\s.*)?$")) {
                    break;
                }
                String lower = key(masked).replaceAll("\\s+", " ").strip();
                if ("end if".equals(lower)
                        || "end select".equals(lower)
                        || lower.equals("next")
                        || lower.startsWith("next ")
                        || lower.equals("wend")) {
                    popMatching(
                            lower.startsWith("next")
                                    ? "for"
                                    : lower.equals("wend")
                                            ? "while"
                                            : lower.equals("end if") ? "if" : "select");
                    continue;
                }
                Matcher branch = IF.matcher(masked);
                if (branch.find()) {
                    boolean elseIf = "elseif".equalsIgnoreCase(branch.group(1));
                    if (elseIf) {
                        popMatching("if");
                    }
                    String expression = text.substring(branch.start(2), branch.start(3)).strip();
                    addCondition(key(branch.group(1)), expression, line);
                    record(expression, line, inline, false);
                    String body = text.substring(branch.end()).strip();
                    if (body.isEmpty()) {
                        blocks.push(new Guard("if", line.start()));
                    } else {
                        inline = new Guard("if", line.start());
                        inline = inlineBody(body, line, inline);
                    }
                    continue;
                }
                if (lower.equals("else")) {
                    if (inline == null) {
                        popMatching("if");
                        blocks.push(new Guard("if", line.start()));
                    } else {
                        inline = new Guard("else", line.start());
                    }
                    addCondition("else", "", line);
                    continue;
                }
                Matcher compound = BRANCH.matcher(masked);
                if (compound.matches()) {
                    String kind = key(compound.group(1)).replaceAll("\\s+", " ");
                    String expression = text.substring(compound.start(2)).strip();
                    switch (kind) {
                        case "case" -> {
                            popMatching("case");
                            addCondition(kind, expression, line);
                            blocks.push(new Guard("case", line.start()));
                        }
                        case "loop" -> {
                            popMatching("do");
                            if (!expression.isEmpty()) {
                                addCondition(kind, expression, line);
                            }
                        }
                        default -> {
                            addCondition(kind, expression, line);
                            blocks.push(
                                    new Guard(
                                            kind.equals("select case") ? "select" : kind,
                                            line.start()));
                        }
                    }
                    record(expression, line, inline, false);
                    continue;
                }
                inline = inlineBody(text, line, inline);
            }
        }

        private Guard inlineBody(String text, CodeSpan line, Guard inline) {
            if (inline != null) {
                Matcher alternate = ELSE.matcher(CodeFacts.maskStrings(text));
                if (alternate.find()) {
                    record(text.substring(0, alternate.start()).strip(), line, inline, true);
                    addCondition("inline_else", "", line);
                    var elseGuard = new Guard("else", line.start());
                    record(text.substring(alternate.end()).strip(), line, elseGuard, true);
                    return elseGuard;
                }
            }
            record(text, line, inline, true);
            return inline;
        }

        private void popMatching(String kind) {
            if (kind.equals("select") && !blocks.isEmpty() && blocks.peek().kind().equals("case")) {
                blocks.pop();
            }
            if (!blocks.isEmpty() && blocks.peek().kind().equals(kind)) {
                blocks.pop();
            }
        }

        private void addCondition(String kind, String expression, CodeSpan span) {
            List<String> cues =
                    COMPARISON
                            .matcher(CodeFacts.maskStrings(expression))
                            .results()
                            .map(result -> result.group(1) + " " + result.group(2))
                            .toList();
            String detail =
                    SECRET_ASSIGNMENT.matcher(CodeFacts.maskStrings(expression)).find()
                            ? STRING_LITERAL.matcher(expression).replaceAll("[redacted]")
                            : expression;
            conditions.add(
                    new Condition(kind, detail, cues, sourceEvidence(unit, span, "observed")));
        }

        private void record(String text, CodeSpan span, Guard inline, boolean statement) {
            String masked = CodeFacts.maskStrings(text);
            int equals = statement ? topLevelEquals(masked) : -1;
            String lhs =
                    equals < 0
                            ? null
                            : text.substring(0, equals)
                                    .strip()
                                    .replaceFirst("(?i)^(Set|Let)\\s+", "");
            if (lhs != null && !validLhs(lhs)) {
                lhs = null;
                equals = -1;
            }
            String rhs =
                    equals < 0 ? null : assignmentValue(lhs, text.substring(equals + 1).strip());
            var guards = new ArrayList<Integer>();
            blocks.descendingIterator().forEachRemaining(guard -> guards.add(guard.line()));
            if (inline != null) {
                guards.add(inline.line());
            }
            List<Integer> guardLines = List.copyOf(guards);
            lineGuards.putIfAbsent(span.start(), guardLines);
            if (lhs != null) {
                effects.add(
                        new Effect(
                                "assignment",
                                lhs,
                                rhs,
                                guardLines,
                                sourceEvidence(unit, span, "observed")));
            }
            Matcher member = CONTROL_MEMBER.matcher(masked);
            while (member.find()) {
                for (Node node : nodes.getOrDefault(key(member.group(1)), List.of())) {
                    String index =
                            member.group(2) == null
                                    ? null
                                    : text.substring(member.start(2), member.end(2)).strip();
                    Integer fixedIndex = integer(index);
                    if (fixedIndex != null && !fixedIndex.equals(node.index())) {
                        continue;
                    }
                    Access access =
                            access(
                                    text,
                                    masked,
                                    member,
                                    node,
                                    index,
                                    lhs,
                                    rhs,
                                    equals,
                                    guardLines,
                                    span,
                                    statement);
                    accesses.computeIfAbsent(node.line(), ignored -> new ArrayList<>()).add(access);
                }
            }
        }

        private Access access(
                String text,
                String masked,
                Matcher member,
                Node node,
                String index,
                String lhs,
                String rhs,
                int equals,
                List<Integer> guards,
                CodeSpan span,
                boolean statement) {
            String name = member.group(3);
            String memberKey = key(name);
            int argumentStart = member.end();
            while (argumentStart < masked.length()
                    && Character.isWhitespace(masked.charAt(argumentStart))) {
                argumentStart++;
            }
            List<String> args = List.of();
            if (argumentStart < masked.length() && masked.charAt(argumentStart) == '(') {
                int argumentEnd = closingParenthesis(masked, argumentStart);
                if (argumentEnd > argumentStart + 1) {
                    args = splitAt(text.substring(argumentStart + 1, argumentEnd), ',');
                }
            }
            boolean write =
                    equals >= 0
                            && member.start() < equals
                            && key(masked.substring(0, member.start()).strip())
                                    .matches("(?:set|let)?");
            boolean invocation =
                    statement
                            && equals < 0
                            && key(masked.substring(0, member.start()).strip()).matches("(?:call)?")
                            && (args.isEmpty()
                                    || Set.of(
                                                    "additem",
                                                    "removeitem",
                                                    "clear",
                                                    "setfocus",
                                                    "refresh",
                                                    "move")
                                            .contains(memberKey));
            String row = null;
            String column = null;
            if (node.grid() && "textmatrix".equals(memberKey) && args.size() == 2) {
                row = args.get(0).strip();
                column = args.get(1).strip();
            } else if (node.grid()
                    && Set.of("colwidth", "colalignment", "coldata").contains(memberKey)
                    && args.size() == 1) {
                column = args.getFirst().strip();
            }
            String operation = write ? "write" : invocation ? "call_candidate" : "read";
            if (write && "0".equals(row) && rhs != null && STRING_LITERAL.matcher(rhs).matches()) {
                operation = "header_candidate";
            }
            Matcher conversion = CONVERSION.matcher(masked.substring(0, member.start()));
            return new Access(
                    node.name(),
                    index,
                    name,
                    operation,
                    row,
                    column,
                    integer(column),
                    rhs,
                    write ? null : lhs,
                    conversion.find() ? conversion.group(1) : null,
                    guards,
                    procedure.name(),
                    sourceEvidence(
                            unit,
                            span,
                            operation.endsWith("candidate")
                                            || node.index() != null && integer(index) == null
                                    ? "inferred"
                                    : "observed"));
        }

        Scenario scenario() {
            for (var finding : unit.code().findings()) {
                if (procedure.name().equalsIgnoreCase(finding.procedure())
                        && finding.line() >= procedure.lineStart()
                        && finding.line() <= procedure.lineEnd()
                        && SCENARIO_FINDINGS.contains(finding.kind())) {
                    String detail =
                            switch (finding.kind()) {
                                case "DB_IO", "EXTERNAL_IO" -> null;
                                default -> assignmentValue(finding.target(), finding.detail());
                            };
                    effects.add(
                            new Effect(
                                    key(finding.kind()),
                                    finding.target(),
                                    detail,
                                    lineGuards.getOrDefault(finding.line(), List.of()),
                                    evidence(
                                            unit,
                                            finding.line(),
                                            finding.line(),
                                            finding.source(),
                                            "CALL".equals(finding.kind())
                                                    ? "candidate"
                                                    : "observed")));
                }
            }
            for (var transition : unit.code().transitions()) {
                if (procedure.name().equalsIgnoreCase(transition.procedure())
                        && transition.line() >= procedure.lineStart()
                        && transition.line() <= procedure.lineEnd()) {
                    effects.add(
                            new Effect(
                                    "screen_transition",
                                    transition.target(),
                                    (transition.action() + " " + transition.modality()).strip(),
                                    lineGuards.getOrDefault(transition.line(), List.of()),
                                    evidence(
                                            unit,
                                            transition.line(),
                                            transition.line(),
                                            transition.source(),
                                            "observed")));
                }
            }
            effects.sort(
                    java.util.Comparator.comparingInt(effect -> effect.evidence().lineStart()));
            return new Scenario(
                    procedure.event() ? "event_entry" : "supporting_procedure",
                    procedure,
                    List.copyOf(conditions),
                    List.copyOf(effects),
                    evidence(
                            unit,
                            procedure.lineStart(),
                            procedure.lineEnd(),
                            procedure.source(),
                            "observed"));
        }
    }

    private record Guard(String kind, int line) {}

    private static List<String> splitAt(String text, char delimiter) {
        String masked = CodeFacts.maskStrings(text);
        var parts = new ArrayList<String>();
        int start = 0;
        int depth = 0;
        for (int i = 0; i < masked.length(); i++) {
            char character = masked.charAt(i);
            if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth--;
            } else if (character == delimiter
                    && depth == 0
                    && (delimiter != ':'
                            || i + 1 == masked.length()
                            || masked.charAt(i + 1) != '=')) {
                parts.add(text.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    private static int topLevelEquals(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            switch (text.charAt(i)) {
                case '(' -> depth++;
                case ')' -> depth--;
                case '=' -> {
                    if (depth == 0 && (i == 0 || "<>:".indexOf(text.charAt(i - 1)) < 0)) {
                        return i;
                    }
                }
                default -> {}
            }
        }
        return -1;
    }

    private static boolean validLhs(String text) {
        StringBuilder outsideIndexers = new StringBuilder();
        int depth = 0;
        for (char character : CodeFacts.maskStrings(text).toCharArray()) {
            if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth--;
            } else if (depth == 0) {
                outsideIndexers.append(character);
            }
        }
        return depth == 0 && ASSIGNABLE.matcher(outsideIndexers.toString().strip()).matches();
    }

    private static String assignmentValue(String target, String value) {
        return target != null
                        && value != null
                        && SECRET_ASSIGNMENT.matcher(target).find()
                        && STRING_LITERAL.matcher(value).find()
                ? "[redacted]"
                : value;
    }

    private static int closingParenthesis(String masked, int start) {
        int depth = 0;
        for (int i = start; i < masked.length(); i++) {
            if (masked.charAt(i) == '(') {
                depth++;
            } else if (masked.charAt(i) == ')' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static String stripComment(String text) {
        int apostrophe = CodeFacts.maskStrings(text).indexOf('\'');
        return apostrophe < 0 ? text : text.substring(0, apostrophe);
    }

    private static Integer integer(String value) {
        if (value == null || !value.matches("[+-]?\\d{1,9}")) {
            return null;
        }
        return Integer.valueOf(value);
    }

    private static String className(String type) {
        return key(type.substring(type.lastIndexOf('.') + 1));
    }

    private static String key(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private static Pattern pattern(String expression) {
        return CodeFacts.pattern(expression);
    }

    private static Evidence sourceEvidence(UnitSource unit, CodeSpan span, String status) {
        return evidence(unit, span.start(), span.end(), "source_pattern", status);
    }

    private static Evidence evidence(
            UnitSource unit, int start, int end, String extraction, String status) {
        return new Evidence(unit.sourceFile(), start, end, extraction, status);
    }
}
