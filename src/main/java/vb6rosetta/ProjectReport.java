package vb6rosetta;

import java.util.List;
import java.util.Map;

record ProjectReport(
        String input,
        String projectName,
        String startup,
        String mode,
        String encoding,
        Summary summary,
        List<FileResult> files,
        List<MdiRelationship> mdiRelationships,
        List<Transition> transitions) {
    record Summary(
            int forms,
            int analyzedFiles,
            int failedFiles,
            int skippedFiles,
            int astAttempts,
            int astSuccesses,
            Double astSuccessRate,
            int regexFallbackFiles,
            int regexFallbackCount) {}

    record FileResult(
            String sourceFile,
            String kind,
            int projectLine,
            String name,
            String caption,
            String status,
            String codeParseEngine,
            List<CodeIr.Diagnostic> diagnostics,
            List<ScreenIr.Warning> warnings,
            Map<String, String> artifacts,
            CodeIr moduleCode) {}

    record MdiRelationship(String parent, List<String> children) {}

    record Transition(
            String sourceFile,
            String sourceName,
            String targetFile,
            boolean resolved,
            CodeIr.Transition evidence) {}
}
