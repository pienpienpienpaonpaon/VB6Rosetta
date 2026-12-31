package vb6rosetta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.Font;
import vb6rosetta.ScreenIr.Menu;
import vb6rosetta.ScreenIr.PropertyBlock;
import vb6rosetta.ScreenIr.ResourceReference;

final class HtmlRenderer {
    void write(ScreenIr ir, Path output) throws IOException {
        var page = new StringBuilder();
        var form = ir.form();
        page.append(
                """
                <!doctype html>
                <html lang="ja">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s — 画面設計書</title>
                <link rel="stylesheet" href="../assets/xp.css">
                <link rel="stylesheet" href="../assets/screen.css">
                <script src="../assets/tabs.js" defer></script>
                </head>
                <body>
                <main>
                <h1>%s</h1>
                <p class="source">%s</p>
                <section aria-label="画面レイアウト" class="preview">
                """
                        .formatted(
                                escape(form.caption()),
                                escape(form.caption()),
                                escape(ir.meta().sourceFile())));
        int width =
                positiveSize(form.clientWidthTwips(), Math.max(3600, extent(ir.controls(), true)));
        int height =
                positiveSize(
                        form.clientHeightTwips(), Math.max(1800, extent(ir.controls(), false)));
        page.append("<div class=\"window vb-window\" style=\"width:")
                .append(pixels(width))
                .append("px\">\n");
        page.append("<div class=\"title-bar\"><div class=\"title-bar-text\">")
                .append(escape(form.caption()))
                .append("</div></div>\n");
        if (!form.menus().isEmpty()) {
            page.append("<nav class=\"vb-menu\" aria-label=\"メニュー\">\n");
            writeMenu(page, form.menus());
            page.append("</nav>\n");
        }
        if (!form.resourceProperties().isEmpty()) {
            page.append("<div class=\"placeholder\">");
            writeResourceNote(page, form.resourceReferences(), "フォームの FRX リソース");
            page.append("</div>\n");
        }
        page.append("<div class=\"window-body vb-canvas\" style=\"height:")
                .append(pixels(height))
                .append("px");
        if (form.font() != null) {
            page.append(';');
            writeFont(page, form.font());
        }
        page.append("\">\n");
        for (Control control : ir.controls()) {
            writeControl(page, control, "screen", "root");
        }
        page.append("</div></div></section>\n<section class=\"print-tabs\"><h2>タブ詳細</h2>\n");
        for (Control control : ir.controls()) {
            writePrintTabs(page, control, form.font());
        }
        page.append("</section>\n<h2>画面項目一覧</h2>\n");
        page.append(
                "<div class=\"table-wrap\"><table><thead><tr><th>名前</th><th>種類</th><th>所属</th>"
                        + "<th>位置・サイズ</th><th>TabIndex</th><th>元の行</th><th>データバインド</th></tr>"
                        + "</thead><tbody>\n");
        for (Control control : ir.controls()) {
            writeItem(page, control, form.name());
        }
        page.append("</tbody></table></div>\n<h2>解析警告</h2>\n");
        if (ir.meta().warnings().isEmpty()) {
            page.append("<p>警告なし</p>\n");
        } else {
            page.append("<ul>\n");
            for (var warning : ir.meta().warnings()) {
                page.append("<li>L")
                        .append(warning.line())
                        .append(" ")
                        .append(escape(warning.target()))
                        .append(" — ")
                        .append(escape(warning.message()))
                        .append("</li>\n");
            }
            page.append("</ul>\n");
        }
        page.append("</main>\n</body>\n</html>\n");
        Files.writeString(output, page);
    }

