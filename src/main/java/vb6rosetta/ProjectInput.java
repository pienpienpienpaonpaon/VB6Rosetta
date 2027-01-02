package vb6rosetta;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ProjectInput {
    private static final Pattern REFERENCE_PATTERN =
            Pattern.compile("^\\*\\\\G(\\{[^}]+\\})#([^#]*)#([^#]*)#([^#]*)#(.*)$");
    private static final Pattern OBJECT_PATTERN =
            Pattern.compile("^(\\{[^}]+\\})#([^#]*)#([^;]*);\\s*(.+)$");

    enum Kind {
        FORM(".frm"),
        USERCONTROL(".ctl"),
        MODULE(".bas"),
        CLASS(".cls"),
        UNSUPPORTED("");

        final String extension;

        Kind(String extension) {
            this.extension = extension;
        }
    }

    record Reference(Kind kind, String name, String file, int line) {
        boolean supported() {
            return kind != Kind.UNSUPPORTED && key(file).endsWith(kind.extension);
        }
    }

    record Dependency(
            String kind,
            String guid,
            String version,
            String library,
            String path,
            String description,
            String raw,
            int line) {}

    record Project(
            String name,
            String startup,
            List<Reference> references,
            List<Dependency> dependencies,
            Map<String, Long> conditionalConstants) {
        Project {
            references = List.copyOf(references);
            dependencies = List.copyOf(dependencies);
            conditionalConstants = Map.copyOf(conditionalConstants);
        }

        Project(
                String name,
                String startup,
                List<Reference> references,
                List<Dependency> dependencies) {
            this(name, startup, references, dependencies, Map.of());
        }

        Project(String name, String startup, List<Reference> references) {
            this(name, startup, references, List.of(), Map.of());
        }
    }

    static Project readProject(Path input, Charset encoding) throws IOException {
        List<String> lines = read(input, encoding);
        String name = stem(filename(input));
        String startup = null;
        List<Reference> references = new ArrayList<>();
        List<Dependency> dependencies = new ArrayList<>();
        Map<String, Long> conditionalConstants = new LinkedHashMap<>();
        for (int offset = 0; offset < lines.size(); offset++) {
            String line = lines.get(offset);
            int equals = line.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String property = key(line.substring(0, equals).strip());
            String rawValue = line.substring(equals + 1).strip();
            String value = unquote(rawValue);
            if ("name".equals(property) && !value.isBlank()) {
                name = value;
            }
            if ("startup".equals(property)
                    && !value.isBlank()
                    && !"(none)".equalsIgnoreCase(value)) {
                startup = value;
            }
            if ("condcomp".equals(property)) {
                parseConditionalConstants(value, conditionalConstants);
                continue;
            }
            if ("reference".equals(property)) {
                dependencies.add(parseReferenceDependency(rawValue, line, offset + 1));
                continue;
            }
            if ("object".equals(property)) {
                dependencies.add(parseObjectDependency(rawValue, line, offset + 1));
                continue;
            }
            Kind kind =
                    switch (property) {
                        case "form" -> Kind.FORM;
                        case "usercontrol" -> Kind.USERCONTROL;
                        case "module" -> Kind.MODULE;
                        case "class" -> Kind.CLASS;
                        case "designer", "userdocument", "propertypage", "resfile32" ->
                                Kind.UNSUPPORTED;
                        default -> null;
                    };
            if (kind != null) {
                int semicolon =
                        kind == Kind.FORM || kind == Kind.USERCONTROL ? -1 : value.indexOf(';');
                String alias = semicolon < 0 ? "" : value.substring(0, semicolon).strip();
                String file = unquote(value.substring(semicolon + 1).strip()).replace('\\', '/');
                references.add(new Reference(kind, alias, file, offset + 1));
            }
        }
        return new Project(name, startup, references, dependencies, conditionalConstants);
    }

    private static void parseConditionalConstants(String value, Map<String, Long> constants) {
        if (value.isBlank()) {
            return;
        }
        Map<String, Long> env = Vb6Preprocessor.defaultEnvironment();
        env.putAll(constants);
        for (String entry : value.split(":")) {
            int equals = entry.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String name = key(entry.substring(0, equals).strip());
            String expr = entry.substring(equals + 1).strip();
            if (name.isEmpty() || expr.isEmpty()) {
                continue;
            }
            Long parsed = Vb6Preprocessor.evaluateExpression(expr, env);
            if (parsed != null) {
                constants.put(name, parsed);
                env.put(name, parsed);
            }
        }
    }

    private static Dependency parseReferenceDependency(String value, String raw, int line) {
        Matcher matcher = REFERENCE_PATTERN.matcher(value);
        if (!matcher.matches()) {
            return new Dependency("Reference", null, null, null, null, null, raw, line);
        }
        String guid = matcher.group(1);
        String version = nullIfBlank(matcher.group(2));
        String path = nullIfBlank(matcher.group(4));
        String description = nullIfBlank(matcher.group(5));
        String library = libraryName(path, description);
        return new Dependency("Reference", guid, version, library, path, description, raw, line);
    }

    private static Dependency parseObjectDependency(String value, String raw, int line) {
        Matcher matcher = OBJECT_PATTERN.matcher(value);
        if (!matcher.matches()) {
            return new Dependency("Object", null, null, null, null, null, raw, line);
        }
        String guid = matcher.group(1);
        String version = nullIfBlank(matcher.group(2));
        String library = nullIfBlank(unquote(matcher.group(4).strip()));
        return new Dependency("Object", guid, version, library, null, null, raw, line);
    }

    private static String libraryName(String path, String description) {
        if (path != null) {
            int slash = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
            String file = slash >= 0 ? path.substring(slash + 1) : path;
            if (!file.isBlank()) {
                return file.strip();
            }
        }
        return description;
    }

    private static String nullIfBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static List<String> read(Path input, Charset encoding) throws IOException {
        try {
            String decoded = Files.readString(input, encoding);
            if (decoded.startsWith("\uFEFF")) {
                decoded = decoded.substring(1);
            }
            return decoded.lines().toList();
        } catch (CharacterCodingException error) {
            throw new IOException("指定された文字コードで読み込めません — " + encoding.name(), error);
        }
    }

    static Path resolve(Path root, String filename) throws IOException {
        try {
            if (filename.isBlank() || filename.indexOf(':') >= 0) {
                throw new IOException("プロジェクトからの相対パスが必要です。");
            }
            Path relative = Path.of(filename).normalize();
            if (relative.isAbsolute() || relative.startsWith("..")) {
                throw new IOException("プロジェクトのディレクトリ外を参照しています。");
            }
            Path path = root;
            for (Path part : relative) {
                path = resolveComponent(path, part.toString()).toRealPath();
                if (!path.startsWith(root)) {
                    throw new IOException("プロジェクトのディレクトリ外を参照しています。");
                }
            }
            if (!Files.isRegularFile(path)) {
                throw new IOException("入力ファイルを読み込めません。");
            }
            return path;
        } catch (InvalidPathException error) {
            throw new IOException("参照パスを読み取れません。", error);
        }
    }

    private static Path resolveComponent(Path parent, String name) throws IOException {
        Path exact = parent.resolve(name);
        if (Files.exists(exact)) {
            return exact;
        }
        try (var children = Files.list(parent)) {
            var matches =
                    children.filter(path -> filename(path).equalsIgnoreCase(name))
                            .limit(2)
                            .toList();
            if (matches.size() == 1) {
                return matches.getFirst();
            }
            if (matches.size() > 1) {
                throw new IOException("大文字・小文字を区別しないパスの候補が複数あります — " + name);
            }
            throw new IOException("参照ファイルが見つかりません — " + name);
        }
    }

    static String stem(String filename) {
        int period = filename.lastIndexOf('.');
        return period > 0 ? filename.substring(0, period) : filename;
    }

    static String filename(Path path) {
        return Objects.requireNonNull(path.getFileName()).toString();
    }

    static String key(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1)
                : value;
    }
}
