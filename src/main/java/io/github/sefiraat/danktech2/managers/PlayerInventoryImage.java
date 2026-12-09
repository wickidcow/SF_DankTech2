package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.util.Arrays;

/** Exact bounded native slot images, independent of the Bukkit inventory wrapper. */
final class PlayerInventoryImage {
    static final int SLOT_COUNT = 41;
    private final byte[][] slots;
    private final int heldSlot;

    PlayerInventoryImage(byte[][] slots, int heldSlot) throws IOException {
        if (slots == null || slots.length != SLOT_COUNT || heldSlot < 0 || heldSlot > 8) {
            throw new IOException("Unsupported player inventory layout");
        }
        this.slots = new byte[SLOT_COUNT][];
        for (int i = 0; i < SLOT_COUNT; i++) {
            byte[] bytes = slots[i];
            if (bytes != null && (bytes.length == 0 || bytes.length > 1024 * 1024)) {
                throw new IOException("Unsupported native inventory item size");
            }
            this.slots[i] = bytes == null ? null : bytes.clone();
        }
        this.heldSlot = heldSlot;
    }

    byte[] selected(int slot) throws IOException {
        if (!((slot >= 0 && slot < 36) || slot == 40) || slots[slot] == null) {
            throw new IOException("Missing or unsupported physical pack slot");
        }
        return slots[slot].clone();
    }

    void requireExact(PlayerInventoryImage actual) throws IOException {
        if (actual == null || heldSlot != actual.heldSlot || !Arrays.deepEquals(slots, actual.slots)) {
            throw new IOException("Player inventory or selected hotbar slot changed");
        }
    }

    PlayerInventoryImage replacement(int slot, byte[] expected, byte[] after) throws IOException {
        if (!Arrays.equals(selected(slot), expected) || after == null || after.length == 0
                || Arrays.equals(expected, after)) {
            throw new IOException("Unqualified physical pack replacement");
        }
        byte[][] updated = slots.clone();
        updated[slot] = after;
        return new PlayerInventoryImage(updated, heldSlot);
    }
}
