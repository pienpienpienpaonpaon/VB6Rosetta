package vb6rosetta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.Font;
import vb6rosetta.ScreenIr.Menu;
import vb6rosetta.ScreenIr.ResourceReference;

final class XamlRenderer {
    private static final Set<String> GRID_TYPES =
            Set.of(
                    "msflexgrid",
                    "mshflexgrid",
                    "datagrid",
                    "dbgrid",
                    "vsflexgrid",
                    "vsflexgridl",
                    "vsflexgridpro",
                    "vbflxgrd");
    private static final Set<String> TAB_STOPS =
            Set.of(
                    "vb.commandbutton",
                    "vb.textbox",
                    "vb.checkbox",
                    "vb.optionbutton",
                    "vb.combobox",
                    "vb.listbox",
                    "vb.hscrollbar",
                    "vb.vscrollbar",
                    "tabdlg.sstab");

    // Draw the headers above the content so the Canvas origin stays at the outer VB6 bounds.
    private static final String CONTAINER_STYLES =
            """
              <{ROOT}.Resources>
                <Style x:Key="Vb6Frame" TargetType="GroupBox">
                  <Setter Property="Template">
                    <Setter.Value>
                      <ControlTemplate TargetType="GroupBox">
                        <Grid ClipToBounds="True">
                          <Border Margin="0,7,0,0" BorderBrush="Gray" BorderThickness="1" />
                          <ContentPresenter />
                          <ContentPresenter ContentSource="Header" RecognizesAccessKey="True"
                                            Margin="6,0,0,0" HorizontalAlignment="Left" VerticalAlignment="Top" />
                        </Grid>
                      </ControlTemplate>
                    </Setter.Value>
                  </Setter>
                </Style>
                <Style x:Key="Vb6Tabs" TargetType="TabControl">
                  <Setter Property="Template">
                    <Setter.Value>
                      <ControlTemplate TargetType="TabControl">
                        <Grid ClipToBounds="True">
                          <Border BorderBrush="Gray" BorderThickness="1" />
                          <ContentPresenter x:Name="PART_SelectedContentHost" ContentSource="SelectedContent" />
                          <TabPanel IsItemsHost="True" VerticalAlignment="Top" />
                        </Grid>
                      </ControlTemplate>
                    </Setter.Value>
                  </Setter>
                </Style>
              </{ROOT}.Resources>
            """;

    record MigrationNote(String screen, String control, String detail) {}

    record ControlMapping(
            String name, String element, String status, Map<String, String> attributes) {}

    private final StringBuilder xaml = new StringBuilder();
    private final List<MigrationNote> notes = new ArrayList<>();
    private final Set<String> allocatedNames = new HashSet<>();
    private final Map<Control, String> controlNames = new IdentityHashMap<>();
    private final Map<String, String> projectUserControls;
    private final Map<Integer, ControlMapping> mappings = new LinkedHashMap<>();
    private final String screenName;
    private Map<String, String> mappedAttributes;
    private int depth;

    private XamlRenderer(String screenName, Map<String, String> projectUserControls) {
        this.screenName = screenName;
        Map<String, String> normalized = new HashMap<>();
        projectUserControls.forEach(
                (key, value) -> normalized.put(key.toLowerCase(Locale.ROOT), value));
        this.projectUserControls = Map.copyOf(normalized);
    }

    static List<MigrationNote> render(ScreenIr screen, Path output) throws IOException {
        return render(screen, output, Map.of());
    }

    static List<MigrationNote> render(
            ScreenIr screen, Path output, Map<String, String> projectUserControls)
            throws IOException {
        return render(screen, output, projectUserControls, null);
    }

