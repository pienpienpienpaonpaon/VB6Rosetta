package vb6rosetta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import vb6rosetta.Docgen.Options;
import vb6rosetta.Docgen.Target;
import vb6rosetta.ProjectInput.Kind;
import vb6rosetta.ProjectInput.Reference;
import vb6rosetta.ProjectReport.FileResult;

final class ProjectGenerator {
    private static final List<String> ASSETS =
            List.of("xp.css", "xp-css-LICENSE.txt", "screen.css", "tabs.js");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Options options;
    private final PrintStream out;
    private final PrintStream err;

    ProjectGenerator(Options options, PrintStream out, PrintStream err) {
        this.options = options;
        this.out = out;
        this.err = err;
    }

    int generate() throws IOException {
        Path input = options.input().toAbsolutePath().normalize();
        if (!Files.isRegularFile(input)) {
            throw new IOException("入力ファイルを読み込めません。");
        }
        String inputName = ProjectInput.filename(input);
        var project =
                options.project()
                        ? ProjectInput.readProject(input, options.encoding())
                        : new ProjectInput.Project(
                                ProjectInput.stem(inputName),
                                List.of(new Reference(Kind.FORM, "", inputName, 0)));
        var results = new ArrayList<FileResult>();
        List<Unit> units = load(input, project.references(), results);
        Map<String, String> aliases = aliases(units);
        var migrations = new ArrayList<XamlRenderer.MigrationNote>();
        var transitions = new ArrayList<ProjectReport.Transition>();
        Set<String> usedStems = new HashSet<>();
        Map<String, String> formPaths = formPaths(units);
        int fallbackCount = 0;
        for (Unit unit : units) {
            CodeIr code =
                    CodeAnalyzer.analyze(
                            unit.reference().file(),
                            unit.code(),
                            unit.firstLine(),
                            options.mode(),
                            controlNames(unit.screen()),
                            aliases);
            fallbackCount += code.fallbackCount();
            results.add(
                    writeUnit(
                            unit,
                            code,
                            allocateStem(unit.reference().file(), usedStems),
                            migrations));
            for (CodeIr.Transition transition : code.transitions()) {
                String target = formPaths.get(ProjectInput.key(transition.target()));
                transitions.add(
                        new ProjectReport.Transition(
                                unit.reference().file(),
                                unit.name(),
                                target,
                                target != null,
                                transition));
            }
        }
        var summary = summarize(results, fallbackCount);
        var report =
                new ProjectReport(
                        inputName,
                        project.name(),
                        options.mode(),
                        options.encoding().name(),
                        summary,
                        List.copyOf(results),
                        mdiRelationships(units),
                        List.copyOf(transitions));
        writeJson("report.json", report);
        if (options.targets().contains(Target.HTML)) {
            copyAssets();
            if (options.project()) {
                out.println(ProjectIndex.write(options.output(), report));
            }
        }
        if (options.targets().contains(Target.XAML)) {
            Path migrationReport = outputPath("xaml/xaml_migration_report.md");
            XamlRenderer.writeMigrationReport(migrationReport, migrations);
            out.println(migrationReport);
        }
        return summary.failedFiles() == 0 ? 0 : 1;
    }

    private List<Unit> load(Path input, List<Reference> references, List<FileResult> results)
            throws IOException {
        var units = new ArrayList<Unit>();
        Path root = Objects.requireNonNull(input.getParent()).toRealPath();
        Set<Path> seen = new HashSet<>();
        for (Reference reference : references) {
            if (!reference.supported()) {
                results.add(loadDiagnostic(reference, "skipped", "未対応のプロジェクト参照です。"));
                continue;
            }
            try {
                Path source =
                        options.project() ? ProjectInput.resolve(root, reference.file()) : input;
                if (!seen.add(source)) {
                    results.add(loadDiagnostic(reference, "skipped", "重複するプロジェクト参照です。"));
                    continue;
                }
                List<String> lines = ProjectInput.read(source, options.encoding());
                if (reference.kind() == Kind.FORM) {
                    var parsed = new FormParser().parse(lines, reference.file(), source);
                    int firstLine = parsed.codeStartLine();
                    units.add(
                            new Unit(
                                    reference,
                                    parsed.screen().form().name(),
                                    parsed.screen(),
                                    lines.subList(firstLine - 1, lines.size()),
                                    firstLine));
                } else {
                    String name =
                            reference.name().isBlank()
                                    ? ProjectInput.stem(ProjectInput.filename(source))
                                    : reference.name();
                    units.add(new Unit(reference, name, null, lines, 1));
                }
            } catch (IOException | IllegalArgumentException error) {
                if (!options.project()) {
                    throw error;
                }
                results.add(loadDiagnostic(reference, "error", error.getMessage()));
            }
        }
        return units;
    }

