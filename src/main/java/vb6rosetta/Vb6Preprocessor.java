package vb6rosetta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Vb6Preprocessor {
    private static final Pattern HASH_LINE = Pattern.compile("^[ \\t]*#");
    private static final Pattern NEXT_MULTI = Pattern.compile("(?i)^([ \\t]*)Next[ \\t]+(.+)$");
    private static final Pattern IDENTIFIER_TOKEN =
            Pattern.compile("^[\\p{L}\\p{Nl}_][\\p{L}\\p{Nl}\\p{Nd}_]*[$%&!#@]?$");
    private static final Pattern CONST_ASSIGN =
            Pattern.compile(
                    "(?i)^([\\p{L}\\p{Nl}_][\\p{L}\\p{Nl}\\p{Nd}_]*)[$%&!#@]?[ \\t]*=[ \\t]*(.+)$");

    private Vb6Preprocessor() {}

    static List<String> preprocess(List<String> codeLines, Map<String, Long> projectConstants) {
        boolean hasDirective = false;
        for (String line : codeLines) {
            if (HASH_LINE.matcher(line).find()) {
                hasDirective = true;
                break;
            }
        }
        List<String> active =
                hasDirective ? evaluateConditionals(codeLines, projectConstants) : codeLines;
        List<String> result = new ArrayList<>(active.size());
        for (String line : active) {
            result.add(expandMultiNext(line));
        }
        return result;
    }

    private static List<String> evaluateConditionals(
            List<String> codeLines, Map<String, Long> projectConstants) {
        Map<String, Long> env = defaultEnvironment();
        projectConstants.forEach((key, value) -> env.put(key.toLowerCase(Locale.ROOT), value));
        Deque<Frame> stack = new ArrayDeque<>();
        List<String> out = new ArrayList<>(codeLines.size());
        int index = 0;
        while (index < codeLines.size()) {
            String line = codeLines.get(index);
            boolean currentlyActive = stack.isEmpty() || stack.peek().branchActive;
            if (!HASH_LINE.matcher(line).find()) {
                out.add(currentlyActive ? line : "");
                index++;
                continue;
            }
            int start = index;
            StringBuilder logical = new StringBuilder(stripComment(line).strip());
            while (logical.length() >= 2
                    && logical.charAt(logical.length() - 1) == '_'
                    && Character.isWhitespace(logical.charAt(logical.length() - 2))
                    && index + 1 < codeLines.size()) {
                logical.setLength(logical.length() - 1);
                index++;
                logical.append(' ').append(stripComment(codeLines.get(index)).strip());
            }
            int consumed = index - start + 1;
            String directive = logical.toString().strip();
            String lower = directive.toLowerCase(Locale.ROOT);
            if (!handleDirective(directive, lower, currentlyActive, stack, env)) {
                return codeLines;
            }
            for (int k = 0; k < consumed; k++) {
                out.add("");
            }
            index++;
        }
        return stack.isEmpty() ? out : codeLines;
    }

    private static boolean handleDirective(
            String directive,
            String lower,
            boolean currentlyActive,
            Deque<Frame> stack,
            Map<String, Long> env) {
        if (lower.startsWith("#if ") && lower.endsWith(" then")) {
            String expr = directive.substring(4, directive.length() - 5).strip();
            if (!currentlyActive) {
                stack.push(new Frame(false, false, false));
                return true;
            }
            Long value = evaluateExpression(expr, env);
            if (value == null) {
                return false;
            }
            boolean cond = value != 0L;
            stack.push(new Frame(true, cond, cond));
            return true;
        }
        if (lower.startsWith("#elseif ") && lower.endsWith(" then")) {
            Frame top = stack.peek();
            if (top == null) {
                return false;
            }
            if (!top.parentActive || top.branchTaken) {
                top.branchActive = false;
                return true;
            }
            String expr = directive.substring(8, directive.length() - 5).strip();
            Long value = evaluateExpression(expr, env);
            if (value == null) {
                return false;
            }
            boolean cond = value != 0L;
            top.branchActive = cond;
            top.branchTaken = cond;
            return true;
        }
        if (lower.equals("#else")) {
            Frame top = stack.peek();
            if (top == null) {
                return false;
            }
            top.branchActive = top.parentActive && !top.branchTaken;
            top.branchTaken = true;
            return true;
        }
        if (lower.equals("#end if")) {
            return stack.poll() != null;
        }
        if (lower.startsWith("#const ")) {
            if (!currentlyActive) {
                return true;
            }
            Matcher assign = CONST_ASSIGN.matcher(directive.substring(7).strip());
            if (!assign.matches()) {
                return false;
            }
            Long value = evaluateExpression(assign.group(2), env);
            if (value == null) {
                return false;
            }
            env.put(assign.group(1).toLowerCase(Locale.ROOT), value);
            return true;
        }
        return false;
    }

    static Map<String, Long> defaultEnvironment() {
        Map<String, Long> env = new HashMap<>();
        env.put("win32", -1L);
        env.put("vba7", 0L);
        env.put("win64", 0L);
        env.put("win16", 0L);
        env.put("mac", 0L);
        env.put("vba6", 0L);
        env.put("true", -1L);
        env.put("false", 0L);
        return env;
    }

    private static String expandMultiNext(String line) {
        if (line.indexOf(',') < 0) {
            return line;
        }
        int commentIndex = findCommentStart(line);
        String rawCode = commentIndex < 0 ? line : line.substring(0, commentIndex);
        String comment = commentIndex < 0 ? "" : line.substring(commentIndex);
        String code = rawCode.stripTrailing();
        String trailing = rawCode.substring(code.length());
        Matcher matcher = NEXT_MULTI.matcher(code);
        if (!matcher.matches()) {
            return line;
        }
        String indent = matcher.group(1);
        String[] parts = matcher.group(2).split(",", -1);
        if (parts.length < 2) {
            return line;
        }
        StringBuilder expanded = new StringBuilder(indent);
        for (int i = 0; i < parts.length; i++) {
            String variable = parts[i].strip();
            if (!IDENTIFIER_TOKEN.matcher(variable).matches()) {
                return line;
            }
            if (i > 0) {
                expanded.append(": ");
            }
            expanded.append("Next ").append(variable);
        }
        return expanded.append(trailing).append(comment).toString();
    }

    private static String stripComment(String line) {
        int index = findCommentStart(line);
        return index < 0 ? line : line.substring(0, index);
    }

    private static int findCommentStart(String line) {
        boolean inString = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                inString = !inString;
            } else if (ch == '\'' && !inString) {
                return i;
            }
        }
        return -1;
    }

    static Long evaluateExpression(String expression, Map<String, Long> env) {
        ExprParser parser = new ExprParser(expression, env);
        Long value = parser.parseOr();
        if (value == null || !parser.atEnd()) {
            return null;
        }
        return value;
    }

    private static final class Frame {
        final boolean parentActive;
        boolean branchActive;
        boolean branchTaken;

        Frame(boolean parentActive, boolean branchActive, boolean branchTaken) {
            this.parentActive = parentActive;
            this.branchActive = branchActive;
            this.branchTaken = branchTaken;
        }
    }

    private static final class ExprParser {
        private final String input;
        private final Map<String, Long> env;
        private int pos;

        ExprParser(String input, Map<String, Long> env) {
            this.input = input;
            this.env = env;
        }

        boolean atEnd() {
            skipWhitespace();
            return pos >= input.length();
        }

        Long parseOr() {
            Long left = parseXor();
            while (left != null && matchKeyword("or")) {
                Long right = parseXor();
                if (right == null) {
                    return null;
                }
                left = left | right;
            }
            return left;
        }

        private Long parseXor() {
            Long left = parseAnd();
            while (left != null && matchKeyword("xor")) {
                Long right = parseAnd();
                if (right == null) {
                    return null;
                }
                left = left ^ right;
            }
            return left;
        }

        private Long parseAnd() {
            Long left = parseNot();
            while (left != null && matchKeyword("and")) {
                Long right = parseNot();
                if (right == null) {
                    return null;
                }
                left = left & right;
            }
            return left;
        }

        private Long parseNot() {
            if (matchKeyword("not")) {
                Long value = parseNot();
                return value == null ? null : ~value;
            }
            return parseComparison();
        }

        private Long parseComparison() {
            Long left = parseAdd();
            if (left == null) {
                return null;
            }
            String op = matchComparisonOperator();
            if (op == null) {
                return left;
            }
            Long right = parseAdd();
            if (right == null) {
                return null;
            }
            boolean matched =
                    switch (op) {
                        case "=" -> left.longValue() == right.longValue();
                        case "<>" -> left.longValue() != right.longValue();
                        case "<" -> left < right;
                        case "<=" -> left <= right;
                        case ">" -> left > right;
                        default -> left >= right;
                    };
            return matched ? -1L : 0L;
        }

        private Long parseAdd() {
            Long left = parseMul();
            while (left != null) {
                skipWhitespace();
                if (consume('+')) {
                    Long right = parseMul();
                    if (right == null) {
                        return null;
                    }
                    left = left + right;
                } else if (consume('-')) {
                    Long right = parseMul();
                    if (right == null) {
                        return null;
                    }
                    left = left - right;
                } else {
                    break;
                }
            }
            return left;
        }

        private Long parseMul() {
            Long left = parseUnary();
            while (left != null) {
                skipWhitespace();
                if (consume('*')) {
                    Long right = parseUnary();
                    if (right == null) {
                        return null;
                    }
                    left = left * right;
                } else if (consume('/')) {
                    Long right = parseUnary();
                    if (right == null || right == 0L) {
                        return null;
                    }
                    left = left / right;
                } else {
                    break;
                }
            }
            return left;
        }

        private Long parseUnary() {
            skipWhitespace();
            if (consume('+')) {
                return parseUnary();
            }
            if (consume('-')) {
                Long value = parseUnary();
                return value == null ? null : -value;
            }
            return parsePrimary();
        }

        private Long parsePrimary() {
            skipWhitespace();
            if (pos >= input.length()) {
                return null;
            }
            char ch = input.charAt(pos);
            if (ch == '(') {
                pos++;
                Long value = parseOr();
                skipWhitespace();
                if (value == null || !consume(')')) {
                    return null;
                }
                return value;
            }
            if (ch == '&'
                    && pos + 1 < input.length()
                    && (input.charAt(pos + 1) == 'H' || input.charAt(pos + 1) == 'h')) {
                return parseHex();
            }
            if (Character.isDigit(ch)) {
                return parseDecimal();
            }
            if (Character.isLetter(ch) || ch == '_') {
                return parseIdentifier();
            }
            return null;
        }

        private Long parseHex() {
            pos += 2;
            int start = pos;
            while (pos < input.length() && isHexDigit(input.charAt(pos))) {
                pos++;
            }
            if (pos == start) {
                return null;
            }
            String digits = input.substring(start, pos);
            consume('&');
            return parseLong(digits, 16);
        }

        private Long parseDecimal() {
            int start = pos;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            String digits = input.substring(start, pos);
            consume('&');
            return parseLong(digits, 10);
        }

        private Long parseIdentifier() {
            int start = pos;
            while (pos < input.length()
                    && (Character.isLetterOrDigit(input.charAt(pos)) || input.charAt(pos) == '_')) {
                pos++;
            }
            String name = input.substring(start, pos).toLowerCase(Locale.ROOT);
            return env.getOrDefault(name, 0L);
        }

        private static Long parseLong(String digits, int radix) {
            try {
                return Long.parseLong(digits, radix);
            } catch (NumberFormatException invalid) {
                return null;
            }
        }

        private static boolean isHexDigit(char ch) {
            return (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
        }

        private void skipWhitespace() {
            while (pos < input.length()
                    && (input.charAt(pos) == ' ' || input.charAt(pos) == '\t')) {
                pos++;
            }
        }

        private boolean consume(char expected) {
            if (pos < input.length() && input.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        private boolean matchKeyword(String keyword) {
            skipWhitespace();
            int len = keyword.length();
            if (pos + len > input.length()) {
                return false;
            }
            if (!input.regionMatches(true, pos, keyword, 0, len)) {
                return false;
            }
            int end = pos + len;
            if (end < input.length()
                    && (Character.isLetterOrDigit(input.charAt(end)) || input.charAt(end) == '_')) {
                return false;
            }
            pos = end;
            return true;
        }

        private String matchComparisonOperator() {
            skipWhitespace();
            if (pos >= input.length()) {
                return null;
            }
            if (input.startsWith("<>", pos)) {
                pos += 2;
                return "<>";
            }
            if (input.startsWith("<=", pos)) {
                pos += 2;
                return "<=";
            }
            if (input.startsWith(">=", pos)) {
                pos += 2;
                return ">=";
            }
            char ch = input.charAt(pos);
            if (ch == '=' || ch == '<' || ch == '>') {
                pos++;
                return String.valueOf(ch);
            }
            return null;
        }
    }
}
