package vb6rosetta;

import java.util.List;

record CodeIr(
        String sourceFile,
        String parseMode,
        String codeParseEngine,
        List<Diagnostic> diagnostics,
        List<Procedure> procedures,
        List<Transition> transitions,
        List<Finding> findings,
        int fallbackCount) {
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
            String source) {}

    record Parameter(String name, String type, String passing, boolean optional, boolean array) {}

    record Transition(
            String procedure,
            String action,
            String target,
            String modality,
            int line,
            String source) {}

    record Finding(
            String kind, String procedure, String target, String detail, int line, String source) {}
}
