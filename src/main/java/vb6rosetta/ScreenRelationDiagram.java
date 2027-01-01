package vb6rosetta;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vb6rosetta.ProjectReport.FileResult;
import vb6rosetta.ProjectReport.MdiRelationship;
import vb6rosetta.ProjectReport.Transition;

final class ScreenRelationDiagram {
    private static final int MAX_LABEL_LENGTH = 60;
    private static final String START_ID = "start";

    private ScreenRelationDiagram() {}

    record Options(boolean includeCloseAndSelf, boolean groupMdi, boolean includeModules) {}

    record ReferenceInfo(String source, String detail, String href) {}

    record UnresolvedInfo(
            String target, String summary, String detail, List<ReferenceInfo> references) {
        UnresolvedInfo {
            references = List.copyOf(references);
        }
    }

    record DiagramBundle(
            boolean hasDiagram,
            boolean hasCloseOrSelf,
            boolean hasMdi,
            boolean hasModules,
            String defaultKey,
            String defaultMermaid,
            Map<String, String> variants,
            Map<String, String> nodeLinks,
            Map<String, String> nodeLabels,
            Map<String, UnresolvedInfo> unresolvedNodes) {
        DiagramBundle {
            variants = Map.copyOf(variants);
            nodeLinks = Map.copyOf(nodeLinks);
            nodeLabels = Map.copyOf(nodeLabels);
            unresolvedNodes = Map.copyOf(unresolvedNodes);
        }
    }

    static DiagramBundle build(ProjectReport report) {
        GraphModel model = GraphModel.from(report);
        boolean hasCloseOrSelf = model.hasCloseOrSelf();
        boolean hasMdi = !model.mdiGroups.isEmpty();
        boolean hasModules = model.hasModules();

        List<Boolean> closeValues = hasCloseOrSelf ? List.of(false, true) : List.of(false);
        List<Boolean> mdiValues = hasMdi ? List.of(false, true) : List.of(false);
        List<Boolean> moduleValues = hasModules ? List.of(false, true) : List.of(false);

        Map<String, String> variants = new LinkedHashMap<>();
        for (boolean includeClose : closeValues) {
            for (boolean groupMdi : mdiValues) {
                for (boolean includeModules : moduleValues) {
                    Options options = new Options(includeClose, groupMdi, includeModules);
                    variants.put(variantKey(options), model.render(options));
                }
            }
        }

        String defaultKey = variantKey(new Options(false, hasMdi, hasModules));
        String defaultMermaid = variants.getOrDefault(defaultKey, "");
        if (defaultMermaid.isEmpty() && hasCloseOrSelf) {
            String fallbackKey = variantKey(new Options(true, hasMdi, hasModules));
            String fallbackMermaid = variants.getOrDefault(fallbackKey, "");
            if (!fallbackMermaid.isEmpty()) {
                defaultKey = fallbackKey;
                defaultMermaid = fallbackMermaid;
            }
        }

        boolean hasDiagram = variants.values().stream().anyMatch(value -> !value.isEmpty());
        return new DiagramBundle(
                hasDiagram,
                hasCloseOrSelf,
                hasMdi,
                hasModules,
                defaultKey,
                defaultMermaid,
                variants,
                model.nodeLinks(),
                model.nodeLabels(),
                model.unresolvedNodes());
    }

    static String renderMermaid(ProjectReport report, Options options) {
        return GraphModel.from(report).render(options);
    }

    static String renderMarkdown(ProjectReport report) {
        return renderMarkdown(report, null);
    }