    static List<MigrationNote> render(
            ScreenIr screen,
            Path output,
            Map<String, String> projectUserControls,
            Map<Integer, ControlMapping> mappings)
            throws IOException {
        var renderer = new XamlRenderer(screen.form().name(), projectUserControls);
        renderer.writeRoot(screen);
        Files.writeString(output, renderer.xaml);
        if (mappings != null) {
            renderer.mappings.forEach(
                    (line, mapping) ->
                            mappings.put(
                                    line,
                                    new ControlMapping(
                                            mapping.name(),
                                            mapping.element(),
                                            mapping.status(),
                                            Collections.unmodifiableMap(mapping.attributes()))));
        }
        return List.copyOf(renderer.notes);
    }

    static void writeMigrationReport(Path output, List<MigrationNote> notes) throws IOException {
        var report = new StringBuilder("# WPF XAML 移植課題\n\n");
        if (notes.isEmpty()) {
            report.append("移植課題は検出されませんでした。\n");
        } else {
            report.append("| 画面 | 対象 | 移植課題 |\n| --- | --- | --- |\n");
            for (MigrationNote note : notes) {
                report.append("| ")
                        .append(markdown(note.screen()))
                        .append(" | ")
                        .append(markdown(note.control()))
                        .append(" | ")
                        .append(markdown(note.detail()))
                        .append(" |\n");
            }
        }
        Files.writeString(output, report);
    }

    private void writeRoot(ScreenIr screen) {
        var form = screen.form();
        boolean userControl = "VB.UserControl".equalsIgnoreCase(form.type());
        String rootElement = userControl ? "UserControl" : "Window";
        xaml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        start(rootElement);
        attribute("xmlns", "http://schemas.microsoft.com/winfx/2006/xaml/presentation");
        attribute("xmlns:x", "http://schemas.microsoft.com/winfx/2006/xaml");
        String rootName = allocateName(form.name(), null);
        mapElement(0, rootName, rootElement, "layout");
        attribute("x:Name", rootName);
        if (!userControl) {
            literal("Title", form.caption());
            attribute("SizeToContent", "WidthAndHeight");
        }
        font(form.font());
        open();
        comment("設計時の配置は 1 DIP = 15 twips で換算。実行時の ScaleMode = " + form.scaleMode());
        resourceNotes(form.name(), form.resourceReferences(), form.resourceProperties());
        if (!userControl && ("VB.MDIForm".equalsIgnoreCase(form.type()) || form.mdiChild())) {
            note(form.name(), "MDI の親子ウィンドウ管理とメニュー統合を実装してください。");
        }
        allocateControlNames(screen.controls());
        xaml.append(CONTAINER_STYLES.replace("{ROOT}", rootElement));

        boolean hasMenu = !userControl && !form.menus().isEmpty();
        if (hasMenu) {
            start("DockPanel");
            open();
            start("Menu");
            attribute("DockPanel.Dock", "Top");
            open();
            form.menus().forEach(this::writeMenu);
            close("Menu");
        }

        start("Canvas");
        mapElement(-1, null, "Canvas", "layout");
        attribute("ClipToBounds", "True");
        attribute("Width", dips(clientSize(form.clientWidthTwips(), screen.controls(), true)));
        attribute("Height", dips(clientSize(form.clientHeightTwips(), screen.controls(), false)));
        open();
        writeControls(screen.controls(), null);
        close("Canvas");
        if (hasMenu) {
            close("DockPanel");
        }
        close(rootElement);
    }

    private void writeMenu(Menu menu) {
        String caption = menu.caption() == null ? menu.name() : menu.caption();
        boolean separator = "-".equals(caption);
        String element = separator ? "Separator" : "MenuItem";
        String name = allocateName(menu.name(), menu.index());
        commentName(menu.name(), menu.index(), name);
        start(element);
        mapElement(menu.line(), name, element, "layout");
        attribute("x:Name", name);
        indexTag(menu.index());
        state(menu.enabled(), menu.visible());
        if (separator) {
            empty();
            return;
        }
        literal("Header", mnemonic(caption));
        if (menu.checked() != null) {
            attribute("IsCheckable", "True");
            attribute("IsChecked", menu.checked() ? "True" : "False");
        }
        open();
        menu.children().forEach(this::writeMenu);
        close(element);
    }

