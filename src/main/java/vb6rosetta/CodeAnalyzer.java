package vb6rosetta;

import io.proleap.vb6.VisualBasic6Lexer;
import io.proleap.vb6.VisualBasic6Parser;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.DefaultErrorStrategy;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.misc.ParseCancellationException;

final class CodeAnalyzer {
    private static final Pattern MODULE_NAME =
            CodeFacts.pattern("^\\s*Attribute\\s+VB_Name\\s*=\\s*\"([^\"]+)\"");

    private CodeAnalyzer() {}

    static CodeIr analyze(
            String sourceFile,
            List<String> codeLines,
            int firstLine,
            String mode,
            Set<String> controlNames,
            Map<String, String> formAliases) {
        return analyze(sourceFile, codeLines, firstLine, mode, controlNames, formAliases, Map.of());
    }

    static CodeIr analyze(
            String sourceFile,
            List<String> codeLines,
            int firstLine,
            String mode,
            Set<String> controlNames,
            Map<String, String> formAliases,
            Map<String, Long> conditionalConstants) {
        String moduleName = moduleName(sourceFile, codeLines);
        if (mode.equals("regex")) {
            CodeFacts facts =
                    new CodeFacts("regex", sourceFile, moduleName, controlNames, formAliases);
            new RegexCodeExtractor(facts).extract(codeLines, firstLine);
            return result(sourceFile, mode, "regex", List.of(), facts, 0);
        }
        List<String> preprocessed = Vb6Preprocessor.preprocess(codeLines, conditionalConstants);
        Set<CodeIr.Diagnostic> diagnostics = new LinkedHashSet<>();
        SyntaxDiagnostics listener =
                new SyntaxDiagnostics(firstLine, codeLines.size(), diagnostics);
        VisualBasic6Lexer lexer =
                new VisualBasic6Lexer(
                        CharStreams.fromString(String.join("\n", preprocessed) + "\n"));
        lexer.removeErrorListeners();
        lexer.addErrorListener(listener);
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        tokens.fill();
        CodeFacts astFacts =
                new CodeFacts("ast", sourceFile, moduleName, controlNames, formAliases);
        if (diagnostics.isEmpty()) {
            var ast = parse(tokens, listener);
            if (diagnostics.isEmpty()) {
                AstCodeExtractor extractor = new AstCodeExtractor(astFacts, tokens, firstLine);
                extractor.collectDeclaredProcedures(ast);
                extractor.extract(ast);
            }
        }
        if (diagnostics.isEmpty() || mode.equals("strict")) {
            return result(sourceFile, mode, "proleap-ast", List.copyOf(diagnostics), astFacts, 0);
        }
        CodeFacts facts =
                new CodeFacts("regex_fallback", sourceFile, moduleName, controlNames, formAliases);
        new RegexCodeExtractor(facts).extract(codeLines, firstLine);
        int count = facts.procedures.size() + facts.transitions.size() + facts.findings.size();
        List<CodeIr.Diagnostic> warnings = new ArrayList<>();
        for (CodeIr.Diagnostic item : diagnostics) {
            warnings.add(new CodeIr.Diagnostic("warning", item.line(), item.message()));
        }
        warnings.add(
                new CodeIr.Diagnostic(
                        "warning",
                        warnings.getFirst().line(),
                        "VB6 構文解析に失敗したため、正規表現で " + count + " 件を補完しました。"));
        return result(sourceFile, mode, "regex-fallback", List.copyOf(warnings), facts, count);
    }

    private static VisualBasic6Parser.StartRuleContext parse(
            CommonTokenStream tokens, SyntaxDiagnostics listener) {
        VisualBasic6Parser parser = new VisualBasic6Parser(tokens);
        parser.removeErrorListeners();
        parser.getInterpreter().setPredictionMode(PredictionMode.SLL);
        parser.setErrorHandler(new BailErrorStrategy());
        try {
            return parser.startRule();
        } catch (ParseCancellationException error) {
            // Full context distinguishes a syntax error from an ambiguity in the fast pass.
            parser.reset();
            parser.getInterpreter().setPredictionMode(PredictionMode.LL);
            parser.setErrorHandler(new DefaultErrorStrategy());
            parser.addErrorListener(listener);
            return parser.startRule();
        }
    }

    private static CodeIr result(
            String sourceFile,
            String mode,
            String engine,
            List<CodeIr.Diagnostic> diagnostics,
            CodeFacts facts,
            int count) {
        return new CodeIr(
                sourceFile,
                mode,
                engine,
                diagnostics,
                List.copyOf(facts.procedures),
                List.copyOf(facts.transitions),
                List.copyOf(facts.findings),
                count,
                List.copyOf(facts.expressionReferences));
    }

    private static String moduleName(String sourceFile, List<String> codeLines) {
        for (String line : codeLines) {
            Matcher matcher = MODULE_NAME.matcher(line);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        int separator = Math.max(sourceFile.lastIndexOf('/'), sourceFile.lastIndexOf('\\'));
        String basename = sourceFile.substring(separator + 1);
        int extension = basename.lastIndexOf('.');
        return extension < 0 ? basename : basename.substring(0, extension);
    }

    private static final class SyntaxDiagnostics extends BaseErrorListener {
        private final int firstLine;
        private final int lineCount;
        private final Set<CodeIr.Diagnostic> diagnostics;

        private SyntaxDiagnostics(
                int firstLine, int lineCount, Set<CodeIr.Diagnostic> diagnostics) {
            this.firstLine = firstLine;
            this.lineCount = Math.max(1, lineCount);
            this.diagnostics = diagnostics;
        }

        @Override
        public void syntaxError(
                Recognizer<?, ?> recognizer,
                Object offendingSymbol,
                int line,
                int charPositionInLine,
                String message,
                RecognitionException exception) {
            String phase = recognizer instanceof VisualBasic6Lexer ? "字句" : "構文";
            diagnostics.add(
                    new CodeIr.Diagnostic(
                            "error",
                            firstLine + Math.min(lineCount, line) - 1,
                            "ProLeap VB6 の" + phase + "エラー（" + (charPositionInLine + 1) + " 列目）"));
        }
    }
}
