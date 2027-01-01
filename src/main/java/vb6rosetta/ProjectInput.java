package vb6rosetta;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

final class ProjectInput {
    enum Kind {
        FORM(".frm"),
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

    record Project(String name, String startup, List<Reference> references) {}

    static Project readProject(Path input, Charset encoding) throws IOException {
        List<String> lines = read(input, encoding);
        String name = stem(filename(input));
        String startup = null;
        List<Reference> references = new ArrayList<>();
        for (int offset = 0; offset < lines.size(); offset++) {
            String line = lines.get(offset);
            int equals = line.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String property = key(line.substring(0, equals).strip());
            String value = unquote(line.substring(equals + 1).strip());
            if ("name".equals(property) && !value.isBlank()) {
                name = value;
            }
            if ("startup".equals(property)
                    && !value.isBlank()
                    && !"(none)".equalsIgnoreCase(value)) {
                startup = value;
            }
            Kind kind =
                    switch (property) {
                        case "form" -> Kind.FORM;
                        case "module" -> Kind.MODULE;
                        case "class" -> Kind.CLASS;
                        case "usercontrol",
                                "designer",
                                "userdocument",
                                "propertypage",
                                "resfile32" ->
                                Kind.UNSUPPORTED;
                        default -> null;
                    };
            if (kind != null) {
                int semicolon = kind == Kind.FORM ? -1 : value.indexOf(';');
                String alias = semicolon < 0 ? "" : value.substring(0, semicolon).strip();
                String file = unquote(value.substring(semicolon + 1).strip()).replace('\\', '/');
                references.add(new Reference(kind, alias, file, offset + 1));
            }
        }
        return new Project(name, startup, List.copyOf(references));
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
