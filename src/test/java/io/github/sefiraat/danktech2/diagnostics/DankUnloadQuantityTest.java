package io.github.sefiraat.danktech2.diagnostics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DankUnloadQuantityTest {
    @Test
    void exhaustivelyConservesBoundedOffers() {
        for (int reserve : new int[]{1, 2, 3, 37, 64, 65, 66, Integer.MAX_VALUE}) {
            for (int limit : new int[]{1, 16, 64, 99}) {
                int offer = DankUnloadQuantity.offer(reserve, limit);
                assertEquals(Math.min(reserve - 1, limit), offer);
                for (int observed = -1; observed <= offer + 1; observed++) {
                    for (int remainder = -1; remainder <= offer + 1; remainder++) {
                        boolean valid = observed >= 0 && observed <= offer && remainder >= 0
                            && (long) observed + remainder == offer;
                        final int o = observed, r = remainder;
                        if (valid) {
                            int accepted = DankUnloadQuantity.accepted(reserve, limit, o, r);
                            assertEquals(o, accepted);
                            assertTrue(reserve - accepted >= 1);
                            assertEquals((long) reserve, (long) reserve - accepted + o);
                        } else {
                            assertThrows(IllegalArgumentException.class,
                                () -> DankUnloadQuantity.accepted(reserve, limit, o, r));
                        }
                    }
                }
            }
        }
    }

    @Test
    void rejectsMalformedAndOverflowingInputs() {
        for (int[] v : new int[][]{{0,64},{-1,64},{Integer.MIN_VALUE,64},{1,0},{5,-1},{5,Integer.MIN_VALUE}}) {
            assertThrows(IllegalArgumentException.class, () -> DankUnloadQuantity.offer(v[0], v[1]));
        }
        assertThrows(IllegalArgumentException.class,
            () -> DankUnloadQuantity.accepted(Integer.MAX_VALUE,64,Integer.MAX_VALUE,Integer.MAX_VALUE));
    }
}