    private void writeControls(List<Control> controls, String containerName) {
        for (Control control : controls) {
            writeControl(control, controls, containerName);
        }
    }

    private void writeControl(Control control, List<Control> siblings, String containerName) {
        resourceNotes(
                control.displayName(), control.resourceReferences(), control.resourceProperties());
        var binding = control.dataBinding();
        if (binding != null) {
            String target = binding.target() == null ? "参照先未解決" : "参照先 " + binding.target();
            note(
                    control.displayName(),
                    "L"
                            + binding.line()
                            + " DataSource="
                            + binding.dataSource()
                            + "、DataField="
                            + binding.dataField()
                            + "（"
                            + target
                            + "）。WPF のデータバインディングを実装してください。");
        }
        String type = control.type().toLowerCase(Locale.ROOT);
        String className = type.substring(type.lastIndexOf('.') + 1);
        String name = controlNames.get(control);
        String caption = control.props().getOrDefault("caption", control.name());
        commentName(control.name(), control.index(), name);
        if (isGridType(className)) {
            writeGrid(control);
            return;
        }
        switch (type) {
            case "vb.frame" -> writeFrame(control);
            case "vb.picturebox" -> writePictureBox(control);
            case "tabdlg.sstab" -> writeTabs(control);
            case "vb.label" -> writeLabel(control, caption, siblings);
            case "vb.commandbutton" -> {
                startControl("Button", control);
                literal("Content", mnemonic(caption));
                attribute("Padding", "2");
                if (truth(control, "default")) {
                    attribute("IsDefault", "True");
                }
                if (truth(control, "cancel")) {
                    attribute("IsCancel", "True");
                }
                empty();
            }
            case "vb.textbox" -> writeTextBox(control);
            case "vb.checkbox", "vb.optionbutton" ->
                    writeToggle(control, caption, "vb.optionbutton".equals(type), containerName);
            case "vb.combobox" -> writeComboBox(control);
            case "vb.listbox" -> {
                startControl("ListBox", control);
                if (truth(control, "multiselect")) {
                    attribute("SelectionMode", "Multiple");
                } else if ("2".equals(control.props().get("multiselect"))) {
                    attribute("SelectionMode", "Extended");
                }
                empty();
            }
            case "vb.hscrollbar", "vb.vscrollbar" -> {
                startControl("ScrollBar", control);
                attribute("Orientation", "vb.hscrollbar".equals(type) ? "Horizontal" : "Vertical");
                empty();
            }
            case "vb.image" -> writePlaceholder(control, "画像");
            case "vb.timer" ->
                    note(
                            control.displayName(),
                            "L" + control.line() + " Timer は DispatcherTimer 等に移植してください。");
            default -> writeOtherControl(control, className);
        }
    }

    private void writeOtherControl(Control control, String className) {
        switch (className) {
            case "dtpicker" -> {
                note(
                        control.displayName(),
                        "L" + control.line() + " DTPicker は DatePicker で仮置換。初期値と書式を確認してください。");
                startControl("DatePicker", control);
                empty();
            }
            case "statusbar", "toolbar" -> {
                note(
                        control.displayName(),
                        "L" + control.line() + " " + control.type() + " の項目、画像、イベントを移植してください。");
                String element = "toolbar".equals(className) ? "ToolBar" : "StatusBar";
                startControl(element, control);
                open();
                writeText(control.displayName());
                close(element);
            }
            case "adodc" -> {
                note(
                        control.displayName(),
                        "L" + control.line() + " ADO データコントロールの接続とレコード移動を移植してください。");
                writePlaceholder(control, "ADO");
            }
            default -> {
                String userControlXaml = projectUserControls.get(className);
                if (userControlXaml != null) {
                    note(
                            control.displayName(),
                            "L"
                                    + control.line()
                                    + " プロジェクト内 UserControl "
                                    + control.type()
                                    + "（"
                                    + userControlXaml
                                    + " 参照）へ置き換えてイベントを配線してください。");
                } else {
                    note(
                            control.displayName(),
                            "L"
                                    + control.line()
                                    + " 未対応のコントロール "
                                    + control.type()
                                    + " の代替とイベントを検討してください。");
                }
                if (control.boundsTwips() != null || !control.children().isEmpty()) {
                    writePlaceholder(control, control.type());
                }
            }
        }
    }

