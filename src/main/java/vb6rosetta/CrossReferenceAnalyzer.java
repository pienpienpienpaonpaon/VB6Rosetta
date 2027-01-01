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
    private static final Pattern SIMPLE_ASSIGNMENT =
            CodeFacts.pattern(
                    "^(?:(?:Let|Set)\\s+)?("
                            + CodeFacts.IDENTIFIER
                            + ")\\s*=\\s*("
                            + CodeFacts.QUALIFIED
                            + ")$");
    private static final Pattern FLOW_START =
            CodeFacts.pattern(
                    "^(?:If\\b.*\\bThen$|For\\b.*|While\\b.*|Do(?:\\s+.*)?|Select Case\\b.*)$");
    private static final Pattern FLOW_END =
            CodeFacts.pattern("^(?:End If|Next|Wend|Loop|End Select)\\b");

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
            List<ProcedureCallerRef> moduleProcedureCallers,
            List<CallResolution> procedureCallResolutions,
            List<GetterReview> getterReviews) {
        CrossReferences {
            screenDataContracts = List.copyOf(screenDataContracts);
            globalSymbols = List.copyOf(globalSymbols);
            moduleProcedureCallers = List.copyOf(moduleProcedureCallers);
            procedureCallResolutions = List.copyOf(procedureCallResolutions);
            getterReviews = List.copyOf(getterReviews);
        }

        CrossReferences(
                List<ScreenDataContract> contracts,
                List<GlobalSymbolRef> globals,
                List<ProcedureCallerRef> callers) {
            this(contracts, globals, callers, List.of(), List.of());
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
            List<MemberAccess> outputs,
            String receiver,
            List<FlowContext> flowContext,
            List<ScreenExit> exitEvidence) {
        ScreenDataContract {
            inputs = List.copyOf(inputs);
            outputs = List.copyOf(outputs);
            flowContext = List.copyOf(flowContext);
            exitEvidence = List.copyOf(exitEvidence);
        }

        ScreenDataContract(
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
            this(
                    fromFile, fromName, toFile, toName, procedure, action, modality, showLine,
                    inputs, outputs, null, List.of(), List.of());
        }
    }

    record MemberAccess(
            String kind,
            String member,
            String memberType,
            int line,
            String detail,
            String source,
            String assignmentTarget,
            String assignmentTargetType) {
        MemberAccess(
                String kind,
                String member,
                String memberType,
                int line,
                String detail,
                String source) {
            this(kind, member, memberType, line, detail, source, null, null);
        }
    }

    record FlowContext(String statement, int line) {}

    record ScreenExit(String action, String procedure, int line, String source) {}

    record GetterReview(
            Site declaration,
            String declaredReturnType,
            Site assignment,
            String assignedName,
            String storageName,
            String storageType,
            boolean assignsGetterName,
            List<String> concerns,
            String source) {
        GetterReview {
            concerns = List.copyOf(concerns);
        }
    }

    record CallResolution(
            Site caller, String target, String status, List<Site> candidates, String source) {
        CallResolution {
            candidates = List.copyOf(candidates);
        }
    }

    private record ModuleCalls(
            List<ProcedureCallerRef> callers, List<CallResolution> resolutions) {}

    record GlobalSymbolRef(
            String symbol,
            String definedInFile,
            String definedInModule,
            String declaration,
            int line,
            List<Site> readers,
            List<Site> writers,
            List<GlobalMemberRef> members) {
        GlobalSymbolRef {
            readers = List.copyOf(readers);
            writers = List.copyOf(writers);
            members = List.copyOf(members);
        }

        GlobalSymbolRef(
                String symbol,
                String definedInFile,
                String definedInModule,
                String declaration,
                int line,
                List<Site> readers,
                List<Site> writers) {
            this(
                    symbol,
                    definedInFile,
                    definedInModule,
                    declaration,
                    line,
                    readers,
                    writers,
                    List.of());
        }
    }

    record GlobalMemberRef(String member, List<Site> readers, List<Site> writers) {
        GlobalMemberRef {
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
        Map<String, PreparedUnit> preparedByFile =
                prepared.stream()
                        .collect(
                                Collectors.toMap(
                                        unit -> unit.source().sourceFile(),
                                        unit -> unit,
                                        (first, ignored) -> first));
        List<ScreenDataContract> contracts =
                extractScreenDataContracts(report, unitsByFile, formsByKey, preparedByFile);
        List<GlobalSymbolRef> globals = extractGlobalSymbols(prepared);
        ModuleCalls calls = extractModuleProcedureCallers(units);
        return new CrossReferences(
                contracts,
                globals,
                calls.callers(),
                calls.resolutions(),
                extractGetterReviews(prepared));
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
        if (!refs.getterReviews().isEmpty()) {
            out.append("\n## プロパティの戻り値確認\n\n");
            out.append("| 宣言 | 戻り値の宣言型 | 代入先 | 格納元 | 確認事項 |\n");
            out.append("| --- | --- | --- | --- | --- |\n");
            for (GetterReview review : refs.getterReviews()) {
                out.append("| ")
                        .append(formatSites(List.of(review.declaration())))
                        .append(" | ")
                        .append(tableCell(review.declaredReturnType()))
                        .append(" | ")
                        .append(inlineCell(review.assignedName()))
                        .append(" (L")
                        .append(review.assignment().line())
                        .append(") | ")
                        .append(inlineCell(review.storageName() + " As " + review.storageType()))
                        .append(" | ")
                        .append(
                                review.concerns().stream()
                                        .map(CrossReferenceAnalyzer::getterConcern)
                                        .collect(Collectors.joining("<br>")))
                        .append(" |\n");
            }
        }
        return out.toString();
    }

    private static String getterConcern(String kind) {
        return switch (kind) {
            case "assignment_target_differs_from_getter" -> "代入先がプロパティ名と異なる";
            case "storage_type_differs_from_declared_return_type" -> "格納元の型が戻り値の宣言型と異なる";
            default -> tableCell(kind);
        };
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
            Map<String, UnitSource> formsByKey,
            Map<String, PreparedUnit> preparedByFile) {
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
            String receiver = evidence.receiver();
            List<CodeIr.Transition> sameReceiver =
                    sourceUnit.code().transitions().stream()
                            .filter(
                                    item ->
                                            "Show".equals(item.action())
                                                    || "Load".equals(item.action()))
                            .filter(item -> Objects.equals(item.procedure(), evidence.procedure()))
                            .filter(item -> item.target().equalsIgnoreCase(toName))
                            .filter(item -> matchesReceiver(receiver, item.receiver()))
                            .toList();
            int previousOpen =
                    sameReceiver.stream()
                            .mapToInt(CodeIr.Transition::line)
                            .filter(line -> line < evidence.line())
                            .max()
                            .orElse(0);
            int nextOpen =
                    sameReceiver.stream()
                            .mapToInt(CodeIr.Transition::line)
                            .filter(line -> line > evidence.line())
                            .min()
                            .orElse(Integer.MAX_VALUE);
            List<MemberAccess> inputs = new ArrayList<>();
            List<MemberAccess> outputs = new ArrayList<>();
            for (CodeIr.Finding finding : sourceUnit.code().findings()) {
                if (!Objects.equals(finding.procedure(), evidence.procedure())
                        || finding.target() == null
                        || !matchesReceiver(receiver, finding.receiver())) {
                    continue;
                }
                if (!key(finding.target()).startsWith(prefix)) {
                    continue;
                }
                String member = finding.target().substring(prefix.length());
                String memberType = memberTypes.get(key(member));
                if (finding.line() > previousOpen
                        && finding.line() < evidence.line()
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
                        && finding.line() < nextOpen
                        && ("FORM_MEMBER_READ".equals(finding.kind())
                                || "FORM_MEMBER_CALL".equals(finding.kind()))) {
                    String assignmentTarget =
                            assignedDestination(
                                    preparedByFile.get(sourceUnit.sourceFile()), finding, member);
                    outputs.add(
                            new MemberAccess(
                                    finding.kind(),
                                    member,
                                    memberType,
                                    finding.line(),
                                    finding.detail(),
                                    finding.source(),
                                    assignmentTarget,
                                    assignmentTarget == null
                                            ? null
                                            : declaredType(
                                                    sourceUnit,
                                                    finding.procedure(),
                                                    assignmentTarget)));
                }
            }
            if (inputs.isEmpty() && outputs.isEmpty() && !"vbModal".equals(evidence.modality())) {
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
                            outputs,
                            receiver,
                            flowAt(preparedByFile.get(sourceUnit.sourceFile()), evidence),
                            screenExits(targetUnit)));
        }
        return contracts;
    }

    private static boolean matchesReceiver(String first, String second) {
        return first == null || second == null || first.equalsIgnoreCase(second);
    }

    private static List<ScreenExit> screenExits(UnitSource target) {
        if (target == null || target.code() == null) {
            return List.of();
        }
        return target.code().transitions().stream()
                .filter(item -> "Hide".equals(item.action()) || "Unload".equals(item.action()))
                .filter(item -> target.unitName().equalsIgnoreCase(item.target()))
                .map(
                        item ->
                                new ScreenExit(
                                        item.action(),
                                        item.procedure(),
                                        item.line(),
                                        item.source()))
                .toList();
    }

    private static List<FlowContext> flowAt(PreparedUnit unit, CodeIr.Transition transition) {
        List<FlowContext> nested = new ArrayList<>();
        if (unit == null) {
            return nested;
        }
        for (PreparedLine line : unit.lines()) {
            if (line.lineNumber() > transition.line()) {
                break;
            }
            if (!Objects.equals(line.procedure(), transition.procedure())) {
                continue;
            }
            for (String statement : line.statements()) {
                if (FLOW_START.matcher(statement).matches()) {
                    nested.add(new FlowContext(statement, line.lineNumber()));
                } else if (FLOW_END.matcher(statement).find() && !nested.isEmpty()) {
                    nested.removeLast();
                }
            }
        }
        return nested;
    }

    private static String assignedDestination(
            PreparedUnit unit, CodeIr.Finding finding, String member) {
        if (unit == null || finding.receiver() == null) {
            return null;
        }
        String value = finding.receiver() + "." + member;
        for (PreparedLine line : unit.lines()) {
            if (line.lineNumber() != finding.line()) {
                continue;
            }
            for (String statement : line.statements()) {
                Matcher assignment = SIMPLE_ASSIGNMENT.matcher(statement);
                if (assignment.matches()
                        && value.equalsIgnoreCase(assignment.group(2).replaceAll("\\s+", ""))) {
                    return assignment.group(1);
                }
            }
        }
        return null;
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
            Map<String, MemberSites> members = new LinkedHashMap<>();
            Pattern memberPattern =
                    CodeFacts.pattern(
                            "(?<![\\p{L}\\p{N}_.])"
                                    + quoted
                                    + "\\s*\\.\\s*("
                                    + CodeFacts.IDENTIFIER
                                    + ")");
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
                    Site site = new Site(file, unitName, line.procedure(), line.lineNumber());
                    for (String statement : line.statements()) {
                        Matcher write = writePattern.matcher(statement);
                        boolean writesSymbol = write.find();
                        if (writesSymbol) {
                            written = true;
                        } else if (wordPattern.matcher(statement).find()) {
                            read = true;
                        }
                        Matcher member = memberPattern.matcher(statement);
                        while (member.find()) {
                            String name = member.group(1);
                            MemberSites sites =
                                    members.computeIfAbsent(
                                            key(name), ignored -> new MemberSites(name));
                            if (writesSymbol && member.end() < write.end()) {
                                sites.writers().add(site);
                            } else {
                                sites.readers().add(site);
                            }
                        }
                    }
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
                            List.copyOf(writers),
                            members.values().stream()
                                    .map(
                                            member ->
                                                    new GlobalMemberRef(
                                                            member.name(),
                                                            List.copyOf(member.readers()),
                                                            List.copyOf(member.writers())))
                                    .toList()));
        }
        return refs;
    }

    private static List<GetterReview> extractGetterReviews(List<PreparedUnit> units) {
        List<GetterReview> reviews = new ArrayList<>();
        for (PreparedUnit prepared : units) {
            UnitSource unit = prepared.source();
            if (unit.code() == null) {
                continue;
            }
            for (CodeIr.Procedure proc : unit.code().procedures()) {
                if (!"Property Get".equalsIgnoreCase(proc.kind())) {
                    continue;
                }
                for (PreparedLine line : prepared.lines()) {
                    if (line.lineNumber() <= proc.lineStart()
                            || line.lineNumber() >= proc.lineEnd()) {
                        continue;
                    }
                    for (String statement : line.statements()) {
                        GetterReview review =
                                getterReview(unit, proc, line.lineNumber(), statement);
                        if (review != null) {
                            reviews.add(review);
                        }
                    }
                }
            }
        }
        return reviews;
    }

    private static GetterReview getterReview(
            UnitSource unit, CodeIr.Procedure proc, int line, String statement) {
        Matcher matcher = SIMPLE_ASSIGNMENT.matcher(statement);
        if (!matcher.matches()) {
            return null;
        }
        String assignedName = matcher.group(1);
        String storageName = matcher.group(2).replaceAll("\\s+", "");
        String storageType = declaredType(unit, proc.name(), storageName);
        if (storageType == null) {
            return null;
        }
        String assignedType = declaredType(unit, proc.name(), assignedName);
        boolean assignsGetterName = assignedName.equalsIgnoreCase(proc.name());
        List<String> concerns = new ArrayList<>();
        if (!assignsGetterName && assignedType == null) {
            concerns.add("assignment_target_differs_from_getter");
        }
        if ((assignsGetterName || assignedType == null)
                && proc.returnType() != null
                && !proc.returnType().equalsIgnoreCase(storageType)) {
            concerns.add("storage_type_differs_from_declared_return_type");
        }
        return concerns.isEmpty()
                ? null
                : new GetterReview(
                        new Site(unit.sourceFile(), unit.unitName(), proc.name(), proc.lineStart()),
                        proc.returnType(),
                        new Site(unit.sourceFile(), unit.unitName(), proc.name(), line),
                        assignedName,
                        storageName,
                        storageType,
                        assignsGetterName,
                        concerns,
                        proc.source());
    }

    private static String declaredType(UnitSource unit, String procedure, String name) {
        String moduleType = null;
        for (CodeIr.Finding finding : unit.code().findings()) {
            if (!("LOCAL_DECLARATION".equals(finding.kind())
                            || "MODULE_DECLARATION".equals(finding.kind()))
                    || !name.equalsIgnoreCase(finding.target())) {
                continue;
            }
            Matcher type = AS_TYPE.matcher(finding.detail());
            String declared =
                    type.find() ? type.group(1).replaceFirst("(?i)^New\\s+", "") : "Variant";
            if (procedure != null && procedure.equalsIgnoreCase(finding.procedure())) {
                return declared;
            }
            if (finding.procedure() == null) {
                moduleType = declared;
            }
        }
        for (CodeIr.Procedure proc : unit.code().procedures()) {
            if (proc.name().equalsIgnoreCase(procedure)) {
                for (CodeIr.Parameter parameter : proc.params()) {
                    if (name.equalsIgnoreCase(parameter.name())) {
                        return parameter.type() == null ? "Variant" : parameter.type();
                    }
                }
            }
        }
        return moduleType;
    }

    private static ModuleCalls extractModuleProcedureCallers(List<UnitSource> units) {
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
                ProcAccumulator acc = new ProcAccumulator(unit.unitName(), unit.sourceFile(), proc);
                all.add(acc);
                byName.computeIfAbsent(key(proc.name()), ignored -> new ArrayList<>()).add(acc);
            }
        }
        List<CallResolution> resolutions = new ArrayList<>();
        for (UnitSource unit : units) {
            if (unit.code() == null) {
                continue;
            }
            Map<CallKey, Boolean> callSites = new LinkedHashMap<>();
            for (CodeIr.Finding finding : unit.code().findings()) {
                if ("CALL".equals(finding.kind()) && finding.target() != null) {
                    callSites.put(
                            new CallKey(
                                    finding.procedure(),
                                    finding.target(),
                                    finding.line(),
                                    finding.source()),
                            false);
                }
            }
            for (CodeIr.ExpressionReference reference : unit.code().expressionReferences()) {
                String target = reference.target();
                String name = target.substring(target.lastIndexOf('.') + 1);
                if (byName.containsKey(key(name))) {
                    callSites.putIfAbsent(
                            new CallKey(
                                    reference.procedure(),
                                    target,
                                    reference.line(),
                                    reference.source()),
                            true);
                }
            }
            for (var entry : callSites.entrySet()) {
                resolveProcedureCall(unit, entry.getKey(), entry.getValue(), byName, resolutions);
            }
        }
        all.sort(
                Comparator.comparing(
                                (ProcAccumulator acc) -> acc.moduleName,
                                String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(acc -> acc.definition.name(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparingInt(acc -> acc.definition.lineStart()));
        List<ProcedureCallerRef> callers =
                all.stream()
                        .map(
                                acc ->
                                        new ProcedureCallerRef(
                                                acc.moduleName,
                                                acc.sourceFile,
                                                acc.definition.name(),
                                                fullSignature(acc.definition),
                                                acc.definition.lineStart(),
                                                List.copyOf(acc.callers)))
                        .toList();
        return new ModuleCalls(callers, resolutions);
    }

    private static void resolveProcedureCall(
            UnitSource unit,
            CallKey call,
            boolean bareExpression,
            Map<String, List<ProcAccumulator>> byName,
            List<CallResolution> resolutions) {
        Site caller = new Site(unit.sourceFile(), unit.unitName(), call.procedure(), call.line());
        String target = call.target();
        int dot = target.lastIndexOf('.');
        String qualifier = dot >= 0 ? target.substring(0, dot) : null;
        String name = dot >= 0 ? target.substring(dot + 1) : target;
        if (declaredType(unit, call.procedure(), qualifier == null ? name : qualifier) != null) {
            return;
        }
        List<CodeIr.Procedure> own =
                unit.code().procedures().stream()
                        .filter(proc -> proc.name().equalsIgnoreCase(name))
                        .filter(proc -> !bareExpression || acceptsBareExpression(proc))
                        .toList();
        List<ProcAccumulator> candidates =
                byName.getOrDefault(key(name), List.of()).stream()
                        .filter(
                                acc ->
                                        qualifier != null
                                                ? qualifier.equalsIgnoreCase(acc.moduleName)
                                                : own.isEmpty()
                                                        || unit.sourceFile().equals(acc.sourceFile))
                        .filter(acc -> !bareExpression || acceptsBareExpression(acc.definition))
                        .toList();
        List<Site> definitions = candidates.stream().map(ProcAccumulator::site).toList();
        if (qualifier == null && definitions.isEmpty() && !own.isEmpty()) {
            definitions =
                    own.stream()
                            .map(
                                    proc ->
                                            new Site(
                                                    unit.sourceFile(),
                                                    unit.unitName(),
                                                    proc.name(),
                                                    proc.lineStart()))
                            .toList();
        }
        if (bareExpression && definitions.isEmpty()) {
            return;
        }
        if (candidates.size() == 1) {
            candidates.getFirst().callers.add(caller);
        }
        String status =
                switch (definitions.size()) {
                    case 0 -> "unresolved";
                    case 1 -> "resolved";
                    default -> "candidate";
                };
        resolutions.add(new CallResolution(caller, target, status, definitions, call.source()));
    }

    private static boolean acceptsBareExpression(CodeIr.Procedure proc) {
        return ("Function".equalsIgnoreCase(proc.kind())
                        || "Property Get".equalsIgnoreCase(proc.kind()))
                && proc.params().stream()
                        .allMatch(
                                param ->
                                        param.optional()
                                                || "ParamArray".equalsIgnoreCase(param.passing()));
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
                            String destination =
                                    access.assignmentTarget() == null
                                            ? ""
                                            : " → "
                                                    + inlineCell(
                                                            access.assignmentTarget()
                                                                    + (access.assignmentTargetType()
                                                                                    == null
                                                                            ? ""
                                                                            : ": "
                                                                                    + access
                                                                                            .assignmentTargetType()));
                            return inlineCell(access.member() + type)
                                    + destination
                                    + " (L"
                                    + access.line()
                                    + ")";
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

    private record CallKey(String procedure, String target, int line, String source) {}

    private record SymbolKey(String file, String symbolKey, int line) {}

    private record MemberSites(String name, Set<Site> readers, Set<Site> writers) {
        MemberSites(String name) {
            this(name, new LinkedHashSet<>(), new LinkedHashSet<>());
        }
    }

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
        private final CodeIr.Procedure definition;
        private final Set<Site> callers = new LinkedHashSet<>();

        private ProcAccumulator(String moduleName, String sourceFile, CodeIr.Procedure definition) {
            this.moduleName = moduleName;
            this.sourceFile = sourceFile;
            this.definition = definition;
        }

        private Site site() {
            return new Site(sourceFile, moduleName, definition.name(), definition.lineStart());
        }
    }
}
