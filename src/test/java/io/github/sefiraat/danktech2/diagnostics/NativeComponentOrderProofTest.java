package io.github.sefiraat.danktech2.diagnostics;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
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
    void replaysActualPaper263MachineCaptureWithoutRewritingOriginals() throws IOException {
        // Disposable native fixture, artifact 16459376609, SHA256
        // 96f6d1f82f521888a63558beb468ec8384ffc2d6d7d4a3d61770dfc69736fbe3.
        String[][] pairs = {
            {
                "H4sIAAAAAAAA/21RO0/DMBD+aIIohj7ES2LrjMQf6IgY2GDqiq7OkVqJHbDPEp3gn/BXuYCiSIjJ8vc8nw1Q4OSehDYck+sCcP41xcRVWHgX2EZ6kXWSLnCBQ9vlIAAODIzt/KuiQdIx5qO07SKbXjLt5XpDWUfaT1EKvwsWD07DorPUrnopDK5GMwe7oyC+Ty1wMRI5bCNT40Kt0RM1XY6czZronwN5HjvpLdPQef0YXe2CNnqyO/XdJi3Qs/03qNJlGJw95W3r7F1uGicbajOnEosuS3IVr38WwREr4PetpwPjhD2Wf4sM5oMgcBKujjAbgO1eOGlK+YHPG/T/sRxnqshTzYrOgG9KlKcgrAEAAA==",
                "H4sIAAAAAAAA/21RuU7EMBB9bIJYDHuIS6LbGokf2BJR0EG1LZp1hqyV2AF7LLEV/Am/ygQURUJUlt81z2MDFDi5J6ENx+S6AJx/TTFxFRbeBbaRXmSdpAtc4NB2OQiAAwNjO/+qaJB0jPkobbvIppdMe7neUNaR9lOUwu+CxYPTsOgstateCoPL0Wyzkv45kOfRTm+ZBvv1Y3S1C2r2ZHfqu03aQM9Wg67GIA52R0F8X6/AxUjksI1MjQu1dpz8O73SZRicPeVt6+xdbhonG2ozpxKLLktyFa9/FsERK+D3racD44Q9ln/bGcwHQeAkXB1hNgDbvXDSlPIDnzfo/2M5dqrIU82KzoBvmkFZl6wBAAA="
            }, {
                "H4sIAAAAAAAA/22RvU4DMRCEh+QQwZAE8duh1Eh5gZSIgg6qtNHGXi5WzjbYa0EqeBNeFR/odBSpLO/OfKPdVcAQJw8ktOSYbPDAxfcIA2tw46xnHelFFsaSC96s0nuIZohDHbIXAAcKSgf3Gjx7SceY9JYmRFatZNTKyw9VHWk3QiX8IZg+2iQhWk3NrJVC4bo3s9cb8uJa6hCXfSP7dWTaWl8X9KCYrvqezoXoVp4c95n0lqnLvH2Ktra+JDrSm+KbpxJQ3mbeUJK9NFM2o3D+nNeN1fd5u7WypCZzqjANWZI1vPjdBkfMgL+BT7uOFXYFui9NYdKpPCdhc4RxV1jvhFNBVZ/4ukN7obN/tyBHNZfqGPgBZbtPGL4BAAA=",
                "H4sIAAAAAAAA/22RvU4DMRCEh+QQwZAE8duh1Eh5gZSIgg6qtNHGXi5WzjbYa0EqeBNeFR/odBSpLO/ON5rdVcAQJw8ktOSYbPDAxfcIA2tw46xnHelFFsaSC96s0nuIZohDHbIXAAcKSgf3Gjx7SceY9EgTIqtWMmrl5YeqjrQboRL+EEwfbZIQraZm1kqhcNXDOpemW3ly3OP0lqnDb5+ira0vsCO9Kdw8lQTlbeYNJSlu170be70hL67NOMRl38h+HZm21tcl6GBvBFM2o3D+nNeN1fd5u7WypCZzqjANWZI1vPjdBkfMgL+BT7uOFXbFdF9EhUmn8pyEzRHGXWG9E07FqvrE1x3aC539uwU5qrlUx8AP5miWpL4BAAA="
            }, {
                "H4sIAAAAAAAA/21Qu07DMBQ9NEEEQ1vec2cm5o6IgQ2mrtWNfQlWYhscW6IT/Am/yg0oipA6+rzu8VFAgZMHSrTh2NvggcvvCjNrcO2sZx3pJa11qOuO+xQ8FzjUIfsEMSooHdyboD71x1hMhi5EViI5qAa5vFA2kXYVysQfCctHK2HRaupWgxTq37UspNt6cjzZ6T3TaD9/iraxXsxDCpvtnQTcTAHs9Sv55IZaBa4mIvs6MrXWN9JttveqkSkULp5z3Vl9n9vWpg11mfsSy5BTbw2vfwfgiBXw98fTkbGJHaqxlcJiJLysx+YI8xGod4l7cZef+LodxsTZ1MWQo4YFnQM/W2jlDKIBAAA=",
                "H4sIAAAAAAAA/21Qu07DMBQ9NEEEQ1vec2cm5o6IgQ2mrtWNfQlWYhscW6IT/Am/yg0oCkNHn+f1UUCBkwdKtOHY2+CBy+8KM2tw7axnHeklrXWo6477FDwXONQh+wQxKigd3JugPvXHWEyGLkRWIjmoBrm8UDaRdhXKxB8Jy0crYdFq6laDFAo3k5m9fiWf3JBa4Goisq8jU2t9I9EzMf0/MUui23pyPHXSe6ax8/wp2sZ6aRyq2Wzv9gYYmULh4jnXndX3uW1t2lCXuS+xDDn11vD6dwCOWAF/fzwdGZvYoRoLFBYj4WU9NkeYj0C9S9yLu/zE1+0wJs6mWww5aljQOfAD36MVuaIBAAA="
            }, {
                "H4sIAAAAAAAA/21RPU/DMBB9NEEEQ1u+585MzJVYEAMbTF2ri32EU2IbHFuiE/wT/ioOKIqQGP2+7t1ZAQWO7inShkMv3gHnXxVmYnBpxbEO9BzX2td1x330jgvsa59cBHCroLS3rxl1sT/EYjJ0PrDKkr1qkOcXyibQrkIZ+T1i+SA5LIimbjVIof5MS5m0W0eWJzu9JRrtp49BGnHZPKSw2d7kgKspgJ1+IRftUKvAxUQkVwemVlyTu83+nWryKRTOnlLdib5LbStxQ13ivsTSp9iL4fXPAThgBfzueDwyEtmiGlspLEbC5euxOcB8BOpd5D67yw98XmP4hZOpiyFLDWd0DnwDd1aQ36IBAAA=",
                "H4sIAAAAAAAA/21Ru07EMBAcLkEEw93xrq+moj6JBlHQQXXtaWMvYZXYBseWuAr+hF/FAUWhoPTMzszuWAEFju4p0oZDL94B518VZmJwacWxDvQc19rXdcd99I4L7GufXARwq6C0t68ZdbE/xGISdD6wyiN71TCeXyibQLsKZeT3iOWDZLMgmrrVMAqFq0nMTr+Qi3ZwLXAxEcnVgakV12TrWRb9XTFlR7t1ZHnKpLdEY+bpY5BGXE4cotlsb/41MLkKhbOnVHei71LbStxQl7gvsfQp9mJ4/VMAB6yA3xuPR0YiW1RjgMJiJFxuj80B5iNQ7yL3WV1+4PMawy+cTLsYstRwRufAN/OdYGqiAQAA"
            }
        };
        for (String[] pair : pairs) {
            byte[] before = Base64.getDecoder().decode(pair[0]);
            byte[] readback = Base64.getDecoder().decode(pair[1]);
            assertFalse(Arrays.equals(before, readback));
            assertTrue(NativeComponentOrderProof.sameMachineImage(before, readback));
            assertTrue(NativeComponentOrderProof.sameMachineImage(readback, before));
            assertTrue(NativeComponentOrderProof.sameMachineImage(before, before));
            byte[] garbage = Arrays.copyOf(readback, readback.length + 3);
            garbage[readback.length] = 1;
            assertFalse(NativeComponentOrderProof.sameMachineImage(before, garbage));
            byte[] emptyMember = gzip(new byte[0]);
            byte[] concatenated = Arrays.copyOf(readback, readback.length + emptyMember.length);
            System.arraycopy(emptyMember, 0, concatenated, readback.length, emptyMember.length);
            assertFalse(NativeComponentOrderProof.sameMachineImage(before, concatenated));
            byte[] corrupt = readback.clone();
            corrupt[corrupt.length - 8] ^= 1;
            assertFalse(NativeComponentOrderProof.sameMachineImage(before, corrupt));
        }
        assertFalse(NativeComponentOrderProof.sameMachineImage(Base64.getDecoder().decode(pairs[2][0]),
            Base64.getDecoder().decode(pairs[3][1])));
        assertTrue(NativeComponentOrderProof.sameMachineImage(null, null));
        assertFalse(NativeComponentOrderProof.sameMachineImage(null, Base64.getDecoder().decode(pairs[0][0])));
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