    private void writeGrid(Control control) {
        note(
                control.displayName(),
                "L"
                        + control.line()
                        + " "
                        + control.type()
                        + " は DataGrid で仮置換。列定義、固定セル、データバインディング、編集処理を移植してください。");
        startControl("DataGrid", control);
        attribute("AutoGenerateColumns", "False");
        empty();
    }

    static boolean isGridType(String className) {
        return GRID_TYPES.contains(className);
    }

    private void writeFrame(Control control) {
        startControl("GroupBox", control);
        attribute("Style", "{StaticResource Vb6Frame}");
        String caption = control.props().get("caption");
        if (caption != null && !caption.isEmpty()) {
            literal("Header", mnemonic(caption));
        }
        open();
        writeCanvas(control.children(), controlNames.get(control));
        close("GroupBox");
    }

    private void writePictureBox(Control control) {
        startControl("Border", control);
        attribute("BorderBrush", "Gray");
        attribute("BorderThickness", "1");
        open();
        writeCanvas(control.children(), controlNames.get(control));
        close("Border");
    }

    private void writeTabs(Control control) {
        var tabs = control.tabs();
        if (tabs == null || tabs.captions().isEmpty()) {
            note(control.displayName(), "L" + control.line() + " SSTab のページ定義を確認してください。");
            writePlaceholder(control, control.type());
            return;
        }
        List<Control> unassigned =
                control.children().stream()
                        .filter(
                                child ->
                                        child.tabPage() == null
                                                || child.tabPage() < 0
                                                || child.tabPage() >= tabs.captions().size())
                        .toList();
        if (!unassigned.isEmpty()) {
            note(control.displayName(), "L" + control.line() + " SSTab の所属未解決の項目を確認してください。");
        }
        startControl("TabControl", control);
        attribute("Style", "{StaticResource Vb6Tabs}");
        int activePage = Math.clamp(tabs.activePage(), 0, tabs.captions().size() - 1);
        attribute("SelectedIndex", Integer.toString(activePage));
        open();
        String tabName = controlNames.get(control);
        for (int page = 0; page < tabs.captions().size(); page++) {
            Integer pageNumber = page;
            List<Control> children =
                    control.children().stream()
                            .filter(child -> pageNumber.equals(child.tabPage()))
                            .toList();
            boolean disabled = Boolean.FALSE.equals(tabs.enabled().get(page));
            writeTabPage(tabs.captions().get(page), disabled, children, tabName + ":" + page);
        }
        if (!unassigned.isEmpty()) {
            writeTabPage("所属未解決", false, unassigned, tabName + ":unassigned");
        }
        close("TabControl");
    }

    private void writeTabPage(
            String title, boolean disabled, List<Control> children, String tabName) {
        start("TabItem");
        literal("Header", mnemonic(title));
        if (disabled) {
            attribute("IsEnabled", "False");
        }
        open();
        writeCanvas(children, tabName);
        close("TabItem");
    }

    private void writeCanvas(List<Control> children, String containerName) {
        start("Canvas");
        attribute("ClipToBounds", "True");
        open();
        writeControls(children, containerName);
        close("Canvas");
    }

    private void writeLabel(Control control, String caption, List<Control> siblings) {
        startControl("Label", control);
        attribute("Padding", "0");
        literal("Content", mnemonic(caption));
        if (VbCaption.parse(caption).accessKey() != null && control.tabIndex() != null) {
            siblings.stream()
                    .filter(
                            candidate ->
                                    candidate.tabIndex() != null
                                            && candidate.tabIndex() > control.tabIndex()
                                            && TAB_STOPS.contains(
                                                    candidate.type().toLowerCase(Locale.ROOT))
                                            && !"0".equals(candidate.props().get("tabstop"))
                                            && !"0".equals(candidate.props().get("visible")))
                    .min(Comparator.comparing(Control::tabIndex))
                    .ifPresent(
                            target ->
                                    attribute(
                                            "Target",
                                            "{Binding ElementName="
                                                    + controlNames.get(target)
                                                    + "}"));
        }
        empty();
    }

