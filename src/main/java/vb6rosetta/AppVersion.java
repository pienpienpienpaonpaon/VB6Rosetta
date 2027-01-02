package vb6rosetta;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

final class AppVersion {
    private static final String DEFAULT_NAME = "vb6rosetta";
    private static final String DEFAULT_VERSION = "unknown";
    private static final String RESOURCE_PATH = "/vb6rosetta-version.properties";
    private static final Info CURRENT = load(RESOURCE_PATH);

    private AppVersion() {}

    static Info current() {
        return CURRENT;
    }

    static String version() {
        return CURRENT.version();
    }

    static String cliLine() {
        return CURRENT.cliLine();
    }

    static Info load(String resourcePath) {
        Package pkg = AppVersion.class.getPackage();
        String manifestVersion = pkg == null ? null : pkg.getImplementationVersion();
        try (InputStream stream = AppVersion.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return fallback(manifestVersion);
            }
            return parse(stream, manifestVersion);
        } catch (IOException error) {
            return fallback(manifestVersion);
        }
    }

    static Info parse(InputStream stream, String manifestVersion) throws IOException {
        Properties props = new Properties();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        String name = normalize(props.getProperty("name"));
        String version = normalize(props.getProperty("version"));
        if (version == null) {
            version = normalize(manifestVersion);
        }
        String revision = normalize(props.getProperty("revision"));
        return new Info(
                name == null ? DEFAULT_NAME : name,
                version == null ? DEFAULT_VERSION : version,
                revision);
    }

    static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty()
                || DEFAULT_VERSION.equalsIgnoreCase(trimmed)
                || (trimmed.startsWith("${") && trimmed.endsWith("}"))) {
            return null;
        }
        return trimmed;
    }

    private static Info fallback(String manifestVersion) {
        String version = normalize(manifestVersion);
        return new Info(DEFAULT_NAME, version == null ? DEFAULT_VERSION : version, null);
    }

    record Info(String name, String version, String revision) {
        String cliLine() {
            return revision == null
                    ? name + " " + version
                    : name + " " + version + " (" + revision + ")";
        }
    }
}
