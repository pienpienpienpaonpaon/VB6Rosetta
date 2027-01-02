package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AppVersionTest {
    @Test
    void loadsFilteredCurrentVersionMetadata() {
        AppVersion.Info current = AppVersion.current();
        String version = AppVersion.version();
        assertEquals("vb6rosetta", current.name());
        assertEquals(version, current.version());
        assertFalse(version.isBlank());
        assertFalse("unknown".equalsIgnoreCase(version));
        assertFalse(version.contains("${"));
        String expectedCli =
                current.revision() == null
                        ? "vb6rosetta " + version
                        : "vb6rosetta " + version + " (" + current.revision() + ")";
        assertEquals(expectedCli, AppVersion.cliLine());
    }

    @Test
    void fallsBackWhenResourceIsMissing() {
        AppVersion.Info missing = AppVersion.load("/nonexistent.properties");
        assertEquals("vb6rosetta", missing.name());
        assertFalse(missing.version().isBlank());
        assertNull(missing.revision());
    }

    @Test
    void parsesPropertiesAndFallbacks() throws IOException {
        AppVersion.Info full = parse("name=custom\nversion=1.2.3\nrevision=abc1234\n", "9.9.9");
        assertEquals("custom", full.name());
        assertEquals("1.2.3", full.version());
        assertEquals("abc1234", full.revision());
        assertEquals("custom 1.2.3 (abc1234)", full.cliLine());

        AppVersion.Info noRevision = parse("name=vb6rosetta\nversion=1.2.3\n", null);
        assertNull(noRevision.revision());
        assertEquals("vb6rosetta 1.2.3", noRevision.cliLine());

        AppVersion.Info unknownRevision =
                parse("name=vb6rosetta\nversion=1.2.3\nrevision=UNKNOWN\n", null);
        assertNull(unknownRevision.revision());
        assertEquals("vb6rosetta 1.2.3", unknownRevision.cliLine());

        AppVersion.Info placeholder =
                parse("name= \nversion=${project.version}\nrevision=${app.revision}\n", "2.0.0");
        assertEquals("vb6rosetta", placeholder.name());
        assertEquals("2.0.0", placeholder.version());
        assertNull(placeholder.revision());

        AppVersion.Info bothMissing = parse("", null);
        assertEquals("vb6rosetta", bothMissing.name());
        assertEquals("unknown", bothMissing.version());
        assertNull(bothMissing.revision());
        assertEquals("vb6rosetta unknown", bothMissing.cliLine());
    }

    @Test
    void normalizesBlankUnknownAndPlaceholderValues() {
        assertNull(AppVersion.normalize(null));
        assertNull(AppVersion.normalize(""));
        assertNull(AppVersion.normalize("   "));
        assertNull(AppVersion.normalize("unknown"));
        assertNull(AppVersion.normalize(" Unknown "));
        assertNull(AppVersion.normalize("${project.version}"));
        assertEquals("0.1.0", AppVersion.normalize(" 0.1.0 "));
    }

    private static AppVersion.Info parse(String content, String manifestVersion)
            throws IOException {
        try (var stream = new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))) {
            return AppVersion.parse(stream, manifestVersion);
        }
    }
}