    private void writeTextBox(Control control) {
        String passwordChar = control.props().getOrDefault("passwordchar", "");
        if (!passwordChar.isEmpty()) {
            startControl("PasswordBox", control);
            if (passwordChar.length() == 1 && xmlCharacter(passwordChar.charAt(0))) {
                literal("PasswordChar", passwordChar);
            }
        } else {
            startControl("TextBox", control);
            literal("Text", textValue(control));
            if (truth(control, "multiline")) {
                attribute("AcceptsReturn", "True");
                attribute("TextWrapping", "Wrap");
            }
            if (truth(control, "locked")) {
                attribute("IsReadOnly", "True");
            }
        }
        String maxLength = control.props().get("maxlength");
        if (maxLength != null && maxLength.matches("[0-9]{1,9}")) {
            attribute("MaxLength", maxLength);
        }
        empty();
    }

    private void writeToggle(Control control, String caption, boolean radio, String containerName) {
        startControl(radio ? "RadioButton" : "CheckBox", control);
        literal("Content", mnemonic(caption));
        if (radio) {
            attribute("GroupName", containerName == null ? "Root" : "Children_" + containerName);
        }
        String value = control.props().getOrDefault("value", "0");
        if ("1".equals(value) || "-1".equals(value)) {
            attribute("IsChecked", "True");
        } else if (!radio && "2".equals(value)) {
            attribute("IsThreeState", "True");
            attribute("IsChecked", "{x:Null}");
        }
        empty();
    }

    private void writeComboBox(Control control) {
        boolean editable = !"2".equals(control.props().get("style"));
        String text = textValue(control);
        startControl("ComboBox", control);
        if (editable) {
            attribute("IsEditable", "True");
            literal("Text", text);
            empty();
        } else if (text.isEmpty()) {
            empty();
        } else {
            attribute("SelectedIndex", "0");
            open();
            start("ComboBoxItem");
            literal("Content", text);
            empty();
            close("ComboBox");
        }
    }

    private void writePlaceholder(Control control, String type) {
        startControl("Border", control);
        attribute("BorderBrush", "Gray");
        attribute("BorderThickness", "1");
        open();
        start("Canvas");
        open();
        writeText(control.displayName() + " (" + type + ")");
        writeControls(control.children(), controlNames.get(control));
        close("Canvas");
        close("Border");
    }

    private void writeText(String text) {
        start("TextBlock");
        literal("Text", text);
        empty();
    }

    private void startControl(String element, Control control) {
        start(element);
        String status =
                switch (element) {
                    case "Border" ->
                            "vb.picturebox".equalsIgnoreCase(control.type())
                                    ? "container"
                                    : "placeholder";
                    case "DataGrid", "DatePicker", "ToolBar", "StatusBar" -> "partial";
                    default -> "layout";
                };
        mapElement(control.line(), controlNames.get(control), element, status);
        attribute("x:Name", controlNames.get(control));
        indexTag(control.index());
        attribute("ClipToBounds", "True");
        geometry(control.boundsTwips());
        state(control.previewEnabled(), !"0".equals(control.props().get("visible")));
        boolean border = "Border".equals(element);
        if (control.tabIndex() != null) {
            attribute(
                    border ? "KeyboardNavigation.TabIndex" : "TabIndex",
                    control.tabIndex().toString());
        }
        if ("0".equals(control.props().get("tabstop"))) {
            attribute(border ? "KeyboardNavigation.IsTabStop" : "IsTabStop", "False");
        }
        font(control.font(), border ? "TextElement." : "");
    }

