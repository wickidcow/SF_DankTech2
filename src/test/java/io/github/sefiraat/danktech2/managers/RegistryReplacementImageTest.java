package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class RegistryReplacementImageTest {
    @Test
    void wholeDocumentProofRetainsDefensiveExactImagesAndNoOp() throws Exception {
        byte[] before = RegistryReplacementImage.encode("item: old\nowner: Ω\n");
        byte[] after = RegistryReplacementImage.encode("item: new\nowner: Ω\n");
        var image = RegistryReplacementImage.prove(before, after, before, before, after, before, 1);
        assertArrayEquals(before, image.before());
        assertArrayEquals(after, image.after());
        image.before()[0] ^= 1;
        image.after()[0] ^= 1;
        assertArrayEquals(before, image.before());
        assertArrayEquals(after, image.after());
        var noOp = RegistryReplacementImage.prove(before, before, before, before, before, before, 0);
        assertArrayEquals(noOp.before(), noOp.after());
    }

    @Test
    void refusesEveryDivergentEpochRoundTripInverseAndInconsistentEditCount() throws Exception {
        byte[] a = RegistryReplacementImage.encode("item: old\n");
        byte[] b = RegistryReplacementImage.encode("item: new\n");
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, b, a, b, a, 1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, b, b, a, 1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, a, a, a, 1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, a, b, b, 1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, a, b, a, 0));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, a, a, a, a, a, 1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, a, b, a, 19));
        assertThrows(IOException.class, () -> RegistryReplacementImage.prove(a, b, a, a, b, a, -1));
        assertThrows(IOException.class, () -> RegistryReplacementImage.encode("\uD800"));
        assertThrows(IOException.class, () -> RegistryReplacementImage.encode(""));
        assertThrows(IOException.class, () -> RegistryReplacementImage.requireExact(a, null, "null"));
        assertThrows(IOException.class, () -> RegistryReplacementImage.requireExact(a,
                new byte[16 * 1024 * 1024 + 1], "oversized"));
    }
}
