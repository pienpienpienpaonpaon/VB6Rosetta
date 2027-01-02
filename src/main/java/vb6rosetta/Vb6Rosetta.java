package vb6rosetta;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class Vb6Rosetta {
    private static final String USAGE =
            """
            Usage: vb6rosetta --input <file.frm|control.ctl|project.vbp> --output <directory>
                              [--encoding cp932|utf-8|windows-1252|gbk]
                              [--mode hybrid|strict|regex]
                              [--targets html-xp,wpf-xaml,logic-md] [--include-source]
                              [--export-source] [--export-assets]
                   vb6rosetta --help
                   vb6rosetta --version
            """;

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 1 && "--help".equals(args[0])) {
            out.print(USAGE);
            return 0;
        }
        if (args.length == 1 && ("--version".equals(args[0]) || "-V".equals(args[0]))) {
            out.println(AppVersion.cliLine());
            return 0;
        }
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException error) {
            err.println(error.getMessage());
            err.print(USAGE);
            return 2;
        }
        try {
            return new ProjectGenerator(options, out, err).generate();
        } catch (IOException | IllegalArgumentException error) {
            err.printf("%s — %s%n", options.input(), error.getMessage());
            return 1;
        }
    }

    enum Target {
        HTML,
        XAML,
        LOGIC;

        static Target parse(String value) {
            return switch (value.strip()) {
                case "html-xp" -> HTML;
                case "wpf-xaml" -> XAML;
                case "logic-md" -> LOGIC;
                default -> throw new IllegalArgumentException("未対応の --targets — " + value);
            };
        }
    }

    record Options(
            Path input,
            Path output,
            Charset encoding,
            String mode,
            Set<Target> targets,
            boolean includeSource,
            boolean exportSource,
            boolean exportAssets,
            boolean project) {
        private static final Set<String> BOOLEAN_FLAGS =
                Set.of("--include-source", "--export-source", "--export-assets");
        private static final Set<String> FLAGS =
                Set.of(
                        "--input",
                        "--output",
                        "--encoding",
                        "--targets",
                        "--mode",
                        "--include-source",
                        "--export-source",
                        "--export-assets");
        private static final Set<String> MODES = Set.of("hybrid", "strict", "regex");

        static Options parse(String[] args) {
            Map<String, String> values = new HashMap<>();
            for (int index = 0; index < args.length; index++) {
                String flag = args[index];
                if (!FLAGS.contains(flag)) {
                    throw new IllegalArgumentException("不明なオプション — " + flag);
                }
                String value = "true";
                if (!BOOLEAN_FLAGS.contains(flag)) {
                    if (index + 1 == args.length
                            || args[index + 1].startsWith("--")
                            || args[index + 1].isBlank()) {
                        throw new IllegalArgumentException("オプションの値が必要です — " + flag);
                    }
                    value = args[++index];
                }
                if (values.putIfAbsent(flag, value) != null) {
                    throw new IllegalArgumentException("オプションが重複しています — " + flag);
                }
            }
            if (!values.containsKey("--input") || !values.containsKey("--output")) {
                throw new IllegalArgumentException("--input と --output を指定してください。");
            }
            Path input = Path.of(values.get("--input"));
            Path filename = input.getFileName();
            String inputName = filename == null ? "" : filename.toString().toLowerCase(Locale.ROOT);
            boolean project = inputName.endsWith(".vbp");
            if (inputName.length() <= 4
                    || (!project && !inputName.endsWith(".frm") && !inputName.endsWith(".ctl"))) {
                throw new IllegalArgumentException("--input には .frm、.ctl または .vbp を指定してください。");
            }
            String mode = values.getOrDefault("--mode", "hybrid");
            if (!MODES.contains(mode)) {
                throw new IllegalArgumentException("--mode は hybrid、strict、regex のいずれかです。");
            }
            String defaultTargets = project ? "html-xp,wpf-xaml,logic-md" : "html-xp";
            Set<Target> targets = EnumSet.noneOf(Target.class);
            for (String value : values.getOrDefault("--targets", defaultTargets).split(",", -1)) {
                if (!targets.add(Target.parse(value))) {
                    throw new IllegalArgumentException("--targets の値が重複しています — " + value);
                }
            }
            Charset encoding =
                    switch (values.getOrDefault("--encoding", "cp932").toLowerCase(Locale.ROOT)) {
                        case "cp932" -> Charset.forName("windows-31j");
                        case "utf-8" -> StandardCharsets.UTF_8;
                        case "windows-1252" -> Charset.forName("windows-1252");
                        case "gbk" -> Charset.forName("GBK");
                        default ->
                                throw new IllegalArgumentException(
                                        "--encoding は cp932、utf-8、windows-1252、gbk のいずれかです。");
                    };
            return new Options(
                    input,
                    Path.of(values.get("--output")),
                    encoding,
                    mode,
                    Set.copyOf(targets),
                    values.containsKey("--include-source"),
                    values.containsKey("--export-source"),
                    values.containsKey("--export-assets"),
                    project);
        }
    }
}