    private void geometry(Bounds bounds) {
        if (bounds != null) {
            dimension("Canvas.Left", bounds.left(), false);
            dimension("Canvas.Top", bounds.top(), false);
            dimension("Width", bounds.width(), true);
            dimension("Height", bounds.height(), true);
        }
    }

    private void state(Boolean enabled, Boolean visible) {
        if (Boolean.FALSE.equals(enabled)) {
            attribute("IsEnabled", "False");
        }
        if (Boolean.FALSE.equals(visible)) {
            attribute("Visibility", "Hidden");
        }
    }

    private void indexTag(Integer index) {
        if (index != null) {
            attribute("Tag", "Index:" + index);
        }
    }

    private void font(Font font) {
        font(font, "");
    }

    private void font(Font font, String owner) {
        if (font == null) {
            return;
        }
        if (font.name() != null
                && !font.name().isBlank()
                && font.name().chars().noneMatch(character -> "/\\:#".indexOf(character) >= 0)) {
            literal(owner + "FontFamily", font.name());
        }
        if (font.size() != null
                && Double.isFinite(font.size())
                && font.size() > 0
                && font.size() <= 12288) {
            attribute(owner + "FontSize", Double.toString(font.size() * 96 / 72));
        }
        if (font.weight() != null) {
            attribute(owner + "FontWeight", font.weight() >= 700 ? "Bold" : "Normal");
        }
        if (font.italic() != null) {
            attribute(owner + "FontStyle", font.italic() ? "Italic" : "Normal");
        }
    }

    private void resourceNotes(
            String control, List<ResourceReference> references, List<String> properties) {
        if (references.isEmpty()) {
            for (String property : properties) {
                note(control, property + " の .frx 資源を確認してください。");
            }
        }
        for (ResourceReference reference : references) {
            String ext =
                    reference.file().toLowerCase(Locale.ROOT).endsWith(".ctx") ? ".ctx" : ".frx";
            String status =
                    Boolean.TRUE.equals(reference.exists())
                            ? "参照ファイルあり"
                            : Boolean.FALSE.equals(reference.exists()) ? "参照ファイル欠落" : "ファイル存在未確認";
            note(
                    control,
                    "L"
                            + reference.line()
                            + " "
                            + reference.property()
                            + " "
                            + ext
                            + " 参照 "
                            + reference.file()
                            + ":"
                            + reference.offset()
                            + "（"
                            + status
                            + "）。資源を移植してください。");
        }
    }

    private void note(String control, String detail) {
        notes.add(new MigrationNote(screenName, control, detail));
        comment("TODO: " + control + " — " + detail);
    }

    private void allocateControlNames(List<Control> controls) {
        for (Control control : controls) {
            controlNames.put(control, allocateName(control.name(), control.index()));
            allocateControlNames(control.children());
        }
    }

    private String allocateName(String originalName, Integer index) {
        var normalized = new StringBuilder(originalName.length());
        for (int offset = 0; offset < originalName.length(); offset++) {
            char character = originalName.charAt(offset);
            normalized.append(Character.isLetterOrDigit(character) ? character : '_');
        }
        String base = normalized.toString();
        if (base.isEmpty() || Character.isDigit(base.charAt(0))) {
            base = "_" + base;
        }
        if (index != null) {
            base += "_" + index.toString().replace("-", "neg");
        }
        String name = base;
        for (int suffix = 2; !allocatedNames.add(name.toLowerCase(Locale.ROOT)); suffix++) {
            name = base + "_" + suffix;
        }
        return name;
    }

    private void commentName(String originalName, Integer index, String allocatedName) {
        if (index != null) {
            comment("VB6: " + originalName + "(" + index + ")");
        } else if (!originalName.equals(allocatedName)) {
            comment("VB6: " + originalName);
        }
    }

