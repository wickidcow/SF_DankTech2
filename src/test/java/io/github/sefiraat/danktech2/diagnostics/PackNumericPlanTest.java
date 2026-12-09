package io.github.sefiraat.danktech2.diagnostics;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PackNumericPlanTest {
    @Test
    void retainedBeforeImagesCannotBeModifiedThroughInputsOrOutputs() {
        byte[] pack = {1, 2};
        byte[] child = {3, 4};
        var edit = new PackNumericPlan.Edit(17, child, "STEEL_INGOT", null, 1234);
        var plan = new PackNumericPlan(pack, List.of(edit));
        pack[0] = 9;
        child[0] = 9;
        plan.source()[0] = 8;
        edit.source()[0] = 8;
        assertTrue(plan.matches(new byte[]{1, 2}));
        assertFalse(plan.matches(pack));
        assertArrayEquals(new byte[]{3, 4}, plan.edits().getFirst().source());
        assertThrows(UnsupportedOperationException.class, () -> plan.edits().clear());
    }

    @Test
    void refusesDuplicateUnboundedAndInvalidPlans() {
        var e = new PackNumericPlan.Edit(0, new byte[]{1}, "STEEL_INGOT", 0f, 1234);
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan(new byte[]{1}, List.of(e, e)));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan(new byte[]{1}, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan(new byte[1_048_577], List.of(e)));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan.Edit(18, new byte[]{1}, "STEEL_INGOT", null, 1));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan.Edit(0, new byte[]{1}, "STEEL_INGOT", Float.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan.Edit(0, new byte[]{1}, "STEEL_INGOT", null, 16_777_217));
        assertThrows(IllegalArgumentException.class, () -> new PackNumericPlan.Edit(0, new byte[0], "STEEL_INGOT", null, 1));
    }
}
