package vb6rosetta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;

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
        if (!form.resourceProperties().isEmpty()) {
            page.append("<div class=\"placeholder\">フォームの FRX リソース</div>\n");
        }
        page.append("<div class=\"window-body vb-canvas\" style=\"height:")
                .append(pixels(height))
                .append("px\">\n");
        for (Control control : ir.controls()) {
            writeControl(page, control, "screen", "root");
        }
        page.append("</div></div></section>\n<section class=\"print-tabs\"><h2>タブ詳細</h2>\n");
        for (Control control : ir.controls()) {
            writePrintTabs(page, control);
        }
        page.append("</section>\n<h2>画面項目一覧</h2>\n");
        page.append(
                "<div class=\"table-wrap\"><table><thead><tr><th>名前</th><th>種類</th><th>所属</th>"
                        + "<th>位置・サイズ</th><th>TabIndex</th><th>元の行</th></tr></thead><tbody>\n");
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
        page.append("\">\n");
        String caption = escape(control.props().getOrDefault("caption", control.name()));
        String disabled = "0".equals(control.props().get("enabled")) ? " disabled" : "";
        String value = control.props().getOrDefault("value", "0");
        switch (type) {
            case "vb.label" -> page.append("<span>").append(caption).append("</span>");
            case "vb.commandbutton" ->
                    page.append("<button type=\"button\"")
                            .append(disabled)
                            .append(">")
                            .append(caption)
                            .append("</button>");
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
                page.append(disabled)
                        .append("><label for=\"")
                        .append(id)
                        .append("\">")
                        .append(caption)
                        .append("</label>");
            }
            case "vb.combobox" ->
                    page.append("<select aria-label=\"")
                            .append(escape(control.displayName()))
                            .append('"')
                            .append(disabled)
                            .append("><option>")
                            .append(escape(displayText(control)))
                            .append("</option></select>");
            case "vb.frame" ->
                    page.append("<span class=\"frame-title\">")
                            .append(caption)
                            .append("</span><div class=\"frame-border\"></div>");
            case "tabdlg.sstab" -> writeTabs(page, control, idPrefix, id);
            case "msflexgridlib.msflexgrid" -> writeGrid(page, control);
            default ->
                    page.append("<div class=\"placeholder\">")
                            .append(escape(control.type()))
                            .append("</div>");
        }
        if (!control.resourceProperties().isEmpty()) {
            page.append("<span class=\"resource-note\">FRX リソース</span>");
        }
        if (control.tabs() == null) {
            for (Control child : control.children()) {
                writeControl(page, child, idPrefix, id);
            }
        }
        page.append("</div>\n");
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
        for (int index = 0; index < tabs.captions().size(); index++) {
            boolean active = index == tabs.activePage();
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
                    .append(active ? 0 : -1)
                    .append("\">")
                    .append(escape(tabs.captions().get(index)))
                    .append("</button>\n");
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

    private void writePrintTabs(StringBuilder page, Control control) {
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
                        .append("px\">\n");
                writeTabChildren(page, control, index, prefix, prefix);
                page.append("</div></section>\n");
            }
        }
        for (Control child : control.children()) {
            writePrintTabs(page, child);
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
                .append("</td></tr>\n");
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
