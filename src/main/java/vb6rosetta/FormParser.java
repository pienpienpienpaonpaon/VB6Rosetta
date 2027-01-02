package vb6rosetta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.DataBinding;
import vb6rosetta.ScreenIr.Font;
import vb6rosetta.ScreenIr.Menu;
import vb6rosetta.ScreenIr.PropertyBlock;
import vb6rosetta.ScreenIr.ResourceReference;
import vb6rosetta.ScreenIr.Tabs;
import vb6rosetta.ScreenIr.Warning;

final class FormParser {
    private static final Pattern BEGIN = Pattern.compile("(?i)Begin\\s+([^\\s=]+)\\s+([^\\s=]+)");
    private static final Pattern BEGIN_PROPERTY =
            Pattern.compile("(?i)BeginProperty\\s+([^\\s=]+)(?:\\s+.*)?");
    private static final Pattern VBA_ROOT = Pattern.compile("(?i)\\{[0-9a-f-]{36}\\}");
    private static final Pattern PROPERTY = Pattern.compile("([^\\s=]+)\\s*=\\s*(.*)");
    private static final Pattern TAB_MEMBER =
            Pattern.compile("tab\\((\\d+)\\)\\.control\\((\\d+)\\)(\\.enabled)?");
    private static final Pattern TAB_CAPTION = Pattern.compile("tabcaption\\((\\d+)\\)");
    private static final Pattern TAB_ENABLED =
            Pattern.compile("tabenabled\\((\\d+)\\)|tab\\((\\d+)\\)\\.enabled");
    private static final Pattern TAB_CONTAINER_ENABLED =
            Pattern.compile("tab\\((\\d+)\\)\\.controlenabled");
    private static final Pattern RESOURCE =
            Pattern.compile(
                    "(?i)\"((?:[^\"]|\"\")+\\.(?:frx|ctx))\"\\s*:\\s*((?:&?H)?[0-9a-f]+)&?");
    private static final String SSTAB = "tabdlg.sstab";
    private static final String MENU = "vb.menu";
    private static final int TAB_SHIFT = 75_000;
    private static final int MAX_TABS = 256;
    static final Set<String> RENDERED_TYPES =
            Set.of(
                    "vb.label",
                    "vb.commandbutton",
                    "vb.textbox",
                    "vb.checkbox",
                    "vb.optionbutton",
                    "vb.combobox",
                    "vb.frame",
                    SSTAB,
                    "msflexgridlib.msflexgrid",
                    "mscomctl2.dtpicker",
                    "mscomctllib.statusbar",
                    "mscomctllib.toolbar",
                    "msadodclib.adodc");

    ScreenIr parse(List<String> lines, String sourceName) {
        return parse(lines, sourceName, null).screen();
    }

    ParsedForm parse(List<String> lines, String sourceName, Path sourceFile) {
        List<Warning> warnings = new ArrayList<>();
        Header header = readHeader(lines, warnings);
        Node root = header.root();
        var context = new FormContext(root, sourceFile, warnings);
        String scale = root.value("scalemode");
        Integer scaleMode = scale == null ? Integer.valueOf(1) : integer(scale);
        String unit = scaleUnit(scaleMode);
        if (unit == null) {
            warnings.add(
                    new Warning(
                            root.propertyLine("scalemode"),
                            root.name,
                            "実行時の ScaleMode を識別できません — " + scale));
        }
        List<ResourceReference> resources = findResources(root, context);
        var form =
                new ScreenIr.Form(
                        root.name,
                        root.text("caption", root.name),
                        scaleMode,
                        root.number("clientwidth"),
                        root.number("clientheight"),
                        resourceProperties(resources),
                        root.type,
                        Boolean.TRUE.equals(root.flag("mdichild")),
                        new ScreenIr.RuntimeScale(
                                scaleMode,
                                unit,
                                root.value("scaleleft"),
                                root.value("scaletop"),
                                root.value("scalewidth"),
                                root.value("scaleheight")),
                        font(root),
                        root.children.stream()
                                .filter(child -> MENU.equals(child.typeKey()))
                                .map(FormParser::toMenu)
                                .toList(),
                        resources);
        var controls =
                root.children.stream()
                        .filter(child -> !MENU.equals(child.typeKey()))
                        .map(child -> toControl(child, null, 0, null, true, context))
                        .toList();
        var screen =
                new ScreenIr(new ScreenIr.Meta(sourceName, List.copyOf(warnings)), form, controls);
        return new ParsedForm(screen, header.codeStartLine());
    }