    private void writeControl(
            StringBuilder page, Control control, String idPrefix, String containerId) {
        Bounds bounds = control.boundsTwips();
        if (bounds == null || (bounds.left() == null && bounds.top() == null)) {
            return;
        }
        String id = idPrefix + "-" + control.line();
        String type = control.type().toLowerCase(Locale.ROOT);
        page.append("<div class=\"vb-control");
        if ("0".equals(control.props().get("visible"))) {
            page.append(" vb-invisible");
        }
        page.append("\" data-control=\"")
                .append(escape(control.displayName()))
                .append("\" style=\"");
        dimension(page, "left", bounds.left());
        dimension(page, "top", bounds.top());
        dimension(page, "width", bounds.width());
        dimension(page, "height", bounds.height());
        writeFont(page, control.font());
        page.append("\">\n");
        String rawCaption = control.props().getOrDefault("caption", control.name());
        VbCaption caption =
                "0".equals(control.props().get("usemnemonic"))
                        ? new VbCaption(rawCaption, null, -1)
                        : VbCaption.parse(rawCaption);
        String disabled = control.previewEnabled() ? "" : " disabled";
        String value = control.props().getOrDefault("value", "0");
        switch (type) {
            case "vb.label" -> {
                page.append("<span");
                writeAccessKey(page, caption);
                page.append('>');
                writeCaption(page, caption);
                page.append("</span>");
            }
            case "vb.commandbutton" -> {
                page.append("<button type=\"button\"").append(disabled);
                writeAccessKey(page, caption);
                page.append('>');
                writeCaption(page, caption);
                page.append("</button>");
            }
            case "vb.textbox" -> writeTextBox(page, control, disabled);
            case "vb.checkbox", "vb.optionbutton" -> {
                boolean radio = "vb.optionbutton".equals(type);
                page.append("<input type=\"")
                        .append(radio ? "radio" : "checkbox")
                        .append("\" id=\"")
                        .append(id)
                        .append('"');
                if (radio) {
                    page.append(" name=\"options-").append(containerId).append('"');
                }
                if ("1".equals(value) || "-1".equals(value)) {
                    page.append(" checked");
                }
                writeAccessKey(page, caption);
                page.append(disabled).append("><label for=\"").append(id).append("\">");
                writeCaption(page, caption);
                page.append("</label>");
            }
            case "vb.combobox" ->
                    page.append("<select aria-label=\"")
                            .append(escape(control.displayName()))
                            .append('"')
                            .append(disabled)
                            .append("><option>")
                            .append(escape(displayText(control)))
                            .append("</option></select>");
            case "vb.frame" -> {
                page.append("<span class=\"frame-title\">");
                writeCaption(page, caption);
                page.append("</span><div class=\"frame-border\"></div>");
            }
            case "tabdlg.sstab" -> writeTabs(page, control, idPrefix, id);
            case "msflexgridlib.msflexgrid" -> writeGrid(page, control);
            case "mscomctl2.dtpicker" -> writeDatePicker(page, control, disabled);
            case "mscomctllib.statusbar" -> writeStatusBar(page, control);
            case "mscomctllib.toolbar" -> writeToolbar(page, control);
            case "msadodclib.adodc" -> writeAdo(page, control);
            default ->
                    page.append("<div class=\"placeholder\">")
                            .append(escape(control.type()))
                            .append("</div>");
        }
        if (!control.resourceProperties().isEmpty()) {
            writeResourceNote(page, control.resourceReferences(), "FRX リソース");
        }
        if (control.tabs() == null) {
            for (Control child : control.children()) {
                writeControl(page, child, idPrefix, id);
            }
        }
        page.append("</div>\n");
    }

    private void writeMenu(StringBuilder page, List<Menu> menus) {
        page.append("<ul>\n");
        for (Menu menu : menus) {
            if (Boolean.FALSE.equals(menu.visible())) {
                continue;
            }
            page.append("<li>");
            if ("-".equals(menu.caption())) {
                page.append("<hr>");
            } else {
                VbCaption caption = VbCaption.parse(menu.caption());
                boolean expandable =
                        menu.children().stream()
                                .anyMatch(child -> !Boolean.FALSE.equals(child.visible()));
                if (expandable && !Boolean.FALSE.equals(menu.enabled())) {
                    page.append("<details><summary");
                    writeAccessKey(page, caption);
                    page.append('>');
                    writeCaption(page, caption);
                    page.append("</summary>\n");
                    writeMenu(page, menu.children());
                    page.append("</details>");
                } else {
                    page.append("<button type=\"button\"");
                    writeAccessKey(page, caption);
                    if (Boolean.FALSE.equals(menu.enabled())) {
                        page.append(" disabled");
                    }
                    page.append('>');
                    if (Boolean.TRUE.equals(menu.checked())) {
                        page.append("✓ ");
                    }
                    writeCaption(page, caption);
                    page.append("</button>");
                }
            }
            page.append("</li>\n");
        }
        page.append("</ul>\n");
    }