    static String renderMarkdown(
            ProjectReport report, CrossReferenceAnalyzer.CrossReferences crossRefs) {
        DiagramBundle bundle = build(report);
        StringBuilder output = new StringBuilder();
        output.append("# 画面遷移・関係図: ")
                .append(cleanMarkdownText(report.projectName()))
                .append("\n\n");
        output.append("- 元プロジェクト: ").append(inlineCode(report.input())).append('\n');
        if (report.startup() != null && !report.startup().isBlank()) {
            output.append("- 起動起点: ").append(inlineCode(report.startup())).append('\n');
        }
        output.append("- 解析モード: ").append(inlineCode(report.mode())).append('\n');
        output.append("- フォーム数: ").append(report.summary().forms()).append('\n');
        output.append("- 遷移件数: ").append(report.transitions().size()).append('\n');
        output.append("- MDI 親子関係: ").append(report.mdiRelationships().size()).append('\n');

        output.append("\n## 画面遷移図\n\n");
        if (bundle.defaultMermaid().isEmpty()) {
            output.append("図示できる画面遷移・MDI 関係はありません。\n");
        } else {
            appendMermaidBlock(output, bundle.defaultMermaid());
        }

        if (bundle.hasCloseOrSelf()) {
            String allKey = variantKey(new Options(true, bundle.hasMdi(), bundle.hasModules()));
            String allMermaid = bundle.variants().getOrDefault(allKey, "");
            if (!allKey.equals(bundle.defaultKey())
                    && !allMermaid.isEmpty()
                    && !allMermaid.equals(bundle.defaultMermaid())) {
                output.append("\n## 画面遷移図（Hide / Unload・自己遷移を含む）\n\n");
                appendMermaidBlock(output, allMermaid);
            }
        }

        if (!report.mdiRelationships().isEmpty()) {
            output.append("\n## MDI 親子関係\n\n");
            for (MdiRelationship relation : report.mdiRelationships()) {
                output.append("- ").append(inlineCode(relation.parent())).append(" → ");
                if (relation.children().isEmpty()) {
                    output.append("なし");
                } else {
                    output.append(
                            String.join(
                                    "、",
                                    relation.children().stream()
                                            .map(ScreenRelationDiagram::inlineCode)
                                            .toList()));
                }
                output.append('\n');
            }
        }

        output.append("\n## 画面遷移一覧\n\n");
        if (report.transitions().isEmpty()) {
            output.append("抽出された遷移はありません。\n");
        } else {
            output.append("| 遷移元 | 遷移先 | 操作 | モーダル | プロシージャ | 行番号 | 解決状態 | 解析根拠 |\n");
            output.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
            for (Transition transition : report.transitions()) {
                var evidence = transition.evidence();
                String procedure = evidence.procedure() == null ? "-" : evidence.procedure();
                String modality = evidence.modality().isEmpty() ? "-" : evidence.modality();
                output.append("| ")
                        .append(tableCell(transition.sourceName()))
                        .append(" | ")
                        .append(tableCell(evidence.target()))
                        .append(" | ")
                        .append(tableCell(evidence.action()))
                        .append(" | ")
                        .append(tableCell(modality))
                        .append(" | ")
                        .append(tableCell(procedure))
                        .append(" | L")
                        .append(evidence.line())
                        .append(" | ")
                        .append(transition.resolved() ? "解決済み" : "未解決")
                        .append(" | ")
                        .append(tableCell(evidence.source()))
                        .append(" |\n");
            }
        }

        if (crossRefs != null && !crossRefs.screenDataContracts().isEmpty()) {
            output.append("\n## 画面間データ受け渡し\n\n");
            CrossReferenceAnalyzer.appendScreenDataContractsTable(
                    output, crossRefs.screenDataContracts());
        }
        return output.toString();
    }

    static String variantKey(Options options) {
        return (options.includeCloseAndSelf() ? "1" : "0")
                + "-"
                + (options.groupMdi() ? "1" : "0")
                + "-"
                + (options.includeModules() ? "1" : "0");
    }

    static String sanitizeLabel(String raw) {
        if (raw == null) {
            return "?";
        }
        String normalized =
                raw.replace('\r', ' ')
                        .replace('\n', ' ')
                        .replace('\t', ' ')
                        .replace('(', '（')
                        .replace(')', '）')
                        .replaceAll("[\"#<>\\[\\]{}|;`\\\\]", " ")
                        .replaceAll("\\s+", " ")
                        .strip();
        if (normalized.isEmpty()) {
            return "?";
        }
        if (normalized.length() > MAX_LABEL_LENGTH) {
            return normalized.substring(0, MAX_LABEL_LENGTH - 1) + "…";
        }
        return normalized;
    }

    private static void appendMermaidBlock(StringBuilder output, String mermaid) {
        output.append("```mermaid\n").append(mermaid).append("\n```\n");
    }

