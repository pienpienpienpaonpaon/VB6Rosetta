package vb6rosetta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class Docgen {
    private static final String USAGE =
            """
            Usage: vb6-docgen --input <file.frm> --output <directory>
                             [--encoding cp932|utf-8] [--targets html-xp]
                   vb6-docgen --help
            """;
    private static final List<String> ASSETS =
            List.of("xp.css", "xp-css-LICENSE.txt", "screen.css", "tabs.js");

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
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException error) {
            err.println(error.getMessage());
            err.print(USAGE);
            return 2;
        }
        try {
            generate(options, out);
            return 0;
        } catch (IOException | IllegalArgumentException error) {
            err.printf("%s — %s%n", options.input(), error.getMessage());
            return 1;
        }
    }

    private static void generate(Options options, PrintStream out) throws IOException {
        Path input = options.input();
        Path filename = input.getFileName();
        if (filename == null || !Files.isRegularFile(input)) {
            throw new IOException("入力ファイルを読み込めません。");
        }
        String inputName = filename.toString();
        String stem = inputName.substring(0, inputName.length() - ".frm".length());
        ScreenIr ir = new FormParser().parse(readUtf8Lines(input, options.encoding()), inputName);

        Path output = options.output();
        Path irPath = Files.createDirectories(output.resolve("ir")).resolve(stem + ".ir.json");
        Path htmlPath = Files.createDirectories(output.resolve("html")).resolve(stem + ".html");
        Path assetsPath = Files.createDirectories(output.resolve("assets"));
        ObjectMapper json = new ObjectMapper();
        json.writerWithDefaultPrettyPrinter().writeValue(irPath.toFile(), ir);
        new HtmlRenderer().write(json.readValue(irPath.toFile(), ScreenIr.class), htmlPath);
        for (String asset : ASSETS) {
            try (var resource = Docgen.class.getResourceAsStream("/assets/" + asset)) {
                if (resource == null) {
                    throw new IOException("アプリケーション資産が見つかりません — " + asset);
                }
                Files.copy(
                        resource, assetsPath.resolve(asset), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        out.println(irPath);
        out.println(htmlPath);
    }

    private static List<String> readUtf8Lines(Path input, Charset encoding) throws IOException {
        String decoded;
        try {
            decoded = Files.readString(input, encoding);
        } catch (CharacterCodingException error) {
            throw new IOException("指定された文字コードで読み込めません — " + encoding.name(), error);
        }
        if (decoded.startsWith("\uFEFF")) {
            decoded = decoded.substring(1);
        }
        Path staged = Files.createTempFile("vb6rosetta-", ".frm");
        try {
            Files.writeString(staged, decoded, StandardCharsets.UTF_8);
            return Files.readAllLines(staged, StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private record Options(Path input, Path output, Charset encoding) {
        private static final Set<String> FLAGS =
                Set.of("--input", "--output", "--encoding", "--targets");

        static Options parse(String[] args) {
            Map<String, String> values = new HashMap<>();
            for (int index = 0; index < args.length; index += 2) {
                String flag = args[index];
                if (!FLAGS.contains(flag)) {
                    throw new IllegalArgumentException("不明なオプション — " + flag);
                }
                if (index + 1 == args.length
                        || args[index + 1].startsWith("--")
                        || args[index + 1].isBlank()) {
                    throw new IllegalArgumentException("オプションの値が必要です — " + flag);
                }
                if (values.putIfAbsent(flag, args[index + 1]) != null) {
                    throw new IllegalArgumentException("オプションが重複しています — " + flag);
                }
            }
            if (!values.containsKey("--input") || !values.containsKey("--output")) {
                throw new IllegalArgumentException("--input と --output を指定してください。");
            }
            Path input = Path.of(values.get("--input"));
            Path filename = input.getFileName();
            String inputName = filename == null ? "" : filename.toString();
            if (inputName.length() <= 4 || !inputName.toLowerCase(Locale.ROOT).endsWith(".frm")) {
                throw new IllegalArgumentException("--input には単一の .frm を指定してください。");
            }
            if (!"html-xp".equals(values.getOrDefault("--targets", "html-xp"))) {
                throw new IllegalArgumentException("--targets の対応値は html-xp です。");
            }
            Charset encoding =
                    switch (values.getOrDefault("--encoding", "cp932").toLowerCase(Locale.ROOT)) {
                        case "cp932" -> Charset.forName("windows-31j");
                        case "utf-8" -> StandardCharsets.UTF_8;
                        default ->
                                throw new IllegalArgumentException(
                                        "--encoding は cp932 または utf-8 を指定してください。");
                    };
            return new Options(input, Path.of(values.get("--output")), encoding);
        }
    }
}
