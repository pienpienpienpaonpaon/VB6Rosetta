package vb6rosetta;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.Font;
import vb6rosetta.ScreenIr.Menu;
import vb6rosetta.ScreenIr.PropertyBlock;
import vb6rosetta.ScreenIr.ResourceReference;

final class HtmlRenderer {
    void write(ScreenIr ir, Path output) throws IOException {
        write(ir, output, List.of(), List.of());
    }

    void write(
            ScreenIr ir,
            Path output,
            List<DocumentViewerRenderer.Breadcrumb> breadcrumbs,
            List<DocumentViewerRenderer.NavLink> navLinks)
            throws IOException {
        write(ir, output, breadcrumbs, navLinks, null);
    }

    void write(
            ScreenIr ir,
            Path output,
            List<DocumentViewerRenderer.Breadcrumb> breadcrumbs,
            List<DocumentViewerRenderer.NavLink> navLinks,
            String sourceViewerHref)
            throws IOException {
        var form = ir.form();
        int width =
                positiveSize(form.clientWidthTwips(), Math.max(3600, extent(ir.controls(), true)));
        int height =
                positiveSize(
                        form.clientHeightTwips(), Math.max(1800, extent(ir.controls(), false)));
        var printedTabs = new ArrayList<Map<String, Object>>();
        var items = new ArrayList<Map<String, Object>>();
        for (Control control : ir.controls()) {
            collectPrintTabs(printedTabs, control, form.font());
            collectItems(items, control, form.name());
        }
        var model = new LinkedHashMap<String, Object>();
        model.put("caption", form.caption());
        model.put("sourceFile", ir.meta().sourceFile());
        if (sourceViewerHref != null) {
            model.put("sourceViewerHref", sourceViewerHref);
        }
        model.put("breadcrumbs", DocumentViewerRenderer.breadcrumbModels(breadcrumbs));
        model.put(
                "navLinks",
                navLinks.stream()
                        .map(link -> Map.of("label", link.label(), "href", link.href()))
                        .toList());
        model.put("width", pixels(width));
        model.put("previewWidthPx", Math.round(width / 15.0));
        model.put("previewHeightPx", Math.round(height / 15.0));
        model.put(
                "canvasStyle",
                "height:"
                        + pixels(height)
                        + "px"
                        + (form.font() == null ? "" : ";" + fontStyle(form.font())));
        model.put("hasMenus", !form.menus().isEmpty());
        model.put("menus", menus(form.menus()));
        if (!form.resourceProperties().isEmpty()) {
            model.put("resource", resource(form.resourceReferences()));
        }
        model.put("controls", controls(ir.controls(), "screen", "root"));
        model.put("printedTabs", printedTabs);
        model.put("items", items);
        model.put(
                "warnings",
                ir.meta().warnings().stream()
                        .map(
                                warning ->
                                        Map.of(
                                                "line",
                                                warning.line(),
                                                "target",
                                                warning.target(),
                                                "message",
                                                warning.message()))
                        .toList());
        HtmlTemplates.write("screen.ftlh", model, output);
    }

    private List<Map<String, Object>> controls(
            List<Control> controls, String idPrefix, String containerId) {
        return controls.stream()
                .filter(
                        control ->
                                control.boundsTwips() != null
                                        && (control.boundsTwips().left() != null
                                                || control.boundsTwips().top() != null))
                .map(control -> control(control, idPrefix, containerId))
                .toList();
    }