    private static String inlineCode(String text) {
        String clean = cleanMarkdownText(text);
        String delimiter = "`";
        while (clean.contains(delimiter)) {
            delimiter += "`";
        }
        String padding = clean.contains("`") ? " " : "";
        return delimiter + padding + clean + padding + delimiter;
    }

    private static String tableCell(String text) {
        return cleanMarkdownText(text).replace("|", "\\|");
    }

    private static String cleanMarkdownText(String text) {
        return text == null ? "" : text.replace('\r', ' ').replace('\n', ' ').strip();
    }

    private enum NodeKind {
        START("startNode"),
        FORM("formNode"),
        MDI_PARENT("mdiParentNode"),
        MODULE("moduleNode"),
        UNRESOLVED("unresolvedNode");

        final String styleClass;

        NodeKind(String styleClass) {
            this.styleClass = styleClass;
        }
    }

    private record Node(String id, String label, NodeKind kind, String href) {}

    private record Edge(
            Node from,
            Node to,
            String action,
            String modality,
            String procedure,
            boolean resolved,
            boolean closeAction,
            boolean selfTransition,
            boolean moduleOrigin) {}

    private record EdgeGroupKey(String fromId, String toId, boolean closeAction) {}

    private record MdiGroup(Node parent, List<Node> children) {}

    private record UnresolvedEntry(
            String target, String summary, String detail, List<ReferenceInfo> references) {}

    private static final class GraphModel {
        private final String projectInput;
        private final Map<String, Node> nodesById = new LinkedHashMap<>();
        private final Map<String, Node> nodesByFile = new HashMap<>();
        private final Map<String, Node> formsByKey = new HashMap<>();
        private final Map<String, FileResult> failedFormsByKey = new HashMap<>();
        private final Map<String, String> referenceLinksByFile = new HashMap<>();
        private final Map<String, Node> unresolvedByKey = new HashMap<>();
        private final Map<String, UnresolvedEntry> unresolvedById = new LinkedHashMap<>();
        private final List<FileResult> modules = new ArrayList<>();
        private final List<Edge> edges = new ArrayList<>();
        private final List<MdiGroup> mdiGroups = new ArrayList<>();
        private final List<Node> startupTargets = new ArrayList<>();
        private final boolean startupSubMain;
        private Node startNode;

        private GraphModel(String projectInput, boolean startupSubMain) {
            this.projectInput = projectInput;
            this.startupSubMain = startupSubMain;
        }

        static GraphModel from(ProjectReport report) {
            String startup = report.startup() == null ? null : report.startup().strip();
            boolean subMain = startup != null && "sub main".equalsIgnoreCase(startup);
            GraphModel model = new GraphModel(report.input(), subMain);
            model.indexFiles(report.files());
            model.buildStartup(startup);
            model.buildMdi(report.mdiRelationships());
            model.buildEdges(report.transitions());
            return model;
        }

        private void indexFiles(List<FileResult> files) {
            for (FileResult file : files) {
                if ("error".equals(file.status()) || "skipped".equals(file.status())) {
                    if ("FORM".equals(file.kind())) {
                        if (file.name() != null && !file.name().isBlank()) {
                            failedFormsByKey.putIfAbsent(ProjectInput.key(file.name()), file);
                        }
                        String stem =
                                ProjectInput.stem(
                                        ProjectInput.filename(Path.of(file.sourceFile())));
                        failedFormsByKey.putIfAbsent(ProjectInput.key(stem), file);
                    }
                    continue;
                }
                if ("USERCONTROL".equals(file.kind())) {
                    continue;
                }
                boolean isForm = "FORM".equals(file.kind());
                NodeKind kind = isForm ? NodeKind.FORM : NodeKind.MODULE;
                String label = formatNodeLabel(file, isForm);
                Node node = registerNode(label, kind, artifactHref(file));
                nodesByFile.putIfAbsent(file.sourceFile(), node);
                String refHref = referenceHref(file);
                if (refHref != null) {
                    referenceLinksByFile.putIfAbsent(file.sourceFile(), refHref);
                }
                if (isForm) {
                    formsByKey.putIfAbsent(ProjectInput.key(file.name()), node);
                    String stem =
                            ProjectInput.stem(ProjectInput.filename(Path.of(file.sourceFile())));
                    formsByKey.putIfAbsent(ProjectInput.key(stem), node);
                } else if ("MODULE".equals(file.kind())) {
                    modules.add(file);
                }
            }
        }

