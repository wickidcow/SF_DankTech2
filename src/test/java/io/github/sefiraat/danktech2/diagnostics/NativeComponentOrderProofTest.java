package io.github.sefiraat.danktech2.diagnostics;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeComponentOrderProofTest {
    @FunctionalInterface
    private interface Writer { void write(DataOutputStream out) throws IOException; }

    private static byte[] raw(Writer writer) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) { writer.write(out); }
        return bytes.toByteArray();
    }

    private static byte[] tag(int type, String name, Writer payload) throws IOException {
        return raw(out -> { out.writeByte(type); out.writeUTF(name); payload.write(out); });
    }

    private static byte[] compound(String name, byte[]... children) throws IOException {
        return tag(10, name, out -> {
            for (byte[] child : children) out.write(child);
            out.writeByte(0);
        });
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(output)) { zip.write(bytes); }
        return output.toByteArray();
    }

    private static byte[] nativeItem(int count, byte[]... components) throws IOException {
        return gzip(compound("", tag(3, "count", out -> out.writeInt(count)),
            compound("components", components), tag(8, "id", out -> out.writeUTF("minecraft:cobblestone"))));
    }

    private static byte[] damage(int count) throws IOException {
        return tag(3, "minecraft:damage", out -> out.writeInt(count));
    }

    private static byte[] lore(String first, String second) throws IOException {
        return tag(9, "minecraft:lore", out -> {
            out.writeByte(8); out.writeInt(2); out.writeUTF(first); out.writeUTF(second);
        });
    }

    private static byte[] typedPdc(long count, boolean reverse) throws IOException {
        byte[] longValue = tag(4, "outside:counter", out -> out.writeLong(count));
        byte[] array = tag(7, "outside:bytes", out -> { out.writeInt(3); out.write(new byte[]{1, 2, 3}); });
        return compound("minecraft:custom_data", compound("PublicBukkitValues",
            reverse ? new byte[][]{array, longValue} : new byte[][]{longValue, array}));
    }

    @Test
    void admitsOnlyObservedRootComponentEntryOrder() throws IOException {
        byte[] a = damage(13), b = typedPdc(9_007_199_254_740_993L, false), c = lore("first", "second");
        byte[] original = nativeItem(1, a, b, c);
        assertTrue(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a, c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, original));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(2, b, a, c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, damage(14), c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a, lore("second", "first"))));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, typedPdc(9_007_199_254_740_994L, false), a, c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, typedPdc(9_007_199_254_740_993L, true), a, c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b,
            tag(4, "minecraft:damage", out -> out.writeLong(13)), c)));
    }

    @Test
    void refusesMalformedDuplicateMissingAndOversizedStreams() throws IOException {
        byte[] a = damage(13), b = typedPdc(123L, false), c = lore("first", "second");
        byte[] original = nativeItem(1, a, b, c);
        byte[] reordered = nativeItem(1, b, a, c);
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a, a, c)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, Arrays.copyOf(reordered, reordered.length - 3)));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, new byte[]{1, 2, 3}));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a,
            tag(9, "minecraft:lore", out -> { out.writeByte(8); out.writeInt(-1); }))));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a,
            tag(7, "minecraft:lore", out -> out.writeInt(-1)))));
        assertFalse(NativeComponentOrderProof.onlyComponentOrderDiffers(original, nativeItem(1, b, a,
            tag(7, "minecraft:lore", out -> { out.writeInt(4 * 1024 * 1024); out.write(new byte[4 * 1024 * 1024]); }))));
    }
}