    private Map<String, Object> control(Control control, String idPrefix, String containerId) {
        String id = idPrefix + "-" + control.line();
        String type = control.type().toLowerCase(Locale.ROOT);
        var model = new LinkedHashMap<String, Object>();
        model.put("type", type);
        model.put("originalType", control.type());
        model.put("name", control.displayName());
        model.put("visible", !"0".equals(control.props().get("visible")));
        model.put("enabled", control.previewEnabled());
        model.put("style", controlStyle(control));
        switch (type) {
            case "vb.label", "vb.commandbutton" -> model.put("caption", controlCaption(control));
            case "vb.frame" -> {
                String rawCaption = control.props().get("caption");
                if (rawCaption != null && !rawCaption.isEmpty()) {
                    model.put("caption", controlCaption(control));
                }
            }
            case "vb.textbox" -> {
                boolean multiline = "-1".equals(control.props().get("multiline"));
                boolean password =
                        !multiline && !control.props().getOrDefault("passwordchar", "").isEmpty();
                model.put("multiline", multiline);
                model.put("inputType", password ? "password" : "text");
                model.put("text", password ? "" : displayText(control));
            }
            case "vb.checkbox", "vb.optionbutton" -> {
                String value = control.props().getOrDefault("value", "0");
                model.put("id", id);
                model.put("caption", controlCaption(control));
                model.put("checked", "1".equals(value) || "-1".equals(value));
                if ("vb.optionbutton".equals(type)) {
                    model.put("radioGroup", "options-" + containerId);
                }
            }
            case "vb.combobox" -> model.put("text", displayText(control));
            case "tabdlg.sstab" -> {
                model.put("tabLabel", control.name());
                model.put("tabPages", tabPages(control, idPrefix, id));
            }
            case "msflexgridlib.msflexgrid" -> model.put("grid", grid(control));
            case "mscomctl2.dtpicker" -> model.put("date", date(control));
            case "mscomctllib.statusbar" -> model.put("panels", statusPanels(control));
            case "mscomctllib.toolbar" -> model.put("buttons", toolbarButtons(control));
            case "msadodclib.adodc" ->
                    model.put("text", control.props().getOrDefault("caption", control.name()));
            default -> {}
        }
        if (!control.resourceProperties().isEmpty()) {
            model.put("resource", resource(control.resourceReferences()));
        }
        model.put(
                "children",
                control.tabs() == null ? controls(control.children(), idPrefix, id) : List.of());
        return model;
    }

    private static List<Map<String, Object>> menus(List<Menu> menus) {
        var result = new ArrayList<Map<String, Object>>();
        for (Menu menu : menus) {
            if (Boolean.FALSE.equals(menu.visible())) {
                continue;
            }
            if ("-".equals(menu.caption())) {
                result.add(Map.of("separator", true));
                continue;
            }
            boolean enabled = !Boolean.FALSE.equals(menu.enabled());
            var children = enabled ? menus(menu.children()) : List.of();
            result.add(
                    Map.of(
                            "separator",
                            false,
                            "caption",
                            caption(VbCaption.parse(menu.caption())),
                            "enabled",
                            enabled,
                            "checked",
                            Boolean.TRUE.equals(menu.checked()),
                            "children",
                            children));
        }
        return result;
    }

    private static Map<String, Object> resource(List<ResourceReference> references) {
        var details = new ArrayList<String>();
        for (ResourceReference ref : references) {
            String availability = Boolean.FALSE.equals(ref.exists()) ? "（欠落）" : "";
            details.add(
                    "%s — %s:%s (L%d)%s"
                            .formatted(
                                    ref.property(),
                                    ref.file(),
                                    ref.offset(),
                                    ref.line(),
                                    availability));
        }
        return Map.of(
                "details", String.join(" / ", details),
                "missing", references.stream().anyMatch(ref -> Boolean.FALSE.equals(ref.exists())));
    }

    private static String date(Control control) {
        final LocalDate oleEpoch = LocalDate.of(1899, 12, 30);
        int serial = uiNumber(control.props().get("currentdate"), Integer.MIN_VALUE);
        return serial >= -657434 && serial <= 2958465 ? oleEpoch.plusDays(serial).toString() : "";
    }

    private static List<String> statusPanels(Control control) {
        var panels = childrenOf(control, "panels");
        if (panels.isEmpty()) {
            return List.of(control.props().getOrDefault("simpletext", ""));
        }
        return panels.stream()
                .map(
                        panel ->
                                panel.props()
                                        .getOrDefault(
                                                "text", panel.props().getOrDefault("textsave", "")))
                .toList();
    }

    private static List<Map<String, Object>> toolbarButtons(Control control) {
        var buttons = new ArrayList<Map<String, Object>>();
        for (PropertyBlock button : childrenOf(control, "buttons")) {
            var props = button.props();
            if ("0".equals(props.get("visible"))) {
                continue;
            }
            if ("3".equals(props.get("style"))) {
                buttons.add(Map.of("separator", true));
                continue;
            }
            String text =
                    props.getOrDefault(
                            "caption", props.getOrDefault("object.tooltiptext", button.name()));
            buttons.add(
                    Map.of(
                            "separator",
                            false,
                            "caption",
                            caption(VbCaption.parse(text)),
                            "enabled",
                            control.previewEnabled() && !"0".equals(props.get("enabled"))));
        }
        return buttons;
    }

    private static List<PropertyBlock> childrenOf(Control control, String name) {
        return control.propertyBlocks().stream()
                .filter(block -> name.equalsIgnoreCase(block.name()))
                .findFirst()
                .map(PropertyBlock::children)
                .orElse(List.of());
    }

    private static String displayText(Control control) {
        if (control.resourceProperties().contains("text")) {
            return "";
        }
        return control.props().getOrDefault("text", "");
    }

