package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Exact whole-file images; only an independently authorized owner may publish them. */
final class RegistryReplacementImage {
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private final byte[] before;
    private final byte[] after;

    private RegistryReplacementImage(byte[] before, byte[] after) {
        this.before = before.clone();
        this.after = after.clone();
    }

    static byte[] encode(String text) throws IOException {
        if (text.length() > MAX_BYTES) throw new IOException("Oversized Dank registry document");
        ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
        byte[] result = new byte[encoded.remaining()];
        encoded.get(result);
        checkBounded(result);
        return result;
    }

    static void requireExact(byte[] expected, byte[] actual, String stage) throws IOException {
        checkBounded(expected);
        checkBounded(actual);
        if (!Arrays.equals(expected, actual)) throw new IOException("Dank registry differs: " + stage);
    }

    static RegistryReplacementImage prove(byte[] before, byte[] after, byte[] canonicalBefore,
            byte[] memoryBefore, byte[] rereadAfter, byte[] inverse, int changedSlots) throws IOException {
        requireExact(before, canonicalBefore, "original document round trip");
        requireExact(before, memoryBefore, "whole memory/disk epoch");
        requireExact(after, rereadAfter, "prepared document round trip");
        requireExact(before, inverse, "inverse document");
        if (changedSlots < 0 || changedSlots > 18 || (changedSlots == 0) != Arrays.equals(before, after)) {
            throw new IOException("Dank registry change does not match prepared pack edits");
        }
        return new RegistryReplacementImage(before, after);
    }

    byte[] before() { return before.clone(); }
    byte[] after() { return after.clone(); }

    private static void checkBounded(byte[] value) throws IOException {
        if (value == null || value.length == 0 || value.length > MAX_BYTES) {
            throw new IOException("Invalid Dank registry document size");
        }
    }
}
