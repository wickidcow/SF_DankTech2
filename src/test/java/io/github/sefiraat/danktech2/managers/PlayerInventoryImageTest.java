package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayerInventoryImageTest {
    @Test
    void allStorageEquipmentAndHeldSlotImagesAreConserved() throws Exception {
        assertEquals(143, PlayerInventoryImageChecks.run());
    }
}
