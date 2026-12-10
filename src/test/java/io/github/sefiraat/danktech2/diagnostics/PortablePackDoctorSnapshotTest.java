package io.github.sefiraat.danktech2.diagnostics;

import io.github.sefiraat.danktech2.core.DankPackInstance;
import io.github.sefiraat.danktech2.core.TrashPackInstance;
import io.github.sefiraat.danktech2.testing.DankTestEnvironment;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentTrashInstanceType;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortablePackDoctorSnapshotTest extends DankTestEnvironment {
    private static final long ID = 9_007_199_254_740_993L;
    private static final NamespacedKey OPAQUE = new NamespacedKey("external", "kept");

    @Test
    void exactLongIdSlotOrderAndSeparateReserveArePreservedWithoutMutatingPack() {
        DankPackInstance instance = new DankPackInstance(ID, 9);
        instance.setLastUser("Owner");
        instance.setItem(0, template());
        instance.setAmount(0, Integer.MAX_VALUE);
        instance.setItem(8, template());
        instance.setAmount(8, Integer.MAX_VALUE);
        ItemStack pack = dank(instance);
        ItemStack before = pack.clone();

        var snapshot = PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_9", ID).orElseThrow();
        assertEquals(PortablePackDoctorSnapshot.Kind.DANK, snapshot.kind());
        assertEquals(ID, snapshot.id());
        assertEquals(9, snapshot.tier());
        assertEquals(2L * Integer.MAX_VALUE, snapshot.totalReserve());
        assertEquals(0, snapshot.slots().get(0).index());
        assertEquals(8, snapshot.slots().get(1).index());
        assertEquals(Integer.MAX_VALUE, snapshot.slots().get(0).reserve());
        ItemStack copy = snapshot.slots().get(0).template();
        assertEquals(template(), copy);
        copy.setAmount(7);
        assertEquals(1, snapshot.slots().get(0).template().getAmount());
        assertEquals(before, pack);
    }

    @Test
    void filtersAreNotReportedAsStoredStock() {
        TrashPackInstance instance = new TrashPackInstance(ID, 9);
        instance.setItem(17, template());
        ItemStack pack = new ItemStack(Material.PLAYER_HEAD);
        var meta = pack.getItemMeta();
        meta.getPersistentDataContainer().set(Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE, instance);
        pack.setItemMeta(meta);
        ItemStack before = pack.clone();

        var snapshot = PortablePackDoctorSnapshot.capture(pack, "DK2_TRASH_9", ID).orElseThrow();
        assertEquals(PortablePackDoctorSnapshot.Kind.TRASH_FILTER, snapshot.kind());
        assertEquals(0L, snapshot.totalReserve());
        assertEquals(17, snapshot.slots().getFirst().index());
        assertEquals(0, snapshot.slots().getFirst().reserve());
        assertEquals(template(), snapshot.slots().getFirst().template());
        assertEquals(before, pack);
    }

    @Test
    void rejectsMismatchedIdentityTierAndStackedPacks() {
        ItemStack pack = dank(new DankPackInstance(ID, 3));
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isPresent());
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID + 1).isEmpty());
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_4", ID).isEmpty());
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_TRASH_3", ID).isEmpty());
        pack.setAmount(2);
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isEmpty());
    }

    @Test
    void refusesMalformedReserveAndInaccessibleSlotsRatherThanRepairingThem() {
        for (int mode = 0; mode < 5; mode++) {
            DankPackInstance instance = new DankPackInstance(ID, 3);
            switch (mode) {
                case 0 -> instance.setAmount(0, 5);
                case 1 -> {
                    instance.setItem(0, template());
                    instance.setAmount(0, -1);
                }
                case 2 -> {
                    instance.setItem(0, template());
                    instance.setAmount(0, 0);
                }
                case 3 -> {
                    instance.setItem(8, template());
                    instance.setAmount(8, 5);
                }
                case 4 -> instance.setAmounts(new int[8]);
                default -> throw new AssertionError();
            }
            ItemStack pack = dank(instance);
            ItemStack before = pack.clone();
            assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isEmpty(), "mode " + mode);
            assertEquals(before, pack);
        }
    }

    @Test
    void missingWrongTypedOrAmbiguousPayloadIsDeferred() {
        ItemStack pack = new ItemStack(Material.PLAYER_HEAD);
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isEmpty());
        var meta = pack.getItemMeta();
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.STRING, "foreign");
        pack.setItemMeta(meta);
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isEmpty());
        pack = dank(new DankPackInstance(ID, 3));
        meta = pack.getItemMeta();
        meta.getPersistentDataContainer().set(Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE,
            new TrashPackInstance(ID, 3));
        pack.setItemMeta(meta);
        ItemStack before = pack.clone();
        assertTrue(PortablePackDoctorSnapshot.capture(pack, "DK2_PACK_3", ID).isEmpty());
        assertEquals(before, pack);
    }

    private static ItemStack dank(DankPackInstance instance) {
        ItemStack pack = new ItemStack(Material.PLAYER_HEAD);
        var meta = pack.getItemMeta();
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE, instance);
        pack.setItemMeta(meta);
        return pack;
    }

    private static ItemStack template() {
        ItemStack item = new ItemStack(Material.DIAMOND);
        var meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(OPAQUE, PersistentDataType.LONG, Long.MAX_VALUE);
        item.setItemMeta(meta);
        return item;
    }
}
