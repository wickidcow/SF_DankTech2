package io.github.sefiraat.danktech2.diagnostics;

import io.github.sefiraat.danktech2.slimefun.packs.DankPack;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;
import java.util.Objects;

/**
 * Detached unloader after-image, not a live transfer or an ownership lease.
 * Caller must independently prove an initially empty, exclusively held output
 * slot and bind its actual readback and returned remainder to the same offer.
 * Never publishes stock, a menu slot, the registry or a recovery receipt.
 */
public final class DankUnloadPreparation {
    private DankUnloadPreparation() {}

    public static ItemStack prepare(ItemStack pack, int slot, ItemStack observed, ItemStack remainder) {
        if (pack == null || pack.isEmpty() || pack.getAmount() != 1
                || !(SlimefunItem.getByItem(pack) instanceof DankPack registered)) {
            throw refusal("Unqualified physical Dank pack");
        }
        byte[] before = pack.serializeAsBytes();
        ItemStack replacement = ItemStack.deserializeBytes(before);
        requireExact(before, replacement.serializeAsBytes());
        ItemMeta meta = replacement.getItemMeta();
        PersistentDataContainer nested = nested(meta);
        Long id = nested.get(PersistentDankInstanceType.DANK_ID, PersistentDataType.LONG);
        if (id == null) throw refusal("Missing pack identity");
        var snapshot = PortablePackDoctorSnapshot.capture(replacement, registered.getId(), id)
            .orElseThrow(() -> refusal("Malformed pack ledger"));
        if (snapshot.kind() != PortablePackDoctorSnapshot.Kind.DANK
                || snapshot.tier() != registered.getTier() || slot < 0 || slot >= registered.getSlots()) {
            throw refusal("Unqualified pack slot");
        }
        var selected = snapshot.slots().stream().filter(s -> s.index() == slot).findFirst()
            .orElseThrow(() -> refusal("Empty pack slot"));
        ItemStack template = selected.template();
        int moved = DankUnloadQuantity.accepted(selected.reserve(), template.getMaxStackSize(),
            countAndVerify(template, observed), countAndVerify(template, remainder));
        if (moved == 0) {
            requireExact(before, pack.serializeAsBytes());
            return replacement;
        }

        // Do NOT re-encode the historical item array or reconstruct the nested
        // container from known keys. Only the selected integer reserve changes.
        int[] old = Objects.requireNonNull(nested.get(PersistentDankInstanceType.DANK_AMOUNTS,
            PersistentDataType.INTEGER_ARRAY)).clone();
        if (old.length != 9 || old[slot] != selected.reserve()) throw refusal("Reserve changed");
        int[] wanted = old.clone();
        wanted[slot] -= moved;
        nested.set(PersistentDankInstanceType.DANK_AMOUNTS, PersistentDataType.INTEGER_ARRAY, wanted);
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, nested);
        if (!replacement.setItemMeta(meta)) throw refusal("Count update refused");
        byte[] after = replacement.serializeAsBytes();
        ItemStack inverse = ItemStack.deserializeBytes(after);
        requireExact(after, inverse.serializeAsBytes());
        if (SlimefunItem.getByItem(inverse) != registered) throw refusal("Pack registration changed");
        ItemMeta inverseMeta = inverse.getItemMeta();
        PersistentDataContainer inverseNested = nested(inverseMeta);
        if (!Arrays.equals(wanted, inverseNested.get(PersistentDankInstanceType.DANK_AMOUNTS,
                PersistentDataType.INTEGER_ARRAY))) throw refusal("Reserve readback differs");
        inverseNested.set(PersistentDankInstanceType.DANK_AMOUNTS, PersistentDataType.INTEGER_ARRAY, old);
        inverseMeta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, inverseNested);
        if (!inverse.setItemMeta(inverseMeta)) throw refusal("Count inverse refused");
        requireExact(before, inverse.serializeAsBytes());
        requireExact(before, pack.serializeAsBytes());
        return replacement;
    }

    private static int countAndVerify(ItemStack template, ItemStack actual) {
        if (actual == null) return 0;
        if (actual.isEmpty() || actual.getAmount() < 1) throw refusal("Invalid output stack");
        ItemStack expected = template.clone();
        expected.setAmount(actual.getAmount());
        requireExact(expected.serializeAsBytes(), actual.serializeAsBytes());
        return actual.getAmount();
    }

    private static PersistentDataContainer nested(ItemMeta meta) {
        return Objects.requireNonNull(meta.getPersistentDataContainer().get(Keys.DANK_INSTANCE,
            PersistentDataType.TAG_CONTAINER));
    }

    private static void requireExact(byte[] expected, byte[] actual) {
        if (!NativeComponentOrderProof.sameMachineImage(expected, actual)) {
            throw refusal("Native machine item image proof failed");
        }
    }

    private static IllegalArgumentException refusal(String reason) {
        return new IllegalArgumentException(reason);
    }
}