    private Header readHeader(List<String> lines, List<Warning> warnings) {
        Deque<Node> controls = new ArrayDeque<>();
        Deque<Block> blocks = new ArrayDeque<>();
        for (int offset = 0; offset < lines.size(); offset++) {
            int lineNumber = offset + 1;
            String line = stripComment(lines.get(offset)).strip();
            if (line.isEmpty()) {
                continue;
            }
            String keyword = line.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            if ("beginproperty".equals(keyword) && !controls.isEmpty()) {
                var declaration = BEGIN_PROPERTY.matcher(line);
                if (!declaration.matches()) {
                    throw new IllegalArgumentException(
                            "L%d — BeginProperty の定義を読み取れません。".formatted(lineNumber));
                }
                var block = new Block(declaration.group(1), lineNumber);
                if (blocks.isEmpty()) {
                    controls.peek().blocks.add(block);
                } else {
                    blocks.peek().children.add(block);
                }
                blocks.push(block);
                continue;
            }
            if (!blocks.isEmpty()) {
                if ("endproperty".equals(keyword)) {
                    blocks.pop();
                } else if ("end".equals(keyword) && "end".equalsIgnoreCase(line)) {
                    throw new IllegalArgumentException(
                            "L%d — BeginProperty の閉じ位置を確定できません。".formatted(lineNumber));
                } else {
                    readProperty(
                            line, lineNumber, blocks.peek().properties, controls.peek(), warnings);
                }
                continue;
            }
            if ("begin".equals(keyword)) {
                var declaration = BEGIN.matcher(line);
                if (!declaration.matches()) {
                    throw new IllegalArgumentException(
                            "L%d — Begin の定義を読み取れません。".formatted(lineNumber));
                }
                Node node = new Node(declaration.group(1), declaration.group(2), lineNumber);
                if (controls.isEmpty()) {
                    if (VBA_ROOT.matcher(node.type).matches()) {
                        throw new IllegalArgumentException(
                                "L%d — VBA UserForm の GUID 形式ルートは対象外です。".formatted(lineNumber));
                    }
                    if (!"vb.form".equals(node.typeKey())
                            && !"vb.mdiform".equals(node.typeKey())
                            && !"vb.usercontrol".equals(node.typeKey())) {
                        throw new IllegalArgumentException(
                                "L%d — ルートは VB.Form、VB.MDIForm または VB.UserControl を指定してください。"
                                        .formatted(lineNumber));
                    }
                } else {
                    controls.peek().children.add(node);
                }
                controls.push(node);
                continue;
            }
            if ("attribute".equals(keyword)) {
                break;
            }
            if (controls.isEmpty()) {
                continue;
            }
            if ("end".equalsIgnoreCase(line)) {
                Node node = controls.pop();
                node.endLine = lineNumber;
                if (controls.isEmpty()) {
                    return new Header(node, lineNumber + 1);
                }
                continue;
            }
            Node current = controls.peek();
            readProperty(line, lineNumber, current.properties, current, warnings);
        }
        if (!controls.isEmpty()) {
            throw new IllegalArgumentException(
                    "L%d — フォーム定義の対応する End が見つかりません。".formatted(controls.getLast().line));
        }
        throw new IllegalArgumentException("VB.Form、VB.MDIForm または VB.UserControl の画面定義が見つかりません。");
    }