    private void writeResourceNote(
            StringBuilder page, List<ResourceReference> references, String label) {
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
        boolean missing = references.stream().anyMatch(ref -> Boolean.FALSE.equals(ref.exists()));
        page.append("<span class=\"resource-note\" title=\"")
                .append(escape(String.join(" / ", details)))
                .append("\">")
                .append(label);
        if (missing) {
            page.append("（欠落あり）");
        }
        page.append("</span>");
    }

    private void writeDatePicker(StringBuilder page, Control control, String disabled) {
        final LocalDate oleEpoch = LocalDate.of(1899, 12, 30);
        int serial = uiNumber(control.props().get("currentdate"), Integer.MIN_VALUE);
        String date =
                serial >= -657434 && serial <= 2958465 ? oleEpoch.plusDays(serial).toString() : "";
        page.append("<input type=\"date\" aria-label=\"")
                .append(escape(control.displayName()))
                .append("\" value=\"")
                .append(date)
                .append("\" readonly")
                .append(disabled)
                .append('>');
    }

    private void writeStatusBar(StringBuilder page, Control control) {
        page.append("<div class=\"status-bar vb-status-bar\">");
        var panels = childrenOf(control, "panels");
        if (panels.isEmpty()) {
            page.append("<span class=\"status-bar-field\">")
                    .append(escape(control.props().getOrDefault("simpletext", "")))
                    .append("</span>");
        }
        for (PropertyBlock panel : panels) {
            String text =
                    panel.props().getOrDefault("text", panel.props().getOrDefault("textsave", ""));
            page.append("<span class=\"status-bar-field\">").append(escape(text)).append("</span>");
        }
        page.append("</div>");
    }

    private void writeToolbar(StringBuilder page, Control control) {
        page.append("<div class=\"vb-toolbar\" role=\"toolbar\" aria-label=\"")
                .append(escape(control.displayName()))
                .append("\">");
        for (PropertyBlock button : childrenOf(control, "buttons")) {
            var props = button.props();
            if ("0".equals(props.get("visible"))) {
                continue;
            }
            if ("3".equals(props.get("style"))) {
                page.append("<span class=\"vb-toolbar-separator\" role=\"separator\"></span>");
                continue;
            }
            String text =
                    props.getOrDefault(
                            "caption", props.getOrDefault("object.tooltiptext", button.name()));
            VbCaption caption = VbCaption.parse(text);
            page.append("<button type=\"button\"");
            writeAccessKey(page, caption);
            if (!control.previewEnabled() || "0".equals(props.get("enabled"))) {
                page.append(" disabled");
            }
            page.append('>');
            writeCaption(page, caption);
            page.append("</button>");
        }
        page.append("</div>");
    }

    private void writeAdo(StringBuilder page, Control control) {
        page.append("<div class=\"vb-ado\" aria-label=\"")
                .append(escape(control.displayName()))
                .append("\"><button type=\"button\" disabled aria-label=\"先頭\">|◀</button>")
                .append("<button type=\"button\" disabled aria-label=\"前\">◀</button><span>")
                .append(escape(control.props().getOrDefault("caption", control.name())))
                .append("</span><button type=\"button\" disabled aria-label=\"次\">▶</button>")
                .append("<button type=\"button\" disabled aria-label=\"末尾\">▶|</button></div>");
    }

    private static List<PropertyBlock> childrenOf(Control control, String name) {
        return control.propertyBlocks().stream()
                .filter(block -> name.equalsIgnoreCase(block.name()))
                .findFirst()
                .map(PropertyBlock::children)
                .orElse(List.of());
    }

    private void writeTextBox(StringBuilder page, Control control, String disabled) {
        String label = escape(control.displayName());
        if ("-1".equals(control.props().get("multiline"))) {
            page.append("<textarea aria-label=\"")
                    .append(label)
                    .append("\" readonly")
                    .append(disabled)
                    .append('>')
                    .append(escape(displayText(control)))
                    .append("</textarea>");
            return;
        }
        boolean password = !control.props().getOrDefault("passwordchar", "").isEmpty();
        page.append("<input type=\"")
                .append(password ? "password" : "text")
                .append("\" aria-label=\"")
                .append(label)
                .append("\" value=\"")
                .append(password ? "" : escape(displayText(control)))
                .append("\" readonly")
                .append(disabled)
                .append('>');
    }

