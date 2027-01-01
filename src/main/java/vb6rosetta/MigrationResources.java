package vb6rosetta;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.ResourceReference;

final class MigrationResources {
    private static final int MAX_PICTURE_LENGTH = 32 * 1024 * 1024;
    private static final int PICTURE_HEADER_SIZE = 12;
    private static final int STD_PICTURE = 0x746C;
    private static final List<ImageFormat> FORMATS =
            List.of(
                    new ImageFormat("jpg", "FFD8FF"),
                    new ImageFormat("png", "89504E470D0A1A0A"),
                    new ImageFormat("gif", "474946383761"),
                    new ImageFormat("gif", "474946383961"),
                    new ImageFormat("bmp", "424D"));

    record Entry(
            String sourceFile,
            int line,
            String control,
            String property,
            String referencedFile,
            String offsetHex,
            String availability,
            String extraction,
            String container,
            String asset,
            String evidence,
            String detail) {}

    private record Location(String control, ResourceReference resource) {}

    private record ImageFormat(String extension, String magicHex) {}

    private MigrationResources() {}

    static List<Entry> collect(
            ScreenIr screen,
            Path inputRoot,
            Path source,
            Path outputRoot,
            String stem,
            boolean exportAssets)
            throws IOException {
        var locations = new ArrayList<Location>();
        for (ResourceReference reference : screen.form().resourceReferences()) {
            locations.add(new Location(screen.form().name(), reference));
        }
        collectControls(screen.controls(), locations);
        locations.sort(Comparator.comparingInt(location -> location.resource().line()));
        Map<Path, String> containers = new HashMap<>();
        var entries = new ArrayList<Entry>();
        for (Location location : locations) {
            entries.add(
                    describe(
                            screen.meta().sourceFile(),
                            inputRoot,
                            source,
                            outputRoot,
                            stem,
                            location,
                            containers,
                            exportAssets));
        }
        return List.copyOf(entries);
    }

    private static void collectControls(List<Control> controls, List<Location> locations) {
        for (Control control : controls) {
            for (ResourceReference reference : control.resourceReferences()) {
                locations.add(new Location(control.displayName(), reference));
            }
            collectControls(control.children(), locations);
        }
    }

    private static Entry describe(
            String sourceFile,
            Path inputRoot,
            Path source,
            Path outputRoot,
            String stem,
            Location location,
            Map<Path, String> containers,
            boolean exportAssets)
            throws IOException {
        ResourceReference ref = location.resource();
        Path file;
        try {
            Path relative =
                    Objects.requireNonNull(source.getParent())
                            .resolve(ref.file().replace('\\', '/'))
                            .normalize();
            if (!relative.startsWith(inputRoot)
                    || ref.file().startsWith("/")
                    || ref.file().startsWith("\\")
                    || ref.file().contains(":")) {
                throw new IOException("入力ディレクトリ内への相対参照が必要です。");
            }
            file = ProjectInput.resolve(inputRoot, inputRoot.relativize(relative).toString());
        } catch (IOException | IllegalArgumentException failure) {
            return entry(
                    sourceFile,
                    location,
                    "unresolved",
                    "unavailable",
                    null,
                    null,
                    "参照を入力ディレクトリ内のファイルとして解決できません。");
        }
        if (!exportAssets) {
            return entry(sourceFile, location, "available", "not_requested", null, null, null);
        }
        String prefix = "migration/resources/" + stem + "/";
        String container = containers.get(file);
        if (container == null) {
            String extension =
                    ref.file().toLowerCase(Locale.ROOT).endsWith(".ctx") ? ".ctx" : ".frx";
            container = prefix + "container-" + (containers.size() + 1) + extension;
            Files.copy(
                    file, destination(outputRoot, container), StandardCopyOption.REPLACE_EXISTING);
            containers.put(file, container);
        }
        String asset = extractPicture(file, ref.offset(), outputRoot, prefix + "L" + ref.line());
        return entry(
                sourceFile,
                location,
                "available",
                asset == null ? "container_only" : "extracted",
                container,
                asset,
                null);
    }

    private static Entry entry(
            String sourceFile,
            Location location,
            String availability,
            String extraction,
            String container,
            String asset,
            String detail) {
        ResourceReference ref = location.resource();
        return new Entry(
                sourceFile,
                ref.line(),
                location.control(),
                ref.property(),
                ref.file(),
                ref.offset(),
                availability,
                extraction,
                container,
                asset,
                "form_definition",
                detail);
    }

    private static String extractPicture(Path file, String offsetHex, Path output, String prefix)
            throws IOException {
        long offset;
        try {
            offset =
                    Long.parseLong(
                            offsetHex.replaceFirst("(?i)^&?H", "").replaceFirst("&$", ""), 16);
        } catch (NumberFormatException invalidOffset) {
            return null;
        }
        long remaining = Files.size(file) - offset;
        if (offset < 0 || remaining < PICTURE_HEADER_SIZE) {
            return null;
        }
        try (var input = new DataInputStream(Files.newInputStream(file))) {
            input.skipNBytes(offset);
            int blockLength = Integer.reverseBytes(input.readInt());
            int marker = Integer.reverseBytes(input.readInt());
            int length = Integer.reverseBytes(input.readInt());
            if (marker != STD_PICTURE
                    || length <= 0
                    || length > MAX_PICTURE_LENGTH
                    || blockLength != length + 8
                    || length > remaining - PICTURE_HEADER_SIZE) {
                return null;
            }
            byte[] picture = input.readNBytes(length);
            if (picture.length != length) {
                return null;
            }
            String signature =
                    HexFormat.of().withUpperCase().formatHex(picture, 0, Math.min(8, length));
            for (ImageFormat format : FORMATS) {
                if (signature.startsWith(format.magicHex())) {
                    String asset = prefix + "." + format.extension();
                    Files.copy(
                            new ByteArrayInputStream(picture),
                            destination(output, asset),
                            StandardCopyOption.REPLACE_EXISTING);
                    return asset;
                }
            }
            return null;
        }
    }

    static Path destination(Path output, String relative) throws IOException {
        Path root = Files.createDirectories(output.toAbsolutePath()).toRealPath();
        Path destination = Path.of(relative);
        Path parent = root;
        for (Path segment : Objects.requireNonNull(destination.getParent())) {
            parent = parent.resolve(segment);
            if (Files.notExists(parent)) {
                Files.createDirectories(parent);
            }
            parent = parent.toRealPath();
            if (!parent.startsWith(root)) {
                throw new IOException("出力ディレクトリ外に資産を書き込めません。");
            }
        }
        return parent.resolve(destination.getFileName());
    }
}
