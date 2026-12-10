package io.github.sefiraat.danktech2.managers;

import io.github.sefiraat.danktech2.DankTech2;
import io.github.sefiraat.danktech2.core.DankPackInstance;
import io.github.sefiraat.danktech2.diagnostics.NativeComponentOrderProof;
import io.github.sefiraat.danktech2.diagnostics.PackNumericPlan;
import io.github.sefiraat.danktech2.diagnostics.PortablePackNumericPreparation;
import io.github.sefiraat.danktech2.slimefun.packs.DankPack;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.DataTypeMethods;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.logging.Level;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ConfigManager {

    @Getter
    private static ConfigManager instance;

    private FileConfiguration dankPacks;
    private Object menuGeneration = new Object();

    public ConfigManager() {
        instance = null;
        try {
            PackMigrationRecoveryGate.requireClear(DankTech2.getInstance().getDataFolder().toPath());
        } catch (IOException failure) {
            throw new IllegalStateException("Pending Dank migration evidence prevents registry startup."
                    + " Reconcile the original evidence before restarting.", failure);
        }
        DankTech2.getInstance().saveDefaultConfig();
        this.dankPacks = getConfig("dank_packs.yml", false);
        instance = this;
    }

    /**
     * @noinspection ResultOfMethodCallIgnored
     */
    private FileConfiguration getConfig(String fileName, boolean updateWithDefaults) {
        final DankTech2 plugin = DankTech2.getInstance();
        final File file = new File(plugin.getDataFolder(), fileName);
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            file.getParentFile().mkdirs();
            plugin.saveResource(fileName, false);
        }
        try {
            final FileConfiguration config = PackRegistryFile.load(file.toPath());
            if (updateWithDefaults) {
                updateConfig(config, file, fileName);
            }
            return config;
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException("Unable to load " + fileName
                + "; DankTech2 is stopping to preserve the existing pack registry."
                + " Restore or repair the original file before restarting.", e);
        }
    }

    private void updateConfig(FileConfiguration config, File file, String fileName) throws IOException {
        final InputStream inputStream = DankTech2.getInstance().getResource(fileName);
        final BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
        final YamlConfiguration defaults = YamlConfiguration.loadConfiguration(reader);
        config.addDefaults(defaults);
        config.options().copyDefaults(true);
        config.save(file);
    }

    public void saveAll() {
        DankTech2.getInstance().getLogger().info("DankTech2 saving data.");
        saveConfig(dankPacks, "dank_packs.yml");
    }

    private void saveConfig(FileConfiguration configuration, String filename) {
        File file = new File(DankTech2.getInstance().getDataFolder(), filename);
        try {
            PackMigrationRecoveryGate.requireClear(file.toPath().getParent());
            PackRegistryFile.save(configuration, file.toPath());
        } catch (IOException | RuntimeException exception) {
            DankTech2.getInstance().getLogger().log(Level.SEVERE,
                "Unable to save " + filename + "; the previous registry was not intentionally truncated.", exception);
        }
    }

    public void saveDankPack(ItemStack itemStack) {
        SlimefunItem slimefunItem = SlimefunItem.getByItem(itemStack);
        if (slimefunItem instanceof DankPack) {
            DankPackInstance instance = DataTypeMethods.getCustom(itemStack.getItemMeta(), Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            // Template clones can retain an unregistered YAML alias or a nested server delegate.
            // A native item copy keeps every component and PDC field with a readable item alias.
            ItemStack registryItem = ItemStack.deserializeBytes(itemStack.serializeAsBytes());
            dankPacks.set(instance.getId() + ".last_user", instance.getLastUser());
            dankPacks.set(instance.getId() + ".item", registryItem);
        }
    }

    /**
     * Read-only admission for a paired physical Dank pack and its existing registry
     * mirror. The registry copy is recovery information, not a second stock ledger.
     * This deliberately requires exact outer native bytes in BOTH copies; an
     * independently changed selection, stale registry or ambiguous owner defers.
     *
     * <p>Called only on the ordinary Paper main thread, with an already detached
     * physical snapshot supplied by a qualified caller. This does not enumerate
     * physical copies, acquire a maintenance lease, persist the registry, or
     * authorize any write. The caller must still prove these boundaries.</p>
     */
    public PortablePackNumericPreparation.Prepared prepareRegisteredNumeric(
            ItemStack physicalSnapshot, String packId, long expectedId, PackNumericPlan plan) {
        if (!Bukkit.isPrimaryThread() || instance != this || physicalSnapshot == null
                || physicalSnapshot.isEmpty() || physicalSnapshot.getAmount() != 1
                || packId == null || plan == null) {
            throw new IllegalStateException("Unqualified Dank registry preparation");
        }
        SlimefunItem registered = SlimefunItem.getById(packId);
        if (!(registered instanceof DankPack) || SlimefunItem.getByItem(physicalSnapshot) != registered) {
            throw new IllegalStateException("Wrong registered Dank pack");
        }
        byte[] before = physicalSnapshot.serializeAsBytes();
        if (!plan.matches(before)) throw new IllegalStateException("Stale physical Dank snapshot");
        String key = Long.toString(expectedId);
        DankPackInstance value = DataTypeMethods.getCustom(physicalSnapshot.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        if (value == null || value.getId() != expectedId || value.getLastUser() == null) {
            throw new IllegalStateException("Wrong private Dank identity");
        }
        if (!matchesRegistryMirror(key, value.getLastUser(), before)) {
            throw new IllegalStateException("Missing or divergent Dank registry mirror");
        }
        var prepared = PortablePackNumericPreparation.prepare(physicalSnapshot, packId, expectedId, plan);
        if (instance != this || !Arrays.equals(before, physicalSnapshot.serializeAsBytes())
                || !matchesRegistryMirror(key, value.getLastUser(), before)) {
            throw new IllegalStateException("Dank registry changed during preparation");
        }
        return prepared;
    }

    private boolean matchesRegistryMirror(String key, String expectedUser, byte[] before) {
        return matchesRegistryMirror(dankPacks, key, expectedUser, before);
    }

    private static boolean matchesRegistryMirror(FileConfiguration registry, String key, String expectedUser, byte[] before) {
        if (!registry.isConfigurationSection(key) || !registry.isString(key + ".last_user")
                || !expectedUser.equals(registry.getString(key + ".last_user"))) {
            return false;
        }
        ItemStack mirror = registry.getItemStack(key + ".item");
        return mirror != null && Arrays.equals(before, mirror.serializeAsBytes());
    }

    /**
     * Detached disk + memory + physical evidence, not a maintenance lease or a
     * publication authorization. A dirty/stale registry or unqualified file
     * defers; this method never forces an ordinary save to manufacture agreement.
     */
    public PersistedNumericPreparation preparePersistedRegisteredNumeric(
            ItemStack physicalSnapshot, String packId, long expectedId, PackNumericPlan plan) {
        if (!Bukkit.isPrimaryThread() || instance != this) {
            throw new IllegalStateException("Unqualified persisted registry preparation");
        }
        var file = DankTech2.getInstance().getDataFolder().toPath().resolve("dank_packs.yml");
        try {
            RegistryBeforeImage disk = RegistryBeforeImage.capture(file);
            FileConfiguration persisted = PackRegistryFile.loadContents(disk.contents());
            var prepared = prepareRegisteredNumeric(physicalSnapshot, packId, expectedId, plan);
            DankPackInstance value = DataTypeMethods.getCustom(physicalSnapshot.getItemMeta(),
                    Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            String key = Long.toString(expectedId);
            byte[] before = prepared.before();
            if (value == null || value.getId() != expectedId || value.getLastUser() == null
                    || !matchesRegistryMirror(persisted, key, value.getLastUser(), before)
                    || !disk.stillMatches(file) || instance != this
                    || !Arrays.equals(before, physicalSnapshot.serializeAsBytes())
                    || !matchesRegistryMirror(key, value.getLastUser(), before)) {
                throw new IllegalStateException("Persisted Dank registry differs from current owner snapshot");
            }
            return new PersistedNumericPreparation(prepared, disk.bytes());
        } catch (IOException | InvalidConfigurationException failure) {
            throw new IllegalStateException("Cannot qualify persisted Dank registry", failure);
        }
    }

    public record PersistedNumericPreparation(
            PortablePackNumericPreparation.Prepared pack, byte[] registryBefore) {
        public PersistedNumericPreparation {
            registryBefore = registryBefore.clone();
        }
        @Override public byte[] registryBefore() { return registryBefore.clone(); }
    }


    /**
     * Prepares the complete replacement registry image without changing either
     * live copy. The whole registry must be clean and canonically round-trip,
     * not merely the target record. Original noncanonical documents, including
     * historical aliases which require rewriting, deliberately defer.
     *
     * <p>This is evidence for a future paired transaction, not authorization
     * to save the registry or replace a physical item independently.</p>
     */
    public PersistedRegistryReplacement preparePersistedRegistryReplacement(
            ItemStack physicalSnapshot, String packId, long expectedId, PackNumericPlan plan) {
        if (!Bukkit.isPrimaryThread() || instance != this) {
            throw new IllegalStateException("Unqualified registry replacement preparation");
        }
        var file = DankTech2.getInstance().getDataFolder().toPath().resolve("dank_packs.yml");
        try {
            RegistryBeforeImage disk = RegistryBeforeImage.capture(file);
            byte[] before = disk.bytes();
            FileConfiguration original = PackRegistryFile.loadContents(disk.contents());
            byte[] canonicalBefore = RegistryReplacementImage.encode(original.saveToString());
            byte[] memoryBefore = RegistryReplacementImage.encode(dankPacks.saveToString());
            RegistryReplacementImage.requireExact(before, canonicalBefore, "original document");
            RegistryReplacementImage.requireExact(before, memoryBefore, "whole memory/disk epoch");
            requireRegistryItems(original, dankPacks, null);

            var pack = prepareRegisteredNumeric(physicalSnapshot, packId, expectedId, plan);
            String key = Long.toString(expectedId);
            DankPackInstance value = DataTypeMethods.getCustom(physicalSnapshot.getItemMeta(),
                    Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            if (value == null || value.getId() != expectedId || value.getLastUser() == null
                    || !matchesRegistryMirror(original, key, value.getLastUser(), pack.before())) {
                throw new IOException("Unqualified original registry record");
            }
            FileConfiguration staged = PackRegistryFile.loadContents(disk.contents());
            if (pack.changedSlots() > 0) {
                ItemStack replacement = ItemStack.deserializeBytes(pack.after());
                if (!Arrays.equals(pack.after(), replacement.serializeAsBytes())) {
                    throw new IOException("Registry replacement native payload changed");
                }
                staged.set(key + ".item", replacement);
            }
            byte[] after = RegistryReplacementImage.encode(staged.saveToString());
            FileConfiguration reread = PackRegistryFile.loadContents(
                    new String(after, java.nio.charset.StandardCharsets.UTF_8));
            if (!matchesRegistryMirror(reread, key, value.getLastUser(), pack.after())) {
                throw new IOException("Prepared registry record did not round trip");
            }
            requireRegistryItems(original, reread, key);
            byte[] rereadAfter = RegistryReplacementImage.encode(reread.saveToString());
            if (pack.changedSlots() > 0) {
                reread.set(key + ".item", ItemStack.deserializeBytes(pack.before()));
            }
            requireRegistryItems(original, reread, null);
            byte[] inverse = RegistryReplacementImage.encode(reread.saveToString());
            RegistryReplacementImage images = RegistryReplacementImage.prove(before, after,
                    canonicalBefore, memoryBefore, rereadAfter, inverse, pack.changedSlots());

            // No save is allowed to manufacture agreement. Recheck the complete
            // memory epoch, all item records, original file identity and physical
            // evidence before returning the detached pair.
            RegistryReplacementImage.requireExact(before,
                    RegistryReplacementImage.encode(dankPacks.saveToString()), "final memory epoch");
            requireRegistryItems(original, dankPacks, null);
            if (!disk.stillMatches(file) || instance != this
                    || !Arrays.equals(pack.before(), physicalSnapshot.serializeAsBytes())) {
                throw new IOException("Registry owner snapshot changed during preparation");
            }
            return new PersistedRegistryReplacement(pack, images.before(), images.after());
        } catch (IOException | InvalidConfigurationException failure) {
            throw new IllegalStateException("Cannot prepare whole Dank registry replacement", failure);
        }
    }

    /**
     * Produces detached receipt bytes from the actual verified paired preparation.
     * The supplied locator and digest identify the intended operation only; this
     * does not prove custody, authorize publication, or persist any receipt.
     * No-op plans do not create migration receipts.
     */
    PackMigrationReceipt prepareMigrationReceipt(ItemStack physicalSnapshot, String packId,
            long expectedId, PackNumericPlan plan, java.util.UUID operation,
            java.util.UUID player, int slot, byte[] mappingDigest) {
        var replacement = preparePersistedRegistryReplacement(physicalSnapshot, packId, expectedId, plan);
        var pack = replacement.pack();
        return new PackMigrationReceipt(operation, player, slot, pack.id(), mappingDigest,
                pack.reserve(), pack.changedSlots(), pack.before(), pack.after(),
                replacement.registryBefore(), replacement.registryAfter());
    }


    /**
     * Exact in-memory owner image for an independently held paired transaction.
     * No disk save, no selection of authority, and no live caller.
     */
    byte[] migrationMemoryImage() throws IOException {
        requireMigrationManager();
        return RegistryReplacementImage.encode(dankPacks.saveToString());
    }

    /**
     * Publishes only the approved target record into the actual in-memory owner.
     * The physical owner and registry must remain exclusively held throughout.
     * This is not a lease or a recovery entry point. A failure after publication
     * retains the receipt and is not an instruction to replay or compensate.
     */
    void replaceMigrationMemory(PackMigrationJournal.Binding binding, byte[] expected,
            byte[] replacement, RegistryAtomicReplacement.CustodyCheck custody) throws IOException {
        if (binding == null || custody == null || expected == null || replacement == null
                || expected.length == 0 || replacement.length == 0
                || expected.length > RegistryBeforeImage.MAX_BYTES
                || replacement.length > RegistryBeforeImage.MAX_BYTES) {
            throw new IOException("Unqualified migration memory replacement");
        }
        byte[] before = expected.clone(), after = replacement.clone();
        custody.requireHeld();
        requireMigrationManager();
        var directory = DankTech2.getInstance().getDataFolder().toPath();
        var journal = PackMigrationRecoveryGate.journal(directory);
        var target = directory.resolve("dank_packs.yml");
        byte[] document = PackMigrationJournal.read(journal, binding);
        var receipt = PackMigrationReceipt.decode(document);
        RegistryReplacementImage.requireExact(receipt.registryBefore(), before, "approved memory before");
        RegistryReplacementImage.requireExact(receipt.registryAfter(), after, "approved memory after");
        RegistryReplacementImage.requireExact(before, migrationMemoryImage(), "current memory");
        RegistryReplacementImage.requireExact(after, RegistryBeforeImage.capture(target).bytes(), "published disk");

        FileConfiguration current = dankPacks;
        String key = Long.toString(binding.packId());
        String user = current.getString(key + ".last_user");
        try {
            FileConfiguration staged = PackRegistryFile.loadContents(
                    java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(after)).toString());
            if (user == null || !matchesRegistryMirror(current, key, user, receipt.packBefore())
                    || !matchesRegistryMirror(staged, key, user, receipt.packAfter())) {
                throw new IOException("Migration registry target identity or owner differs");
            }
            ItemStack originalItem = current.getItemStack(key + ".item");
            ItemStack newItem = staged.getItemStack(key + ".item");
            SlimefunItem registered = SlimefunItem.getByItem(originalItem);
            if (!(registered instanceof DankPack) || SlimefunItem.getByItem(newItem) != registered) {
                throw new IOException("Migration registry target is not the same registered Dank pack");
            }
            requireRegistryItems(current, staged, key);
            RegistryReplacementImage.requireExact(after,
                    RegistryReplacementImage.encode(staged.saveToString()), "staged memory round trip");
            FileConfiguration inverse = PackRegistryFile.loadContents(
                    java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(after)).toString());
            inverse.set(key + ".item", ItemStack.deserializeBytes(receipt.packBefore()));
            requireRegistryItems(current, inverse, null);
            RegistryReplacementImage.requireExact(before,
                    RegistryReplacementImage.encode(inverse.saveToString()), "staged memory inverse");

            custody.requireHeld();
            requireMigrationManager();
            if (dankPacks != current) throw new IOException("Migration memory owner replaced");
            RegistryReplacementImage.requireExact(before, migrationMemoryImage(), "final memory before");
            RegistryReplacementImage.requireExact(after, RegistryBeforeImage.capture(target).bytes(), "final disk after");
            if (!Arrays.equals(document, PackMigrationJournal.read(journal, binding))) {
                throw new IOException("Migration receipt changed before memory publication");
            }
            // Retire all captured GUI handles before exposing the replacement registry.
            // Even a failed readback must not allow a pre-migration menu to write old data.
            menuGeneration = new Object();
            dankPacks = staged;
            RegistryReplacementImage.requireExact(after, migrationMemoryImage(), "memory publication readback");
            custody.requireHeld();
        } catch (InvalidConfigurationException failure) {
            throw new IOException("Unable to decode approved registry memory replacement", failure);
        }
    }

    /**
     * Read-only semantic DKT1 preparation. Output and remainder are proposed
     * after-images for separately qualified empty-slot admission, not observed
     * insertion. The caller must bind actual menu, block, offer, readback and
     * exclusive custody independently. No live writes or forced saves here.
     */
    DankMachineTransferReceipt prepareMachineTransferReceipt(ItemStack[] menu,
            java.util.UUID operation, java.util.UUID world, int x, int y, int z,
            long packId, int slot, ItemStack proposedOutput, ItemStack proposedRemainder)
            throws IOException {
        requireMigrationManager();
        var directory = DankTech2.getInstance().getDataFolder().toPath();
        PackMigrationRecoveryGate.requireClear(directory);
        byte[][] menuBefore = machineMenuImage(menu);
        if (menuBefore[DankMachineTransferReceipt.INPUT] == null
                || menuBefore[DankMachineTransferReceipt.OUTPUT] != null
                || proposedOutput == null || proposedOutput.isEmpty()) {
            throw new IOException("Machine transfer requires a pack and a nonempty offer to an empty output");
        }
        byte[] output = proposedOutput.serializeAsBytes();
        byte[] remainder = proposedRemainder == null ? null : proposedRemainder.serializeAsBytes();
        if (output.length > 1024 * 1024 || (remainder != null && remainder.length > 1024 * 1024)) {
            throw new IOException("Oversized machine offer");
        }
        ItemStack physical = ItemStack.deserializeBytes(menuBefore[DankMachineTransferReceipt.INPUT]);
        ItemStack outputCopy = ItemStack.deserializeBytes(output);
        ItemStack remainderCopy = remainder == null ? null : ItemStack.deserializeBytes(remainder);
        if (!NativeComponentOrderProof.sameMachineImage(output, outputCopy.serializeAsBytes())
                || (remainder != null && !NativeComponentOrderProof.sameMachineImage(remainder, remainderCopy.serializeAsBytes()))) {
            throw new IOException("Machine offer did not round trip");
        }
        if (!(SlimefunItem.getByItem(physical) instanceof DankPack)) {
            throw new IOException("Machine input is not a registered Dank pack");
        }
        DankPackInstance value = DataTypeMethods.getCustom(physical.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        if (value == null || value.getId() != packId || value.getLastUser() == null) {
            throw new IOException("Machine pack identity mismatch");
        }
        var identity = new DankMachineTransferReceipt.Identity(operation, world, x, y, z,
                packId, slot, outputCopy.getAmount());
        byte[] inputBefore = menuBefore[DankMachineTransferReceipt.INPUT];
        ItemStack replacement = io.github.sefiraat.danktech2.diagnostics.DankUnloadPreparation.prepare(
                physical, slot, outputCopy, remainderCopy);
        byte[] inputAfter = replacement.serializeAsBytes();
        if (!NativeComponentOrderProof.sameMachineImage(inputBefore, physical.serializeAsBytes())
                || !NativeComponentOrderProof.sameMachineImage(inputAfter, ItemStack.deserializeBytes(inputAfter).serializeAsBytes())) {
            throw new IOException("Machine input did not round trip");
        }

        var file = directory.resolve("dank_packs.yml");
        String key = Long.toString(packId);
        RegistryBeforeImage disk = RegistryBeforeImage.capture(file);
        byte[] before = disk.bytes();
        try {
            FileConfiguration original = PackRegistryFile.loadContents(disk.contents());
            byte[] canonical = RegistryReplacementImage.encode(original.saveToString());
            byte[] memory = migrationMemoryImage();
            RegistryReplacementImage.requireExact(before, canonical, "machine registry canonical before");
            RegistryReplacementImage.requireExact(before, memory, "machine registry memory before");
            requireRegistryItems(original, dankPacks, null);
            if (!matchesRegistryMirror(original, key, value.getLastUser(), inputBefore)
                    || !matchesRegistryMirror(key, value.getLastUser(), inputBefore)) {
                throw new IOException("Missing or divergent machine pack mirror");
            }
            FileConfiguration staged = PackRegistryFile.loadContents(disk.contents());
            staged.set(key + ".item", ItemStack.deserializeBytes(inputAfter));
            byte[] after = RegistryReplacementImage.encode(staged.saveToString());
            FileConfiguration reread = PackRegistryFile.loadContents(
                    new String(after, java.nio.charset.StandardCharsets.UTF_8));
            if (!matchesRegistryMirror(reread, key, value.getLastUser(), inputAfter)) {
                throw new IOException("Machine mirror did not round trip");
            }
            requireRegistryItems(original, reread, key);
            byte[] roundtrip = RegistryReplacementImage.encode(reread.saveToString());
            reread.set(key + ".item", ItemStack.deserializeBytes(inputBefore));
            requireRegistryItems(original, reread, null);
            byte[] inverse = RegistryReplacementImage.encode(reread.saveToString());
            RegistryReplacementImage images = RegistryReplacementImage.prove(before, after,
                    canonical, memory, roundtrip, inverse, 1);

            requireMigrationManager();
            PackMigrationRecoveryGate.requireClear(directory);
            RegistryReplacementImage.requireExact(before, migrationMemoryImage(), "machine registry final memory");
            requireRegistryItems(original, dankPacks, null);
            if (!disk.stillMatches(file) || !sameMachineMenu(menuBefore, machineMenuImage(menu))
                    || !NativeComponentOrderProof.sameMachineImage(output, proposedOutput.serializeAsBytes())
                    || (remainder != null && !NativeComponentOrderProof.sameMachineImage(remainder, proposedRemainder.serializeAsBytes()))) {
                throw new IOException("Machine evidence changed during preparation");
            }
            return new DankMachineTransferReceipt(identity, menuBefore, inputAfter, output,
                    images.before(), images.after());
        } catch (InvalidConfigurationException failure) {
            throw new IOException("Cannot prepare machine registry evidence", failure);
        }
    }

    private static byte[][] machineMenuImage(ItemStack[] menu) throws IOException {
        if (menu == null || menu.length != DankMachineTransferReceipt.SIZE) {
            throw new IOException("Unexpected machine menu layout");
        }
        byte[][] image = new byte[menu.length][];
        long total = 0;
        for (int i = 0; i < menu.length; i++) {
            ItemStack item = menu[i];
            if (item == null) continue;
            if (item.isEmpty()) throw new IOException("Noncanonical empty machine slot");
            byte[] bytes = item.serializeAsBytes();
            total += bytes.length;
            if (bytes.length == 0 || bytes.length > 1024 * 1024 || total > 16L * 1024 * 1024) {
                throw new IOException("Unqualified machine item image size at slot " + i
                        + " (item=" + bytes.length + ", cumulative=" + total + ")");
            }
            byte[] readback = ItemStack.deserializeBytes(bytes).serializeAsBytes();
            if (!NativeComponentOrderProof.sameMachineImage(bytes, readback)) {
                throw new IOException("Unqualified machine item image round trip at slot " + i
                        + " (before=" + bytes.length + ", readback=" + readback.length + ")");
            }
            image[i] = bytes;
        }
        return image;
    }

    private static boolean sameMachineMenu(byte[][] expected, byte[][] actual) {
        if (expected.length != DankMachineTransferReceipt.SIZE || actual.length != expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (!NativeComponentOrderProof.sameMachineImage(expected[i], actual[i])) return false;
        }
        return true;
    }

    private void requireMigrationManager() throws IOException {
        if (!Bukkit.isPrimaryThread() || instance != this || DankTech2.getConfigManager() != this
                || !DankTech2.getInstance().isEnabled()) {
            throw new IOException("Unqualified active Dank registry owner");
        }
    }

    private static void requireRegistryItems(FileConfiguration expected, FileConfiguration actual,
            String changedKey) throws IOException {
        if (!expected.getKeys(false).equals(actual.getKeys(false))) {
            throw new IOException("Dank registry record keys changed");
        }
        for (String key : expected.getKeys(false)) {
            if (key.equals(changedKey)) continue;
            ItemStack left = expected.getItemStack(key + ".item");
            ItemStack right = actual.getItemStack(key + ".item");
            if (left == null || right == null) {
                if (left != right) throw new IOException("Dank registry item presence changed: " + key);
            } else if (!Arrays.equals(left.serializeAsBytes(), right.serializeAsBytes())) {
                throw new IOException("Dank registry native item changed: " + key);
            }
        }
    }

    public record PersistedRegistryReplacement(
            PortablePackNumericPreparation.Prepared pack, byte[] registryBefore, byte[] registryAfter) {
        public PersistedRegistryReplacement {
            registryBefore = registryBefore.clone();
            registryAfter = registryAfter.clone();
        }
        @Override public byte[] registryBefore() { return registryBefore.clone(); }
        @Override public byte[] registryAfter() { return registryAfter.clone(); }
    }

    /**
     * A menu's captured registry generation is an invalidation token, not a
     * storage lease. It cannot authorize migration or access to other owners.
     */
    public Object captureMenuGeneration() {
        return menuGeneration;
    }

    public boolean isCurrentMenuGeneration(Object captured) {
        if (captured == null || !Bukkit.isPrimaryThread() || instance != this
                || DankTech2.getConfigManager() != this || !DankTech2.getInstance().isEnabled()
                || captured != menuGeneration) {
            return false;
        }
        try {
            PackMigrationRecoveryGate.requireClear(DankTech2.getInstance().getDataFolder().toPath());
            return captured == menuGeneration;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    /**
     * A registry-origin recovery menu may use only the exact current record.
     * An ordinary same-ID save can retire this snapshot without changing the
     * migration generation. This does not establish physical-pack custody.
     */
    public boolean isCurrentRegistryPack(Object capturedGeneration, ItemStack captured) {
        if (!isCurrentMenuGeneration(capturedGeneration) || captured == null
                || captured.isEmpty() || captured.getAmount() != 1) {
            return false;
        }
        try {
            if (!(SlimefunItem.getByItem(captured) instanceof DankPack)) return false;
            DankPackInstance value = DataTypeMethods.getCustom(captured.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            return value != null && value.getLastUser() != null
                && matchesRegistryMirror(Long.toString(value.getId()), value.getLastUser(),
                    captured.serializeAsBytes());
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    /**
     * Ordinary selection, not a durable Doctor transaction. Require the actual
     * hand and recovery mirror to agree; never choose a divergent stock copy.
     */
    public int advanceSelectedSlot(org.bukkit.entity.Player player, ItemStack expected) {
        if (!Bukkit.isPrimaryThread() || player == null || !player.isOnline()) return -1;
        var inventory = player.getInventory();
        int slot = inventory.getHeldItemSlot();
        if (slot < 0 || slot > 8) return -1;
        try {
            return advanceSelectedSlot(inventory, slot, expected);
        } catch (RuntimeException malformed) {
            DankTech2.getInstance().getLogger().log(Level.WARNING,
                "Dank selected-slot preflight could not qualify the pack.", malformed);
            return -1;
        }
    }

    // Private physical-slot implementation also exercised by the native chest fixture.
    private int advanceSelectedSlot(org.bukkit.inventory.Inventory inventory, int slot, ItemStack expected) {
        Object generation = captureMenuGeneration();
        if (!isCurrentRegistryPack(generation, expected) || slot < 0 || slot >= inventory.getSize()) return -1;
        byte[] before = expected.serializeAsBytes();
        if (!sameNative(inventory.getItem(slot), before)) return -1;
        if (!(SlimefunItem.getByItem(expected) instanceof DankPack pack)) return -1;
        var value = DataTypeMethods.getCustom(expected.getItemMeta(), Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        if (value == null || value.getTier() != pack.getTier() || pack.getSlots() < 1 || pack.getSlots() > 9
                || value.getItems() == null || value.getItems().length != 9
                || value.getAmounts() == null || value.getAmounts().length != 9) return -1;
        String key = Long.toString(value.getId());
        String user = value.getLastUser();

        ItemStack replacement = ItemStack.deserializeBytes(before);
        if (!sameNative(replacement, before)) return -1;
        var meta = replacement.getItemMeta();
        var data = meta.getPersistentDataContainer();
        var type = org.bukkit.persistence.PersistentDataType.INTEGER;
        boolean existed = data.has(Keys.DANK_SELECTED_SLOT);
        if (existed && !data.has(Keys.DANK_SELECTED_SLOT, type)) return -1;
        Integer selected = data.get(Keys.DANK_SELECTED_SLOT, type);
        int current = selected == null ? 0 : selected;
        if (current < 0 || current >= pack.getSlots()) return -1;
        int next = (current + 1) % pack.getSlots();
        if (existed && current == next) return next;
        data.set(Keys.DANK_SELECTED_SLOT, type, next);
        if (!replacement.setItemMeta(meta)) return -1;
        byte[] after = replacement.serializeAsBytes();
        ItemStack inverse = ItemStack.deserializeBytes(after);
        if (!sameNative(inverse, after)) return -1;
        var inverseMeta = inverse.getItemMeta();
        var inverseData = inverseMeta.getPersistentDataContainer();
        if (!Integer.valueOf(next).equals(inverseData.get(Keys.DANK_SELECTED_SLOT, type))) return -1;
        if (existed) inverseData.set(Keys.DANK_SELECTED_SLOT, type, current);
        else inverseData.remove(Keys.DANK_SELECTED_SLOT);
        if (!inverse.setItemMeta(inverseMeta) || !sameNative(inverse, before)) return -1;
        if (!isCurrentMenuGeneration(generation) || !matchesRegistryMirror(key, user, before)
                || !sameNative(inventory.getItem(slot), before)) return -1;

        // Explicit physical write: a slot read need not be a live ItemStack reference.
        // Update only the previously qualified registry item, never its owner.
        try {
            inventory.setItem(slot, replacement);
            if (!sameNative(inventory.getItem(slot), after)
                    || !isCurrentMenuGeneration(generation) || !matchesRegistryMirror(key, user, before)) {
                throw new IllegalStateException("Selected-slot physical readback or registry conflict");
            }
            dankPacks.set(key + ".item", ItemStack.deserializeBytes(after));
            if (!matchesRegistryMirror(key, user, after)
                    || !sameNative(inventory.getItem(slot), after)) {
                throw new IllegalStateException("Selected-slot publication readback failed");
            }
            return next;
        } catch (RuntimeException failure) {
            // Restore only exact images of our own operation, never a third state.
            try {
                ItemStack physical = inventory.getItem(slot);
                boolean mirrorBefore = matchesRegistryMirror(key, user, before);
                boolean mirrorAfter = matchesRegistryMirror(key, user, after);
                if (isCurrentMenuGeneration(generation) && (mirrorBefore || mirrorAfter)
                        && (sameNative(physical, before) || sameNative(physical, after))) {
                    if (sameNative(physical, after)) inventory.setItem(slot, ItemStack.deserializeBytes(before));
                    if (sameNative(inventory.getItem(slot), before) && mirrorAfter) {
                        dankPacks.set(key + ".item", ItemStack.deserializeBytes(before));
                    }
                }
            } catch (RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            DankTech2.getInstance().getLogger().log(Level.SEVERE,
                "Dank selected-slot publication failed; inspect the physical pack and recovery mirror.", failure);
            return -1;
        }
    }

    private static boolean sameNative(ItemStack item, byte[] expected) {
        return item != null && !item.isEmpty() && Arrays.equals(expected, item.serializeAsBytes());
    }

    public void deletePack(long id) {
        dankPacks.set(String.valueOf(id), null);
    }

    public boolean checkDankDeletion(long id) {
        return dankPacks.getConfigurationSection(String.valueOf(id)) == null;
    }

    public List<ItemStack> getAllPacks() {
        List<ItemStack> itemStackList = new ArrayList<>();
        for (String s : dankPacks.getKeys(false)) {
            ItemStack itemStack = dankPacks.getItemStack(s + ".item");
            if (itemStack != null) {
                itemStackList.add(itemStack);
            }
        }
        return itemStackList;
    }

    public static List<String> getBlacklistedWorldsPickup() {
        return DankTech2.getInstance().getConfig().getStringList("world_blacklist_pickup");
    }

    public static List<String> getBlacklistedWorldsOpen() {
        return DankTech2.getInstance().getConfig().getStringList("world_blacklist_open");
    }

    public static List<String> getBlacklistedWorldsBuild() {
        return DankTech2.getInstance().getConfig().getStringList("world_blacklist_build");
    }
}