    private static String mnemonic(String caption) {
        VbCaption parsed = VbCaption.parse(caption);
        String text = parsed.text();
        if (parsed.accessKey() == null || "_".equals(parsed.accessKey())) {
            return text.replace("_", "__");
        }
        int index = parsed.accessKeyIndex();
        return text.substring(0, index).replace("_", "__")
                + "_"
                + text.substring(index).replace("_", "__");
    }

    private static boolean truth(Control control, String property) {
        String value = control.props().get(property);
        return "-1".equals(value) || "1".equals(value);
    }

    private static String textValue(Control control) {
        return control.resourceProperties().contains("text")
                ? ""
                : control.props().getOrDefault("text", "");
    }

    private static int clientSize(Integer saved, List<Control> controls, boolean horizontal) {
        if (saved != null && saved > 0) {
            return saved;
        }
        long extent = horizontal ? 3600 : 1800;
        for (Control control : controls) {
            Bounds bounds = control.boundsTwips();
            if (bounds != null) {
                Integer position = horizontal ? bounds.left() : bounds.top();
                Integer size = horizontal ? bounds.width() : bounds.height();
                if (position != null && size != null) {
                    extent = Math.max(extent, (long) position + size);
                }
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, extent);
    }

    private void dimension(String name, Integer twips, boolean size) {
        if (twips != null) {
            attribute(name, dips(size ? Math.max(0, twips) : twips));
        }
    }

    private static String dips(int twips) {
        return twips % 15 == 0 ? Integer.toString(twips / 15) : Double.toString(twips / 15.0);
    }

    private void start(String element) {
        mappedAttributes = null;
        xaml.append("  ".repeat(depth)).append('<').append(element);
    }

    private void mapElement(int line, String name, String element, String status) {
        mappedAttributes = new LinkedHashMap<>();
        mappings.put(line, new ControlMapping(name, element, status, mappedAttributes));
    }

    private void attribute(String name, String value) {
        if (mappedAttributes != null && !name.startsWith("xmlns")) {
            mappedAttributes.put(name, value);
        }
        xaml.append(' ').append(name).append("=\"").append(xml(value)).append('"');
    }

    private void literal(String name, String value) {
        attribute(name, value.stripLeading().startsWith("{") ? "{}" + value : value);
    }

    private void open() {
        mappedAttributes = null;
        xaml.append(">\n");
        depth++;
    }

    private void empty() {
        mappedAttributes = null;
        xaml.append(" />\n");
    }

    private void close(String element) {
        depth--;
        xaml.append("  ".repeat(depth)).append("</").append(element).append(">\n");
    }

    private void comment(String message) {
        xaml.append("  ".repeat(depth))
                .append("<!-- ")
                .append(
                        clean(message)
                                .replaceAll("-(?=-)", "- ")
                                .replace('\r', ' ')
                                .replace('\n', ' '))
                .append(" -->\n");
    }

    private static String xml(String value) {
        return clean(value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("\t", "&#9;")
                .replace("\r", "&#13;")
                .replace("\n", "&#10;");
    }

    private static String markdown(String value) {
        return clean(value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\\", "&#92;")
                .replace("|", "&#124;")
                .replace("`", "&#96;")
                .replace("[", "&#91;")
                .replace("]", "&#93;")
                .replace("*", "&#42;")
                .replace("_", "&#95;")
                .replace("~", "&#126;")
                .replace(":", "&#58;")
                .replace('\r', ' ')
                .replace('\n', ' ');
    }

    private static String clean(String value) {
        var result = new StringBuilder();
        value.codePoints()
                .forEach(
                        codePoint ->
                                result.appendCodePoint(
                                        xmlCharacter(codePoint) ? codePoint : 0xfffd));
        return result.toString();
    }

    private static boolean xmlCharacter(int codePoint) {
        return codePoint == '\t'
                || codePoint == '\n'
                || codePoint == '\r'
                || (codePoint >= 0x20 && codePoint <= 0xd7ff)
                || (codePoint >= 0xe000 && codePoint <= 0xfffd)
                || (codePoint >= 0x10000 && codePoint <= 0x10ffff);
    }
}
