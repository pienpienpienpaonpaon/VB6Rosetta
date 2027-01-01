package vb6rosetta;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RegexCodeExtractor {
    private static final Pattern PROCEDURE =
            CodeFacts.pattern(
                    "^(?:(Public|Private|Friend)\\s+)?(?:Static\\s+)?"
                            + "(Sub|Function|Property\\s+(?:Get|Let|Set))\\s+\\[?("
                            + CodeFacts.IDENTIFIER
                            + ")\\]?[!#$%&@]?\\s*(.*)$");
    private static final Pattern END_PROCEDURE =
            CodeFacts.pattern("^End\\s+(?:Sub|Function|Property)$");
    private static final Pattern PARAMETER =
            CodeFacts.pattern(
                    "^(?:(Optional)\\s+)?(?:(ByVal|ByRef|ParamArray)\\s+)?("
                            + CodeFacts.IDENTIFIER
                            + ")[!#$%&@]?\\s*(\\(\\s*\\))?(.*)$");
    private static final Pattern AS_TYPE =
            CodeFacts.pattern("^\\s*As\\s+(?:New\\s+)?(" + CodeFacts.QUALIFIED + ")");
    private static final Pattern WITH = CodeFacts.pattern("^With\\s+(?:New\\s+)?(.+)$");
    private static final Pattern COMMENT = CodeFacts.pattern("'|(?:^|(?<=[:\\s]))Rem(?=\\s|$)");
    private static final Pattern INLINE_IF = CodeFacts.pattern("^If\\b.*?\\bThen\\s+");
    private static final Pattern ELSE = CodeFacts.pattern("\\s+Else\\s+");
    private static final Pattern LABEL = CodeFacts.pattern("^" + CodeFacts.IDENTIFIER + "$");

    private final CodeFacts facts;
    private Header header;

    RegexCodeExtractor(CodeFacts facts) {
        this.facts = facts;
    }

    void extract(List<String> lines, int firstLine) {
        collectDeclaredProcedures(lines);
        StringBuilder statement = new StringBuilder();
        int start = firstLine;
        for (int index = 0; index < lines.size(); index++) {
            String original = lines.get(index);
            String physical = uncomment(original).strip();
            if (statement.isEmpty()) {
                start = firstLine + index;
            }
            if (physical.endsWith(" _")) {
                statement.append(physical, 0, physical.length() - 1);
            } else {
                statement.append(physical);
                statements(statement.toString(), start);
                statement.setLength(0);
            }
        }
        if (!statement.isEmpty()) {
            statements(statement.toString(), start);
        }
        close(firstLine + lines.size() - 1);
    }

    private void collectDeclaredProcedures(List<String> lines) {
        Set<String> names = new HashSet<>();
        StringBuilder statement = new StringBuilder();
        for (String original : lines) {
            String physical = uncomment(original).strip();
            if (physical.endsWith(" _")) {
                statement.append(physical, 0, physical.length() - 1);
            } else {
                statement.append(physical);
                registerIfProcedure(statement.toString().strip(), names);
                statement.setLength(0);
            }
        }
        if (!statement.isEmpty()) {
            registerIfProcedure(statement.toString().strip(), names);
        }
        facts.registerDeclaredProcedures(names);
    }

    private static void registerIfProcedure(String text, Set<String> names) {
        Matcher matcher = PROCEDURE.matcher(text);
        if (matcher.matches()) {
            names.add(matcher.group(3));
        }
    }

    private void statements(String text, int line) {
        String masked = CodeFacts.maskStrings(text);
        int start = 0;
        for (int index = 0; index < masked.length(); index++) {
            if (masked.charAt(index) == ':'
                    && (index + 1 == masked.length() || masked.charAt(index + 1) != '=')) {
                String piece = text.substring(start, index).strip();
                if (!LABEL.matcher(piece).matches()) {
                    statement(piece, line);
                }
                start = index + 1;
            }
        }
        statement(text.substring(start).strip(), line);
    }

    private void statement(String text, int line) {
        if (text.isEmpty()) {
            return;
        }
        Matcher procedure = PROCEDURE.matcher(text);
        Matcher with = WITH.matcher(text);
        Matcher inline = INLINE_IF.matcher(CodeFacts.maskStrings(text));
        if (procedure.matches()) {
            close(line - 1);
            open(procedure, line);
        } else if (END_PROCEDURE.matcher(text).matches()) {
            close(line);
        } else if (with.matches()) {
            facts.openWith(with.group(1));
            facts.regexReferences(with.group(1), line);
        } else if (text.equalsIgnoreCase("End With")) {
            facts.closeWith();
        } else if (inline.find()) {
            String body = text.substring(inline.end());
            Matcher otherwise = ELSE.matcher(CodeFacts.maskStrings(body));
            if (otherwise.find()) {
                facts.regexStatement(body.substring(0, otherwise.start()).strip(), line);
                body = body.substring(otherwise.end());
            }
            facts.regexStatement(body.strip(), line);
            String condition = text.substring(0, inline.end());
            facts.formMemberReads(condition, line);
            facts.regexReferences(condition, line);
            facts.regexExpressionReferences(condition, line);
        } else {
            facts.regexStatement(text, line);
        }
    }

    private void open(Matcher procedure, int line) {
        String declaration = procedure.group(4);
        int parametersEnd = closingParenthesis(declaration);
        List<CodeIr.Parameter> parameters =
                parametersEnd < 0 ? List.of() : params(declaration.substring(1, parametersEnd));
        String returnType = type(declaration.substring(parametersEnd + 1));
        header =
                new Header(
                        procedure.group(2).replaceAll("\\s+", " "),
                        CodeFacts.scope(procedure.group(1)),
                        parameters,
                        returnType,
                        line);
        facts.startProcedure(procedure.group(3));
        for (CodeIr.Parameter parameter : parameters) {
            facts.parameter(parameter, line);
        }
        facts.signatureType(returnType, line);
    }

    private void close(int line) {
        if (header != null) {
            facts.finishProcedure(
                    header.kind(),
                    header.scope(),
                    header.params(),
                    header.returnType(),
                    header.line(),
                    Math.max(header.line(), line));
            header = null;
        }
    }

    private static List<CodeIr.Parameter> params(String text) {
        List<CodeIr.Parameter> parameters = new ArrayList<>();
        String masked = CodeFacts.maskStrings(text);
        int start = 0;
        int level = 0;
        for (int index = 0; index <= masked.length(); index++) {
            if (index == masked.length() || (level == 0 && masked.charAt(index) == ',')) {
                Matcher param = PARAMETER.matcher(text.substring(start, index).strip());
                if (param.matches()) {
                    String passing = param.group(2) == null ? "implicit ByRef" : param.group(2);
                    parameters.add(
                            new CodeIr.Parameter(
                                    param.group(3),
                                    type(param.group(5)),
                                    passing,
                                    param.group(1) != null,
                                    param.group(4) != null));
                }
                start = index + 1;
            } else if (masked.charAt(index) == '(') {
                level++;
            } else if (masked.charAt(index) == ')') {
                level--;
            }
        }
        return parameters;
    }

    private static int closingParenthesis(String text) {
        if (!text.startsWith("(")) {
            return -1;
        }
        String masked = CodeFacts.maskStrings(text);
        int level = 1;
        for (int index = 1; index < masked.length(); index++) {
            if (masked.charAt(index) == '(') {
                level++;
            } else if (masked.charAt(index) == ')' && --level == 0) {
                return index;
            }
        }
        return -1;
    }

    private static String type(String text) {
        Matcher matcher = AS_TYPE.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String uncomment(String text) {
        Matcher matcher = COMMENT.matcher(CodeFacts.maskStrings(text));
        return matcher.find() ? text.substring(0, matcher.start()) : text;
    }

    private record Header(
            String kind,
            String scope,
            List<CodeIr.Parameter> params,
            String returnType,
            int line) {}
}
