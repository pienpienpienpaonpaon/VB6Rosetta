package vb6rosetta;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

record ProjectReport(
        String toolVersion,
        String input,
        String projectName,
        String startup,
        String mode,
        String encoding,
        Summary summary,
        List<FileResult> files,
        List<MdiRelationship> mdiRelationships,
        List<Transition> transitions,
        List<ProjectInput.Dependency> dependencies) {
    ProjectReport {
        files = List.copyOf(files);
        mdiRelationships = List.copyOf(mdiRelationships);
        transitions = List.copyOf(transitions);
        dependencies = List.copyOf(dependencies);
    }

    ProjectReport(
            String input,
            String projectName,
            String startup,
            String mode,
            String encoding,
            Summary summary,
            List<FileResult> files,
            List<MdiRelationship> mdiRelationships,
            List<Transition> transitions,
            List<ProjectInput.Dependency> dependencies) {
        this(
                AppVersion.version(),
                input,
                projectName,
                startup,
                mode,
                encoding,
                summary,
                files,
                mdiRelationships,
                transitions,
                dependencies);
    }

    ProjectReport(
            String input,
            String projectName,
            String startup,
            String mode,
            String encoding,
            Summary summary,
            List<FileResult> files,
            List<MdiRelationship> mdiRelationships,
            List<Transition> transitions) {
        this(
                AppVersion.version(),
                input,
                projectName,
                startup,
                mode,
                encoding,
                summary,
                files,
                mdiRelationships,
                transitions,
                List.of());
    }

    record Summary(
            int forms,
            int analyzedFiles,
            int failedFiles,
            int skippedFiles,
            int astAttempts,
            int astSuccesses,
            Double astSuccessRate,
            int regexFallbackFiles,
            int regexFallbackCount,
            int modules,
            int classes,
            int userControls) {
        Summary(
                int forms,
                int analyzedFiles,
                int failedFiles,
                int skippedFiles,
                int astAttempts,
                int astSuccesses,
                Double astSuccessRate,
                int regexFallbackFiles,
                int regexFallbackCount,
                int modules,
                int classes) {
            this(
                    forms,
                    analyzedFiles,
                    failedFiles,
                    skippedFiles,
                    astAttempts,
                    astSuccesses,
                    astSuccessRate,
                    regexFallbackFiles,
                    regexFallbackCount,
                    modules,
                    classes,
                    0);
        }
    }

    record FileResult(
            String sourceFile,
            String kind,
            int projectLine,
            String name,
            String caption,
            String status,
            String codeParseEngine,
            boolean hasMain,
            int procedureCount,
            List<CodeIr.Diagnostic> diagnostics,
            List<ScreenIr.Warning> warnings,
            Map<String, String> artifacts) {
        FileResult {
            diagnostics = List.copyOf(diagnostics);
            warnings = List.copyOf(warnings);
            artifacts = Collections.unmodifiableMap(new TreeMap<>(artifacts));
        }
    }

    record MdiRelationship(String parent, List<String> children) {
        MdiRelationship {
            children = List.copyOf(children);
        }
    }

    record Transition(
            String sourceFile,
            String sourceName,
            String targetFile,
            boolean resolved,
            CodeIr.Transition evidence) {}
}
