package io.github.sefiraat.danktech2.diagnostics;

import com.jeff_media.morepersistentdatatypes.DataType;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentTrashInstanceType;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Builds a detached after-image of a real Dank/Trash pack. The owner must provide
 * an exact core-approved plan and later coordinate physical and registry publication.
 * No live inventory, GUI, registry, or file is mutated by this class.
 */
public final class PortablePackNumericPreparation {
    private PortablePackNumericPreparation() {}

    public record Prepared(byte[] before, byte[] after, long id, long reserve, int changedSlots) {
        public Prepared {
            before = PackNumericPlan.checkedBytes(before);
            after = PackNumericPlan.checkedBytes(after);
        }
        @Override public byte[] before() { return before.clone(); }
        @Override public byte[] after() { return after.clone(); }
    }

    public static Prepared prepare(ItemStack pack, String packId, long expectedId, PackNumericPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (pack == null || !registered(pack, packId)) throw refusal("Wrong registered pack");
        byte[] before = PackNumericPlan.checkedBytes(pack.serializeAsBytes());
        if (!plan.matches(before)) throw refusal("Stale pack before-image");
        ItemStack copy = ItemStack.deserializeBytes(before);
        requireBytes(before, copy.serializeAsBytes());
        var snapshot = PortablePackDoctorSnapshot.capture(copy, packId, expectedId)
            .orElseThrow(() -> refusal("Unqualified private pack record"));
        boolean dank = snapshot.kind() == PortablePackDoctorSnapshot.Kind.DANK;
        NamespacedKey instanceKey = dank ? Keys.DANK_INSTANCE : Keys.TRASH_INSTANCE;
        NamespacedKey itemsKey = dank ? PersistentDankInstanceType.DANK_ITEMS : PersistentTrashInstanceType.TRASH_ITEMS;
        ItemMeta meta = copy.getItemMeta();
        PersistentDataContainer original = nested(meta, instanceKey);
        byte[] originalArray = PackNumericPlan.checkedBytes(original.get(itemsKey, PersistentDataType.BYTE_ARRAY));
        ItemStack[] previous = Objects.requireNonNull(original.get(itemsKey, DataType.ITEM_STACK_ARRAY));
        ItemStack[] wanted = previous.clone();
        boolean[] planned = new boolean[previous.length];
        int changed = 0;
        for (PackNumericPlan.Edit edit : plan.edits()) {
            if (edit.index() >= wanted.length || previous[edit.index()] == null
                    || previous[edit.index()].isEmpty()) throw refusal("Missing planned template");
            ItemStack replacement = change(previous[edit.index()], edit);
            wanted[edit.index()] = replacement;
            planned[edit.index()] = true;
            if (!Arrays.equals(replacement.serializeAsBytes(), edit.source())) changed++;
        }
        if (changed == 0) {
            requireBytes(before, pack.serializeAsBytes());
            return new Prepared(before, before, expectedId, snapshot.totalReserve(), 0);
        }

        byte[][] wantedBytes = new byte[wanted.length][];
        for (int i = 0; i < wanted.length; i++) {
            if (wanted[i] != null) wantedBytes[i] = PackNumericPlan.checkedBytes(wanted[i].serializeAsBytes());
        }
        // Copy the actual raw nested PDC, preserving unknown fields and all typed ledger keys.
        PersistentDataContainer updated = original.getAdapterContext().newPersistentDataContainer();
        original.copyTo(updated, true);
        updated.set(itemsKey, DataType.ITEM_STACK_ARRAY, wanted);
        meta.getPersistentDataContainer().set(instanceKey, PersistentDataType.TAG_CONTAINER, updated);
        if (!copy.setItemMeta(meta)) throw refusal("Pack rejected private array");
        byte[] after = PackNumericPlan.checkedBytes(copy.serializeAsBytes());
        ItemStack readback = ItemStack.deserializeBytes(after);
        requireBytes(after, readback.serializeAsBytes());
        if (!registered(readback, packId)) throw refusal("Pack identity changed");
        var verified = PortablePackDoctorSnapshot.capture(readback, packId, expectedId)
            .orElseThrow(() -> refusal("Unreadable prepared pack"));
        if (verified.kind() != snapshot.kind() || verified.tier() != snapshot.tier()
                || verified.totalReserve() != snapshot.totalReserve()
                || verified.slots().size() != snapshot.slots().size()) throw refusal("Pack ledger changed");
        for (int i = 0; i < snapshot.slots().size(); i++) {
            var a = snapshot.slots().get(i);
            var b = verified.slots().get(i);
            if (a.index() != b.index() || a.reserve() != b.reserve()) throw refusal("Pack reserve changed");
        }
        ItemMeta inverseMeta = readback.getItemMeta();
        PersistentDataContainer inverse = nested(inverseMeta, instanceKey);
        ItemStack[] actual = inverse.get(itemsKey, DataType.ITEM_STACK_ARRAY);
        if (actual == null || actual.length != wanted.length) throw refusal("Pack slot shape changed");
        for (int i = 0; i < wanted.length; i++) {
            if (wantedBytes[i] == null || actual[i] == null || wanted[i] == null) {
                if (wantedBytes[i] != null || actual[i] != null || wanted[i] != null) {
                    throw refusal("Pack null slot changed");
                }
                continue;
            }
            // Encoding must not mutate the intended item itself.
            requireBytes(wantedBytes[i], wanted[i].serializeAsBytes());
            byte[] actualBytes = actual[i].serializeAsBytes();
            if (Arrays.equals(wantedBytes[i], actualBytes)) continue;
            // Real Paper 26.3 evidence shows the historical object-array codec
            // can reorder the root components compound of an UNSELECTED item.
            // Selected edits still require exact native bytes; for unchanged
            // slots prove every typed component entry and root byte unchanged,
            // as well as native Bukkit/PDC equality. Never use this as a matcher.
            if (planned[i] || !wanted[i].equals(actual[i])
                    || !Objects.equals(wanted[i].getItemMeta(), actual[i].getItemMeta())
                    || !wanted[i].getItemMeta().getPersistentDataContainer().equals(
                        actual[i].getItemMeta().getPersistentDataContainer())
                    || !NativeComponentOrderProof.onlyComponentOrderDiffers(wantedBytes[i], actualBytes)) {
                throw refusal("Exact native byte proof failed at pack slot " + i);
            }
        }

        // Restore the exact original primitive byte array, not a re-encoded historical array.
        // Native comparison of the whole outer pack detects every unrelated change.
        inverse.set(itemsKey, PersistentDataType.BYTE_ARRAY, originalArray);
        inverseMeta.getPersistentDataContainer().set(instanceKey, PersistentDataType.TAG_CONTAINER, inverse);
        if (!readback.setItemMeta(inverseMeta)) throw refusal("Pack inverse rejected");
        requireBytes(before, readback.serializeAsBytes());
        requireBytes(before, pack.serializeAsBytes());
        return new Prepared(before, after, expectedId, snapshot.totalReserve(), changed);
    }