    private FileResult loadDiagnostic(Reference reference, String status, String message) {
        String severity = "error".equals(status) ? "error" : "warning";
        err.printf("%s L%d — %s%n", reference.file(), reference.line(), message);
        return new FileResult(
                reference.file(),
                reference.kind().name(),
                reference.line(),
                reference.name(),
                status,
                null,
                List.of(new CodeIr.Diagnostic(severity, reference.line(), message)),
                List.of(),
                Map.of(),
                null);
    }

    private FileResult writeUnit(
            Unit unit, CodeIr code, String stem, List<XamlRenderer.MigrationNote> migrations)
            throws IOException {
        boolean fallback = "regex-fallback".equals(code.codeParseEngine());
        boolean failed =
                !fallback
                        && code.diagnostics().stream()
                                .anyMatch(diagnostic -> "error".equals(diagnostic.severity()));
        for (CodeIr.Diagnostic diagnostic : code.diagnostics()) {
            err.printf(
                    "%s L%d [%s] %s%n",
                    unit.reference().file(),
                    diagnostic.line(),
                    fallback ? "warning" : diagnostic.severity(),
                    diagnostic.message());
        }

        Map<String, String> artifacts = new LinkedHashMap<>();
        List<ScreenIr.Warning> warnings = List.of();
        if (unit.screen() != null) {
            ScreenIr screen = unit.screen();
            warnings = screen.meta().warnings();
            var enriched =
                    new ScreenIr(
                            new ScreenIr.Meta(
                                    screen.meta().sourceFile(),
                                    warnings,
                                    options.mode(),
                                    code.codeParseEngine()),
                            screen.form(),
                            screen.controls(),
                            code);
            String ir = "ir/" + stem + ".ir.json";
            Path irPath = writeJson(ir, enriched);
            artifacts.put("ir", ir);
            ScreenIr parsed = JSON.readValue(irPath.toFile(), ScreenIr.class);
            if (options.targets().contains(Target.HTML)) {
                String html = "html/" + stem + ".html";
                Path path = outputPath(html);
                new HtmlRenderer().write(parsed, path);
                artifacts.put("html", html);
                out.println(path);
            }
            if (options.targets().contains(Target.XAML)) {
                String xaml = "xaml/" + stem + ".xaml";
                Path path = outputPath(xaml);
                migrations.addAll(XamlRenderer.render(parsed, path));
                artifacts.put("xaml", xaml);
                out.println(path);
            }
            code = parsed.code();
        }
        if (options.targets().contains(Target.LOGIC)) {
            String logic = "logic/" + stem + "_logic.md";
            Path path = outputPath(logic);
            Files.writeString(
                    path,
                    LogicRenderer.render(
                            code, unit.code(), unit.firstLine(), options.includeSource()));
            artifacts.put("logic", logic);
            out.println(path);
        }
        return new FileResult(
                unit.reference().file(),
                unit.reference().kind().name(),
                unit.reference().line(),
                unit.name(),
                failed ? "error" : fallback ? "fallback" : "ok",
                code.codeParseEngine(),
                code.diagnostics(),
                warnings,
                Collections.unmodifiableMap(artifacts),
                unit.screen() == null ? code : null);
    }

