package vb6rosetta;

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
import vb6rosetta.ScreenIr.Tabs;
import vb6rosetta.ScreenIr.Warning;

final class FormParser {
    private static final Pattern BEGIN = Pattern.compile("(?i)Begin\\s+([^\\s=]+)\\s+([^\\s=]+)");
    private static final Pattern PROPERTY = Pattern.compile("([^\\s=]+)\\s*=\\s*(.*)");
    private static final Pattern TAB_MEMBER =
            Pattern.compile("tab\\((\\d+)\\)\\.control\\(\\d+\\)");
    private static final Pattern TAB_CAPTION = Pattern.compile("tabcaption\\((\\d+)\\)");
    private static final Pattern RESOURCE =
            Pattern.compile("(?i)\"(?:[^\"]|\"\")+\\.frx\"\\s*:\\s*&?H?[0-9a-f]+");
    private static final String SSTAB = "tabdlg.sstab";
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
                    "msflexgridlib.msflexgrid");

    ScreenIr parse(List<String> lines, String sourceName) {
        List<Warning> warnings = new ArrayList<>();
        Node root = readHeader(lines, warnings);
        String scale = root.value("scalemode");
        Integer scaleMode = scale == null ? Integer.valueOf(1) : integer(scale);
        boolean twips = Integer.valueOf(1).equals(scaleMode);
        if (!twips) {
            warnings.add(
                    new Warning(
                            root.propertyLine("scalemode"),
                            root.name,
                            "ScaleMode の座標単位を確定できないため、直下の配置は項目一覧で確認してください。"));
        }
        var form =
                new ScreenIr.Form(
                        root.name,
                        root.text("caption", root.name),
                        scaleMode,
                        root.number("clientwidth"),
                        root.number("clientheight"),
                        findResources(root, warnings));
        var controls =
                root.children.stream()
                        .map(child -> toControl(child, twips, null, 0, warnings))
                        .toList();
        return new ScreenIr(new ScreenIr.Meta(sourceName, List.copyOf(warnings)), form, controls);
    }

    private Node readHeader(List<String> lines, List<Warning> warnings) {
        Deque<Node> controls = new ArrayDeque<>();
        int propertyDepth = 0;
        for (int offset = 0; offset < lines.size(); offset++) {
            int lineNumber = offset + 1;
            String line = stripComment(lines.get(offset)).strip();
            if (line.isEmpty()) {
                continue;
            }
            String keyword = line.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            if ("beginproperty".equals(keyword) && !controls.isEmpty()) {
                propertyDepth++;
                continue;
            }
            if (propertyDepth != 0) {
                if ("endproperty".equals(keyword)) {
                    propertyDepth--;
                } else if ("end".equals(keyword) && "end".equalsIgnoreCase(line)) {
                    throw new IllegalArgumentException(
                            "L%d — BeginProperty の閉じ位置を確定できません。".formatted(lineNumber));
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
                    if (!"vb.form".equals(node.typeKey())) {
                        throw new IllegalArgumentException(
                                "L%d — ルートは VB.Form を指定してください。".formatted(lineNumber));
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
                if (controls.isEmpty()) {
                    return node;
                }
                continue;
            }
            Node current = controls.peek();
            var property = PROPERTY.matcher(line);
            if (property.matches()) {
                String key = property.group(1).toLowerCase(Locale.ROOT);
                current.properties.put(key, new Property(property.group(2), lineNumber));
            } else {
                warnings.add(new Warning(lineNumber, current.name, "画面プロパティを読み取れません。"));
            }
        }
        if (!controls.isEmpty()) {
            throw new IllegalArgumentException(
                    "L%d — フォーム定義の対応する End が見つかりません。".formatted(controls.getLast().line));
        }
        throw new IllegalArgumentException("VB.Form の画面定義が見つかりません。");
    }

    private Control toControl(
            Node node, boolean twips, Integer tabPage, int leftAdjustment, List<Warning> warnings) {
        String type = node.typeKey();
        if (!RENDERED_TYPES.contains(type)) {
            warnings.add(new Warning(node.line, node.name, "未対応のコントロール型 — " + node.type));
        }
        List<String> resources = findResources(node, warnings);
        var properties = new LinkedHashMap<String, String>();
        node.properties.forEach((key, property) -> properties.put(key, unquote(property.value())));
        Integer left = node.number("left");
        if (left != null) {
            left += leftAdjustment;
        }
        Bounds bounds =
                twips
                        ? new Bounds(
                                left,
                                node.number("top"),
                                node.number("width"),
                                node.number("height"))
                        : null;
        Tabs tabs = null;
        List<Control> children;
        if (SSTAB.equals(type)) {
            TabLayout layout = tabLayout(node, warnings);
            tabs = layout.tabs();
            children = new ArrayList<>();
            for (Node child : node.children) {
                Integer page = layout.members().get(child.key());
                if (page == null) {
                    warnings.add(new Warning(child.line, child.name, "SSTab の所属ページを特定できません。"));
                }
                children.add(
                        toControl(
                                child,
                                true,
                                page,
                                tabAdjustment(node, child, page, tabs.activePage()),
                                warnings));
            }
        } else {
            boolean childTwips =
                    "vb.frame".equals(type)
                            || (twips && node.value("scalemode") == null)
                            || Integer.valueOf(1).equals(node.number("scalemode"));
            children =
                    node.children.stream()
                            .map(child -> toControl(child, childTwips, null, 0, warnings))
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
                properties,
                tabs,
                resources,
                children);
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
        return Math.abs(rawLeft + TAB_SHIFT) <= width ? TAB_SHIFT : 0;
    }

    private TabLayout tabLayout(Node node, List<Warning> warnings) {
        Map<Integer, String> labels = new HashMap<>();
        Map<String, Integer> members = new HashMap<>();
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
            boolean isCaption = caption.matches();
            if (!isCaption && !member.matches()) {
                continue;
            }
            Integer page = integer(isCaption ? caption.group(1) : member.group(1));
            int line = entry.getValue().line();
            if (page == null || page >= MAX_TABS) {
                warnings.add(new Warning(line, node.name, "対応範囲外のタブ番号です。"));
                continue;
            }
            count = Math.max(count, page + 1);
            String value = unquote(entry.getValue().value());
            if (isCaption) {
                labels.put(page, value);
            } else {
                String controlKey = key(value);
                if (!children.contains(controlKey)) {
                    warnings.add(new Warning(line, node.name, "所属コントロールが見つかりません — " + value));
                } else {
                    Integer previous = members.putIfAbsent(controlKey, page);
                    if (previous != null && !previous.equals(page)) {
                        warnings.add(new Warning(line, node.name, "所属ページが重複しています — " + value));
                    }
                }
            }
        }
        Integer selected = node.number("tab");
        int active = selected != null && selected >= 0 && selected < count ? selected : 0;
        List<String> captions = new ArrayList<>(count);
        for (int page = 0; page < count; page++) {
            captions.add(labels.getOrDefault(page, "タブ " + (page + 1)));
        }
        return new TabLayout(new Tabs(active, captions), members);
    }

    private List<String> findResources(Node node, List<Warning> warnings) {
        List<String> resources = new ArrayList<>();
        node.properties.forEach(
                (key, property) -> {
                    if (RESOURCE.matcher(property.value()).matches()) {
                        resources.add(key);
                        warnings.add(
                                new Warning(property.line(), node.name, "FRX 参照を代替表示します — " + key));
                    }
                });
        return resources;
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

    private static String key(String identifier) {
        return identifier.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private record Property(String value, int line) {}

    private record TabLayout(Tabs tabs, Map<String, Integer> members) {}

    private static final class Node {
        final String type;
        final String name;
        final int line;
        final Map<String, Property> properties = new LinkedHashMap<>();
        final List<Node> children = new ArrayList<>();

        Node(String type, String name, int line) {
            this.type = type;
            this.name = name;
            this.line = line;
        }

        String typeKey() {
            return type.toLowerCase(Locale.ROOT);
        }

        String key() {
            Integer index = number("index");
            return FormParser.key(index == null ? name : "%s(%d)".formatted(name, index));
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

        int propertyLine(String property) {
            Property entry = properties.get(property);
            return entry == null ? line : entry.line();
        }
    }
}
