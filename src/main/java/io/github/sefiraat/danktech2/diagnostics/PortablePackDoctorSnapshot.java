package io.github.sefiraat.danktech2.diagnostics;

import io.github.sefiraat.danktech2.core.DankPackInstance;
import io.github.sefiraat.danktech2.core.TrashPackInstance;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentTrashInstanceType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read-only preflight for a future owner-coordinated Doctor numeric refresh.
 * The caller must resolve the real registered item ID and owner first.
 * A valid snapshot is not authorization to edit the pack or its registry.
 */
final class PortablePackDoctorSnapshot {
    private PortablePackDoctorSnapshot() {}

    enum Kind {
        DANK, TRASH_FILTER
    }

    record Slot(int index, int reserve, ItemStack template) {
        Slot {
            // No shared mutable templates in a review snapshot.
            ItemStack original = template;
            template = original.clone();
            if (!original.equals(template)) {
                throw new IllegalArgumentException("Pack template could not be copied exactly");
            }
        }

        @Override
        public ItemStack template() {
            return template.clone();
        }
    }

    record Snapshot(Kind kind, long id, int tier, List<Slot> slots, long totalReserve) {
        Snapshot {
            slots = List.copyOf(slots);
        }
    }

    static Optional<Snapshot> capture(ItemStack pack, String registeredId, long expectedId) {
        if (pack == null || pack.isEmpty() || pack.getAmount() != 1 || !pack.hasItemMeta()
            || registeredId == null) {
            return Optional.empty();
        }
        try {
            PersistentDataContainer data = pack.getItemMeta().getPersistentDataContainer();
            boolean dank = data.has(Keys.DANK_INSTANCE);
            boolean trash = data.has(Keys.TRASH_INSTANCE);
            if (dank == trash) {
                return Optional.empty();
            }
            if (dank) {
                DankPackInstance instance = data.get(Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
                if (instance == null || instance.getId() != expectedId || instance.getLastUser() == null
                    || !matchesTier(registeredId, "DK2_PACK_", instance.getTier())) {
                    return Optional.empty();
                }
                return inspect(Kind.DANK, instance.getId(), instance.getTier(),
                    instance.getItems(), instance.getAmounts());
            }
            TrashPackInstance instance = data.get(Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE);
            if (instance == null || instance.getId() != expectedId
                || !matchesTier(registeredId, "DK2_TRASH_", instance.getTier())) {
                return Optional.empty();
            }
            return inspect(Kind.TRASH_FILTER, instance.getId(), instance.getTier(),
                instance.getItems(), null);
        } catch (RuntimeException | LinkageError failure) {
            // Unknown, malformed, unsupported or unreadable payload: defer, never rewrite.
            return Optional.empty();
        }
    }

    private static boolean matchesTier(String id, String prefix, int tier) {
        return tier >= 1 && tier <= 9 && id.equals(prefix + tier);
    }

    private static Optional<Snapshot> inspect(Kind kind, long id, int tier,
                                              ItemStack[] items, int[] amounts) {
        boolean dank = kind == Kind.DANK;
        int capacity = dank ? 9 : 18;
        int unlocked = dank ? tier : tier * 2;
        if (items == null || items.length != capacity
            || (dank && (amounts == null || amounts.length != capacity))) {
            return Optional.empty();
        }
        List<Slot> slots = new ArrayList<>();
        long total = 0;
        for (int index = 0; index < capacity; index++) {
            ItemStack item = items[index];
            int reserve = dank ? amounts[index] : 0;
            boolean empty = item == null || item.isEmpty();
            if (reserve < 0 || (empty && reserve != 0)
                || (!empty && (index >= unlocked || item.getAmount() != 1 || (dank && reserve == 0)))) {
                return Optional.empty();
            }
            if (!empty) {
                slots.add(new Slot(index, reserve, item));
                total += reserve;
            }
        }
        return Optional.of(new Snapshot(kind, id, tier, slots, total));
    }
}
