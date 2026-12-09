package io.github.sefiraat.danktech2.managers;

import io.github.sefiraat.danktech2.DankTech2;
import io.github.sefiraat.danktech2.core.DankPackInstance;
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

    private final FileConfiguration dankPacks;

    public ConfigManager() {
        instance = null;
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
