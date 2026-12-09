package io.github.sefiraat.danktech2.managers;

import io.github.sefiraat.danktech2.DankTech2;
import io.github.sefiraat.danktech2.core.DankPackInstance;
import io.github.sefiraat.danktech2.slimefun.packs.DankPack;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.DataTypeMethods;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;

/**
 * Physical player-side adapter for the existing paired transaction.
 * Ordinary Paper only. No live caller and no acquired lease: the caller MUST
 * independently exclude all writers and physical copies (including other
 * players, machines, open pack handles and third-party stores), and retain
 * custody through durable recovery. This class never saves player data.
 */
final class PlayerPackMigrationOwner implements PackMigrationTransaction.Owner {
    private final Player player;
    private final ConfigManager registry;
    private final PackMigrationJournal.Binding binding;
    private final RegistryAtomicReplacement.CustodyCheck custody;
    private final PackMigrationReceipt receipt;
    private final byte[] document;
    private PlayerInventoryImage expectedInventory;

    PlayerPackMigrationOwner(Player player, ConfigManager registry, PackMigrationJournal.Binding binding,
            byte[] approvedDocument, RegistryAtomicReplacement.CustodyCheck custody) throws IOException {
        if (player == null || registry == null || binding == null || custody == null
                || approvedDocument == null || approvedDocument.length == 0
                || approvedDocument.length > 35 * 1024 * 1024) {
            throw new IOException("Missing player pack custody evidence");
        }
        this.player = player;
        this.registry = registry;
        this.binding = binding;
        this.custody = custody;
        this.document = approvedDocument.clone();
        try {
            if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(document), binding.receiptDigest())) {
                throw new IOException("Player pack receipt digest mismatch");
            }
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        this.receipt = PackMigrationReceipt.decode(document);
        if (!receipt.matches(binding.operation(), binding.player(), binding.slot(),
                binding.packId(), binding.mappingDigest())) {
            throw new IOException("Player pack receipt identity mismatch");
        }
        custody.requireHeld();
        requireContext();
        expectedInventory = capture();
        if (!Arrays.equals(expectedInventory.selected(binding.slot()), receipt.packBefore())) {
            throw new IOException("Player pack is not the approved original");
        }
        requireSamePack(nativePack(receipt.packBefore()), nativePack(receipt.packAfter()));
        requireHeld(binding);
    }

    @Override
    public void requireHeld(PackMigrationJournal.Binding requested) throws IOException {
        if (requested != binding) throw new IOException("Wrong player pack owner binding");
        custody.requireHeld();
        requireContext();
        expectedInventory.requireExact(capture());
        custody.requireHeld();
        requireContext();
    }

    @Override
    public byte[] physical() throws IOException {
        requireHeld(binding);
        return expectedInventory.selected(binding.slot());
    }

    @Override
    public byte[] memoryRegistry() throws IOException {
        requireHeld(binding);
        return registry.migrationMemoryImage();
    }

    @Override
    public void replaceMemoryRegistry(byte[] expected, byte[] replacement) throws IOException {
        requireHeld(binding);
        registry.replaceMigrationMemory(binding, expected, replacement, () -> requireHeld(binding));
    }

    @Override
    public void replacePhysical(byte[] expected, byte[] replacement) throws IOException {
        if (!Arrays.equals(expected, receipt.packBefore()) || !Arrays.equals(replacement, receipt.packAfter())) {
            throw new IOException("Physical update differs from approved receipt");
        }
        requireHeld(binding);
        PlayerInventoryImage next = expectedInventory.replacement(binding.slot(), expected, replacement);
        ItemStack after = nativePack(receipt.packAfter());
        requireSamePack(nativePack(receipt.packBefore()), after);
        var directory = DankTech2.getInstance().getDataFolder().toPath();
        if (!Arrays.equals(document, PackMigrationJournal.read(PackMigrationRecoveryGate.journal(directory), binding))
                || !Arrays.equals(receipt.registryAfter(), registry.migrationMemoryImage())
                || !Arrays.equals(receipt.registryAfter(), RegistryBeforeImage.capture(directory.resolve("dank_packs.yml")).bytes())) {
            throw new IOException("Missing exact published registry or journal");
        }
        requireHeld(binding);
        // Do not mutate the existing ItemStack reference or any other slot.
        // Any failure after this write retains the journal; never compensate blindly.
        player.getInventory().setItem(binding.slot(), after);
        requireContext();
        next.requireExact(capture());
        expectedInventory = next;
        requireHeld(binding);
    }

    private void requireContext() throws IOException {
        if (!Bukkit.isPrimaryThread() || !player.isOnline() || player.isDead()
                || !player.getUniqueId().equals(binding.player()) || Bukkit.getPlayer(binding.player()) != player
                || ConfigManager.getInstance() != registry || DankTech2.getConfigManager() != registry
                || !DankTech2.getInstance().isEnabled()
                || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE)
                || player.getOpenInventory().getType() != InventoryType.CRAFTING
                || !empty(player.getItemOnCursor())) {
            throw new IOException("Unqualified connected player or open inventory");
        }
        for (ItemStack item : player.getOpenInventory().getTopInventory().getContents()) {
            if (!empty(item)) throw new IOException("Player crafting inventory is not empty");
        }
    }

    private PlayerInventoryImage capture() throws IOException {
        try {
            var inventory = player.getInventory();
            int held = inventory.getHeldItemSlot();
            ItemStack[] contents = inventory.getContents();
            if (contents.length != PlayerInventoryImage.SLOT_COUNT) {
                throw new IOException("Unsupported player inventory size");
            }
            byte[][] images = new byte[contents.length][];
            int copies = 0;
            for (int i = 0; i < contents.length; i++) {
                ItemStack item = contents[i];
                images[i] = bytes(item);
                if (!Arrays.equals(images[i], bytes(inventory.getItem(i)))) {
                    throw new IOException("Player slot image is not stable");
                }
                if (!empty(item) && item.hasItemMeta()
                        && item.getItemMeta().getPersistentDataContainer().has(Keys.DANK_INSTANCE)) {
                    DankPackInstance value = DataTypeMethods.getCustom(item.getItemMeta(),
                            Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
                    if (value == null) throw new IOException("Unqualified private pack in player inventory");
                    if (value.getId() == binding.packId()) {
                        if (i != binding.slot() || item.getAmount() != 1) {
                            throw new IOException("Duplicate or moved physical pack in player inventory");
                        }
                        copies++;
                    }
                }
            }
            if (copies != 1 || held != inventory.getHeldItemSlot()) {
                throw new IOException("Physical pack or held slot changed");
            }
            requireContext();
            return new PlayerInventoryImage(images, held);
        } catch (RuntimeException failure) {
            throw new IOException("Cannot capture exact player inventory", failure);
        }
    }

    private ItemStack nativePack(byte[] image) throws IOException {
        try {
            ItemStack pack = ItemStack.deserializeBytes(image);
            if (empty(pack) || pack.getAmount() != 1 || !Arrays.equals(image, pack.serializeAsBytes())
                    || !(SlimefunItem.getByItem(pack) instanceof DankPack)) {
                throw new IOException("Unqualified native Dank pack image");
            }
            DankPackInstance value = DataTypeMethods.getCustom(pack.getItemMeta(),
                    Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            if (value == null || value.getId() != binding.packId() || value.getLastUser() == null) {
                throw new IOException("Wrong private pack identity");
            }
            return pack;
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode approved physical pack image", failure);
        }
    }

    private static void requireSamePack(ItemStack before, ItemStack after) throws IOException {
        DankPackInstance oldValue = DataTypeMethods.getCustom(before.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        DankPackInstance newValue = DataTypeMethods.getCustom(after.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        if (SlimefunItem.getByItem(before) != SlimefunItem.getByItem(after)
                || oldValue == null || newValue == null || oldValue.getId() != newValue.getId()
                || oldValue.getTier() != newValue.getTier()
                || !Objects.equals(oldValue.getLastUser(), newValue.getLastUser())) {
            throw new IOException("Physical pack identity, tier or owner changed");
        }
    }

    private static byte[] bytes(ItemStack item) {
        return empty(item) ? null : item.serializeAsBytes();
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.isEmpty();
    }
}
