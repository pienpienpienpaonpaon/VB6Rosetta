package vb6rosetta;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;

record CodeIr(
        String sourceFile,
        String parseMode,
        String codeParseEngine,
        List<Diagnostic> diagnostics,
        List<Procedure> procedures,
        List<Transition> transitions,
        List<Finding> findings,
        int fallbackCount,
        @JsonIgnore List<ExpressionReference> expressionReferences) {
    CodeIr {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        procedures = procedures == null ? List.of() : List.copyOf(procedures);
        transitions = transitions == null ? List.of() : List.copyOf(transitions);
        findings = findings == null ? List.of() : List.copyOf(findings);
        expressionReferences =
                expressionReferences == null ? List.of() : List.copyOf(expressionReferences);
    }

    CodeIr(
            String sourceFile,
            String parseMode,
            String codeParseEngine,
            List<Diagnostic> diagnostics,
            List<Procedure> procedures,
            List<Transition> transitions,
            List<Finding> findings,
            int fallbackCount) {
        this(
                sourceFile,
                parseMode,
                codeParseEngine,
                diagnostics,
                procedures,
                transitions,
                findings,
                fallbackCount,
                List.of());
    }

    record ExpressionReference(String procedure, String target, int line, String source) {}

    record Diagnostic(String severity, int line, String message) {}

    record Procedure(
            String name,
            String kind,
            String scope,
            List<Parameter> params,
            String returnType,
            boolean event,
            String eventControl,
            String eventName,
            int lineStart,
            int lineEnd,
            String source) {
        Procedure {
            params = params == null ? List.of() : List.copyOf(params);
        }
    }

    record Parameter(String name, String type, String passing, boolean optional, boolean array) {}

    record Transition(
            String procedure,
            String action,
            String target,
            String modality,
            int line,
            String source,
            String receiver) {
        Transition {
            modality = modality == null ? "" : modality;
        }

        Transition(
                String procedure,
                String action,
                String target,
                String modality,
                int line,
                String source) {
            this(procedure, action, target, modality, line, source, null);
        }
    }

    record Finding(
            String kind,
            String procedure,
            String target,
            String detail,
            int line,
            String source,
            String receiver) {
        Finding(
                String kind,
                String procedure,
                String target,
                String detail,
                int line,
                String source) {
            this(kind, procedure, target, detail, line, source, null);
        }
    }
}