        private void buildStartup(String startup) {
            if (startup == null || startup.isEmpty()) {
                return;
            }
            startNode = new Node(START_ID, "起動", NodeKind.START, null);
            if (startupSubMain) {
                for (FileResult module : modules) {
                    if (hasMainProcedure(module)) {
                        startupTargets.add(nodesByFile.get(module.sourceFile()));
                    }
                }
                if (startupTargets.isEmpty()) {
                    Node node = registerNode("Sub Main", NodeKind.UNRESOLVED, null);
                    startupTargets.add(node);
                    unresolvedById.put(
                            node.id(),
                            new UnresolvedEntry(
                                    "Sub Main",
                                    projectInput
                                            + " の Startup に \"Sub Main\" が指定されていますが、解析できた標準モジュール内に Sub Main が見つかりませんでした。",
                                    "モジュール欠損または解析エラーのため、対応する仕様書を生成できませんでした。",
                                    new ArrayList<>(
                                            List.of(
                                                    new ReferenceInfo(
                                                            projectInput,
                                                            "Startup=\"Sub Main\"",
                                                            null)))));
                }
                return;
            }
            Node form = formsByKey.get(ProjectInput.key(startup));
            if (form != null) {
                startupTargets.add(form);
            } else {
                Node node = unresolvedFormNode(startup);
                startupTargets.add(node);
                recordUnresolvedForm(
                        node.id(),
                        startup,
                        new ReferenceInfo(projectInput, "Startup=\"" + startup + "\"", null));
            }
        }

        private void buildMdi(List<MdiRelationship> relations) {
            for (MdiRelationship relation : relations) {
                Node parent = formsByKey.get(ProjectInput.key(relation.parent()));
                if (parent == null) {
                    parent = registerNode(relation.parent(), NodeKind.MDI_PARENT, null);
                } else {
                    parent =
                            new Node(
                                    parent.id(),
                                    parent.label(),
                                    NodeKind.MDI_PARENT,
                                    parent.href());
                    nodesById.put(parent.id(), parent);
                    updateFormNode(parent);
                }
                List<Node> children = new ArrayList<>();
                for (String childName : relation.children()) {
                    Node child = formsByKey.get(ProjectInput.key(childName));
                    if (child == null) {
                        child = unresolvedFormNode(childName);
                        recordUnresolvedForm(
                                child.id(),
                                childName,
                                new ReferenceInfo(relation.parent(), "MDIChild 参照", parent.href()));
                    }
                    children.add(child);
                }
                mdiGroups.add(new MdiGroup(parent, List.copyOf(children)));
            }
        }

        private void buildEdges(List<Transition> transitions) {
            for (Transition transition : transitions) {
                Node from = resolveSource(transition);
                Node to = resolveTarget(transition);
                if (to.kind() == NodeKind.UNRESOLVED) {
                    ReferenceInfo ref =
                            new ReferenceInfo(
                                    transition.sourceName(),
                                    formatReferenceDetail(transition.evidence()),
                                    referenceLinksByFile.get(transition.sourceFile()));
                    recordUnresolvedForm(to.id(), transition.evidence().target(), ref);
                }
                String action = transition.evidence().action();
                boolean closeAction =
                        "hide".equalsIgnoreCase(action) || "unload".equalsIgnoreCase(action);
                boolean self = from.id().equals(to.id());
                boolean moduleOrigin = from.kind() == NodeKind.MODULE;
                edges.add(
                        new Edge(
                                from,
                                to,
                                action,
                                transition.evidence().modality(),
                                transition.evidence().procedure(),
                                transition.resolved(),
                                closeAction,
                                self,
                                moduleOrigin));
            }
        }

        private Node resolveSource(Transition transition) {
            Node existing = nodesByFile.get(transition.sourceFile());
            if (existing != null) {
                return existing;
            }
            Node node = registerNode(transition.sourceName(), NodeKind.MODULE, null);
            nodesByFile.put(transition.sourceFile(), node);
            return node;
        }

