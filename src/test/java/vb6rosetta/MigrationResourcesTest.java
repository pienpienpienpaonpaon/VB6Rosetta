package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vb6rosetta.ScreenIr.Bounds;
import vb6rosetta.ScreenIr.Control;
import vb6rosetta.ScreenIr.Form;
import vb6rosetta.ScreenIr.Meta;
import vb6rosetta.ScreenIr.ResourceReference;

class MigrationResourcesTest {
    @TempDir Path temp;

    @Test
    void handlesCtxInvalidOffsetsUnknownMagicAndPathRejections() throws IOException {
        Path input = Files.createDirectories(temp.resolve("in"));
        Path output = Files.createDirectories(temp.resolve("out"));
        Path form = input.resolve("Form1.frm");
        Files.writeString(form, "");

        byte[] unknownPayload = new byte[] {0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08};
        byte[] nonPicture = pictureBlock(0x1111, unknownPayload);
        byte[] badBlockLength = pictureBlock(0x746C, unknownPayload);
        badBlockLength[0] = 0x7F;
        byte[] unknownMagic = pictureBlock(0x746C, unknownPayload);
        byte[] hugeLength =
                ByteBuffer.allocate(12)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(33 * 1024 * 1024 + 8)
                        .putInt(0x746C)
                        .putInt(33 * 1024 * 1024)
                        .array();
        byte[] ctxBytes = concat(nonPicture, badBlockLength, unknownMagic, hugeLength);
        Files.write(input.resolve("assets.ctx"), ctxBytes);

        int offsetBadBlock = nonPicture.length;
        int offsetUnknownMagic = offsetBadBlock + badBlockLength.length;
        int offsetHuge = offsetUnknownMagic + unknownMagic.length;
        int offsetPastEof = ctxBytes.length + 10;

        List<ResourceReference> refs =
                List.of(
                        new ResourceReference("pic1", "assets.ctx", "&H0000&", 1, true),
                        new ResourceReference(
                                "pic2",
                                "assets.ctx",
                                String.format("&H%X&", offsetBadBlock),
                                2,
                                true),
                        new ResourceReference(
                                "pic3",
                                "assets.ctx",
                                String.format("&H%X&", offsetUnknownMagic),
                                3,
                                true),
                        new ResourceReference(
                                "pic4", "assets.ctx", String.format("&H%X&", offsetHuge), 4, true),
                        new ResourceReference("pic5", "assets.ctx", "ZZZZ", 5, true),
                        new ResourceReference(
                                "pic6",
                                "assets.ctx",
                                String.format("&H%X&", offsetPastEof),
                                6,
                                true),
                        new ResourceReference("pic7", "../outside.frx", "0000", 7, false),
                        new ResourceReference("pic8", "/abs.frx", "0000", 8, false),
                        new ResourceReference("pic9", "C:\\abs.frx", "0000", 9, false));

        Form irForm =
                new Form(
                        "Form1",
                        "Form1",
                        3,
                        1000,
                        1000,
                        List.of(),
                        "VB.Form",
                        false,
                        null,
                        null,
                        List.of(),
                        List.of(refs.get(0)));
        Control child =
                new Control(
                        "pic",
                        "VB.PictureBox",
                        null,
                        2,
                        0,
                        null,
                        new Bounds(0, 0, 100, 100),
                        Map.of(),
                        null,
                        List.of(),
                        List.of(),
                        null,
                        null,
                        null,
                        true,
                        refs.subList(1, refs.size()),
                        null,
                        List.of(),
                        null);
        ScreenIr screen = new ScreenIr(new Meta("Form1.frm", List.of()), irForm, List.of(child));

        List<MigrationResources.Entry> entries =
                MigrationResources.collect(screen, input.toRealPath(), form, output, "Form1", true);

        assertEquals(9, entries.size());
        for (int i = 0; i < 6; i++) {
            assertEquals("available", entries.get(i).availability());
            assertEquals("container_only", entries.get(i).extraction());
            assertTrue(entries.get(i).container().endsWith(".ctx"));
            assertNull(entries.get(i).asset());
        }
        for (int i = 6; i < 9; i++) {
            assertEquals("unresolved", entries.get(i).availability());
            assertEquals("unavailable", entries.get(i).extraction());
        }
        assertThrows(
                IOException.class, () -> MigrationResources.destination(output, "../escape.bin"));
    }

    private static byte[] pictureBlock(int marker, byte[] payload) {
        return ByteBuffer.allocate(12 + payload.length)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(payload.length + 8)
                .putInt(marker)
                .putInt(payload.length)
                .put(payload)
                .array();
    }

    private static byte[] concat(byte[]... chunks) {
        int total = 0;
        for (byte[] chunk : chunks) {
            total += chunk.length;
        }
        byte[] result = new byte[total];
        int offset = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, result, offset, chunk.length);
            offset += chunk.length;
        }
        return result;
    }
}