    private List<Map<String, Object>> tabPages(Control control, String idPrefix, String id) {
        var tabs = control.tabs();
        var pages = new ArrayList<Map<String, Object>>();
        int tabbable =
                tabs.enabled().get(tabs.activePage())
                        ? tabs.activePage()
                        : tabs.enabled().indexOf(true);
        for (int index = 0; index < tabs.captions().size(); index++) {
            boolean enabled = control.previewEnabled() && tabs.enabled().get(index);
            String panelId = id + "-panel-" + index;
            pages.add(
                    Map.of(
                            "tabId",
                            id + "-tab-" + index,
                            "panelId",
                            panelId,
                            "active",
                            index == tabs.activePage(),
                            "enabled",
                            enabled,
                            "tabIndex",
                            enabled && index == tabbable ? 0 : -1,
                            "caption",
                            caption(VbCaption.parse(tabs.captions().get(index))),
                            "controls",
                            tabChildren(control, index, idPrefix, panelId)));
        }
        return pages;
    }

    private List<Map<String, Object>> tabChildren(
            Control control, int index, String idPrefix, String containerId) {
        var children =
                control.children().stream()
                        .filter(
                                child ->
                                        index
                                                == (child.tabPage() == null
                                                        ? control.tabs().activePage()
                                                        : child.tabPage()))
                        .toList();
        return controls(children, idPrefix, containerId);
    }

    private void collectPrintTabs(
            List<Map<String, Object>> printedTabs, Control control, Font inherited) {
        Font effective = effectiveFont(control.font(), inherited);
        if (control.tabs() != null) {
            Bounds bounds = control.boundsTwips();
            int width = bounds == null ? 3600 : positiveSize(bounds.width(), 3600);
            int height = bounds == null ? 1800 : positiveSize(bounds.height(), 1800);
            String style =
                    "width:"
                            + pixels(width)
                            + "px;height:"
                            + pixels(height)
                            + "px;"
                            + fontStyle(effective);
            for (int index = 0; index < control.tabs().captions().size(); index++) {
                String prefix = "print-" + control.line() + "-" + index;
                printedTabs.add(
                        Map.of(
                                "name", control.name(),
                                "caption", control.tabs().captions().get(index),
                                "style", style,
                                "controls", tabChildren(control, index, prefix, prefix)));
            }
        }
        for (Control child : control.children()) {
            collectPrintTabs(printedTabs, child, effective);
        }
    }

    private static Map<String, Object> grid(Control control) {
        String rows = control.props().getOrDefault("rows", "?");
        String cols = control.props().getOrDefault("cols", "?");
        int visibleCols = Math.clamp(uiNumber(cols, 1), 1, 8);
        int visibleRows = Math.clamp(uiNumber(rows, 1), 0, 5);
        int fixedRows = Math.clamp(uiNumber(control.props().get("fixedrows"), 0), 0, visibleRows);
        int fixedCols = Math.clamp(uiNumber(control.props().get("fixedcols"), 0), 0, visibleCols);
        return Map.of(
                "rows",
                rows,
                "cols",
                cols,
                "visibleRows",
                visibleRows,
                "visibleCols",
                visibleCols,
                "fixedRows",
                fixedRows,
                "fixedCols",
                fixedCols);
    }

    private void collectItems(List<Map<String, Object>> items, Control control, String parent) {
        var model = new LinkedHashMap<String, Object>();
        model.put("name", control.displayName());
        model.put("type", control.type());
        model.put("parent", parent);
        model.put("bounds", itemBounds(control));
        model.put("tabIndex", numberText(control.tabIndex()));
        model.put("line", control.line());
        if (control.endLine() != null) {
            model.put("endLine", control.endLine());
        }
        if (control.dataBinding() != null) {
            var binding = control.dataBinding();
            var bindingModel = new LinkedHashMap<String, Object>();
            bindingModel.put("source", binding.dataSource() == null ? "—" : binding.dataSource());
            if (binding.dataField() != null && !binding.dataField().isBlank()) {
                bindingModel.put("field", binding.dataField());
            }
            bindingModel.put("resolved", binding.target() != null);
            bindingModel.put("line", binding.targetLine());
            model.put("binding", bindingModel);
        }
        items.add(model);
        String container = parent + " / " + control.displayName();
        for (Control child : control.children()) {
            String childContainer = container;
            if (control.tabs() != null) {
                String tab =
                        child.tabPage() == null
                                ? "所属未確定"
                                : control.tabs().captions().get(child.tabPage());
                childContainer = container + " / " + tab;
            }
            collectItems(items, child, childContainer);
        }
    }