        private Node resolveTarget(Transition transition) {
            if (transition.targetFile() != null) {
                Node existing = nodesByFile.get(transition.targetFile());
                if (existing != null) {
                    return existing;
                }
            }
            Node byName = formsByKey.get(ProjectInput.key(transition.evidence().target()));
            if (transition.resolved() && byName != null) {
                return byName;
            }
            return unresolvedFormNode(transition.evidence().target());
        }

        private Node unresolvedFormNode(String target) {
            String key = ProjectInput.key(target);
            return unresolvedByKey.computeIfAbsent(
                    key, ignored -> registerNode(target, NodeKind.UNRESOLVED, null));
        }

        private void recordUnresolvedForm(String nodeId, String target, ReferenceInfo reference) {
            UnresolvedEntry entry =
                    unresolvedById.computeIfAbsent(
                            nodeId, ignored -> createUnresolvedFormEntry(target));
            entry.references().add(reference);
        }

        private UnresolvedEntry createUnresolvedFormEntry(String target) {
            FileResult failed = failedFormsByKey.get(ProjectInput.key(target));
            if (failed != null) {
                String statusLabel = "skipped".equals(failed.status()) ? "スキップされた" : "読み込み・解析に失敗した";
                String firstDiagnostic =
                        failed.diagnostics().isEmpty()
                                ? null
                                : failed.diagnostics().getFirst().message();
                String summary =
                        "「"
                                + target
                                + "」（"
                                + failed.sourceFile()
                                + "）は"
                                + statusLabel
                                + "フォームのため、画面設計書を表示できません。";
                String detail =
                        firstDiagnostic != null && !firstDiagnostic.isBlank()
                                ? "診断内容: " + firstDiagnostic
                                : "詳細は解析レポート（report.json）の診断情報を確認してください。";
                return new UnresolvedEntry(target, summary, detail, new ArrayList<>());
            }
            String summary =
                    "プロジェクト（"
                            + projectInput
                            + "）内に「"
                            + target
                            + "」に対応するフォーム定義（.frm）がないため、画面設計書を表示できません。";
            String detail = "コード上で遷移先として参照されていますが、.vbp 未登録、別プロジェクト管理、またはファイル欠損の可能性があります。";
            return new UnresolvedEntry(target, summary, detail, new ArrayList<>());
        }

        private Map<String, UnresolvedInfo> unresolvedNodes() {
            Map<String, UnresolvedInfo> result = new LinkedHashMap<>();
            for (Map.Entry<String, UnresolvedEntry> entry : unresolvedById.entrySet()) {
                UnresolvedEntry value = entry.getValue();
                result.put(
                        entry.getKey(),
                        new UnresolvedInfo(
                                value.target(),
                                value.summary(),
                                value.detail(),
                                value.references()));
            }
            return result;
        }

        private Node registerNode(String rawLabel, NodeKind kind, String href) {
            String id = "n" + nodesById.size();
            Node node = new Node(id, sanitizeLabel(rawLabel), kind, href);
            nodesById.put(id, node);
            return node;
        }

        private void updateFormNode(Node updated) {
            nodesByFile.replaceAll((file, node) -> node.id().equals(updated.id()) ? updated : node);
            formsByKey.replaceAll((key, node) -> node.id().equals(updated.id()) ? updated : node);
        }

        private boolean hasCloseOrSelf() {
            return edges.stream().anyMatch(edge -> edge.closeAction() || edge.selfTransition());
        }

        private boolean hasModules() {
            if (startupSubMain && !startupTargets.isEmpty()) {
                return true;
            }
            return edges.stream().anyMatch(Edge::moduleOrigin);
        }

        private Map<String, String> nodeLinks() {
            Map<String, String> links = new LinkedHashMap<>();
            for (Node node : nodesById.values()) {
                if (node.href() != null) {
                    links.put(node.id(), node.href());
                }
            }
            return links;
        }

        private Map<String, String> nodeLabels() {
            Map<String, String> labels = new LinkedHashMap<>();
            if (startNode != null) {
                labels.put(startNode.id(), startNode.label());
            }
            for (Node node : nodesById.values()) {
                labels.put(node.id(), node.label());
            }
            return labels;
        }