    private static ItemStack change(ItemStack source, PackNumericPlan.Edit edit) {
        byte[] before = edit.source();
        requireBytes(before, source.serializeAsBytes());
        ItemStack copy = ItemStack.deserializeBytes(before);
        requireBytes(before, copy.serializeAsBytes());
        if (copy.getAmount() != 1 || !registered(copy, edit.registeredId())) throw refusal("Wrong child identity");
        ItemMeta meta = copy.getItemMeta();
        CustomModelDataComponent original = meta.getCustomModelDataComponent();
        List<Float> old = List.copyOf(original.getFloats());
        Float first = old.isEmpty() ? null : old.getFirst();
        if (!Objects.equals(first, edit.expectedFirst())) throw refusal("Stale child model");
        if (Objects.equals(first, (float) edit.model())) return copy;
        boolean hadComponent = meta.hasCustomModelDataComponent();
        List<Float> next = new ArrayList<>(old);
        if (next.isEmpty()) next.add((float) edit.model());
        else next.set(0, (float) edit.model());
        CustomModelDataComponent changed = meta.getCustomModelDataComponent();
        changed.setFloats(next);
        meta.setCustomModelDataComponent(changed);
        if (!copy.setItemMeta(meta)) throw refusal("Child rejected model");
        byte[] after = PackNumericPlan.checkedBytes(copy.serializeAsBytes());
        ItemStack readback = ItemStack.deserializeBytes(after);
        requireBytes(after, readback.serializeAsBytes());
        if (!registered(readback, edit.registeredId()) || readback.getAmount() != 1) throw refusal("Child identity changed");
        ItemMeta restoredMeta = readback.getItemMeta();
        CustomModelDataComponent restored = restoredMeta.getCustomModelDataComponent();
        if (!next.equals(restored.getFloats()) || !original.getFlags().equals(restored.getFlags())
                || !original.getColors().equals(restored.getColors())
                || !original.getStrings().equals(restored.getStrings())) throw refusal("Other model lanes changed");
        restored.setFloats(old);
        restoredMeta.setCustomModelDataComponent(hadComponent ? restored : null);
        if (!readback.setItemMeta(restoredMeta)) throw refusal("Child inverse rejected");
        requireBytes(before, readback.serializeAsBytes());
        return copy;
    }

    private static PersistentDataContainer nested(ItemMeta meta, NamespacedKey key) {
        return Objects.requireNonNull(meta.getPersistentDataContainer().get(key, PersistentDataType.TAG_CONTAINER));
    }

    private static boolean registered(ItemStack item, String id) {
        if (id == null || id.isBlank() || item.isEmpty() || !item.hasItemMeta()) return false;
        SlimefunItem resolved = SlimefunItem.getById(id);
        return resolved != null && id.equals(resolved.getId()) && SlimefunItem.getByItem(item) == resolved;
    }

    private static void requireBytes(byte[] expected, byte[] actual) {
        if (!Arrays.equals(expected, actual)) throw refusal("Exact native byte proof failed");
    }

    private static IllegalStateException refusal(String reason) { return new IllegalStateException(reason); }
}
