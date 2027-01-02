package vb6rosetta;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import vb6rosetta.ProjectInput.Kind;
import vb6rosetta.ProjectInput.Reference;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.Vb6Rosetta.Options;
import vb6rosetta.Vb6Rosetta.Target;

final class ProjectGenerator {
    private static final List<String> BASE_ASSETS =
            List.of(
                    "xp.css",
                    "xp-css-LICENSE.txt",
                    "screen.css",
                    "tabs.js",
                    "preview.js",
                    "favicon.png");
    private static final List<String> VIEWER_COMMON_ASSETS =
            List.of(
                    "viewer.css",
                    "viewer.js",
                    "github.min.css",
                    "highlight.min.js",
                    "highlight-js-LICENSE.txt");
    private static final List<String> MARKDOWN_ASSETS =
            List.of("markdown-it.min.js", "markdown-it-LICENSE.txt");
    private static final List<String> VB_HIGHLIGHT_ASSETS = List.of("hljs-vbnet.min.js");
    private static final List<String> MERMAID_ASSETS =
            List.of("mermaid.min.js", "mermaid-LICENSE.txt");
    private static final List<String> PROJECT_DIAGRAM_ASSETS = List.of("diagram.js");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ObjectMapper IR_JSON =
            new ObjectMapper().setDefaultPropertyInclusion(JsonInclude.Include.NON_EMPTY);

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
                                null,
                                List.of(
                                        new Reference(
                                                inputName.toLowerCase(Locale.ROOT).endsWith(".ctl")
                                                        ? Kind.USERCONTROL
                                                        : Kind.FORM,
                                                "",
                                                inputName,
                                                0)));
        var results = new ArrayList<FileResult>();
        Path inputRoot = Objects.requireNonNull(input.getParent()).toRealPath();
        List<Unit> units = load(input, inputRoot, project.references(), results);
        Map<String, String> aliases = aliases(units);
        var migrations = new ArrayList<XamlRenderer.MigrationNote>();
        var transitions = new ArrayList<ProjectReport.Transition>();
        Map<String, CodeIr> codesByFile = new LinkedHashMap<>();
        List<CrossReferenceAnalyzer.UnitSource> unitSources = new ArrayList<>();
        Set<String> usedStems = new HashSet<>();
        Map<Unit, String> stems = new IdentityHashMap<>();
        Map<String, String> projectUserControls = new HashMap<>();
        for (Unit unit : units) {
            String stem = allocateStem(unit.reference().file(), usedStems);
            stems.put(unit, stem);
            if (unit.reference().kind() == Kind.USERCONTROL) {
                String xamlPath = "xaml/" + stem + ".xaml";
                projectUserControls.putIfAbsent(ProjectInput.key(unit.name()), xamlPath);
                String fileStem =
                        ProjectInput.stem(ProjectInput.filename(Path.of(unit.reference().file())));
                projectUserControls.putIfAbsent(ProjectInput.key(fileStem), xamlPath);
            }
        }
        Map<String, String> immutableUserControls = Map.copyOf(projectUserControls);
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
                            aliases,
                            project.conditionalConstants());
            fallbackCount += code.fallbackCount();
            codesByFile.put(unit.reference().file(), code);
            unitSources.add(
                    new CrossReferenceAnalyzer.UnitSource(
                            unit.reference().file(),
                            unit.name(),
                            unit.reference().kind().name(),
                            unit.code(),
                            unit.firstLine(),
                            code));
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
        Map<String, CrossReferenceAnalyzer.UnitSource> sourcesByFile =
                unitSources.stream()
                        .collect(
                                Collectors.toMap(
                                        CrossReferenceAnalyzer.UnitSource::sourceFile,
                                        source -> source));
        for (Unit unit : units) {
            var source = sourcesByFile.get(unit.reference().file());
            results.add(
                    writeUnit(
                            project.name(),
                            unit,
                            source,
                            stems.get(unit),
                            migrations,
                            immutableUserControls,
                            unitSources,
                            inputRoot));
        }
        var summary = summarize(results, fallbackCount);
        var report =
                new ProjectReport(
                        AppVersion.version(),
                        inputName,
                        project.name(),
                        project.startup(),
                        options.mode(),
                        options.encoding().name(),
                        summary,
                        List.copyOf(results),
                        mdiRelationships(units),
                        List.copyOf(transitions),
                        project.dependencies());
        writeJson("report.json", report);
        CrossReferenceAnalyzer.CrossReferences crossRefs = null;
        if (options.project()) {
            crossRefs = CrossReferenceAnalyzer.analyze(report, unitSources);
            out.println(CrossReferenceAnalyzer.writeJson(options.output(), crossRefs));
            out.println(
                    CrossReferenceAnalyzer.writeMarkdown(
                            options.output(), crossRefs, project.name()));
        }
        boolean hasHtml = options.targets().contains(Target.HTML);
        boolean hasXaml = options.targets().contains(Target.XAML);
        boolean hasLogic = options.targets().contains(Target.LOGIC);
        boolean hasTransitionsMd = options.project() && (hasHtml || hasLogic);
        Map<String, String> migrationArtifacts = new LinkedHashMap<>();
        String runtime = "migration/runtime_contract.json";
        writeJson(runtime, RuntimeMigrationFacts.analyze(unitSources), IR_JSON);
        migrationArtifacts.put("runtimeContract", runtime);
        if (options.project() && options.exportSource()) {
            String projectSource = "source/project/" + inputName;
            Path destination = MigrationResources.destination(options.output(), projectSource);
            Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
            migrationArtifacts.put("projectSource", projectSource);
            out.println(destination);
        }
        out.println(
                LlmManifestWriter.writeManifest(
                        options.output(),
                        report,
                        codesByFile,
                        crossRefs != null,
                        migrationArtifacts));
        if (options.project()) {
            out.println(
                    LlmManifestWriter.writeIndex(
                            options.output(),
                            report,
                            codesByFile,
                            hasTransitionsMd,
                            hasXaml,
                            crossRefs,
                            migrationArtifacts));
        }
        ScreenRelationDiagram.DiagramBundle diagram =
                options.project() ? ScreenRelationDiagram.build(report) : null;
        if (hasTransitionsMd) {
            Path transitionsMd = outputPath("transitions.md");
            Files.writeString(
                    transitionsMd, ScreenRelationDiagram.renderMarkdown(report, crossRefs));
            out.println(transitionsMd);
        }
        if (hasXaml) {
            Path migrationReport = outputPath("xaml/xaml_migration_report.md");
            XamlRenderer.writeMigrationReport(migrationReport, migrations);
            out.println(migrationReport);
            if (hasHtml) {
                var breadcrumbs = new ArrayList<DocumentViewerRenderer.Breadcrumb>();
                var navLinks = new ArrayList<DocumentViewerRenderer.NavLink>();
                if (options.project()) {
                    breadcrumbs.add(
                            DocumentViewerRenderer.Breadcrumb.link(
                                    project.name(), "../index.html"));
                    navLinks.add(new DocumentViewerRenderer.NavLink("プロジェクト一覧", "../index.html"));
                    navLinks.add(
                            new DocumentViewerRenderer.NavLink("画面遷移図", "../index.html#diagram"));
                }
                breadcrumbs.add(DocumentViewerRenderer.Breadcrumb.current("WPF XAML 移植課題"));
                Path migrationHtml = outputPath("xaml/xaml_migration_report.html");
                DocumentViewerRenderer.writeMarkdown(
                        "WPF XAML 移植課題",
                        project.name() + " · xaml_migration_report.md",
                        Files.readString(migrationReport),
                        "xaml_migration_report.md",
                        breadcrumbs,
                        navLinks,
                        migrationHtml);
                out.println(migrationHtml);
            }
        }
        if (hasHtml) {
            copyAssets(diagram != null && diagram.hasDiagram());
            if (options.project()) {
                out.println(ProjectIndex.write(options.output(), report, hasXaml, diagram));
            }
        }
        return summary.failedFiles() == 0 ? 0 : 1;
    }

    private List<Unit> load(
            Path input, Path root, List<Reference> references, List<FileResult> results)
            throws IOException {
        var units = new ArrayList<Unit>();
        Set<Path> seen = new HashSet<>();
        for (Reference reference : references) {
            if (!reference.supported()) {
                results.add(loadDiagnostic(reference, "skipped", "未対応のプロジェクト参照です。"));
                continue;
            }
            try {
                Path source =
                        options.project()
                                ? ProjectInput.resolve(root, reference.file())
                                : input.toRealPath();
                if (!seen.add(source)) {
                    results.add(loadDiagnostic(reference, "skipped", "重複するプロジェクト参照です。"));
                    continue;
                }
                List<String> lines = ProjectInput.read(source, options.encoding());
                if (reference.kind() == Kind.FORM || reference.kind() == Kind.USERCONTROL) {
                    var parsed = new FormParser().parse(lines, reference.file(), source);
                    int firstLine = parsed.codeStartLine();
                    units.add(
                            new Unit(
                                    reference,
                                    source,
                                    parsed.screen().form().name(),
                                    parsed.screen(),
                                    lines,
                                    lines.subList(firstLine - 1, lines.size()),
                                    firstLine));
                } else {
                    String name =
                            reference.name().isBlank()
                                    ? ProjectInput.stem(ProjectInput.filename(source))
                                    : reference.name();
                    units.add(new Unit(reference, source, name, null, lines, lines, 1));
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
                null,
                status,
                null,
                false,
                0,
                List.of(new CodeIr.Diagnostic(severity, reference.line(), message)),
                List.of(),
                Map.of());
    }

    private FileResult writeUnit(
            String projectName,
            Unit unit,
            CrossReferenceAnalyzer.UnitSource source,
            String stem,
            List<XamlRenderer.MigrationNote> migrations,
            Map<String, String> projectUserControls,
            List<CrossReferenceAnalyzer.UnitSource> unitSources,
            Path inputRoot)
            throws IOException {
        CodeIr code = source.code();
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
        boolean hasHtml = options.targets().contains(Target.HTML);
        boolean hasXaml = options.targets().contains(Target.XAML);
        boolean hasLogic = options.targets().contains(Target.LOGIC);
        String sourceFileName = null;
        String sourceContent = null;
        String sourceHtmlFileName = null;
        String sourceViewerHref = null;
        if (options.exportSource()) {
            String originalName = ProjectInput.filename(Path.of(unit.reference().file()));
            sourceFileName = stem + extension(originalName);
            String sourceArtifact = "source/" + sourceFileName;
            Path sourcePath = outputPath(sourceArtifact);
            sourceContent =
                    unit.rawLines().isEmpty() ? "" : String.join("\n", unit.rawLines()) + "\n";
            Files.writeString(sourcePath, sourceContent, StandardCharsets.UTF_8);
            artifacts.put("source", sourceArtifact);
            out.println(sourcePath);
            if (hasHtml) {
                sourceHtmlFileName = sourceFileName + ".html";
                sourceViewerHref =
                        "../source/" + DocumentViewerRenderer.encodeFileName(sourceHtmlFileName);
            }
        }
        List<ScreenIr.Warning> warnings = List.of();
        ScreenIr parsedScreen = null;
        if (unit.screen() != null) {
            ScreenIr screen = unit.screen();
            warnings = screen.meta().warnings();
            var enriched =
                    new ScreenIr(
                            new ScreenIr.Meta(
                                    screen.meta().sourceFile(),
                                    warnings,
                                    options.mode(),
                                    code.codeParseEngine(),
                                    AppVersion.version()),
                            screen.form(),
                            screen.controls(),
                            code);
            String ir = "ir/" + stem + ".ir.json";
            Path irPath = writeJson(ir, enriched, IR_JSON);
            artifacts.put("ir", ir);
            ScreenIr parsed = IR_JSON.readValue(irPath.toFile(), ScreenIr.class);
            parsedScreen = parsed;
            Map<Integer, XamlRenderer.ControlMapping> xamlMappings = new LinkedHashMap<>();
            if (hasHtml) {
                String html = "html/" + stem + ".html";
                Path path = outputPath(html);
                new HtmlRenderer()
                        .write(
                                parsed,
                                path,
                                screenBreadcrumbs(projectName, unit.name()),
                                screenNavLinks(stem, hasLogic, hasXaml, sourceViewerHref),
                                sourceViewerHref);
                artifacts.put("html", html);
                out.println(path);
            }
            if (hasXaml) {
                String xamlFile = stem + ".xaml";
                String xaml = "xaml/" + xamlFile;
                Path path = outputPath(xaml);
                migrations.addAll(
                        XamlRenderer.render(parsed, path, projectUserControls, xamlMappings));
                artifacts.put("xaml", xaml);
                out.println(path);
                if (hasHtml) {
                    String xamlHtml = "xaml/" + xamlFile + ".html";
                    Path viewerPath = outputPath(xamlHtml);
                    DocumentViewerRenderer.writeXaml(
                            unit.name() + " — WPF XAML",
                            unit.reference().file() + " · " + xamlFile,
                            Files.readString(path),
                            xamlFile,
                            xamlBreadcrumbs(projectName, unit.name(), stem),
                            xamlNavLinks(stem, hasLogic, sourceViewerHref),
                            sourceViewerHref,
                            viewerPath);
                    artifacts.put("xamlHtml", xamlHtml);
                    out.println(viewerPath);
                }
            }
            String uiContract = "migration/" + stem + ".ui.json";
            writeJson(
                    uiContract,
                    UiMigrationFacts.extract(
                            parsed, source, unitSources, xamlMappings, unit.rawLines()),
                    IR_JSON);
            artifacts.put("uiContract", uiContract);
            var resources =
                    MigrationResources.collect(
                            parsed,
                            inputRoot,
                            unit.path(),
                            options.output(),
                            stem,
                            options.exportAssets());
            if (!resources.isEmpty()) {
                String resourceIndex = "migration/" + stem + ".resources.json";
                writeJson(resourceIndex, resources, IR_JSON);
                artifacts.put("resourceIndex", resourceIndex);
            }
            code = parsed.code();
        } else {
            var moduleIr =
                    new ModuleIr(
                            new ModuleIr.Meta(
                                    unit.reference().file(),
                                    unit.reference().kind().name(),
                                    unit.name(),
                                    options.mode(),
                                    code.codeParseEngine(),
                                    AppVersion.version()),
                            code);
            String ir = "ir/" + stem + ".ir.json";
            writeJson(ir, moduleIr, IR_JSON);
            artifacts.put("ir", ir);
        }
        if (sourceHtmlFileName != null) {
            String sourceHtml = "source/" + sourceHtmlFileName;
            Path sourceHtmlPath = outputPath(sourceHtml);
            DocumentViewerRenderer.writeSource(
                    unit.name() + " — 元ソース",
                    unit.reference().file() + " · " + sourceFileName,
                    sourceContent,
                    sourceFileName,
                    buildSourceMeta(unit, parsedScreen, code),
                    sourceBreadcrumbs(projectName, unit.name(), stem, parsedScreen != null),
                    sourceNavLinks(stem, parsedScreen != null, hasLogic, hasXaml),
                    sourceHtmlPath);
            artifacts.put("sourceHtml", sourceHtml);
            out.println(sourceHtmlPath);
        }
        if (hasLogic) {
            String logicFile = stem + "_logic.md";
            String logic = "logic/" + logicFile;
            Path path = outputPath(logic);
            String markdown =
                    LogicRenderer.render(
                            code, unit.code(), unit.firstLine(), options.includeSource());
            Files.writeString(path, markdown);
            artifacts.put("logic", logic);
            out.println(path);
            if (hasHtml) {
                String logicHtml = "logic/" + stem + "_logic.html";
                Path viewerPath = outputPath(logicHtml);
                DocumentViewerRenderer.writeMarkdown(
                        unit.name() + " — ロジック仕様書",
                        unit.reference().file()
                                + " · "
                                + options.mode()
                                + " · "
                                + code.codeParseEngine(),
                        markdown,
                        logicFile,
                        logicBreadcrumbs(projectName, unit.name(), stem, unit.screen() != null),
                        logicNavLinks(stem, unit.screen() != null, hasXaml, sourceViewerHref),
                        sourceViewerHref,
                        viewerPath);
                artifacts.put("logicHtml", logicHtml);
                out.println(viewerPath);
            }
        }
        String caption =
                unit.screen() != null && !unit.screen().form().caption().isBlank()
                        ? unit.screen().form().caption()
                        : null;
        boolean hasMain =
                code.procedures().stream()
                        .anyMatch(procedure -> "main".equalsIgnoreCase(procedure.name()));
        return new FileResult(
                unit.reference().file(),
                unit.reference().kind().name(),
                unit.reference().line(),
                unit.name(),
                caption,
                failed ? "error" : fallback ? "fallback" : "ok",
                code.codeParseEngine(),
                hasMain,
                code.procedures().size(),
                code.diagnostics(),
                warnings,
                Collections.unmodifiableMap(artifacts));
    }

    private static ProjectReport.Summary summarize(List<FileResult> files, int fallbackCount) {
        int forms = 0;
        int userControls = 0;
        int modules = 0;
        int classes = 0;
        int analyzed = 0;
        int errors = 0;
        int skipped = 0;
        int attempts = 0;
        int ast = 0;
        int fallback = 0;
        for (FileResult file : files) {
            if (file.artifacts().containsKey("ir")) {
                switch (file.kind()) {
                    case "FORM" -> forms++;
                    case "USERCONTROL" -> userControls++;
                    case "MODULE" -> modules++;
                    case "CLASS" -> classes++;
                    default -> {}
                }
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
                fallbackCount,
                modules,
                classes,
                userControls);
    }

    private static Map<String, String> aliases(List<Unit> units) {
        Map<String, String> aliases = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (Unit unit : units) {
            if (unit.screen() == null || unit.reference().kind() != Kind.FORM) {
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
                .filter(unit -> unit.screen() != null && unit.reference().kind() == Kind.FORM)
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
                        .filter(
                                unit ->
                                        unit.screen() != null
                                                && unit.reference().kind() == Kind.FORM)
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

    private Path writeJson(String artifact, Object value, ObjectMapper mapper) throws IOException {
        Path path = outputPath(artifact);
        mapper.writeValue(path.toFile(), value);
        out.println(path);
        return path;
    }

    private Path outputPath(String relative) throws IOException {
        Path path = options.output().resolve(relative);
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        return path;
    }

    private List<DocumentViewerRenderer.Breadcrumb> screenBreadcrumbs(
            String projectName, String unitName) {
        var crumbs = new ArrayList<DocumentViewerRenderer.Breadcrumb>();
        if (options.project()) {
            crumbs.add(DocumentViewerRenderer.Breadcrumb.link(projectName, "../index.html"));
            crumbs.add(DocumentViewerRenderer.Breadcrumb.link("画面とモジュール", "../index.html#files"));
        }
        crumbs.add(DocumentViewerRenderer.Breadcrumb.current(unitName + "（画面設計書）"));
        return crumbs;
    }

    private List<DocumentViewerRenderer.Breadcrumb> logicBreadcrumbs(
            String projectName, String unitName, String stem, boolean hasScreen) {
        var crumbs = new ArrayList<DocumentViewerRenderer.Breadcrumb>();
        if (options.project()) {
            crumbs.add(DocumentViewerRenderer.Breadcrumb.link(projectName, "../index.html"));
        }
        if (hasScreen) {
            crumbs.add(
                    DocumentViewerRenderer.Breadcrumb.link(
                            unitName,
                            "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
            crumbs.add(DocumentViewerRenderer.Breadcrumb.current("ロジック仕様書"));
        } else {
            if (options.project()) {
                crumbs.add(
                        DocumentViewerRenderer.Breadcrumb.link("画面とモジュール", "../index.html#files"));
            }
            crumbs.add(DocumentViewerRenderer.Breadcrumb.current(unitName + "（ロジック仕様書）"));
        }
        return crumbs;
    }

    private List<DocumentViewerRenderer.Breadcrumb> xamlBreadcrumbs(
            String projectName, String unitName, String stem) {
        var crumbs = new ArrayList<DocumentViewerRenderer.Breadcrumb>();
        if (options.project()) {
            crumbs.add(DocumentViewerRenderer.Breadcrumb.link(projectName, "../index.html"));
        }
        crumbs.add(
                DocumentViewerRenderer.Breadcrumb.link(
                        unitName,
                        "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
        crumbs.add(DocumentViewerRenderer.Breadcrumb.current("WPF XAML"));
        return crumbs;
    }

    private List<DocumentViewerRenderer.NavLink> screenNavLinks(
            String stem, boolean hasLogic, boolean hasXaml, String sourceViewerHref) {
        var links = new ArrayList<DocumentViewerRenderer.NavLink>();
        if (options.project()) {
            links.add(new DocumentViewerRenderer.NavLink("プロジェクト一覧", "../index.html"));
            links.add(new DocumentViewerRenderer.NavLink("画面遷移図", "../index.html#diagram"));
        }
        if (hasLogic) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "ロジック仕様書",
                            "../logic/"
                                    + DocumentViewerRenderer.encodeFileName(stem + "_logic.html")));
        }
        if (hasXaml) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "WPF XAML",
                            "../xaml/"
                                    + DocumentViewerRenderer.encodeFileName(stem + ".xaml.html")));
        }
        if (sourceViewerHref != null) {
            links.add(new DocumentViewerRenderer.NavLink("元ソース", sourceViewerHref));
        }
        return links;
    }

    private List<DocumentViewerRenderer.NavLink> xamlNavLinks(
            String stem, boolean hasLogic, String sourceViewerHref) {
        var links = new ArrayList<DocumentViewerRenderer.NavLink>();
        if (options.project()) {
            links.add(new DocumentViewerRenderer.NavLink("プロジェクト一覧", "../index.html"));
            links.add(new DocumentViewerRenderer.NavLink("画面遷移図", "../index.html#diagram"));
        }
        links.add(
                new DocumentViewerRenderer.NavLink(
                        "画面設計書",
                        "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
        if (hasLogic) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "ロジック仕様書",
                            "../logic/"
                                    + DocumentViewerRenderer.encodeFileName(stem + "_logic.html")));
        }
        if (sourceViewerHref != null) {
            links.add(new DocumentViewerRenderer.NavLink("元ソース", sourceViewerHref));
        }
        links.add(new DocumentViewerRenderer.NavLink("XAML 移植課題", "xaml_migration_report.html"));
        return links;
    }

    private List<DocumentViewerRenderer.NavLink> logicNavLinks(
            String stem, boolean hasScreen, boolean hasXaml, String sourceViewerHref) {
        var links = new ArrayList<DocumentViewerRenderer.NavLink>();
        if (options.project()) {
            links.add(new DocumentViewerRenderer.NavLink("プロジェクト一覧", "../index.html"));
            links.add(new DocumentViewerRenderer.NavLink("画面遷移図", "../index.html#diagram"));
        }
        if (hasScreen) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "画面設計書",
                            "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
            if (hasXaml) {
                links.add(
                        new DocumentViewerRenderer.NavLink(
                                "WPF XAML",
                                "../xaml/"
                                        + DocumentViewerRenderer.encodeFileName(
                                                stem + ".xaml.html")));
            }
        }
        if (sourceViewerHref != null) {
            links.add(new DocumentViewerRenderer.NavLink("元ソース", sourceViewerHref));
        }
        return links;
    }

    private List<DocumentViewerRenderer.Breadcrumb> sourceBreadcrumbs(
            String projectName, String unitName, String stem, boolean hasScreen) {
        var crumbs = new ArrayList<DocumentViewerRenderer.Breadcrumb>();
        if (options.project()) {
            crumbs.add(DocumentViewerRenderer.Breadcrumb.link(projectName, "../index.html"));
        }
        if (hasScreen) {
            crumbs.add(
                    DocumentViewerRenderer.Breadcrumb.link(
                            unitName,
                            "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
            crumbs.add(DocumentViewerRenderer.Breadcrumb.current("元ソース"));
        } else {
            if (options.project()) {
                crumbs.add(
                        DocumentViewerRenderer.Breadcrumb.link("画面とモジュール", "../index.html#files"));
            }
            crumbs.add(DocumentViewerRenderer.Breadcrumb.current(unitName + "（元ソース）"));
        }
        return crumbs;
    }

    private List<DocumentViewerRenderer.NavLink> sourceNavLinks(
            String stem, boolean hasScreen, boolean hasLogic, boolean hasXaml) {
        var links = new ArrayList<DocumentViewerRenderer.NavLink>();
        if (options.project()) {
            links.add(new DocumentViewerRenderer.NavLink("プロジェクト一覧", "../index.html"));
            links.add(new DocumentViewerRenderer.NavLink("画面遷移図", "../index.html#diagram"));
        }
        if (hasScreen) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "画面設計書",
                            "../html/" + DocumentViewerRenderer.encodeFileName(stem + ".html")));
        }
        if (hasLogic) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "ロジック仕様書",
                            "../logic/"
                                    + DocumentViewerRenderer.encodeFileName(stem + "_logic.html")));
        }
        if (hasScreen && hasXaml) {
            links.add(
                    new DocumentViewerRenderer.NavLink(
                            "WPF XAML",
                            "../xaml/"
                                    + DocumentViewerRenderer.encodeFileName(stem + ".xaml.html")));
        }
        return links;
    }

    private static DocumentViewerRenderer.SourceMeta buildSourceMeta(
            Unit unit, ScreenIr parsed, CodeIr code) {
        var outline = new ArrayList<DocumentViewerRenderer.SourceOutlineItem>();
        if (parsed != null) {
            collectControlOutline(parsed.controls(), 0, outline);
        }
        for (CodeIr.Procedure proc : code.procedures()) {
            outline.add(
                    new DocumentViewerRenderer.SourceOutlineItem(
                            "procedures",
                            proc.name(),
                            proc.event() ? "Event" : proc.kind(),
                            proc.lineStart(),
                            proc.lineEnd(),
                            0));
        }
        return new DocumentViewerRenderer.SourceMeta(
                unit.firstLine(), unit.reference().kind().name(), outline);
    }

    private static void collectControlOutline(
            List<ScreenIr.Control> controls,
            int depth,
            List<DocumentViewerRenderer.SourceOutlineItem> outline) {
        for (ScreenIr.Control control : controls) {
            outline.add(
                    new DocumentViewerRenderer.SourceOutlineItem(
                            "controls",
                            control.displayName(),
                            control.type(),
                            control.line(),
                            control.endLine(),
                            Math.min(depth, 3)));
            collectControlOutline(control.children(), depth + 1, outline);
        }
    }

    private void copyAssets(boolean includeDiagram) throws IOException {
        copyAssetList(BASE_ASSETS);
        boolean hasLogic = options.targets().contains(Target.LOGIC);
        boolean hasXaml = options.targets().contains(Target.XAML);
        boolean hasSource = options.exportSource();
        if (hasLogic || hasXaml || hasSource) {
            copyAssetList(VIEWER_COMMON_ASSETS);
        }
        if (hasLogic || hasXaml) {
            copyAssetList(MARKDOWN_ASSETS);
        }
        if (hasLogic || hasSource) {
            copyAssetList(VB_HIGHLIGHT_ASSETS);
        }
        if (hasLogic || includeDiagram) {
            copyAssetList(MERMAID_ASSETS);
        }
        if (includeDiagram) {
            copyAssetList(PROJECT_DIAGRAM_ASSETS);
        }
    }

    private void copyAssetList(List<String> assets) throws IOException {
        for (String asset : assets) {
            try (var resource = Vb6Rosetta.class.getResourceAsStream("/assets/" + asset)) {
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

    private static String extension(String filename) {
        int period = filename.lastIndexOf('.');
        return period > 0 ? filename.substring(period) : "";
    }

    private record Unit(
            Reference reference,
            Path path,
            String name,
            ScreenIr screen,
            List<String> rawLines,
            List<String> code,
            int firstLine) {}
}