        private String render(Options options) {
            List<Edge> filteredEdges =
                    edges.stream()
                            .filter(
                                    edge ->
                                            options.includeCloseAndSelf()
                                                    || (!edge.closeAction()
                                                            && !edge.selfTransition()))
                            .filter(edge -> options.includeModules() || !edge.moduleOrigin())
                            .toList();

            boolean includeStartup =
                    startNode != null
                            && !startupTargets.isEmpty()
                            && (!startupSubMain || options.includeModules());
            Set<String> activeNodeIds = new LinkedHashSet<>();
            if (includeStartup) {
                for (Node target : startupTargets) {
                    activeNodeIds.add(target.id());
                }
            }
            for (Edge edge : filteredEdges) {
                activeNodeIds.add(edge.from().id());
                activeNodeIds.add(edge.to().id());
            }
            for (MdiGroup group : mdiGroups) {
                activeNodeIds.add(group.parent().id());
                for (Node child : group.children()) {
                    activeNodeIds.add(child.id());
                }
            }
            if (!includeStartup && activeNodeIds.isEmpty()) {
                return "";
            }

            Set<NodeKind> usedClasses = new LinkedHashSet<>();
            Set<String> declared = new LinkedHashSet<>();
            StringBuilder output = new StringBuilder("flowchart LR\n");

            if (includeStartup) {
                output.append("    ")
                        .append(startNode.id())
                        .append("([\"")
                        .append(startNode.label())
                        .append("\"]):::")
                        .append(startNode.kind().styleClass)
                        .append('\n');
                usedClasses.add(startNode.kind());
            }

            if (options.groupMdi()) {
                int index = 0;
                for (MdiGroup group : mdiGroups) {
                    output.append("    subgraph mdi_")
                            .append(index++)
                            .append(" [\"MDI: ")
                            .append(group.parent().label())
                            .append("\"]\n");
                    appendNode(output, group.parent(), declared, usedClasses, "        ");
                    for (Node child : group.children()) {
                        appendNode(output, child, declared, usedClasses, "        ");
                    }
                    output.append("    end\n");
                }
            }

            for (String nodeId : activeNodeIds) {
                Node node = nodesById.get(nodeId);
                appendNode(output, node, declared, usedClasses, "    ");
            }

            if (includeStartup) {
                for (Node target : startupTargets) {
                    String arrow = target.kind() == NodeKind.UNRESOLVED ? "-.->" : "-->";
                    String label = startupSubMain ? "Sub Main" : "起動";
                    output.append("    ")
                            .append(startNode.id())
                            .append(' ')
                            .append(arrow)
                            .append("|\"")
                            .append(label)
                            .append("\"| ")
                            .append(target.id())
                            .append('\n');
                }
            }

            if (!options.groupMdi()) {
                for (MdiGroup group : mdiGroups) {
                    for (Node child : group.children()) {
                        output.append("    ")
                                .append(group.parent().id())
                                .append(" -.->|\"MDIChild\"| ")
                                .append(child.id())
                                .append('\n');
                    }
                }
            }

            Map<EdgeGroupKey, List<Edge>> grouped = new LinkedHashMap<>();
            for (Edge edge : filteredEdges) {
                EdgeGroupKey key =
                        new EdgeGroupKey(edge.from().id(), edge.to().id(), edge.closeAction());
                grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(edge);
            }
            for (Map.Entry<EdgeGroupKey, List<Edge>> entry : grouped.entrySet()) {
                EdgeGroupKey key = entry.getKey();
                List<Edge> group = entry.getValue();
                boolean unresolvedTarget = group.stream().anyMatch(edge -> !edge.resolved());
                String arrow = key.closeAction() || unresolvedTarget ? "-.->" : "-->";
                String label = sanitizeLabel(formatEdgeLabel(group));
                output.append("    ")
                        .append(key.fromId())
                        .append(' ')
                        .append(arrow)
                        .append("|\"")
                        .append(label)
                        .append("\"| ")
                        .append(key.toId())
                        .append('\n');
            }

            appendClassDefs(output, usedClasses);
            return output.toString().stripTrailing();
        }

