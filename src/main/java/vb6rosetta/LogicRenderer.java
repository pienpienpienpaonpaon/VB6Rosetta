package vb6rosetta;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class LogicRenderer {
    private static final Set<String> DECLARATIONS =
            Set.of("MODULE_DECLARATION", "API_DECLARATION", "EVENT_DECLARATION");
    private static final Set<String> IO = Set.of("DB_IO", "DB_QUERY", "EXTERNAL_IO", "FILE_IO");

    private LogicRenderer() {}

    static String render(
            CodeIr code, List<String> codeLines, int firstLine, boolean includeSource) {
        StringBuilder output = new StringBuilder("# 画面ロジック仕様書\n\n");
        bullet(output, "元ファイル", code.sourceFile());
        bullet(output, "解析モード", code.parseMode());
        bullet(output, "解析エンジン", code.codeParseEngine());
        output.append("- プロシージャ数 ").append(code.procedures().size()).append('\n');
        output.append("- 正規表現の補完件数 ").append(code.fallbackCount()).append('\n');

        if (!code.diagnostics().isEmpty()) {
            section(output, "解析診断");
            for (CodeIr.Diagnostic diagnostic : code.diagnostics()) {
                output.append("- L")
                        .append(diagnostic.line())
                        .append(' ')
                        .append(inline(diagnostic.severity()))
                        .append(' ')
                        .append(inline(diagnostic.message()))
                        .append('\n');
            }
        }
        section(output, "モジュール変数・定数・API 宣言");
        findings(
                output,
                code.findings().stream()
                        .filter(item -> DECLARATIONS.contains(item.kind()))
                        .toList());
        if (includeSource) {
            headerSource(output, code, codeLines, firstLine);
        }

        section(output, "画面遷移・外部依存");
        transitions(output, code.transitions());
        callDiagram(output, code);

        section(output, "DB・ファイル・外部 I/O");
        findings(
                output, code.findings().stream().filter(item -> IO.contains(item.kind())).toList());

        section(output, "移植リスク");
        findings(
                output,
                code.findings().stream()
                        .filter(item -> item.kind().equals("MIGRATION_RISK"))
                        .toList());

        Map<String, List<CodeIr.Finding>> byProcedure = new HashMap<>();
        for (CodeIr.Finding finding : code.findings()) {
            if (finding.procedure() != null) {
                byProcedure
                        .computeIfAbsent(finding.procedure(), key -> new java.util.ArrayList<>())
                        .add(finding);
            }
        }
        section(output, "イベントハンドラ");
        procedures(
                output,
                code.procedures().stream().filter(CodeIr.Procedure::event).toList(),
                byProcedure,
                codeLines,
                firstLine,
                includeSource);
        section(output, "プロシージャ");
        procedures(
                output,
                code.procedures().stream().filter(procedure -> !procedure.event()).toList(),
                byProcedure,
                codeLines,
                firstLine,
                includeSource);
        return output.toString();
    }

    private static void procedures(
            StringBuilder output,
            List<CodeIr.Procedure> procedures,
            Map<String, List<CodeIr.Finding>> byProcedure,
            List<String> codeLines,
            int firstLine,
            boolean includeSource) {
        if (procedures.isEmpty()) {
            empty(output);
        }
        for (CodeIr.Procedure procedure : procedures) {
            output.append("### ")
                    .append(inline(signature(procedure)))
                    .append(" (L")
                    .append(procedure.lineStart())
                    .append("–L")
                    .append(procedure.lineEnd())
                    .append(")\n\n");
            bullet(output, "解析根拠", procedure.source());
            if (procedure.event()) {
                bullet(output, "イベント", procedure.eventControl() + "." + procedure.eventName());
            }
            List<CodeIr.Finding> items =
                    byProcedure.getOrDefault(procedure.name(), List.of()).stream()
                            .filter(
                                    finding ->
                                            finding.line() >= procedure.lineStart()
                                                    && finding.line() <= procedure.lineEnd())
                            .toList();
            findings(output, items);
            if (includeSource) {
                source(output, procedure, codeLines, firstLine);
            }
            output.append('\n');
        }
    }

    private static String signature(CodeIr.Procedure procedure) {
        String params =
                procedure.params().stream()
                        .map(LogicRenderer::parameter)
                        .collect(Collectors.joining(", "));
        String signature =
                procedure.scope()
                        + " "
                        + procedure.kind()
                        + " "
                        + procedure.name()
                        + "("
                        + params
                        + ")";
        return procedure.returnType() == null
                ? signature
                : signature + " As " + procedure.returnType();
    }

    private static String parameter(CodeIr.Parameter parameter) {
        String optional = parameter.optional() ? "Optional " : "";
        String array = parameter.array() ? "()" : "";
        String type = parameter.type() == null ? "" : " As " + parameter.type();
        return optional + parameter.passing() + " " + parameter.name() + array + type;
    }

    private static void transitions(StringBuilder output, List<CodeIr.Transition> transitions) {
        if (transitions.isEmpty()) {
            empty(output);
        }
        for (CodeIr.Transition transition : transitions) {
            String modality = transition.modality().isEmpty() ? "" : " " + transition.modality();
            String target = transition.target() + "." + transition.action() + modality;
            output.append("- ").append(inline(target));
            location(output, transition.procedure(), transition.line(), transition.source());
        }
    }

    private static void findings(StringBuilder output, List<CodeIr.Finding> findings) {
        if (findings.isEmpty()) {
            empty(output);
        }
        for (CodeIr.Finding finding : findings) {
            output.append("- ").append(label(finding.kind())).append(' ');
            if (finding.target() != null && !finding.target().equals(finding.detail())) {
                output.append(inline(finding.target())).append(' ');
            }
            output.append(inline(finding.detail()));
            location(output, finding.procedure(), finding.line(), finding.source());
        }
    }

    private static String label(String kind) {
        return switch (kind) {
            case "API_DECLARATION" -> "API 宣言";
            case "CALL" -> "呼び出し";
            case "CONTROL_REFERENCE" -> "コントロール参照";
            case "DB_IO" -> "DB";
            case "DB_QUERY" -> "SQL";
            case "DYNAMIC_UI" -> "UI 更新";
            case "EVENT_DECLARATION" -> "イベント宣言";
            case "EVENT_RAISE" -> "イベント発行";
            case "EXTERNAL_IO" -> "外部 I/O";
            case "FILE_IO" -> "ファイル I/O";
            case "FORM_MEMBER_CALL" -> "画面メンバー呼出";
            case "FORM_MEMBER_READ" -> "画面メンバー参照";
            case "FORM_MEMBER_WRITE" -> "画面メンバー設定";
            case "GRID_UPDATE" -> "グリッド更新";
            case "MIGRATION_RISK" -> "移植リスク";
            default -> "宣言";
        };
    }

    private static void callDiagram(StringBuilder output, CodeIr code) {
        Map<String, String> nodes = new LinkedHashMap<>();
        Set<String> edges = new LinkedHashSet<>();
        for (CodeIr.Transition transition : code.transitions()) {
            connect(nodes, edges, transition.procedure(), transition.target());
        }
        for (CodeIr.Finding finding : code.findings()) {
            if (finding.kind().equals("CALL") && finding.target().contains(".")) {
                connect(nodes, edges, finding.procedure(), finding.target());
            }
        }
        if (nodes.isEmpty()) {
            return;
        }
        output.append("\n```mermaid\nflowchart LR\n");
        nodes.forEach(
                (label, id) ->
                        output.append("    ")
                                .append(id)
                                .append("[\"")
                                .append(label.replaceAll("[^\\p{L}\\p{N} _.()]", " "))
                                .append("\"]\n"));
        edges.forEach(edge -> output.append("    ").append(edge).append('\n'));
        output.append("```\n");
    }

    private static void connect(
            Map<String, String> nodes, Set<String> edges, String procedure, String target) {
        if (procedure != null) {
            String from = nodes.computeIfAbsent(procedure, key -> "n" + nodes.size());
            String to = nodes.computeIfAbsent(target, key -> "n" + nodes.size());
            edges.add(from + " --> " + to);
        }
    }

    private static void headerSource(
            StringBuilder output, CodeIr code, List<String> lines, int firstLine) {
        int end;
        if (code.procedures().isEmpty()) {
            end = lines.size();
        } else {
            int firstProcedureLine =
                    code.procedures().stream()
                            .mapToInt(CodeIr.Procedure::lineStart)
                            .min()
                            .orElse(firstLine);
            end = Math.min(lines.size(), firstProcedureLine - firstLine);
        }
        sourceRange(output, lines, firstLine, 0, end, true);
    }

    private static void source(
            StringBuilder output, CodeIr.Procedure procedure, List<String> lines, int firstLine) {
        int start = Math.max(0, procedure.lineStart() - firstLine);
        int end = Math.min(lines.size(), procedure.lineEnd() - firstLine + 1);
        sourceRange(output, lines, firstLine, start, end, false);
    }

    private static void sourceRange(
            StringBuilder output,
            List<String> lines,
            int firstLine,
            int start,
            int end,
            boolean skipBlankOnly) {
        if (start >= end) {
            return;
        }
        if (skipBlankOnly) {
            boolean hasContent = false;
            for (int index = start; index < end; index++) {
                if (!lines.get(index).isBlank()) {
                    hasContent = true;
                    break;
                }
            }
            if (!hasContent) {
                return;
            }
        }
        output.append("\n~~~vb\n");
        for (int index = start; index < end; index++) {
            // Each line is prefixed with its original line number, so input text cannot end the
            // fence.
            output.append(firstLine + index).append("  ").append(lines.get(index)).append('\n');
        }
        output.append("~~~\n");
    }

    private static void location(StringBuilder output, String procedure, int line, String source) {
        output.append(" (L").append(line).append(", ").append(inline(source));
        if (procedure != null) {
            output.append(", ").append(inline(procedure));
        }
        output.append(")\n");
    }

    private static void bullet(StringBuilder output, String label, String value) {
        output.append("- ").append(label).append(' ').append(inline(value)).append('\n');
    }

    private static void section(StringBuilder output, String heading) {
        output.append("\n## ").append(heading).append("\n\n");
    }

    private static void empty(StringBuilder output) {
        output.append("該当項目なし。\n");
    }

    private static String inline(String text) {
        String clean = text.replace('\r', ' ').replace('\n', ' ');
        String delimiter = "`";
        while (clean.contains(delimiter)) {
            delimiter += "`";
        }
        String padding = clean.contains("`") ? " " : "";
        return delimiter + padding + clean + padding + delimiter;
    }
}