    private String displayText(Control control) {
        if (control.resourceProperties().contains("text")) {
            return "";
        }
        return control.props().getOrDefault("text", "");
    }

    private void writeTabs(StringBuilder page, Control control, String idPrefix, String id) {
        var tabs = control.tabs();
        page.append("<div class=\"tab-strip\" role=\"tablist\" aria-label=\"")
                .append(escape(control.name()))
                .append("\">\n");
        int tabbable =
                tabs.enabled().get(tabs.activePage())
                        ? tabs.activePage()
                        : tabs.enabled().indexOf(true);
        for (int index = 0; index < tabs.captions().size(); index++) {
            boolean active = index == tabs.activePage();
            boolean enabled = control.previewEnabled() && tabs.enabled().get(index);
            VbCaption caption = VbCaption.parse(tabs.captions().get(index));
            page.append("<button type=\"button\" role=\"tab\" id=\"")
                    .append(id)
                    .append("-tab-")
                    .append(index)
                    .append("\" aria-controls=\"")
                    .append(id)
                    .append("-panel-")
                    .append(index)
                    .append("\" aria-selected=\"")
                    .append(active)
                    .append("\" tabindex=\"")
                    .append(enabled && index == tabbable ? 0 : -1)
                    .append('"');
            if (!enabled) {
                page.append(" disabled");
            }
            writeAccessKey(page, caption);
            page.append('>');
            writeCaption(page, caption);
            page.append("</button>\n");
        }
        page.append("</div>\n");
        for (int index = 0; index < tabs.captions().size(); index++) {
            page.append("<div class=\"tab-panel\" role=\"tabpanel\" id=\"")
                    .append(id)
                    .append("-panel-")
                    .append(index)
                    .append("\" aria-labelledby=\"")
                    .append(id)
                    .append("-tab-")
                    .append(index)
                    .append('"');
            if (index != tabs.activePage()) {
                page.append(" hidden");
            }
            page.append(">\n");
            writeTabChildren(page, control, index, idPrefix, id + "-panel-" + index);
            page.append("</div>\n");
        }
    }

    private void writeTabChildren(
            StringBuilder page, Control control, int index, String idPrefix, String containerId) {
        for (Control child : control.children()) {
            int pageIndex = child.tabPage() == null ? control.tabs().activePage() : child.tabPage();
            if (pageIndex == index) {
                writeControl(page, child, idPrefix, containerId);
            }
        }
    }

    private void writePrintTabs(StringBuilder page, Control control, Font inherited) {
        Font effective = effectiveFont(control.font(), inherited);
        if (control.tabs() != null) {
            for (int index = 0; index < control.tabs().captions().size(); index++) {
                String prefix = "print-" + control.line() + "-" + index;
                Bounds bounds = control.boundsTwips();
                int width = bounds == null ? 3600 : positiveSize(bounds.width(), 3600);
                int height = bounds == null ? 1800 : positiveSize(bounds.height(), 1800);
                page.append("<section class=\"printed-tab\"><h3>")
                        .append(escape(control.name()))
                        .append(" / ")
                        .append(escape(control.tabs().captions().get(index)))
                        .append("</h3><div class=\"vb-canvas\" style=\"width:")
                        .append(pixels(width))
                        .append("px;height:")
                        .append(pixels(height))
                        .append("px;");
                writeFont(page, effective);
                page.append("\">\n");
                writeTabChildren(page, control, index, prefix, prefix);
                page.append("</div></section>\n");
            }
        }
        for (Control child : control.children()) {
            writePrintTabs(page, child, effective);
        }
    }