    private void readProperty(
            String line,
            int lineNumber,
            Map<String, Property> properties,
            Node control,
            List<Warning> warnings) {
        var property = PROPERTY.matcher(line);
        if (property.matches()) {
            String key = property.group(1).toLowerCase(Locale.ROOT);
            properties.put(key, new Property(property.group(2), lineNumber));
        } else {
            warnings.add(new Warning(lineNumber, control.name, "画面プロパティを読み取れません。"));
        }
    }

    private Control toControl(
            Node node,
            Integer tabPage,
            int leftAdjustment,
            Boolean memberEnabled,
            boolean parentEnabled,
            FormContext context) {
        String type = node.typeKey();
        List<Warning> warnings = context.warnings;
        if (!RENDERED_TYPES.contains(type)) {
            warnings.add(new Warning(node.line, node.name, "未対応のコントロール型 — " + node.type));
        }
        List<ResourceReference> resources = findResources(node, context);
        Integer left = node.number("left");
        if (left != null) {
            left += leftAdjustment;
        }
        var bounds =
                new Bounds(left, node.number("top"), node.number("width"), node.number("height"));
        Boolean enabled = node.flag("enabled");
        boolean previewEnabled =
                parentEnabled
                        && !Boolean.FALSE.equals(enabled)
                        && !Boolean.FALSE.equals(memberEnabled);
        Tabs tabs = null;
        List<Control> children;
        if (SSTAB.equals(type)) {
            TabLayout layout = tabLayout(node, warnings);
            tabs = layout.tabs();
            children = new ArrayList<>();
            for (Node child : node.children) {
                TabMember member = layout.members().get(child.key());
                Integer page = member == null ? null : member.page();
                if (member == null) {
                    warnings.add(new Warning(child.line, child.name, "SSTab の所属ページを特定できません。"));
                }
                int ownPage = page == null ? tabs.activePage() : page;
                children.add(
                        toControl(
                                child,
                                page,
                                tabAdjustment(node, child, page, tabs.activePage()),
                                member == null ? null : layout.memberEnabled().get(member),
                                previewEnabled && tabs.enabled().get(ownPage),
                                context));
            }
        } else {
            children =
                    node.children.stream()
                            .map(child -> toControl(child, null, 0, null, previewEnabled, context))
                            .toList();
        }
        return new Control(
                node.name,
                node.type,
                node.number("index"),
                node.line,
                node.number("tabindex"),
                tabPage,
                bounds,
                rawProperties(node.properties),
                tabs,
                resourceProperties(resources),
                children,
                font(node),
                enabled,
                memberEnabled,
                previewEnabled,
                resources,
                dataBinding(node, context),
                node.blocks.stream().map(FormParser::toBlock).toList(),
                node.endLine);
    }

    private int tabAdjustment(Node tab, Node child, Integer page, int activePage) {
        Integer rawLeft = child.number("left");
        Integer width = tab.number("width");
        if (page == null
                || page == activePage
                || rawLeft == null
                || width == null
                || rawLeft > -TAB_SHIFT / 2) {
            return 0;
        }
        // An inactive page stores a left position shifted by -75000 twips.
        // Require the restored position to be within one panel width of zero.
        return Math.abs((long) rawLeft + TAB_SHIFT) <= width ? TAB_SHIFT : 0;
    }

