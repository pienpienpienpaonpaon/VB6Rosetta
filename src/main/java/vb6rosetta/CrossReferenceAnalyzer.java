package vb6rosetta;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class CrossReferenceAnalyzer {
    private static final ObjectMapper JSON =
            new ObjectMapper().setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
    private static final Pattern COMMENT = CodeFacts.pattern("'|(?:^|(?<=[:\\s]))Rem(?=\\s|$)");
    private static final Pattern INLINE_IF = CodeFacts.pattern("^If\\b.*?\\bThen\\s+");
    private static final Pattern ELSE = CodeFacts.pattern("\\s+Else\\s+");
    private static final Pattern AS_TYPE = CodeFacts.pattern("\\bAs\\s+(.+)$");

    private CrossReferenceAnalyzer() {}

    record UnitSource(
            String sourceFile,
            String unitName,
            String kind,
            List<String> codeLines,
            int firstLine,
            CodeIr code) {
        UnitSource {
            codeLines = List.copyOf(codeLines);
        }
    }

    record CrossReferences(
            List<ScreenDataContract> screenDataContracts,
            List<GlobalSymbolRef> globalSymbols,
            List<ProcedureCallerRef> moduleProcedureCallers) {
        CrossReferences {
            screenDataContracts = List.copyOf(screenDataContracts);
            globalSymbols = List.copyOf(globalSymbols);
            moduleProcedureCallers = List.copyOf(moduleProcedureCallers);
        }
    }

    record ScreenDataContract(
            String fromFile,
            String fromName,
            String toFile,
            String toName,
            String procedure,
            String action,
            String modality,
            int showLine,
            List<MemberAccess> inputs,
            List<MemberAccess> outputs) {
        ScreenDataContract {
            inputs = List.copyOf(inputs);
            outputs = List.copyOf(outputs);
        }
    }

    record MemberAccess(
            String kind,
            String member,
            String memberType,
            int line,
            String detail,
            String source) {}

    record GlobalSymbolRef(
            String symbol,
            String definedInFile,
            String definedInModule,
            String declaration,
            int line,
            List<Site> readers,
            List<Site> writers) {
        GlobalSymbolRef {
            readers = List.copyOf(readers);
            writers = List.copyOf(writers);
        }
    }

    record ProcedureCallerRef(
            String moduleName,
            String sourceFile,
            String procedure,
            String signature,
            int line,
            List<Site> callers) {
        ProcedureCallerRef {
            callers = List.copyOf(callers);
        }
    }

    record Site(String file, String unitName, String procedure, int line) {}

    static CrossReferences analyze(ProjectReport report, List<UnitSource> units) {
        Map<String, UnitSource> unitsByFile = new LinkedHashMap<>();
        Map<String, UnitSource> formsByKey = new HashMap<>();
        for (UnitSource unit : units) {
            unitsByFile.put(unit.sourceFile(), unit);
            if ("FORM".equals(unit.kind())) {
                formsByKey.putIfAbsent(key(unit.unitName()), unit);
                String stem = ProjectInput.stem(ProjectInput.filename(Path.of(unit.sourceFile())));
                formsByKey.putIfAbsent(key(stem), unit);
            }
        }
        List<PreparedUnit> prepared = units.stream().map(PreparedUnit::from).toList();
        List<ScreenDataContract> contracts =
                extractScreenDataContracts(report, unitsByFile, formsByKey);
        List<GlobalSymbolRef> globals = extractGlobalSymbols(prepared);
        List<ProcedureCallerRef> callers = extractModuleProcedureCallers(units);
        return new CrossReferences(contracts, globals, callers);
    }

    static Path writeJson(Path output, CrossReferences refs) throws IOException {
        Path path = output.resolve("cross_references.json");
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        JSON.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), refs);
        return path;
    }

    static Path writeMarkdown(Path output, CrossReferences refs, String projectName)
            throws IOException {
        Path path = output.resolve("cross_references.md");
        Files.createDirectories(Objects.requireNonNull(path.toAbsolutePath().getParent()));
        Files.writeString(path, renderMarkdown(refs, projectName));
        return path;
    }

    static String renderMarkdown(CrossReferences refs, String projectName) {
        StringBuilder out = new StringBuilder();
        out.append("# クロスリファレンス・画面間データ契約: ").append(cleanText(projectName)).append("\n\n");
        out.append("- 画面間データ契約数: ").append(refs.screenDataContracts().size()).append('\n');
        out.append("- グローバル変数・定数数: ").append(refs.globalSymbols().size()).append('\n');
        out.append("- 共通プロシージャ数: ").append(refs.moduleProcedureCallers().size()).append('\n');

        out.append("\n## 画面間データ受け渡し\n\n");
        appendScreenDataContractsTable(out, refs.screenDataContracts());

        out.append("\n## グローバル変数・定数 クロスリファレンス\n\n");
        if (refs.globalSymbols().isEmpty()) {
            out.append("該当項目なし。\n");
        } else {
            out.append("| シンボル | 定義元 | 宣言 | 参照 (Read) | 更新 (Write) |\n");
            out.append("| --- | --- | --- | --- | --- |\n");
            for (GlobalSymbolRef ref : refs.globalSymbols()) {
                out.append("| ")
                        .append(inlineCell(ref.symbol()))
                        .append(" | ")
                        .append(tableCell(ref.definedInModule() + " (L" + ref.line() + ")"))
                        .append(" | ")
                        .append(tableCell(ref.declaration()))
                        .append(" | ")
                        .append(formatSites(ref.readers()))
                        .append(" | ")
                        .append(formatSites(ref.writers()))
                        .append(" |\n");
            }
        }

        out.append("\n## 共通モジュール プロシージャ呼び出し元\n\n");
        if (refs.moduleProcedureCallers().isEmpty()) {
            out.append("該当項目なし。\n");
        } else {
            out.append("| モジュール | プロシージャ | 呼び出し元 |\n");
            out.append("| --- | --- | --- |\n");
            for (ProcedureCallerRef ref : refs.moduleProcedureCallers()) {
                out.append("| ")
                        .append(inlineCell(ref.moduleName()))
                        .append(" | ")
                        .append(inlineCell(ref.signature()))
                        .append(" | ")
                        .append(formatSites(ref.callers()))
                        .append(" |\n");
            }
        }
        return out.toString();
    }

    static void appendScreenDataContractsTable(
            StringBuilder out, List<ScreenDataContract> contracts) {
        if (contracts.isEmpty()) {
            out.append("該当項目なし。\n");
            return;
        }
        out.append("| 遷移元 → 遷移先 | プロシージャ | 操作 | 入力（Show前） | 出力（Show後） |\n");
        out.append("| --- | --- | --- | --- | --- |\n");
        for (ScreenDataContract contract : contracts) {
            String action =
                    contract.modality() == null || contract.modality().isBlank()
                            ? contract.action()
                            : contract.action() + " (" + contract.modality() + ")";
            String proc = contract.procedure() == null ? "-" : contract.procedure();
            out.append("| ")
                    .append(tableCell(contract.fromName() + " → " + contract.toName()))
                    .append(" | ")
                    .append(tableCell(proc + " (L" + contract.showLine() + ")"))
                    .append(" | ")
                    .append(tableCell(action))
                    .append(" | ")
                    .append(formatMemberAccesses(contract.inputs()))
                    .append(" | ")
                    .append(formatMemberAccesses(contract.outputs()))
                    .append(" |\n");
        }
    }

    private static List<ScreenDataContract> extractScreenDataContracts(
            ProjectReport report,
            Map<String, UnitSource> unitsByFile,
            Map<String, UnitSource> formsByKey) {
        Map<String, Map<String, String>> memberTypesCache = new HashMap<>();
        List<ScreenDataContract> contracts = new ArrayList<>();
        for (ProjectReport.Transition transition : report.transitions()) {
            CodeIr.Transition evidence = transition.evidence();
            String action = evidence.action();
            if (!"Show".equalsIgnoreCase(action) && !"Load".equalsIgnoreCase(action)) {
                continue;
            }
            UnitSource sourceUnit = unitsByFile.get(transition.sourceFile());
            if (sourceUnit == null || sourceUnit.code() == null) {
                continue;
            }
            String toName = evidence.target();
            UnitSource targetUnit =
                    transition.targetFile() != null
                            ? unitsByFile.get(transition.targetFile())
                            : formsByKey.get(key(toName));
            Map<String, String> memberTypes =
                    targetUnit == null
                            ? Map.of()
                            : memberTypesCache.computeIfAbsent(
                                    targetUnit.sourceFile(),
                                    ignored -> collectPublicMemberTypes(targetUnit.code()));
            String prefix = key(toName) + ".";
            List<MemberAccess> inputs = new ArrayList<>();
            List<MemberAccess> outputs = new ArrayList<>();
            for (CodeIr.Finding finding : sourceUnit.code().findings()) {
                if (!Objects.equals(finding.procedure(), evidence.procedure())
                        || finding.target() == null) {
                    continue;
                }
                if (!key(finding.target()).startsWith(prefix)) {
                    continue;
                }
                String member = finding.target().substring(prefix.length());
                String memberType = memberTypes.get(key(member));
                if (finding.line() < evidence.line()
                        && ("FORM_MEMBER_WRITE".equals(finding.kind())
                                || "FORM_MEMBER_CALL".equals(finding.kind()))) {
                    inputs.add(
                            new MemberAccess(
                                    finding.kind(),
                                    member,
                                    memberType,
                                    finding.line(),
                                    finding.detail(),
                                    finding.source()));
                } else if (finding.line() > evidence.line()
                        && ("FORM_MEMBER_READ".equals(finding.kind())
                                || "FORM_MEMBER_CALL".equals(finding.kind()))) {
                    outputs.add(
                            new MemberAccess(
                                    finding.kind(),
                                    member,
                                    memberType,
                                    finding.line(),
                                    finding.detail(),
                                    finding.source()));
                }
            }
            if (inputs.isEmpty() && outputs.isEmpty()) {
                continue;
            }
            Comparator<MemberAccess> order =
                    Comparator.comparingInt(MemberAccess::line)
                            .thenComparing(MemberAccess::member)
                            .thenComparing(MemberAccess::kind);
            inputs.sort(order);
            outputs.sort(order);
            String modality =
                    "Load".equalsIgnoreCase(action)
                                    || evidence.modality() == null
                                    || evidence.modality().isEmpty()
                            ? null
                            : evidence.modality();
            contracts.add(
                    new ScreenDataContract(
                            transition.sourceFile(),
                            transition.sourceName(),
                            transition.targetFile(),
                            toName,
                            evidence.procedure(),
                            action,
                            modality,
                            evidence.line(),
                            inputs,
                            outputs));
        }
        return contracts;
    }

    private static Map<String, String> collectPublicMemberTypes(CodeIr code) {
        Map<String, String> types = new HashMap<>();
        for (CodeIr.Finding finding : code.findings()) {
            if (!"MODULE_DECLARATION".equals(finding.kind())
                    || finding.target() == null
                    || !isGlobalDetail(finding.detail())) {
                continue;
            }
            Matcher matcher = AS_TYPE.matcher(finding.detail());
            types.putIfAbsent(
                    key(finding.target()),
                    matcher.find() ? matcher.group(1).strip() : finding.detail());
        }
        for (CodeIr.Procedure proc : code.procedures()) {
            if (!isPublicOrDefault(proc.scope())) {
                continue;
            }
            String memberKey = key(proc.name());
            String kind = proc.kind();
            if ("Property Get".equalsIgnoreCase(kind)) {
                types.put(memberKey, proc.returnType() != null ? proc.returnType() : "Property");
            } else if ("Property Let".equalsIgnoreCase(kind)
                    || "Property Set".equalsIgnoreCase(kind)) {
                String paramType =
                        proc.params().isEmpty() || proc.params().getFirst().type() == null
                                ? "Property"
                                : proc.params().getFirst().type();
                types.putIfAbsent(memberKey, paramType);
            } else {
                types.putIfAbsent(memberKey, compactSignature(proc));
            }
        }
        return types;
    }

    private static List<GlobalSymbolRef> extractGlobalSymbols(List<PreparedUnit> units) {
        Set<SymbolKey> seen = new LinkedHashSet<>();
        List<SymbolDef> defs = new ArrayList<>();
        for (PreparedUnit unit : units) {
            if (!"MODULE".equals(unit.source().kind()) || unit.source().code() == null) {
                continue;
            }
            for (CodeIr.Finding finding : unit.source().code().findings()) {
                if (!"MODULE_DECLARATION".equals(finding.kind())
                        || finding.target() == null
                        || !isGlobalDetail(finding.detail())) {
                    continue;
                }
                SymbolKey symKey =
                        new SymbolKey(
                                unit.source().sourceFile(), key(finding.target()), finding.line());
                if (seen.add(symKey)) {
                    defs.add(
                            new SymbolDef(
                                    finding.target(),
                                    unit.source().sourceFile(),
                                    unit.source().unitName(),
                                    finding.detail(),
                                    finding.line()));
                }
            }
        }
        defs.sort(
                Comparator.comparing(SymbolDef::definedInModule, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(SymbolDef::symbol, String.CASE_INSENSITIVE_ORDER)
                        .thenComparingInt(SymbolDef::line));

        List<GlobalSymbolRef> refs = new ArrayList<>(defs.size());
        for (SymbolDef def : defs) {
            String quoted = Pattern.quote(def.symbol());
            Pattern wordPattern =
                    CodeFacts.pattern("(?<![\\p{L}\\p{N}_.])" + quoted + "(?![\\p{L}\\p{N}_])");
            Pattern writePattern =
                    CodeFacts.pattern(
                            "^\\s*(?:Let\\s+|Set\\s+)?"
                                    + quoted
                                    + "(?:\\([^)]*\\)|\\.[^=]+)?\\s*(?<![:<>])=(?!=)");
            Set<Site> readers = new LinkedHashSet<>();
            Set<Site> writers = new LinkedHashSet<>();
            for (PreparedUnit unit : units) {
                String file = unit.source().sourceFile();
                String unitName = unit.source().unitName();
                for (PreparedLine line : unit.lines()) {
                    if (file.equals(def.definedInFile()) && line.lineNumber() == def.line()) {
                        continue;
                    }
                    if (!wordPattern.matcher(line.masked()).find()) {
                        continue;
                    }
                    boolean written = false;
                    boolean read = false;
                    for (String statement : line.statements()) {
                        if (writePattern.matcher(statement).find()) {
                            written = true;
                        } else if (wordPattern.matcher(statement).find()) {
                            read = true;
                        }
                    }
                    Site site = new Site(file, unitName, line.procedure(), line.lineNumber());
                    if (written) {
                        writers.add(site);
                    } else if (read) {
                        readers.add(site);
                    }
                }
            }
            refs.add(
                    new GlobalSymbolRef(
                            def.symbol(),
                            def.definedInFile(),
                            def.definedInModule(),
                            def.declaration(),
                            def.line(),
                            List.copyOf(readers),
                            List.copyOf(writers)));
        }
        return refs;
    }

    private static List<ProcedureCallerRef> extractModuleProcedureCallers(List<UnitSource> units) {
        Map<String, List<ProcAccumulator>> byName = new HashMap<>();
        List<ProcAccumulator> all = new ArrayList<>();
        for (UnitSource unit : units) {
            if (!"MODULE".equals(unit.kind()) || unit.code() == null) {
                continue;
            }
            for (CodeIr.Procedure proc : unit.code().procedures()) {
                if (!isPublicOrDefault(proc.scope())) {
                    continue;
                }
                ProcAccumulator acc =
                        new ProcAccumulator(
                                unit.unitName(),
                                unit.sourceFile(),
                                proc.name(),
                                fullSignature(proc),
                                proc.lineStart());
                all.add(acc);
                byName.computeIfAbsent(key(proc.name()), ignored -> new ArrayList<>()).add(acc);
            }
        }
        for (UnitSource unit : units) {
            if (unit.code() == null) {
                continue;
            }
            for (CodeIr.Finding finding : unit.code().findings()) {
                if (!"CALL".equals(finding.kind()) || finding.target() == null) {
                    continue;
                }
                String target = finding.target();
                int dot = target.lastIndexOf('.');
                String qualifier = dot >= 0 ? target.substring(0, dot) : null;
                String name = dot >= 0 ? target.substring(dot + 1) : target;
                List<ProcAccumulator> candidates = byName.get(key(name));
                if (candidates == null) {
                    continue;
                }
                for (ProcAccumulator acc : candidates) {
                    if (qualifier != null && !qualifier.equalsIgnoreCase(acc.moduleName)) {
                        continue;
                    }
                    if (unit.sourceFile().equals(acc.sourceFile) && finding.line() == acc.line) {
                        continue;
                    }
                    acc.callers.add(
                            new Site(
                                    unit.sourceFile(),
                                    unit.unitName(),
                                    finding.procedure(),
                                    finding.line()));
                }
            }
        }
        all.sort(
                Comparator.comparing(
                                (ProcAccumulator acc) -> acc.moduleName,
                                String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(acc -> acc.procedure, String.CASE_INSENSITIVE_ORDER)
                        .thenComparingInt(acc -> acc.line));
        return all.stream()
                .map(
                        acc ->
                                new ProcedureCallerRef(
                                        acc.moduleName,
                                        acc.sourceFile,
                                        acc.procedure,
                                        acc.signature,
                                        acc.line,
                                        List.copyOf(acc.callers)))
                .toList();
    }

    private static List<String> splitStatements(String maskedLine) {
        List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < maskedLine.length(); index++) {
            if (maskedLine.charAt(index) == ':'
                    && (index + 1 == maskedLine.length() || maskedLine.charAt(index + 1) != '=')) {
                addSubStatements(result, maskedLine.substring(start, index).strip());
                start = index + 1;
            }
        }
        addSubStatements(result, maskedLine.substring(start).strip());
        return result;
    }

    private static void addSubStatements(List<String> out, String statement) {
        if (statement.isEmpty()) {
            return;
        }
        Matcher inline = INLINE_IF.matcher(statement);
        if (inline.find()) {
            out.add(statement.substring(0, inline.end()).strip());
            String body = statement.substring(inline.end()).strip();
            Matcher otherwise = ELSE.matcher(body);
            if (otherwise.find()) {
                out.add(body.substring(0, otherwise.start()).strip());
                out.add(body.substring(otherwise.end()).strip());
            } else {
                out.add(body);
            }
        } else {
            out.add(statement);
        }
    }

    private static String stripCommentAndMaskStrings(String line) {
        String masked = CodeFacts.maskStrings(line);
        Matcher comment = COMMENT.matcher(masked);
        return comment.find() ? masked.substring(0, comment.start()) : masked;
    }

    private static boolean isGlobalDetail(String detail) {
        if (detail == null) {
            return false;
        }
        String folded = key(detail.strip());
        return folded.startsWith("public") || folded.startsWith("global");
    }

    private static boolean isPublicOrDefault(String scope) {
        if (scope == null) {
            return true;
        }
        String folded = key(scope.strip());
        return folded.equals("public") || folded.equals("既定");
    }

    private static String compactSignature(CodeIr.Procedure proc) {
        String params =
                proc.params().stream()
                        .map(
                                param ->
                                        param.type() == null
                                                ? param.name()
                                                : param.name() + " As " + param.type())
                        .collect(Collectors.joining(", "));
        String base = proc.kind() + "(" + params + ")";
        return proc.returnType() == null ? base : base + " As " + proc.returnType();
    }

    private static String fullSignature(CodeIr.Procedure proc) {
        String params =
                proc.params().stream()
                        .map(
                                param ->
                                        (param.optional() ? "Optional " : "")
                                                + param.passing()
                                                + " "
                                                + param.name()
                                                + (param.array() ? "()" : "")
                                                + (param.type() == null
                                                        ? ""
                                                        : " As " + param.type()))
                        .collect(Collectors.joining(", "));
        String base = proc.kind() + " " + proc.name() + "(" + params + ")";
        return proc.returnType() == null ? base : base + " As " + proc.returnType();
    }

    private static String formatMemberAccesses(List<MemberAccess> accesses) {
        if (accesses.isEmpty()) {
            return "-";
        }
        return accesses.stream()
                .map(
                        access -> {
                            String type =
                                    access.memberType() == null ? "" : ": " + access.memberType();
                            return inlineCell(access.member() + type) + " (L" + access.line() + ")";
                        })
                .collect(Collectors.joining("<br>"));
    }

    private static String formatSites(List<Site> sites) {
        if (sites.isEmpty()) {
            return "-";
        }
        return sites.stream()
                .map(
                        site -> {
                            String label =
                                    site.procedure() == null
                                            ? site.unitName()
                                            : site.unitName() + "." + site.procedure();
                            return tableCell(label + " (L" + site.line() + ")");
                        })
                .collect(Collectors.joining("<br>"));
    }

    private static String inlineCell(String text) {
        return LlmManifestWriter.inlineCode(text).replace("|", "\\|");
    }

    private static String tableCell(String text) {
        return cleanText(text).replace("|", "\\|").replace("`", "\\`");
    }

    private static String cleanText(String text) {
        return text == null
                ? ""
                : text.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').strip();
    }

    private static String key(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private record SymbolKey(String file, String symbolKey, int line) {}

    private record SymbolDef(
            String symbol,
            String definedInFile,
            String definedInModule,
            String declaration,
            int line) {}

    private record PreparedLine(
            int lineNumber, String procedure, String masked, List<String> statements) {}

    private record PreparedUnit(UnitSource source, List<PreparedLine> lines) {
        static PreparedUnit from(UnitSource source) {
            List<CodeIr.Procedure> procedures =
                    source.code() == null ? List.of() : source.code().procedures();
            List<PreparedLine> prepared = new ArrayList<>();
            for (int index = 0; index < source.codeLines().size(); index++) {
                String masked = stripCommentAndMaskStrings(source.codeLines().get(index));
                if (masked.isBlank()) {
                    continue;
                }
                int lineNumber = source.firstLine() + index;
                String enclosing = null;
                for (CodeIr.Procedure proc : procedures) {
                    if (lineNumber >= proc.lineStart() && lineNumber <= proc.lineEnd()) {
                        enclosing = proc.name();
                        break;
                    }
                }
                prepared.add(
                        new PreparedLine(lineNumber, enclosing, masked, splitStatements(masked)));
            }
            return new PreparedUnit(source, prepared);
        }
    }

    private static final class ProcAccumulator {
        private final String moduleName;
        private final String sourceFile;
        private final String procedure;
        private final String signature;
        private final int line;
        private final Set<Site> callers = new LinkedHashSet<>();

        private ProcAccumulator(
                String moduleName,
                String sourceFile,
                String procedure,
                String signature,
                int line) {
            this.moduleName = moduleName;
            this.sourceFile = sourceFile;
            this.procedure = procedure;
            this.signature = signature;
            this.line = line;
        }
    }
}