    private static String itemBounds(Control control) {
        var position = control.boundsTwips();
        if (position != null) {
            return "%s, %s / %s × %s twips"
                    .formatted(
                            numberText(position.left()), numberText(position.top()),
                            numberText(position.width()), numberText(position.height()));
        }
        return "%s, %s / %s × %s（元の値）"
                .formatted(
                        control.props().getOrDefault("left", "—"),
                                control.props().getOrDefault("top", "—"),
                        control.props().getOrDefault("width", "—"),
                                control.props().getOrDefault("height", "—"));
    }

    private static int uiNumber(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private static int extent(List<Control> controls, boolean horizontal) {
        long maximum = 0;
        for (Control control : controls) {
            Bounds bounds = control.boundsTwips();
            if (bounds != null) {
                Integer position = horizontal ? bounds.left() : bounds.top();
                Integer size = horizontal ? bounds.width() : bounds.height();
                if (position != null && size != null) {
                    maximum = Math.max(maximum, (long) position + size);
                }
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, maximum);
    }

    private static int positiveSize(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }

    private static String controlStyle(Control control) {
        Bounds bounds = control.boundsTwips();
        return dimension("left", bounds.left())
                + dimension("top", bounds.top())
                + dimension("width", bounds.width() == null ? null : Math.max(0, bounds.width()))
                + dimension("height", bounds.height() == null ? null : Math.max(0, bounds.height()))
                + fontStyle(control.font());
    }

    private static String dimension(String name, Integer value) {
        return value == null ? "" : name + ':' + pixels(value) + "px;";
    }

    private static Map<String, Object> controlCaption(Control control) {
        String rawCaption = control.props().getOrDefault("caption", control.name());
        return caption(
                "0".equals(control.props().get("usemnemonic"))
                        ? new VbCaption(rawCaption, null, -1)
                        : VbCaption.parse(rawCaption));
    }

    private static Map<String, Object> caption(VbCaption caption) {
        if (caption.accessKey() == null) {
            return Map.of("text", caption.text());
        }
        int index = caption.accessKeyIndex();
        return Map.of(
                "text", caption.text().substring(0, index),
                "accessKey", caption.accessKey(),
                "after", caption.text().substring(index + caption.accessKey().length()));
    }

    private static String fontStyle(Font font) {
        if (font == null) {
            return "";
        }
        var style = new StringBuilder();
        if (font.name() != null && !font.name().isBlank()) {
            style.append("font-family:'")
                    .append(cssString(font.name()))
                    .append("', Meiryo, sans-serif;");
        }
        if (font.size() != null) {
            style.append("font-size:").append(font.size()).append("pt;");
        }
        if (font.weight() != null) {
            style.append("font-weight:").append(Math.clamp(font.weight(), 1, 1000)).append(';');
        }
        if (font.italic() != null) {
            style.append("font-style:").append(font.italic() ? "italic" : "normal").append(';');
        }
        if (font.underline() != null) {
            style.append("--vb-underline:")
                    .append(font.underline() ? "underline" : " ")
                    .append(';');
        }
        if (font.strikethrough() != null) {
            style.append("--vb-strikethrough:")
                    .append(font.strikethrough() ? "line-through" : " ")
                    .append(';');
        }
        return style.toString();
    }

    private static Font effectiveFont(Font own, Font inherited) {
        if (own == null) {
            return inherited;
        }
        if (inherited == null) {
            return own;
        }
        return new Font(
                inherit(own.name(), inherited.name()),
                inherit(own.size(), inherited.size()),
                inherit(own.charset(), inherited.charset()),
                inherit(own.weight(), inherited.weight()),
                inherit(own.underline(), inherited.underline()),
                inherit(own.italic(), inherited.italic()),
                inherit(own.strikethrough(), inherited.strikethrough()));
    }

    private static <T> T inherit(T own, T inherited) {
        return own == null ? inherited : own;
    }

    private static String cssString(String value) {
        var css = new StringBuilder();
        value.codePoints()
                .forEach(
                        codePoint -> {
                            if (codePoint == '\''
                                    || codePoint == '\\'
                                    || Character.isISOControl(codePoint)) {
                                css.append('\\').append(Integer.toHexString(codePoint)).append(' ');
                            } else {
                                css.appendCodePoint(codePoint);
                            }
                        });
        return css.toString();
    }

    private static String pixels(int twips) {
        return String.format(Locale.ROOT, "%.3f", twips / 15.0);
    }

    private static String numberText(Integer value) {
        return value == null ? "—" : value.toString();
    }
}