    private TabLayout tabLayout(Node node, List<Warning> warnings) {
        Map<Integer, String> labels = new HashMap<>();
        Map<String, TabMember> members = new HashMap<>();
        Map<TabMember, Boolean> memberEnabled = new HashMap<>();
        Map<Integer, Boolean> pageEnabled = new HashMap<>();
        Map<Integer, Boolean> savedControlEnabled = new HashMap<>();
        Set<String> children = Set.copyOf(node.children.stream().map(Node::key).toList());
        Integer declaredTabs = node.number("tabs");
        int count = declaredTabs == null ? 1 : Math.clamp(declaredTabs, 1, MAX_TABS);
        if (declaredTabs != null && declaredTabs != count) {
            warnings.add(
                    new Warning(
                            node.propertyLine("tabs"), node.name, "対応範囲外のタブ数 — " + declaredTabs));
        }
        for (var entry : node.properties.entrySet()) {
            var caption = TAB_CAPTION.matcher(entry.getKey());
            var member = TAB_MEMBER.matcher(entry.getKey());
            var enabled = TAB_ENABLED.matcher(entry.getKey());
            var container = TAB_CONTAINER_ENABLED.matcher(entry.getKey());
            boolean isCaption = caption.matches();
            boolean isMember = member.matches();
            boolean isEnabled = enabled.matches();
            boolean isContainer = container.matches();
            if (!isCaption && !isMember && !isEnabled && !isContainer) {
                continue;
            }
            String number =
                    isCaption
                            ? caption.group(1)
                            : isMember
                                    ? member.group(1)
                                    : isContainer ? container.group(1) : enabled.group(1);
            Integer page = integer(number != null ? number : enabled.group(2));
            int line = entry.getValue().line();
            if (page == null || page >= MAX_TABS) {
                warnings.add(new Warning(line, node.name, "対応範囲外のタブ番号です。"));
                continue;
            }
            count = Math.max(count, page + 1);
            String value = unquote(entry.getValue().value());
            if (isCaption) {
                labels.put(page, value);
            } else if (isEnabled) {
                pageEnabled.put(page, flag(value));
            } else if (isContainer) {
                savedControlEnabled.put(page, flag(value));
            } else {
                var position = new TabMember(page, member.group(2));
                if (member.group(3) != null) {
                    memberEnabled.put(position, flag(value));
                    continue;
                }
                String controlKey = key(value);
                if (!children.contains(controlKey)) {
                    warnings.add(new Warning(line, node.name, "所属コントロールが見つかりません — " + value));
                } else {
                    TabMember previous = members.putIfAbsent(controlKey, position);
                    if (previous != null && previous.page() != page) {
                        warnings.add(new Warning(line, node.name, "所属ページが重複しています — " + value));
                    }
                }
            }
        }
        Integer selected = node.number("tab");
        int active = selected != null && selected >= 0 && selected < count ? selected : 0;
        List<String> captions = new ArrayList<>(count);
        List<Boolean> enabled = new ArrayList<>(count);
        List<Boolean> saved = new ArrayList<>(count);
        for (int page = 0; page < count; page++) {
            captions.add(labels.getOrDefault(page, "タブ " + (page + 1)));
            enabled.add(!Boolean.FALSE.equals(pageEnabled.get(page)));
            saved.add(savedControlEnabled.get(page));
        }
        return new TabLayout(new Tabs(active, captions, enabled, saved), members, memberEnabled);
    }

    private static String scaleUnit(Integer mode) {
        if (mode == null) {
            return null;
        }
        return switch (mode) {
            case 0 -> "user";
            case 1 -> "twips";
            case 2 -> "points";
            case 3 -> "pixels";
            case 4 -> "characters";
            case 5 -> "inches";
            case 6 -> "millimeters";
            case 7 -> "centimeters";
            default -> null;
        };
    }

    private static Menu toMenu(Node node) {
        return new Menu(
                node.name,
                node.text("caption", node.name),
                node.number("index"),
                node.line,
                node.flag("enabled"),
                node.flag("visible"),
                node.flag("checked"),
                node.children.stream()
                        .filter(child -> MENU.equals(child.typeKey()))
                        .map(FormParser::toMenu)
                        .toList());
    }

    private static Font font(Node node) {
        for (Block block : node.blocks) {
            if (block.name.equalsIgnoreCase("font")) {
                var props = rawProperties(block.properties);
                return new Font(
                        props.get("name"),
                        positiveDecimal(props.get("size")),
                        integer(props.get("charset")),
                        integer(props.get("weight")),
                        flag(props.get("underline")),
                        flag(props.get("italic")),
                        flag(props.get("strikethrough")));
            }
        }
        return null;
    }

