package emu.grasscutter.utils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Guards the baked login shell.
 *
 * <p>The chunk stores its branding string with a single length byte. If that byte ever disagrees
 * with the bytes after it the client cannot load the chunk, and because this is the one payload the
 * client executes as Lua, a bad chunk takes the game down rather than being ignored. So the length
 * byte, the red branding and the absence of the version placeholder are all pinned here.
 */
public final class LuaShellTest {
    private static byte[] shell() throws Exception {
        Field f = LuaShell.class.getDeclaredField("luaShell");
        f.setAccessible(true);
        return (byte[]) f.get(null);
    }

    private static String asText(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    @Test
    @DisplayName("branding string length byte matches its contents")
    public void lengthByteAgrees() throws Exception {
        byte[] b = shell();
        String text = asText(b);

        int start = text.indexOf("<color=");
        assertTrue(start > 0, "no branding string in the shell");
        int end = text.indexOf("</color>", text.indexOf('|', start)) + "</color>".length();

        // Tag 20 (a Lua long string) then a single byte holding the content length plus the
        // terminator.
        assertEquals(20, b[start - 2] & 0xFF, "string type tag");
        assertEquals(end - start + 1, b[start - 1] & 0xFF, "length byte");
    }

    @Test
    @DisplayName("brands the watermark with the red name and keeps the gsub pattern")
    public void contentIsAsExpected() throws Exception {
        String text = new String(shell(), StandardCharsets.UTF_8);

        assertTrue(text.contains("UID:"), "the gsub pattern must survive");
        assertTrue(text.contains("<color=#ff0000>1uze |</color>"), "red branding is missing");
        assertFalse(text.contains("AstaPS"), "the upstream branding must be gone");
        assertFalse(text.contains("0.0.0"), "the version placeholder must be gone");
    }

    @Test
    @DisplayName("a shell without a version placeholder survives stamping unchanged")
    public void versionStampLeavesUnversionedShellAlone() throws Exception {
        // Stamping writes into the baked array, so put the original back afterwards; otherwise this
        // test would decide what the other tests in this class get to see.
        byte[] pristine = shell().clone();
        try {
            LuaShell.updateLuaShellWithGameVersion("7.0.0");

            assertEquals(pristine.length, shell().length, "stamping must not resize the chunk");
            assertArrayEquals(
                    pristine, shell(), "stamping must not alter a shell with no placeholder");
        } finally {
            System.arraycopy(pristine, 0, shell(), 0, pristine.length);
        }
    }
}