    private static ProjectReport.Summary summarize(List<FileResult> files, int fallbackCount) {
        int forms = 0;
        int analyzed = 0;
        int errors = 0;
        int skipped = 0;
        int attempts = 0;
        int ast = 0;
        int fallback = 0;
        for (FileResult file : files) {
            if (file.artifacts().containsKey("ir")) {
                forms++;
            }
            if (file.codeParseEngine() != null) {
                analyzed++;
                if (!"regex".equals(file.codeParseEngine())) {
                    attempts++;
                }
            }
            switch (file.status()) {
                case "error" -> errors++;
                case "skipped" -> skipped++;
                case "fallback" -> fallback++;
                default -> {
                    if ("proleap-ast".equals(file.codeParseEngine())) {
                        ast++;
                    }
                }
            }
        }
        Double astSuccessRate = attempts == 0 ? null : (double) ast / attempts;
        return new ProjectReport.Summary(
                forms,
                analyzed,
                errors,
                skipped,
                attempts,
                ast,
                astSuccessRate,
                fallback,
                fallbackCount);
    }

    private static Map<String, String> aliases(List<Unit> units) {
        Map<String, String> aliases = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (Unit unit : units) {
            if (unit.screen() == null) {
                continue;
            }
            String filename = ProjectInput.filename(Path.of(unit.reference().file()));
            for (String alias : List.of(unit.name(), ProjectInput.stem(filename))) {
                String key = ProjectInput.key(alias);
                String previous = aliases.putIfAbsent(key, unit.name());
                if (previous != null && !previous.equals(unit.name())) {
                    ambiguous.add(key);
                }
            }
        }
        ambiguous.forEach(aliases::remove);
        return aliases;
    }

    private static Map<String, String> formPaths(List<Unit> units) {
        return units.stream()
                .filter(unit -> unit.screen() != null)
                .collect(
                        Collectors.toMap(
                                unit -> ProjectInput.key(unit.name()),
                                unit -> unit.reference().file(),
                                (first, second) -> first));
    }

    private static Set<String> controlNames(ScreenIr screen) {
        Set<String> names = new HashSet<>();
        if (screen != null) {
            addControls(screen.controls(), names);
            addMenus(screen.form().menus(), names);
        }
        return names;
    }

    private static void addControls(List<ScreenIr.Control> controls, Set<String> names) {
        for (ScreenIr.Control control : controls) {
            names.add(control.name());
            addControls(control.children(), names);
        }
    }

    private static void addMenus(List<ScreenIr.Menu> menus, Set<String> names) {
        for (ScreenIr.Menu menu : menus) {
            names.add(menu.name());
            addMenus(menu.children(), names);
        }
    }

    private static List<ProjectReport.MdiRelationship> mdiRelationships(List<Unit> units) {
        List<ScreenIr.Form> forms =
                units.stream()
                        .filter(unit -> unit.screen() != null)
                        .map(unit -> unit.screen().form())
                        .toList();
        List<String> parents =
                forms.stream()
                        .filter(form -> "VB.MDIForm".equalsIgnoreCase(form.type()))
                        .map(ScreenIr.Form::name)
                        .toList();
        if (parents.size() != 1) {
            return List.of();
        }
        List<String> children =
                forms.stream().filter(ScreenIr.Form::mdiChild).map(ScreenIr.Form::name).toList();
        return List.of(new ProjectReport.MdiRelationship(parents.getFirst(), children));
    }

    private static String allocateStem(String path, Set<String> used) {
        String stem = ProjectInput.stem(ProjectInput.filename(Path.of(path)));
        String candidate = stem;
        for (int suffix = 2; !used.add(ProjectInput.key(candidate)); suffix++) {
            candidate = stem + "-" + suffix;
        }
        return candidate;
    }

    private Path writeJson(String artifact, Object value) throws IOException {
        Path path = outputPath(artifact);
        JSON.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), value);
        out.println(path);
        return path;
    }

    private Path outputPath(String relative) throws IOException {
        Path path = options.output().resolve(relative);
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        return path;
    }

    private void copyAssets() throws IOException {
        for (String asset : ASSETS) {
            try (var resource = Docgen.class.getResourceAsStream("/assets/" + asset)) {
                if (resource == null) {
                    throw new IOException("アプリケーション資産が見つかりません — " + asset);
                }
                Files.copy(
                        resource,
                        outputPath("assets/" + asset),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private record Unit(
            Reference reference, String name, ScreenIr screen, List<String> code, int firstLine) {}
}