    private static Double positiveDecimal(String value) {
        if (value == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) && parsed > 0 ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static Map<String, String> rawProperties(Map<String, Property> properties) {
        var raw = new LinkedHashMap<String, String>();
        properties.forEach((key, property) -> raw.put(key, unquote(property.value())));
        return raw;
    }

    private static PropertyBlock toBlock(Block block) {
        return new PropertyBlock(
                block.name,
                block.line,
                rawProperties(block.properties),
                block.children.stream().map(FormParser::toBlock).toList());
    }

    private List<ResourceReference> findResources(Node node, FormContext context) {
        List<ResourceReference> resources = new ArrayList<>();
        findResources(node, node.properties, "", context, resources);
        for (Block block : node.blocks) {
            findBlockResources(node, block, "", context, resources);
        }
        return resources;
    }

    private void findBlockResources(
            Node node,
            Block block,
            String prefix,
            FormContext context,
            List<ResourceReference> resources) {
        String blockPrefix = prefix + block.name + ".";
        findResources(node, block.properties, blockPrefix, context, resources);
        for (Block child : block.children) {
            findBlockResources(node, child, blockPrefix, context, resources);
        }
    }

    private void findResources(
            Node node,
            Map<String, Property> properties,
            String prefix,
            FormContext context,
            List<ResourceReference> resources) {
        properties.forEach(
                (key, property) -> {
                    var resource = RESOURCE.matcher(property.value());
                    if (resource.matches()) {
                        String name = resource.group(1).replace("\"\"", "\"");
                        String offset = resource.group(2);
                        Boolean exists = context.resourceExists(name);
                        String path = prefix + key;
                        resources.add(
                                new ResourceReference(path, name, offset, property.line(), exists));
                        String kind =
                                name.toLowerCase(Locale.ROOT).endsWith(".ctx") ? "CTX" : "FRX";
                        String message =
                                Boolean.FALSE.equals(exists)
                                        ? kind + " ファイルが見つかりません"
                                        : kind + " 参照を代替表示します";
                        context.warnings.add(
                                new Warning(
                                        property.line(),
                                        node.name,
                                        "%s — %s (%s:%s)".formatted(message, path, name, offset)));
                    }
                });
    }

    private static List<String> resourceProperties(List<ResourceReference> references) {
        return references.stream().map(ResourceReference::property).toList();
    }

    private static DataBinding dataBinding(Node node, FormContext context) {
        String source = node.text("datasource", null);
        String field = node.text("datafield", null);
        if ((source == null || source.isBlank()) && (field == null || field.isBlank())) {
            return null;
        }
        int line =
                node.value("datasource") == null
                        ? node.propertyLine("datafield")
                        : node.propertyLine("datasource");
        String local = source == null ? "" : key(source);
        String qualifier = key(context.rootName) + ".";
        if (local.startsWith(qualifier)) {
            local = local.substring(qualifier.length());
        }
        List<Node> candidates = context.controls.getOrDefault(local, List.of());
        Node target = candidates.size() == 1 ? candidates.getFirst() : null;
        if (target == null || target == node) {
            context.warnings.add(
                    new Warning(
                            line,
                            node.name,
                            "DataSource の参照先を特定できません — "
                                    + (source == null || source.isBlank() ? "指定なし" : source)));
            return new DataBinding(source, field, line, null, null, null);
        }
        return new DataBinding(source, field, line, target.indexedName(), target.type, target.line);
    }

    private static String stripComment(String line) {
        boolean quoted = false;
        for (int position = 0; position < line.length(); position++) {
            char character = line.charAt(position);
            if (character == '"') {
                quoted = !quoted;
            } else if (character == '\'' && !quoted) {
                return line.substring(0, position);
            }
        }
        return line;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return value;
    }

    private static Integer integer(String value) {
        if (value == null || !value.matches("[+-]?\\d+")) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static Boolean flag(String value) {
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        Integer number = integer(value);
        return number == null ? null : number != 0;
    }

    private static String key(String identifier) {
        return identifier.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private record Property(String value, int line) {}

    record ParsedForm(ScreenIr screen, int codeStartLine) {}

    private record Header(Node root, int codeStartLine) {}

    private record TabMember(int page, String index) {}

    private record TabLayout(
            Tabs tabs, Map<String, TabMember> members, Map<TabMember, Boolean> memberEnabled) {}

    private static final class FormContext {
        final String rootName;
        final Path directory;
        final Map<String, List<Node>> controls = new HashMap<>();
        final Map<String, Boolean> resourceFiles = new HashMap<>();
        final List<Warning> warnings;

        FormContext(Node root, Path source, List<Warning> warnings) {
            rootName = root.name;
            directory = source == null ? null : source.toAbsolutePath().getParent();
            this.warnings = warnings;
            for (Node control : root.children) {
                index(control);
            }
        }

        private void index(Node control) {
            if (!MENU.equals(control.typeKey())) {
                controls.computeIfAbsent(control.key(), unused -> new ArrayList<>()).add(control);
                control.children.forEach(this::index);
            }
        }

        Boolean resourceExists(String filename) {
            return directory == null
                    ? null
                    : resourceFiles.computeIfAbsent(filename, this::checkResource);
        }

        private boolean checkResource(String filename) {
            try {
                String portablePath = filename.replace('\\', '/');
                if (portablePath.contains(":")) {
                    return false;
                }
                Path relative = Path.of(portablePath).normalize();
                if (relative.isAbsolute() || relative.startsWith("..")) {
                    return false;
                }
                Path current = directory;
                for (Path part : relative) {
                    Path next = current.resolve(part);
                    if (!Files.exists(next)) {
                        try (var entries = Files.list(current)) {
                            next =
                                    entries.filter(
                                                    entry ->
                                                            entry.getFileName()
                                                                    .toString()
                                                                    .equalsIgnoreCase(
                                                                            part.toString()))
                                            .sorted()
                                            .findFirst()
                                            .orElse(null);
                        }
                    }
                    if (next == null) {
                        return false;
                    }
                    current = next;
                }
                return Files.isRegularFile(current);
            } catch (IOException | InvalidPathException error) {
                return false;
            }
        }
    }

    private static final class Block {
        final String name;
        final int line;
        final Map<String, Property> properties = new LinkedHashMap<>();
        final List<Block> children = new ArrayList<>();

        Block(String name, int line) {
            this.name = name;
            this.line = line;
        }
    }

    private static final class Node {
        final String type;
        final String name;
        final int line;
        int endLine;
        final Map<String, Property> properties = new LinkedHashMap<>();
        final List<Node> children = new ArrayList<>();
        final List<Block> blocks = new ArrayList<>();

        Node(String type, String name, int line) {
            this.type = type;
            this.name = name;
            this.line = line;
            this.endLine = line;
        }

        String typeKey() {
            return type.toLowerCase(Locale.ROOT);
        }

        String key() {
            return FormParser.key(indexedName());
        }

        String indexedName() {
            Integer index = number("index");
            return index == null ? name : "%s(%d)".formatted(name, index);
        }

        String value(String property) {
            Property entry = properties.get(property);
            return entry == null ? null : entry.value();
        }

        String text(String property, String fallback) {
            String value = value(property);
            return value == null ? fallback : unquote(value);
        }

        Integer number(String property) {
            return integer(value(property));
        }

        Boolean flag(String property) {
            return FormParser.flag(value(property));
        }

        int propertyLine(String property) {
            Property entry = properties.get(property);
            return entry == null ? line : entry.line();
        }
    }
}