        private static void appendNode(
                StringBuilder output,
                Node node,
                Set<String> declared,
                Set<NodeKind> usedClasses,
                String indent) {
            if (!declared.add(node.id())) {
                return;
            }
            usedClasses.add(node.kind());
            output.append(indent).append(node.id());
            switch (node.kind()) {
                case MODULE -> output.append("[[\"").append(node.label()).append("\"]]");
                default -> output.append("[\"").append(node.label()).append("\"]");
            }
            output.append(":::").append(node.kind().styleClass).append('\n');
        }

        private static void appendClassDefs(StringBuilder output, Set<NodeKind> usedClasses) {
            for (NodeKind kind : usedClasses) {
                String def =
                        switch (kind) {
                            case START ->
                                    "fill:#1d4ed8,stroke:#1e3a8a,color:#ffffff,stroke-width:2px";
                            case FORM ->
                                    "fill:#ffffff,stroke:#334155,color:#0f172a,stroke-width:1.5px";
                            case MDI_PARENT ->
                                    "fill:#eff6ff,stroke:#1d4ed8,color:#1e3a8a,stroke-width:2px";
                            case MODULE ->
                                    "fill:#f1f5f9,stroke:#64748b,color:#1e293b,stroke-width:1.5px";
                            case UNRESOLVED ->
                                    "fill:#fffbeb,stroke:#d97706,color:#92400e,stroke-width:1.5px,stroke-dasharray:5 5";
                        };
                output.append("    classDef ")
                        .append(kind.styleClass)
                        .append(' ')
                        .append(def)
                        .append('\n');
            }
        }

        private static String formatEdgeLabel(List<Edge> group) {
            Set<String> actions = new LinkedHashSet<>();
            List<String> procedures = new ArrayList<>();
            for (Edge edge : group) {
                String action =
                        edge.modality().isEmpty()
                                ? edge.action()
                                : edge.action() + "・" + edge.modality();
                actions.add(action);
                if (edge.procedure() != null && !edge.procedure().isBlank()) {
                    procedures.add(edge.procedure());
                }
            }
            String actionPart = String.join(", ", actions);
            if (procedures.isEmpty()) {
                return group.size() > 1 ? actionPart + " ×" + group.size() : actionPart;
            }
            if (group.size() == 1) {
                return actionPart + " / " + procedures.getFirst();
            }
            Set<String> uniqueProcs = new LinkedHashSet<>(procedures);
            if (uniqueProcs.size() == 1) {
                return actionPart + " / " + procedures.getFirst() + " ×" + group.size();
            }
            List<String> procList = new ArrayList<>(uniqueProcs);
            if (procList.size() == 2 && group.size() == 2) {
                return actionPart + " / " + procList.getFirst() + ", " + procList.get(1);
            }
            return actionPart + " ×" + group.size() + " / " + procList.getFirst() + " ほか";
        }

        private static String formatNodeLabel(FileResult file, boolean isForm) {
            if (isForm
                    && file.caption() != null
                    && !file.caption().isBlank()
                    && !file.caption().equalsIgnoreCase(file.name())) {
                return file.name() + "（" + file.caption() + "）";
            }
            return file.name();
        }

        private static boolean hasMainProcedure(FileResult module) {
            return module.hasMain();
        }

        private static String formatReferenceDetail(CodeIr.Transition evidence) {
            StringBuilder detail = new StringBuilder();
            detail.append(evidence.action());
            if (!evidence.modality().isEmpty()) {
                detail.append('・').append(evidence.modality());
            }
            if (evidence.procedure() != null && !evidence.procedure().isBlank()) {
                detail.append(" / ").append(evidence.procedure());
            }
            detail.append(" · L").append(evidence.line());
            return detail.toString();
        }

        private static String referenceHref(FileResult file) {
            Map<String, String> artifacts = file.artifacts();
            String artifact =
                    artifacts.getOrDefault(
                            "logicHtml", artifacts.getOrDefault("logic", artifacts.get("html")));
            return artifact == null ? null : DocumentViewerRenderer.encodeArtifactPath(artifact);
        }

        private static String artifactHref(FileResult file) {
            Map<String, String> artifacts = file.artifacts();
            String artifact =
                    artifacts.getOrDefault(
                            "html", artifacts.getOrDefault("logicHtml", artifacts.get("logic")));
            return artifact == null ? null : DocumentViewerRenderer.encodeArtifactPath(artifact);
        }
    }
}