    private void writeGrid(StringBuilder page, Control control) {
        String rows = control.props().getOrDefault("rows", "?");
        String cols = control.props().getOrDefault("cols", "?");
        int visibleCols = Math.clamp(uiNumber(cols, 1), 1, 8);
        int visibleRows = Math.clamp(uiNumber(rows, 1), 0, 5);
        int fixedRows = Math.clamp(uiNumber(control.props().get("fixedrows"), 0), 0, visibleRows);
        int fixedCols = Math.clamp(uiNumber(control.props().get("fixedcols"), 0), 0, visibleCols);
        page.append("<div class=\"grid-preview\"><table><caption>")
                .append(escape(rows))
                .append(" 行 × ")
                .append(escape(cols))
                .append(" 列</caption><tbody>");
        for (int row = 0; row < visibleRows; row++) {
            page.append("<tr>");
            for (int column = 0; column < visibleCols; column++) {
                if (row < fixedRows || column < fixedCols) {
                    page.append("<th scope=\"")
                            .append(row < fixedRows ? "col" : "row")
                            .append("\">&nbsp;</th>");
                } else {
                    page.append("<td>&nbsp;</td>");
                }
            }
            page.append("</tr>");
        }
        page.append("</tbody></table></div>");
    }

    private void writeItem(StringBuilder page, Control control, String parent) {
        String bounds;
        if (control.boundsTwips() != null) {
            var position = control.boundsTwips();
            bounds =
                    "%s, %s / %s × %s twips"
                            .formatted(
                                    numberText(position.left()),
                                    numberText(position.top()),
                                    numberText(position.width()),
                                    numberText(position.height()));
        } else {
            bounds =
                    "%s, %s / %s × %s（元の値）"
                            .formatted(
                                    control.props().getOrDefault("left", "—"),
                                    control.props().getOrDefault("top", "—"),
                                    control.props().getOrDefault("width", "—"),
                                    control.props().getOrDefault("height", "—"));
        }
        page.append("<tr><th scope=\"row\">")
                .append(escape(control.displayName()))
                .append("</th><td>")
                .append(escape(control.type()))
                .append("</td><td>")
                .append(escape(parent))
                .append("</td><td>")
                .append(escape(bounds))
                .append("</td><td>")
                .append(numberText(control.tabIndex()))
                .append("</td><td>L")
                .append(control.line())
                .append("</td><td>");
        if (control.dataBinding() != null) {
            var binding = control.dataBinding();
            page.append(escape(binding.dataSource() == null ? "—" : binding.dataSource()));
            if (binding.dataField() != null && !binding.dataField().isBlank()) {
                page.append(" / ").append(escape(binding.dataField()));
            }
            if (binding.target() == null) {
                page.append("（未解決）");
            } else {
                page.append(" (L").append(binding.targetLine()).append(')');
            }
        }
        page.append("</td></tr>\n");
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
            writeItem(page, child, childContainer);
        }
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

    private static void dimension(StringBuilder page, String name, Integer value) {
        if (value != null) {
            int twips = "width".equals(name) || "height".equals(name) ? Math.max(0, value) : value;
            page.append(name).append(':').append(pixels(twips)).append("px;");
        }
    }

    private static void writeAccessKey(StringBuilder page, VbCaption caption) {
        if (caption.accessKey() != null) {
            page.append(" accesskey=\"").append(escape(caption.accessKey())).append('"');
        }
    }

    private static void writeCaption(StringBuilder page, VbCaption caption) {
        if (caption.accessKey() == null) {
            page.append(escape(caption.text()));
            return;
        }
        int index = caption.accessKeyIndex();
        page.append(escape(caption.text().substring(0, index)))
                .append("<u>")
                .append(escape(caption.accessKey()))
                .append("</u>")
                .append(escape(caption.text().substring(index + caption.accessKey().length())));
    }

    private static void writeFont(StringBuilder page, Font font) {
        if (font == null) {
            return;
        }
        if (font.name() != null && !font.name().isBlank()) {
            page.append("font-family:&#39;")
                    .append(escape(cssString(font.name())))
                    .append("&#39;, Meiryo, sans-serif;");
        }
        if (font.size() != null) {
            page.append("font-size:").append(font.size()).append("pt;");
        }
        if (font.weight() != null) {
            page.append("font-weight:").append(Math.clamp(font.weight(), 1, 1000)).append(';');
        }
        if (font.italic() != null) {
            page.append("font-style:").append(font.italic() ? "italic" : "normal").append(';');
        }
        if (font.underline() != null) {
            page.append("--vb-underline:").append(font.underline() ? "underline" : " ").append(';');
        }
        if (font.strikethrough() != null) {
            page.append("--vb-strikethrough:")
                    .append(font.strikethrough() ? "line-through" : " ")
                    .append(';');
        }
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

    private static String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
