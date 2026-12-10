package audit;

import io.github.sefiraat.danktech2.DankTech2;
import io.github.sefiraat.danktech2.core.DankPackInstance;
import io.github.sefiraat.danktech2.core.DankGUI;
import io.github.sefiraat.danktech2.core.AdminGUI;
import io.github.sefiraat.danktech2.core.TrashPackInstance;
import io.github.sefiraat.danktech2.managers.ConfigManager;
import io.github.sefiraat.danktech2.utils.Keys;
import io.github.sefiraat.danktech2.utils.datatypes.DataTypeMethods;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentDankInstanceType;
import io.github.sefiraat.danktech2.utils.datatypes.PersistentTrashInstanceType;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.Plugin;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ChestMenu;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ClickAction;

/** Real Paper server/inventory probe; menu rejection checks use tracked Player-interface proxies. */
public final class PackPreservationProbe extends JavaPlugin {
    private static final long ORIGINAL_ID = 9_007_199_254_740_993L;
    private final List<String> evidence = new ArrayList<>();
    private Method upgrade;
    private Method replace;
    private Method prepare;
    private Method nextAvailableId;

    @Override
    public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            String phase = System.getProperty("probe.phase", Files.exists(Path.of("probe-expected.yml")) ? "second" : "first");
            try {
                if (Boolean.getBoolean("probe.expect-registry-refusal")) {
                    registryRefusal(phase);
                    evidence.add("PASS " + phase);
                    return;
                }
                check(Bukkit.isPrimaryThread(), "probe runs on the real Paper server thread");
                check(Bukkit.getPluginManager().isPluginEnabled("Slimefun"), "published Slimefun enabled");
                check(Bukkit.getPluginManager().isPluginEnabled("DankTech2"), "DankTech2 enabled");
                String expectedVersion = System.getProperty("probe.expected-dank-version", "1.1.03");
                check(expectedVersion.equals(DankTech2.getInstance().getPluginMeta().getVersion()), "exact requested DankTech2 " + expectedVersion + " loaded");
                evidence.add("SERVER " + Bukkit.getVersion());
                evidence.add("JAVA " + System.getProperty("java.version"));
                ClassLoader loader = DankTech2.getInstance().getClass().getClassLoader();
                upgrade = method(loader, "io.github.sefiraat.danktech2.slimefun.machines.TrashPackUpgrade",
                    "copyInstance", ItemMeta.class, ItemMeta.class, int.class);
                replace = method(loader, "io.github.sefiraat.danktech2.core.AdminPackClone", "replace",
                    ItemStack.class, Inventory.class, LongPredicate.class, Consumer.class, LongConsumer.class);
                prepare = method(loader, "io.github.sefiraat.danktech2.core.AdminPackClone", "prepare", ItemStack.class, long.class);
                nextAvailableId = method(loader, "io.github.sefiraat.danktech2.core.AdminPackClone", "nextAvailableId",
                    long.class, long.class, LongPredicate.class);
                if ("first".equals(phase)) first(); else second();
                evidence.add("PASS " + phase);
            } catch (Throwable failure) {
                StringWriter stack = new StringWriter();
                failure.printStackTrace(new PrintWriter(stack));
                evidence.add("FAIL " + phase + "\n" + stack);
                getLogger().severe(stack.toString());
            } finally {
                try {
                    Files.writeString(Path.of("probe-result-" + phase + ".txt"), String.join("\n", evidence) + "\n");
                    evidence.forEach(getLogger()::info);
                } catch (Exception failure) {
                    getLogger().severe("Cannot write probe evidence: " + failure);
                }
                Bukkit.shutdown();
            }
        }, 60L);
    }

    private void registryRefusal(String phase) throws Exception {
        boolean pending = phase.startsWith("pending-migration");
        String reason = pending ? "pending migration" : "unreadable registry";
        check(Bukkit.isPrimaryThread(), "startup-refusal probe runs on real Paper server thread");
        check(Bukkit.getPluginManager().isPluginEnabled("Slimefun"), "published Slimefun remains enabled for refusal test");
        Plugin plugin = Bukkit.getPluginManager().getPlugin("DankTech2");
        check(plugin != null && !plugin.isEnabled(), reason + " leaves DankTech2 disabled");
        // Paper closes a disabled plugin's JAR. Reflecting on methods resolves
        // every signature, including numeric preparation types never loaded on
        // refusal. Inspect only the already-loaded singleton field instead.
        Class<?> configClass = Class.forName("io.github.sefiraat.danktech2.managers.ConfigManager", false,
            plugin.getClass().getClassLoader());
        var singleton = configClass.getDeclaredField("instance");
        check(singleton.trySetAccessible() && singleton.get(null) == null,
            reason + " never initializes ConfigManager singleton");
        check(HandlerList.getRegisteredListeners(plugin).isEmpty(), "disabled addon has no registered event listeners");
        check(Bukkit.getScheduler().getPendingTasks().stream().noneMatch(task -> task.getOwner() == plugin),
            "disabled addon has no pending scheduled tasks");
        check(SlimefunItem.getById("DK2_PACK_9") == null && SlimefunItem.getById("DK2_CRAFTER_1") == null,
            reason + " stops startup before pack or machine registration");
        Path registryInput = Path.of(pending ? "probe-pending-registry-input.yml" : "probe-unreadable-registry-input.yml");
        check(Arrays.equals(Files.readAllBytes(registryInput),
            Files.readAllBytes(Path.of("plugins/DankTech2/dank_packs.yml"))),
            "refused registry remains byte-for-byte unchanged before shutdown");
        if (pending) {
            check(Arrays.equals(Files.readAllBytes(Path.of("probe-pending-receipt-input.bin")),
                Files.readAllBytes(Path.of("plugins/DankTech2/doctor-pack-migration-pending/interrupted.receipt"))),
                "pending receipt remains byte-for-byte unchanged before shutdown");
        }
    }

    private void first() throws Throwable {
        ItemStack upgradedTrash = trashUpgrade();
        ItemStack original = pack();
        unloadPreparationGuards(original);
        ItemStack untouchedOriginal = original.clone();
        ItemStack maximumIdPack = (ItemStack) invoke(prepare, original, Long.MAX_VALUE);
        check(id(maximumIdPack) == Long.MAX_VALUE, "admin preparation retains full 64-bit replacement ID");
        check(original.equals(invoke(prepare, maximumIdPack, ORIGINAL_ID)), "admin preparation changes only the ID");
        check(original.equals(untouchedOriginal), "admin preparation never mutates source item");
        long next = (long) invoke(nextAvailableId, ORIGINAL_ID, ORIGINAL_ID,
            (LongPredicate) candidate -> candidate > ORIGINAL_ID + 2);
        check(next == ORIGINAL_ID + 3, "admin clone skips original and occupied long IDs");
        refusedDeliveries(original);
        refusedSaves(original);
        malformedClone();

        ConfigManager registry = ConfigManager.getInstance();
        registry.saveDankPack(original);
        check(!registry.checkDankDeletion(ORIGINAL_ID), "real ConfigManager registers original high-ID Dank Pack");
        DankGUI retainedDankMenu = new DankGUI(DataTypeMethods.getCustom(original.getItemMeta(),
            Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE), original);
        AdminGUI retainedAdminMenu = new AdminGUI();
        Chest chest = freshChest();
        Inventory inventory = chest.getBlockInventory();
        evidence.add("INVENTORY " + inventory.getClass().getName());
        fill(inventory);
        inventory.setItem(19, null);
        List<String> order = new ArrayList<>();
        boolean accepted = (boolean) invoke(replace, original, inventory,
            (LongPredicate) registry::checkDankDeletion,
            (Consumer<ItemStack>) replacement -> {
                check(replacement.equals(inventory.getItem(19)), "replacement delivered before real registry save");
                check(!registry.checkDankDeletion(ORIGINAL_ID), "original remains registered during new save");
                registry.saveDankPack(replacement);
                check(!registry.checkDankDeletion(id(replacement)), "real ConfigManager accepted replacement");
                order.add("save");
            },
            (LongConsumer) oldId -> {
                check(oldId == ORIGINAL_ID, "successful clone deletes only original ID");
                check(!registry.checkDankDeletion(id(inventory.getItem(19))), "replacement remains registered before old deletion");
                registry.deletePack(oldId);
                order.add("delete");
            });
        check(accepted, "real chest and ConfigManager accept clone");
        check(order.equals(List.of("save", "delete")), "successful order is delivery then registry save then original deletion");
        ItemStack replacement = inventory.getItem(19).clone();
        check(original.equals(invoke(prepare, replacement, ORIGINAL_ID)), "real delivered clone preserves complete rich item payload");
        check(registry.checkDankDeletion(ORIGINAL_ID), "old identity invalidated after successful clone");
        ItemStack[] contentsBeforeStale = snapshot(inventory);
        boolean staleAccepted = (boolean) invoke(replace, original, inventory,
            (LongPredicate) registry::checkDankDeletion,
            (Consumer<ItemStack>) ignored -> { throw new AssertionError("Stale original was saved"); },
            (LongConsumer) ignored -> { throw new AssertionError("Stale original was deleted again"); });
        check(!staleAccepted && Arrays.equals(contentsBeforeStale, inventory.getStorageContents()),
            "stale admin menu refused without inventory change");

        if (Boolean.getBoolean("probe.gui-guards")) {
            staleGuiGuards(original, replacement, retainedDankMenu, retainedAdminMenu);
        }

        registry.saveDankPack(maximumIdPack);
        check(!registry.checkDankDeletion(Long.MAX_VALUE), "actual registry retains Long.MAX_VALUE identity");
        machineReceiptPreparation(registry, maximumIdPack);
        inventory.clear();
        inventory.setItem(0, replacement);
        inventory.setItem(1, upgradedTrash);
        inventory.setItem(2, maximumIdPack);
        YamlConfiguration expected = new YamlConfiguration();
        expected.set("replacement", nativeExpectation(replacement));
        expected.set("trash", nativeExpectation(upgradedTrash));
        expected.set("maximum-id-pack", nativeExpectation(maximumIdPack));
        expected.set("original", nativeExpectation(original));
        if (Boolean.getBoolean("probe.numeric-preparation")) numericPreparation(inventory, expected);
        expected.save(Path.of("probe-expected.yml").toFile());
        Files.write(Path.of("probe-trash-filter-before.bin"), upgradedTrash.getItemMeta().getPersistentDataContainer()
            .get(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER)
            .get(PersistentTrashInstanceType.TRASH_ITEMS, PersistentDataType.BYTE_ARRAY));
        registry.saveAll();
        if (Boolean.getBoolean("probe.pending-migration-restart")) {
            pendingOrdinarySave(registry, maximumIdPack);
        }
        Files.copy(Path.of("plugins/DankTech2/dank_packs.yml"), Path.of("probe-registry-before.yml"));
        chest.getWorld().save();
        check(Files.size(Path.of("plugins/DankTech2/dank_packs.yml")) > 0,
            "actual pack registry written before clean shutdown");
    }

    private static List<String> nativeImages(ItemStack[] contents) {
        return Arrays.stream(contents).map(item -> item == null || item.isEmpty() ? null
            : Base64.getEncoder().encodeToString(item.serializeAsBytes())).toList();
    }

    private void pendingOrdinarySave(ConfigManager registry, ItemStack maximumIdPack) throws Throwable {
        Path data = Path.of("plugins/DankTech2");
        Path disk = data.resolve("dank_packs.yml");
        byte[] original = Files.readAllBytes(disk);
        // Dirty the disposable memory registry BEFORE pending evidence exists.
        long fixtureId = 73L;
        check(registry.checkDankDeletion(fixtureId), "pending-save fixture ID is unused");
        ItemStack dirty = (ItemStack) invoke(prepare, maximumIdPack, fixtureId);
        registry.saveDankPack(dirty);
        check(!registry.checkDankDeletion(fixtureId), "pending-save fixture has a dirty in-memory registry");
        // Construct a real registered crafter menu before the receipt appears.
        var preset = me.mrCookieSlime.Slimefun.api.inventory.BlockMenuPreset.getPreset("DK2_CRAFTER_1");
        check(preset != null, "native registered Dank Crafter menu preset");
        var machine = new me.mrCookieSlime.Slimefun.api.inventory.BlockMenu(
            preset, Bukkit.getWorlds().get(0).getSpawnLocation());
        // A complete valid tier-one recipe would consume all nine inputs if
        // the recovery gate were accidentally removed. Do not execute it.
        ItemStack[] recipe = Objects.requireNonNull(SlimefunItem.getById("DK2_PACK_1")).getRecipe();
        int[] recipeSlots = {10, 11, 12, 19, 20, 21, 28, 29, 30};
        for (int i = 0; i < recipeSlots.length; i++) {
            machine.replaceExistingItem(recipeSlots[i], recipe[i].clone());
        }
        check(machine.getItemInSlot(25) == null, "pending craft fixture has empty output");
        List<String> machineBefore = nativeImages(machine.getContents());
        List<String> memoryBefore = nativeImages(registry.getAllPacks().toArray(ItemStack[]::new));
        check(registry.isCurrentMenuGeneration(registry.captureMenuGeneration()),
            "machine admission is clear before pending evidence");
        Path pending = Files.createDirectory(data.resolve("doctor-pack-migration-pending"));
        byte[] evidenceBytes = new byte[]{68, 75, 82, 49, 0, 7};
        Path receipt = Files.write(pending.resolve("dirty-save.receipt"), evidenceBytes);
        // Invoke the actual registered ticker and menu callback, not just the shared gate.
        // Throw on any world/player access: the gate must run before either operation.
        var unloader = SlimefunItem.getById("DK2_UNLOADER_1");
        check(unloader != null && unloader.getBlockTicker() != null, "native registered Dank Unloader ticker");
        var blocked = (org.bukkit.block.Block) Proxy.newProxyInstance(
            org.bukkit.block.Block.class.getClassLoader(), new Class<?>[]{org.bukkit.block.Block.class},
            (proxy, call, args) -> { throw new AssertionError("Pending unloader accessed block: " + call.getName()); });
        // Select the legacy Config override implemented by DankUnloader, not the universal no-op.
        unloader.getBlockTicker().tick(blocked, unloader,
            (me.mrCookieSlime.CSCoreLibPlugin.Configuration.Config) null);
        check(true, "pending receipt blocks registered unloader before block access");
        Player noPlayer = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
            (proxy, call, args) -> { throw new AssertionError("Pending crafter accessed player: " + call.getName()); });
        boolean allowed = machine.getMenuClickHandler(23).onClick(noPlayer, 23,
            machine.getItemInSlot(23), new ClickAction(false, false));
        check(!allowed && machineBefore.equals(nativeImages(machine.getContents())),
            "pending receipt blocks registered crafter with all physical menu items exact");
        check(memoryBefore.equals(nativeImages(registry.getAllPacks().toArray(ItemStack[]::new)))
            && Arrays.equals(original, Files.readAllBytes(disk))
            && Arrays.equals(evidenceBytes, Files.readAllBytes(receipt)),
            "pending machine actions preserve registry memory, disk and receipt exact");
        registry.saveAll();
        check(Arrays.equals(original, Files.readAllBytes(disk)), "pending evidence blocks dirty ordinary registry save");
        check(Arrays.equals(evidenceBytes, Files.readAllBytes(receipt)), "ordinary save leaves pending evidence exact");
        // Restore known fixture state before archiving only the test evidence.
        registry.deletePack(fixtureId);
        check(registry.checkDankDeletion(fixtureId) && !registry.checkDankDeletion(Long.MAX_VALUE), "dirty-save fixture restores original registry identities");
        Files.move(receipt, Path.of("probe-dirty-save-receipt.bin"));
        Files.delete(pending);
        registry.saveAll();
        check(Arrays.equals(original, Files.readAllBytes(disk)), "reconciled fixture registry returns to exact original bytes");
    }

    private void second() throws Throwable {
        YamlConfiguration expected = new YamlConfiguration();
        expected.load(Path.of("probe-expected.yml").toFile());
        ItemStack replacement = expected.getItemStack("replacement");
        ItemStack trash = expected.getItemStack("trash");
        ItemStack max = expected.getItemStack("maximum-id-pack");
        ItemStack original = expected.getItemStack("original");
        World world = Objects.requireNonNull(Bukkit.getWorld("world"));
        check(world.getBlockAt(1, 100, 1).getState() instanceof Chest, "saved real world chest loaded after restart");
        Inventory inventory = ((Chest) world.getBlockAt(1, 100, 1).getState()).getBlockInventory();
        YamlConfiguration actualItems = new YamlConfiguration();
        actualItems.set("replacement", inventory.getItem(0));
        actualItems.set("trash", inventory.getItem(1));
        actualItems.set("maximum-id-pack", inventory.getItem(2));
        actualItems.save(Path.of("probe-actual.yml").toFile());
        check(Objects.equals(replacement, inventory.getItem(0)), "world chest retains exact clone item after restart");
        check(Objects.equals(trash, inventory.getItem(1)), "world chest retains exact upgraded Trash Pack after restart");
        check(Objects.equals(max, inventory.getItem(2)), "world chest retains exact Long.MAX_VALUE item after restart");
        check(Arrays.equals(Files.readAllBytes(Path.of("probe-trash-filter-before.bin")),
            inventory.getItem(1).getItemMeta().getPersistentDataContainer().get(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER)
                .get(PersistentTrashInstanceType.TRASH_ITEMS, PersistentDataType.BYTE_ARRAY)),
            "historical Trash filter byte array is byte-for-byte unchanged across world save and restart");
        check(SlimefunItem.getByItem(inventory.getItem(0)).getId().equals("DK2_PACK_9")
            && SlimefunItem.getByItem(inventory.getItem(1)).getId().equals("DK2_TRASH_9")
            && SlimefunItem.getByItem(inventory.getItem(2)).getId().equals("DK2_PACK_9"),
            "Slimefun resolves the same registered item IDs after restart");
        ConfigManager registry = ConfigManager.getInstance();
        check(registry.checkDankDeletion(ORIGINAL_ID), "old identity remains deleted in reread registry");
        check(!registry.checkDankDeletion(id(replacement)), "replacement remains registered after restart");
        check(!registry.checkDankDeletion(Long.MAX_VALUE), "Long.MAX_VALUE registry key and LONG payload survive restart");
        List<ItemStack> reread = registry.getAllPacks();
        boolean paired = expected.contains("paired-5");
        check(reread.size() == (paired ? 3 : 2) && reread.contains(replacement) && reread.contains(max),
            "ConfigManager rereads both exact saved rich items with no extra records");
        if (paired) {
            ItemStack physical = inventory.getItem(5);
            byte[] exact = Files.readAllBytes(Path.of("probe-numeric-paired-5.bin"));
            check(physical != null && Objects.equals(expected.getItemStack("paired-5"), physical)
                && Arrays.equals(exact, physical.serializeAsBytes())
                && reread.stream().filter(item -> id(item) == ORIGINAL_ID + 18).count() == 1
                && reread.stream().anyMatch(item -> Arrays.equals(exact, item.serializeAsBytes())),
                "paired transaction physical and registered mirror retain exact native bytes after restart");
        }
        check(original.equals(invoke(prepare, replacement, ORIGINAL_ID)), "restarted clone reverses to exact original when only ID is restored");
        if (Boolean.getBoolean("probe.numeric-preparation")) {
            for (int i : List.of(3, 4)) {
                ItemStack actual = inventory.getItem(i);
                check(Objects.equals(expected.getItemStack("numeric-" + i), actual)
                    && Arrays.equals(Files.readAllBytes(Path.of("probe-numeric-" + i + ".bin")), actual.serializeAsBytes()),
                    "detached numeric pack " + i + " retains exact native bytes after restart");
            }
            check(registry.checkDankDeletion(ORIGINAL_ID + 17), "numeric codec created no persisted registry entry");
        }
        verifyDank(max);
        TrashPackInstance trashData = readTrash(trash.getItemMeta());
        check(trashData.getId() == ORIGINAL_ID && trashData.getTier() == 9,
            "upgraded Trash Pack retains original full long ID and final tier after restart");
        check(trashData.getItems().length == 18 && richItem(Material.DIAMOND_SWORD, "filter_0").equals(trashData.getItems()[0])
            && richItem(Material.EMERALD, "filter_17").equals(trashData.getItems()[17]),
            "historical filter array and rich metadata reread exactly after restart");
    }

    /** Exact native codec preparation only; the fixture writes detached results into a disposable chest. */
    private void numericPreparation(Inventory inventory, YamlConfiguration expected) throws Throwable {
        ItemStack child = Objects.requireNonNull(SlimefunItem.getById("STEEL_INGOT")).getItem().clone();
        ItemMeta cm = child.getItemMeta();
        cm.getPersistentDataContainer().set(key("outside:numeric_control"), PersistentDataType.LONG, Long.MAX_VALUE);
        var component = cm.getCustomModelDataComponent();
        component.setFloats(List.of(0f, 42f));
        component.setFlags(List.of(true, false));
        component.setStrings(List.of("control"));
        cm.setCustomModelDataComponent(component);
        check(child.setItemMeta(cm), "native numeric child metadata accepted");
        child = ItemStack.deserializeBytes(child.serializeAsBytes());
        byte[] childBytes = child.serializeAsBytes();
        long testId = ORIGINAL_ID + 17;
        ClassLoader loader = DankTech2.getInstance().getClass().getClassLoader();
        Class<?> editType = loader.loadClass("io.github.sefiraat.danktech2.diagnostics.PackNumericPlan$Edit");
        Class<?> planType = loader.loadClass("io.github.sefiraat.danktech2.diagnostics.PackNumericPlan");
        Method numeric = method(loader, "io.github.sefiraat.danktech2.diagnostics.PortablePackNumericPreparation",
            "prepare", ItemStack.class, String.class, long.class, planType);
        List<Throwable> numericFailures = new ArrayList<>();
        for (boolean dank : List.of(true, false)) {
            try {
                String owner = dank ? "DK2_PACK_9" : "DK2_TRASH_9";
                ItemStack bag = Objects.requireNonNull(SlimefunItem.getById(owner)).getItem().clone();
                ItemMeta bm = bag.getItemMeta();
                NamespacedKey instanceKey = dank ? Keys.DANK_INSTANCE : Keys.TRASH_INSTANCE;
                NamespacedKey arrayKey = dank ? PersistentDankInstanceType.DANK_ITEMS : PersistentTrashInstanceType.TRASH_ITEMS;
                int slot = dank ? 8 : 17;
                if (dank) {
                    DankPackInstance value = new DankPackInstance(testId, 9);
                    value.setLastUser("NumericProbe");
                    value.setItem(0, richItem(Material.COBBLESTONE, "unselected_numeric"));
                    value.setAmount(0, 37);
                    value.setItem(slot, child);
                    value.setAmount(slot, Integer.MAX_VALUE);
                    DataTypeMethods.setCustom(bm, instanceKey, PersistentDankInstanceType.TYPE, value);
                } else {
                    TrashPackInstance value = new TrashPackInstance(testId, 9);
                    value.setItem(0, richItem(Material.COBBLESTONE, "unselected_filter"));
                    value.setItem(slot, child);
                    DataTypeMethods.setCustom(bm, instanceKey, PersistentTrashInstanceType.TYPE, value);
                }
                PersistentDataContainer original = bm.getPersistentDataContainer().get(instanceKey, PersistentDataType.TAG_CONTAINER);
                opaque(original);
                bm.getPersistentDataContainer().set(instanceKey, PersistentDataType.TAG_CONTAINER, original);
                bm.getPersistentDataContainer().set(key("outside:bag_numeric_control"), PersistentDataType.LONG, Long.MAX_VALUE);
                check(bag.setItemMeta(bm), "numeric pack fixture accepted");
                ItemStack nativeBag = ItemStack.deserializeBytes(bag.serializeAsBytes());
                byte[] before = nativeBag.serializeAsBytes();
                Object edit = editType.getConstructor(int.class, byte[].class, String.class, Float.class, int.class)
                    .newInstance(slot, childBytes, "STEEL_INGOT", 0f, 123456);
                Object plan = planType.getConstructor(byte[].class, List.class).newInstance(before, List.of(edit));
                captureNumericCodec(loader, editType, nativeBag, instanceKey, arrayKey, slot, edit, owner);
                Object result = invoke(numeric, nativeBag, owner, testId, plan);
                Class<?> resultType = result.getClass();
                byte[] after = (byte[]) resultType.getMethod("after").invoke(result);
                check(Arrays.equals(before, (byte[]) resultType.getMethod("before").invoke(result))
                    && Arrays.equals(before, nativeBag.serializeAsBytes()), "exact pack source untouched");
                check((int) resultType.getMethod("changedSlots").invoke(result) == 1
                    && (long) resultType.getMethod("reserve").invoke(result) == (dank ? (long) Integer.MAX_VALUE + 37 : 0),
                    "numeric pack reserve or filter classification exact");
                ItemStack candidate = ItemStack.deserializeBytes(after);
                PersistentDataContainer actual = candidate.getItemMeta().getPersistentDataContainer().get(instanceKey, PersistentDataType.TAG_CONTAINER);
                ItemStack selected;
                if (dank) {
                    DankPackInstance value = DataTypeMethods.getCustom(candidate.getItemMeta(), Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
                    check(value.getId() == testId && value.getAmount(slot) == Integer.MAX_VALUE
                        && value.getAmount(0) == 37 && "NumericProbe".equals(value.getLastUser()), "native Dank ledger unchanged");
                    selected = value.getItem(slot);
                } else {
                    TrashPackInstance value = DataTypeMethods.getCustom(candidate.getItemMeta(), Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE);
                    check(value.getId() == testId && value.getTier() == 9, "native Trash identity and tier unchanged");
                    selected = value.getItem(slot);
                }
                check(selected.getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(123456f, 42f))
                    && selected.getItemMeta().getCustomModelDataComponent().getFlags().equals(List.of(true, false))
                    && selected.getItemMeta().getCustomModelDataComponent().getStrings().equals(List.of("control")),
                    "numeric first float only; other model lanes exact");
                ItemMeta restored = candidate.getItemMeta();
                actual.set(arrayKey, PersistentDataType.BYTE_ARRAY, original.get(arrayKey, PersistentDataType.BYTE_ARRAY));
                restored.getPersistentDataContainer().set(instanceKey, PersistentDataType.TAG_CONTAINER, actual);
                ItemStack inverse = candidate.clone();
                check(inverse.setItemMeta(restored) && Arrays.equals(before, inverse.serializeAsBytes()), "native inverse exact whole pack bytes");
                expectRuntime(() -> invoke(numeric, nativeBag, owner, testId + 1, plan));
                expectRuntime(() -> invoke(numeric, candidate, owner, testId, plan));
                Object stale = editType.getConstructor(int.class, byte[].class, String.class, Float.class, int.class)
                    .newInstance(slot, childBytes, "STEEL_INGOT", 42f, 123456);
                Object stalePlan = planType.getConstructor(byte[].class, List.class).newInstance(before, List.of(stale));
                expectRuntime(() -> invoke(numeric, nativeBag, owner, testId, stalePlan));
                check(Arrays.equals(before, nativeBag.serializeAsBytes()), "stale native pack plans never modify original");
                Object repeatEdit = editType.getConstructor(int.class, byte[].class, String.class, Float.class, int.class)
                    .newInstance(slot, selected.serializeAsBytes(), "STEEL_INGOT", 123456f, 123456);
                Object repeatPlan = planType.getConstructor(byte[].class, List.class).newInstance(after, List.of(repeatEdit));
                Object repeated = invoke(numeric, candidate, owner, testId, repeatPlan);
                check((int) resultType.getMethod("changedSlots").invoke(repeated) == 0
                    && Arrays.equals(after, (byte[]) resultType.getMethod("after").invoke(repeated)), "numeric preparation idempotent");
                if (dank) {
                    ConfigManager registry = ConfigManager.getInstance();
                    Method paired = ConfigManager.class.getMethod("prepareRegisteredNumeric",
                        ItemStack.class, String.class, long.class, planType);
                    // The record is disposable test data, not an existing player's pack.
                    check(registry.checkDankDeletion(testId), "paired fixture registry initially absent");
                    expectRuntime(() -> invokeOn(paired, registry, nativeBag, owner, testId, plan));
                    Method persisted = ConfigManager.class.getMethod("preparePersistedRegisteredNumeric",
                        ItemStack.class, String.class, long.class, planType);
                    Path registryFile = Path.of("plugins/DankTech2/dank_packs.yml");
                    // Only the disposable native fixture is saved, never a production registry.
                    registry.saveAll();
                    try {
                        registry.saveDankPack(nativeBag);
                        byte[] absentOnDisk = Files.readAllBytes(registryFile);
                        expectRuntime(() -> invokeOn(persisted, registry, nativeBag, owner, testId, plan));
                        check(Arrays.equals(absentOnDisk, Files.readAllBytes(registryFile)),
                            "unsaved registry record defers without forcing a save");
                        registry.saveAll();
                        byte[] diskBefore = Files.readAllBytes(registryFile);
                        Object diskResult = invokeOn(persisted, registry, nativeBag, owner, testId, plan);
                        Class<?> diskType = diskResult.getClass();
                        byte[] retained = (byte[]) diskType.getMethod("registryBefore").invoke(diskResult);
                        Object diskPack = diskType.getMethod("pack").invoke(diskResult);
                        check(Arrays.equals(diskBefore, retained)
                            && Arrays.equals(before, (byte[]) resultType.getMethod("before").invoke(diskPack))
                            && Arrays.equals(after, (byte[]) resultType.getMethod("after").invoke(diskPack)),
                            "physical, in-memory and persisted registry agree with exact retained before-image");
                        retained[0] ^= 1;
                        check(Arrays.equals(diskBefore, (byte[]) diskType.getMethod("registryBefore").invoke(diskResult))
                            && Arrays.equals(diskBefore, Files.readAllBytes(registryFile)),
                            "persisted preparation returns defensive evidence and does not write");
                        Method replacement = ConfigManager.class.getMethod("preparePersistedRegistryReplacement",
                            ItemStack.class, String.class, long.class, planType);
                        Object replacementResult = invokeOn(replacement, registry, nativeBag, owner, testId, plan);
                        Class<?> replacementType = replacementResult.getClass();
                        byte[] replacementBefore = (byte[]) replacementType.getMethod("registryBefore").invoke(replacementResult);
                        byte[] replacementAfter = (byte[]) replacementType.getMethod("registryAfter").invoke(replacementResult);
                        YamlConfiguration originalDocument = new YamlConfiguration();
                        originalDocument.loadFromString(new String(diskBefore, java.nio.charset.StandardCharsets.UTF_8));
                        YamlConfiguration preparedDocument = new YamlConfiguration();
                        preparedDocument.loadFromString(new String(replacementAfter, java.nio.charset.StandardCharsets.UTF_8));
                        String record = Long.toString(testId);
                        check(Arrays.equals(diskBefore, replacementBefore)
                            && originalDocument.getKeys(false).equals(preparedDocument.getKeys(false))
                            && Arrays.equals(after, preparedDocument.getItemStack(record + ".item").serializeAsBytes())
                            && Objects.equals(originalDocument.getString(record + ".last_user"),
                                preparedDocument.getString(record + ".last_user")),
                            "whole registry replacement has exact new physical mirror and same keys/owner");
                        for (String entry : originalDocument.getKeys(false)) {
                            if (entry.equals(record)) continue;
                            ItemStack oldEntry = originalDocument.getItemStack(entry + ".item");
                            ItemStack newEntry = preparedDocument.getItemStack(entry + ".item");
                            check(oldEntry == null ? newEntry == null : newEntry != null
                                && Arrays.equals(oldEntry.serializeAsBytes(), newEntry.serializeAsBytes()),
                                "unselected registry item exact " + entry);
                        }
                        // Exercise the actual detached receipt path with real native
                        // pack and registry bytes; this is not a custody or write test.
                        Method receiptMethod = ConfigManager.class.getDeclaredMethod("prepareMigrationReceipt",
                            ItemStack.class, String.class, long.class, planType, java.util.UUID.class,
                            java.util.UUID.class, int.class, byte[].class);
                        receiptMethod.setAccessible(true);
                        java.util.UUID operation = new java.util.UUID(1, 2);
                        java.util.UUID locator = new java.util.UUID(3, 4);
                        byte[] mappingDigest = java.security.MessageDigest.getInstance("SHA-256")
                            .digest("disposable probe mapping".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        Object receipt = invokeOn(receiptMethod, registry, nativeBag, owner, testId, plan,
                            operation, locator, 40, mappingDigest);
                        Class<?> receiptType = receipt.getClass();
                        Method encode = receiptType.getDeclaredMethod("encode");
                        Method decode = receiptType.getDeclaredMethod("decode", byte[].class);
                        Method classify = receiptType.getDeclaredMethod("classify", byte[].class, byte[].class, byte[].class);
                        Method matches = receiptType.getDeclaredMethod("matches", java.util.UUID.class,
                            java.util.UUID.class, int.class, long.class, byte[].class);
                        for (Method m : List.of(encode, decode, classify, matches)) m.setAccessible(true);
                        byte[] encodedReceipt = (byte[]) encode.invoke(receipt);
                        Object decodedReceipt = decode.invoke(null, (Object) encodedReceipt);
                        check(Arrays.equals(encodedReceipt, (byte[]) encode.invoke(decodedReceipt))
                            && Boolean.TRUE.equals(matches.invoke(decodedReceipt, operation, locator, 40, testId, mappingDigest)),
                            "native paired receipt exact encode/decode and intended locator");
                        check("ALL_BEFORE".equals(classify.invoke(decodedReceipt, before, replacementBefore, replacementBefore).toString())
                            && "ALL_AFTER".equals(classify.invoke(decodedReceipt, after, replacementAfter, replacementAfter).toString()),
                            "native receipt classifies exact complete before and after images");
                        check("PACK_AFTER_ONLY".equals(classify.invoke(decodedReceipt, after, replacementBefore, replacementBefore).toString())
                            && "REGISTRY_AFTER_ONLY".equals(classify.invoke(decodedReceipt, before, replacementAfter, replacementAfter).toString())
                            && "CONFLICT".equals(classify.invoke(decodedReceipt, before, replacementBefore, replacementAfter).toString()),
                            "native receipt distinguishes mixed states and memory/disk conflict without replay");
                        byte[] damagedReceipt = encodedReceipt.clone();
                        damagedReceipt[damagedReceipt.length - 1] ^= 1;
                        try {
                            decode.invoke(null, (Object) damagedReceipt);
                            throw new AssertionError("Corrupt receipt admitted");
                        } catch (InvocationTargetException corruptReceiptFailure) {
                            check(corruptReceiptFailure.getCause() instanceof java.io.IOException,
                                "native receipt refuses corrupted bytes");
                        }
                        check(Arrays.equals(before, nativeBag.serializeAsBytes())
                            && Arrays.equals(diskBefore, Files.readAllBytes(registryFile)),
                            "native receipt preparation leaves actual pack and registry untouched");
                        replacementAfter[0] ^= 1;
                        check(Arrays.equals(diskBefore, Files.readAllBytes(registryFile))
                            && Arrays.equals(before, nativeBag.serializeAsBytes())
                            && registry.getAllPacks().stream().anyMatch(item -> Arrays.equals(before, item.serializeAsBytes()))
                            && !Arrays.equals(replacementAfter,
                                (byte[]) replacementType.getMethod("registryAfter").invoke(replacementResult)),
                            "whole registry replacement is detached and defensive");
                        ItemStack unrelated = originalDocument.getItemStack(Long.MAX_VALUE + ".item");
                        check(unrelated != null, "unrelated persisted pack fixture exists");
                        registry.deletePack(Long.MAX_VALUE);
                        try {
                            expectRuntime(() -> invokeOn(replacement, registry, nativeBag, owner, testId, plan));
                            check(Arrays.equals(diskBefore, Files.readAllBytes(registryFile))
                                && registry.checkDankDeletion(Long.MAX_VALUE),
                                "unrelated unsaved deletion defers rather than overwrites disk or memory");
                        } finally {
                            registry.saveDankPack(unrelated);
                            registry.saveAll();
                        }
                        byte[] canonical = Files.readAllBytes(registryFile);
                        try {
                            Files.writeString(registryFile, "\n# retained external comment\n",
                                java.nio.file.StandardOpenOption.APPEND);
                            byte[] external = Files.readAllBytes(registryFile);
                            // Noncanonical original may be retained for inspection, but
                            // is not eligible for a whole-file replacement proof.
                            expectRuntime(() -> invokeOn(replacement, registry, nativeBag, owner, testId, plan));
                            check(Arrays.equals(external, Files.readAllBytes(registryFile)),
                                "external document change never overwritten by preparation");
                        } finally {
                            Files.write(registryFile, canonical);
                        }
                        registry.saveDankPack(candidate);
                        registry.saveAll();
                        byte[] otherEpoch = Files.readAllBytes(registryFile);
                        Object noOpImage = invokeOn(replacement, registry, candidate, owner, testId, repeatPlan);
                        check(Arrays.equals(otherEpoch, (byte[]) replacementType.getMethod("registryBefore").invoke(noOpImage))
                            && Arrays.equals(otherEpoch, (byte[]) replacementType.getMethod("registryAfter").invoke(noOpImage)),
                            "already refreshed physical and registry pair has identical before/after documents");
                        registry.saveDankPack(nativeBag);
                        expectRuntime(() -> invokeOn(persisted, registry, nativeBag, owner, testId, plan));
                        check(Arrays.equals(otherEpoch, Files.readAllBytes(registryFile))
                            && Arrays.equals(before, nativeBag.serializeAsBytes()),
                            "different persisted epoch refuses without changing physical or disk record");
                        registry.saveAll();
                        Object pairedResult = invokeOn(paired, registry, nativeBag, owner, testId, plan);
                        check(Arrays.equals(before, (byte[]) resultType.getMethod("before").invoke(pairedResult))
                            && (long) resultType.getMethod("reserve").invoke(pairedResult) == (long) Integer.MAX_VALUE + 37
                            && (int) resultType.getMethod("changedSlots").invoke(pairedResult) == 1,
                            "paired registry mirror is not counted as additional stock");
                        check(Arrays.equals(before, nativeBag.serializeAsBytes())
                            && registry.getAllPacks().stream().anyMatch(item -> Arrays.equals(before, item.serializeAsBytes())),
                            "paired preparation does not publish either after-image");
                        expectRuntime(() -> invokeOn(paired, registry, nativeBag, owner, testId + 1, plan));
                        // A registry copy from a different migration epoch must not
                        // be silently overwritten using the old physical snapshot.
                        registry.saveDankPack(candidate);
                        expectRuntime(() -> invokeOn(paired, registry, nativeBag, owner, testId, plan));
                        check(registry.getAllPacks().stream().anyMatch(item -> Arrays.equals(after, item.serializeAsBytes()))
                            && Arrays.equals(before, nativeBag.serializeAsBytes()),
                            "divergent registry and physical pack remain unchanged");
                    } finally {
                        registry.deletePack(testId);
                    }
                    expectRuntime(() -> invokeOn(paired, registry, nativeBag, owner, testId, plan));
                    check(registry.checkDankDeletion(testId), "deleted registry record stays deleted");
                    nativePairedTransaction(inventory, expected, registry, loader, planType, edit,
                        nativeBag, owner, testId + 1);
                }
                int chestSlot = dank ? 3 : 4;
                inventory.setItem(chestSlot, candidate);
                expected.set("numeric-" + chestSlot, nativeExpectation(candidate));
                Files.write(Path.of("probe-numeric-" + chestSlot + ".bin"), after);
            } catch (Throwable failure) {
                numericFailures.add(failure);
                evidence.add("NUMERIC_CODEC_REFUSAL " + (dank ? "DANK" : "TRASH") + ": " + failure);
            }
        }
        if (!numericFailures.isEmpty()) {
            AssertionError combined = new AssertionError("Private array qualification failed; see per-kind codec evidence");
            numericFailures.forEach(combined::addSuppressed);
            throw combined;
        }
        check(ConfigManager.getInstance().checkDankDeletion(testId), "detached codec does not register fixture or edit registry");
    }


    /**
     * Isolated native owner-side transaction using the real physical chest and
     * registry, not a connected player or a production ownership lease.
     */
    private void nativePairedTransaction(Inventory inventory, YamlConfiguration expected, ConfigManager registry,
            ClassLoader loader, Class<?> planType, Object edit, ItemStack source,
            String packId, long packIdLong) throws Throwable {
        check(Bukkit.getOnlinePlayers().isEmpty() && inventory.getItem(5) == null
            && registry.checkDankDeletion(packIdLong), "paired native fixture has an empty owner slot and unused ID");
        ItemStack fixture = (ItemStack) invoke(prepare, source, packIdLong);
        inventory.setItem(5, fixture);
        registry.saveDankPack(Objects.requireNonNull(inventory.getItem(5)));
        registry.saveAll();
        ordinaryRegistryViewGuards(inventory, registry, packIdLong);
        selectedSlotRegistryGuards(inventory, registry, packIdLong);
        ItemStack physical = Objects.requireNonNull(inventory.getItem(5));
        byte[] before = physical.serializeAsBytes();
        registry.saveDankPack(physical);
        registry.saveAll();
        Object retainedGeneration = registry.captureMenuGeneration();
        check(registry.isCurrentMenuGeneration(retainedGeneration), "native menu generation current before migration");
        DankGUI retainedPackMenu = new DankGUI(DataTypeMethods.getCustom(physical.getItemMeta(),
            Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE), physical);
        AdminGUI retainedAdmin = new AdminGUI();
        int retainedAdminSlot = -1;
        List<ItemStack> visiblePacks = registry.getAllPacks();
        for (int i = 0; i < visiblePacks.size(); i++) {
            if (id(visiblePacks.get(i)) == packIdLong) retainedAdminSlot = 9 + i;
        }
        check(retainedAdminSlot >= 9 && retainedAdminSlot < 45, "native retained admin menu contains same-ID pack");
        Object plan = planType.getConstructor(byte[].class, List.class).newInstance(before, List.of(edit));
        Method receiptMethod = ConfigManager.class.getDeclaredMethod("prepareMigrationReceipt",
            ItemStack.class, String.class, long.class, planType, java.util.UUID.class,
            java.util.UUID.class, int.class, byte[].class);
        receiptMethod.setAccessible(true);
        var operation = new java.util.UUID(10, 20);
        var playerLocator = new java.util.UUID(30, 40); // fixture binding only, not a real player
        byte[] map = java.security.MessageDigest.getInstance("SHA-256")
            .digest("disposable paired native fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Object receipt = invokeOn(receiptMethod, registry, physical, packId, packIdLong, plan,
            operation, playerLocator, 5, map);
        Class<?> receiptType = receipt.getClass();
        Method encode = receiptType.getDeclaredMethod("encode");
        Method afterGetter = receiptType.getDeclaredMethod("packAfter");
        Method registryBefore = receiptType.getDeclaredMethod("registryBefore");
        Method registryAfter = receiptType.getDeclaredMethod("registryAfter");
        for (Method m : List.of(encode, afterGetter, registryBefore, registryAfter)) m.setAccessible(true);
        byte[] document = (byte[]) encode.invoke(receipt);
        byte[] after = (byte[]) afterGetter.invoke(receipt);
        byte[] oldRegistry = (byte[]) registryBefore.invoke(receipt);
        byte[] newRegistry = (byte[]) registryAfter.invoke(receipt);
        Class<?> bindingType = loader.loadClass("io.github.sefiraat.danktech2.managers.PackMigrationJournal$Binding");
        var bindingConstructor = bindingType.getDeclaredConstructor(java.util.UUID.class, java.util.UUID.class,
            int.class, long.class, byte[].class, byte[].class);
        bindingConstructor.setAccessible(true);
        Object binding = bindingConstructor.newInstance(operation, playerLocator, 5, packIdLong, map,
            java.security.MessageDigest.getInstance("SHA-256").digest(document));
        Class<?> ownerType = loader.loadClass("io.github.sefiraat.danktech2.managers.PackMigrationTransaction$Owner");
        Class<?> custodyType = loader.loadClass("io.github.sefiraat.danktech2.managers.RegistryAtomicReplacement$CustodyCheck");
        Method memory = ConfigManager.class.getDeclaredMethod("migrationMemoryImage");
        Method publish = ConfigManager.class.getDeclaredMethod("replaceMigrationMemory",
            bindingType, byte[].class, byte[].class, custodyType);
        memory.setAccessible(true);
        publish.setAccessible(true);
        Method execute = method(loader, "io.github.sefiraat.danktech2.managers.PackMigrationTransaction",
            "execute", Path.class, Path.class, bindingType, byte[].class, ownerType);
        Path directory = DankTech2.getInstance().getDataFolder().toPath();
        Path disk = directory.resolve("dank_packs.yml");
        Path journal = Files.createDirectory(directory.resolve("doctor-pack-migration-pending"),
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
        Path pending = journal.resolve(operation + ".receipt");
        ItemStack[] untouched = snapshot(inventory);
        Checked requireHeld = () -> {
            if (!Bukkit.isPrimaryThread() || ConfigManager.getInstance() != registry
                    || !Bukkit.getOnlinePlayers().isEmpty()) {
                throw new java.io.IOException("Synthetic fixture owner retired");
            }
        };
        Object custody = Proxy.newProxyInstance(loader, new Class<?>[]{custodyType}, (p, m, a) -> {
            if (!m.getName().equals("requireHeld")) throw new AssertionError(m.getName());
            requireHeld.run();
            return null;
        });
        // No journal: reject without changing memory, physical slot or disk.
        expectIo(() -> invokeOn(publish, registry, binding, oldRegistry, newRegistry, custody));
        check(Arrays.equals(oldRegistry, (byte[]) invokeOn(memory, registry))
            && Arrays.equals(oldRegistry, Files.readAllBytes(disk))
            && Arrays.equals(before, inventory.getItem(5).serializeAsBytes()),
            "native memory publication refuses missing journal without mutation");

        Object owner = Proxy.newProxyInstance(loader, new Class<?>[]{ownerType}, (p, m, a) -> {
            switch (m.getName()) {
                case "requireHeld":
                    if (a[0] != binding) throw new java.io.IOException("Wrong fixture binding");
                    requireHeld.run();
                    return null;
                case "physical":
                    return Objects.requireNonNull(inventory.getItem(5)).serializeAsBytes();
                case "memoryRegistry":
                    return invokeOn(memory, registry);
                case "replaceMemoryRegistry":
                    check(Arrays.equals(newRegistry, Files.readAllBytes(disk))
                        && Arrays.equals(document, Files.readAllBytes(pending)),
                        "native journal and disk after-image precede memory publication");
                    check(!registry.isCurrentMenuGeneration(retainedGeneration)
                        && registry.captureMenuGeneration() == retainedGeneration,
                        "pending journal blocks captured menu before memory publication");
                    expectIo(() -> invokeOn(publish, registry, binding, new byte[]{1}, a[1], custody));
                    var visits = new java.util.concurrent.atomic.AtomicInteger();
                    Object retiring = Proxy.newProxyInstance(loader, new Class<?>[]{custodyType}, (q, call, args) -> {
                        if (!call.getName().equals("requireHeld")) throw new AssertionError(call.getName());
                        if (visits.incrementAndGet() > 1) throw new java.io.IOException("Fixture lease lost before publication");
                        requireHeld.run();
                        return null;
                    });
                    expectIo(() -> invokeOn(publish, registry, binding, a[0], a[1], retiring));
                    check(Arrays.equals(oldRegistry, (byte[]) invokeOn(memory, registry))
                        && Arrays.equals(before, inventory.getItem(5).serializeAsBytes())
                        && Arrays.equals(document, Files.readAllBytes(pending)),
                        "native memory refuses stale input and lost custody without compensation");
                    invokeOn(publish, registry, binding, a[0], a[1], custody);
                    check(registry.captureMenuGeneration() != retainedGeneration
                        && !registry.isCurrentMenuGeneration(registry.captureMenuGeneration()),
                        "memory publication retires generation and pending receipt blocks fresh menu");
                    return null;
                case "replacePhysical":
                    requireHeld.run();
                    check(Arrays.equals((byte[]) a[0], inventory.getItem(5).serializeAsBytes())
                        && Arrays.equals(newRegistry, (byte[]) invokeOn(memory, registry)),
                        "native memory publication precedes exact conditional physical update");
                    inventory.setItem(5, ItemStack.deserializeBytes((byte[]) a[1]));
                    return null;
                default: throw new AssertionError(m.getName());
            }
        });
        invoke(execute, directory, journal, binding, document, owner);
        check(Arrays.equals(after, inventory.getItem(5).serializeAsBytes())
            && Arrays.equals(newRegistry, (byte[]) invokeOn(memory, registry))
            && Arrays.equals(newRegistry, Files.readAllBytes(disk))
            && Arrays.equals(document, Files.readAllBytes(pending)),
            "native paired transaction publishes exact physical memory and disk images");
        for (int i = 0; i < untouched.length; i++) {
            if (i == 5) continue;
            ItemStack actual = inventory.getItem(i);
            check(untouched[i] == null ? actual == null || actual.isEmpty()
                : actual != null && Arrays.equals(untouched[i].serializeAsBytes(), actual.serializeAsBytes()),
                "native paired transaction preserves unselected chest slot " + i);
        }
        expectIo(() -> invoke(execute, directory, journal, binding, document, owner));
        check(Arrays.equals(after, inventory.getItem(5).serializeAsBytes())
            && Arrays.equals(document, Files.readAllBytes(pending)),
            "native paired transaction refuses replay and retains receipt");
        expected.set("paired-5", nativeExpectation(inventory.getItem(5)));
        Files.write(Path.of("probe-numeric-paired-5.bin"), after);
        Files.write(Path.of("probe-numeric-paired-registry-after.bin"), newRegistry);
        // Disposable fixture only: save the actual world then archive the known
        // receipt to let the next normal test startup verify both copies.
        Objects.requireNonNull(inventory.getLocation()).getWorld().save();
        Files.move(pending, Path.of("probe-numeric-paired-receipt.bin"));
        Files.delete(journal);
        check(Arrays.equals(document, Files.readAllBytes(Path.of("probe-numeric-paired-receipt.bin"))),
            "native fixture retains archived receipt before restart");
        check(!registry.isCurrentMenuGeneration(retainedGeneration)
            && registry.isCurrentMenuGeneration(registry.captureMenuGeneration())
            && !registry.checkDankDeletion(packIdLong),
            "reconciliation does not revive old same-ID menu generation");
        List<String> menuCalls = new ArrayList<>();
        Player rejected = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
            (proxy, api, args) -> {
                if (api.getName().equals("sendMessage") || api.getName().equals("closeInventory")) {
                    menuCalls.add(api.getName());
                    return null;
                }
                throw new AssertionError("Retired menu reached Player." + api.getName());
            });
        for (int action = 0; action < 5; action++) {
            menuCalls.clear();
            switch (action) {
                case 0 -> click(retainedAdmin, rejected, retainedAdminSlot, true, false);
                case 1 -> click(retainedAdmin, rejected, retainedAdminSlot, false, false);
                case 2 -> retainedPackMenu.open(rejected);
                case 3 -> click(retainedPackMenu, rejected, 18, false, false);
                case 4 -> click(retainedPackMenu, rejected, 27, true, true);
                default -> throw new AssertionError("Unexpected retired menu action");
            }
            check(menuCalls.contains("sendMessage") && menuCalls.contains("closeInventory")
                && Arrays.equals(after, inventory.getItem(5).serializeAsBytes())
                && Arrays.equals(newRegistry, (byte[]) invokeOn(memory, registry))
                && Arrays.equals(newRegistry, Files.readAllBytes(disk)),
                "retired same-ID menu action " + action + " refuses before player or registry mutation");
        }
    }

    /**
     * A disposable same-ID stock change through the ordinary registry save
     * path. Neither the old admin list nor its previously opened child view
     * may use those old bytes. This is not a connected-player transfer test.
     */
    private void ordinaryRegistryViewGuards(Inventory inventory, ConfigManager registry, long packId) throws Throwable {
        ItemStack original = Objects.requireNonNull(inventory.getItem(5));
        byte[] before = original.serializeAsBytes();
        Object generation = registry.captureMenuGeneration();
        List<ItemStack> records = registry.getAllPacks();
        int recordIndex = -1;
        for (int i = 0; i < records.size(); i++) {
            if (id(records.get(i)) == packId) recordIndex = i;
        }
        check(recordIndex >= 0 && recordIndex < 36, "ordinary stale admin fixture appears on first page");
        ItemStack oldSnapshot = records.get(recordIndex).clone();
        check(registry.isCurrentRegistryPack(generation, oldSnapshot),
            "unchanged exact registry snapshot is admitted");
        AdminGUI oldAdmin = new AdminGUI();
        var constructor = DankGUI.class.getDeclaredConstructor(DankPackInstance.class, ItemStack.class, boolean.class);
        constructor.setAccessible(true);
        DankGUI oldChild = constructor.newInstance(DataTypeMethods.getCustom(oldSnapshot.getItemMeta(),
            Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE), oldSnapshot.clone(), true);
        Method memory = ConfigManager.class.getDeclaredMethod("migrationMemoryImage");
        memory.setAccessible(true);
        Path disk = DankTech2.getInstance().getDataFolder().toPath().resolve("dank_packs.yml");
        byte[] beforeMemory = (byte[]) invokeOn(memory, registry);
        byte[] beforeDisk = Files.readAllBytes(disk);
        ItemStack changed = ItemStack.deserializeBytes(before);
        ItemMeta meta = changed.getItemMeta();
        PersistentDataContainer pack = Objects.requireNonNull(meta.getPersistentDataContainer().get(
            Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER));
        int[] amounts = Objects.requireNonNull(pack.get(PersistentDankInstanceType.DANK_AMOUNTS,
            PersistentDataType.INTEGER_ARRAY)).clone();
        amounts[0] = Math.addExact(amounts[0], 1);
        pack.set(PersistentDankInstanceType.DANK_AMOUNTS, PersistentDataType.INTEGER_ARRAY, amounts);
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, pack);
        check(changed.setItemMeta(meta), "ordinary same-ID count change prepared");
        try {
            inventory.setItem(5, changed);
            ItemStack current = Objects.requireNonNull(inventory.getItem(5));
            registry.saveDankPack(current);
            registry.saveAll();
            byte[] after = current.serializeAsBytes();
            byte[] currentMemory = (byte[]) invokeOn(memory, registry);
            byte[] currentDisk = Files.readAllBytes(disk);
            check(registry.isCurrentMenuGeneration(generation) && !registry.checkDankDeletion(packId)
                && !registry.isCurrentRegistryPack(generation, oldSnapshot)
                && registry.isCurrentRegistryPack(generation, current),
                "ordinary same-ID save retires only obsolete registry snapshots");
            List<String> calls = new ArrayList<>();
            Player rejected = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, api, args) -> {
                    if (api.getName().equals("sendMessage") || api.getName().equals("closeInventory")) {
                        calls.add(api.getName());
                        return null;
                    }
                    throw new AssertionError("Obsolete registry view reached Player." + api.getName());
                });
            for (int action = 0; action < 5; action++) {
                calls.clear();
                switch (action) {
                    case 0 -> click(oldAdmin, rejected, 9 + recordIndex, true, false);
                    case 1 -> click(oldAdmin, rejected, 9 + recordIndex, false, false);
                    case 2 -> oldChild.open(rejected);
                    case 3 -> click(oldChild, rejected, 18, false, false);
                    case 4 -> click(oldChild, rejected, 27, true, true);
                    default -> throw new AssertionError("Unexpected registry-view action");
                }
                check(calls.contains("sendMessage") && calls.contains("closeInventory")
                    && Arrays.equals(after, inventory.getItem(5).serializeAsBytes())
                    && Arrays.equals(currentMemory, (byte[]) invokeOn(memory, registry))
                    && Arrays.equals(currentDisk, Files.readAllBytes(disk)),
                    "ordinary stale registry-view action " + action + " refuses before mutation");
            }
        } finally {
            // Restore only our disposable count-change fixture before the separate
            // numeric migration qualification; this is not a recovery algorithm.
            inventory.setItem(5, ItemStack.deserializeBytes(before));
            registry.saveDankPack(Objects.requireNonNull(inventory.getItem(5)));
            registry.saveAll();
        }
        check(Arrays.equals(before, inventory.getItem(5).serializeAsBytes())
            && Arrays.equals(beforeMemory, (byte[]) invokeOn(memory, registry))
            && Arrays.equals(beforeDisk, Files.readAllBytes(disk)),
            "ordinary stale-view fixture restored exactly before numeric transaction");
    }

    /** Actual native physical slot and registry; not connected-player or durable custody proof. */
    private void selectedSlotRegistryGuards(Inventory inventory, ConfigManager registry, long packId) throws Throwable {
        ItemStack original = Objects.requireNonNull(inventory.getItem(5)).clone();
        byte[] before = original.serializeAsBytes();
        Method select = ConfigManager.class.getDeclaredMethod("advanceSelectedSlot", Inventory.class, int.class, ItemStack.class);
        select.setAccessible(true);
        Method memory = ConfigManager.class.getDeclaredMethod("migrationMemoryImage");
        memory.setAccessible(true);
        Path disk = DankTech2.getInstance().getDataFolder().toPath().resolve("dank_packs.yml");
        byte[] beforeMemory = (byte[]) invokeOn(memory, registry);
        byte[] beforeDisk = Files.readAllBytes(disk);
        Object generation = registry.captureMenuGeneration();
        ItemStack unrelated = inventory.getItem(0);
        byte[] unrelatedBytes = unrelated == null ? null : unrelated.serializeAsBytes();
        try {
            int previous = DataTypeMethods.getSelectedSlot(original);
            int next = (previous + 1) % 9;
            check((int) invokeOn(select, registry, inventory, 5, original.clone()) == next,
                "ordinary selection publishes physical slot and registry mirror");
            ItemStack current = Objects.requireNonNull(inventory.getItem(5));
            byte[] after = current.serializeAsBytes();
            check(DataTypeMethods.getSelectedSlot(current) == next && id(current) == packId
                && registry.isCurrentRegistryPack(generation, current)
                && !registry.isCurrentRegistryPack(generation, original),
                "selected slot advances and previous registry snapshot retires");
            ItemStack inverse = ItemStack.deserializeBytes(after);
            ItemMeta meta = inverse.getItemMeta();
            if (original.getItemMeta().getPersistentDataContainer().has(Keys.DANK_SELECTED_SLOT)) {
                meta.getPersistentDataContainer().set(Keys.DANK_SELECTED_SLOT, PersistentDataType.INTEGER, previous);
            } else {
                meta.getPersistentDataContainer().remove(Keys.DANK_SELECTED_SLOT);
            }
            check(inverse.setItemMeta(meta) && Arrays.equals(before, inverse.serializeAsBytes()),
                "selection inverse proves unchanged reserve, private PDC and outer metadata");
            byte[] currentMemory = (byte[]) invokeOn(memory, registry);
            check((int) invokeOn(select, registry, inventory, 5, original.clone()) == -1
                && Arrays.equals(after, inventory.getItem(5).serializeAsBytes())
                && Arrays.equals(currentMemory, (byte[]) invokeOn(memory, registry)),
                "stale selection refused without mutation");
            registry.saveAll();
            YamlConfiguration persisted = YamlConfiguration.loadConfiguration(disk.toFile());
            check(Arrays.equals(after, Objects.requireNonNull(persisted.getItemStack(packId + ".item")).serializeAsBytes()),
                "ordinary save persists selected-slot mirror");
            ItemStack malformed = current.clone();
            ItemMeta malformedMeta = malformed.getItemMeta();
            malformedMeta.getPersistentDataContainer().set(Keys.DANK_SELECTED_SLOT, PersistentDataType.INTEGER, -1);
            check(malformed.setItemMeta(malformedMeta), "malformed selection fixture prepared");
            inventory.setItem(5, malformed);
            registry.saveDankPack(Objects.requireNonNull(inventory.getItem(5)));
            byte[] malformedBefore = inventory.getItem(5).serializeAsBytes();
            byte[] malformedMemory = (byte[]) invokeOn(memory, registry);
            check((int) invokeOn(select, registry, inventory, 5, inventory.getItem(5)) == -1
                && Arrays.equals(malformedBefore, inventory.getItem(5).serializeAsBytes())
                && Arrays.equals(malformedMemory, (byte[]) invokeOn(memory, registry)),
                "negative selection refused even when both copies agree");
            // Wrong-typed selected metadata must not be silently replaced with an integer.
            malformedMeta = malformed.getItemMeta();
            malformedMeta.getPersistentDataContainer().set(Keys.DANK_SELECTED_SLOT, PersistentDataType.STRING, "foreign");
            check(malformed.setItemMeta(malformedMeta), "wrong-typed selection fixture prepared");
            inventory.setItem(5, malformed);
            registry.saveDankPack(Objects.requireNonNull(inventory.getItem(5)));
            byte[] wrongTypeBefore = inventory.getItem(5).serializeAsBytes();
            byte[] wrongTypeMemory = (byte[]) invokeOn(memory, registry);
            check((int) invokeOn(select, registry, inventory, 5, inventory.getItem(5)) == -1
                && Arrays.equals(wrongTypeBefore, inventory.getItem(5).serializeAsBytes())
                && Arrays.equals(wrongTypeMemory, (byte[]) invokeOn(memory, registry)),
                "wrong-typed selection refused without replacing foreign metadata");
            check(Arrays.equals(unrelatedBytes, inventory.getItem(0) == null ? null : inventory.getItem(0).serializeAsBytes()),
                "selection leaves unrelated physical slot exact");
        } finally {
            inventory.setItem(5, ItemStack.deserializeBytes(before));
            registry.saveDankPack(Objects.requireNonNull(inventory.getItem(5)));
            registry.saveAll();
        }
        check(Arrays.equals(before, inventory.getItem(5).serializeAsBytes())
            && Arrays.equals(beforeMemory, (byte[]) invokeOn(memory, registry))
            && Arrays.equals(beforeDisk, Files.readAllBytes(disk)),
            "selection fixture restored exactly before numeric transaction");
    }

    private static void expectIo(Checked action) throws Throwable {
        try { action.run(); } catch (java.io.IOException expected) { return; }
        throw new AssertionError("Expected refusal with IOException");
    }

    /**
     * Test-only native evidence: use the exact shaded historical codec and exact
     * production child preparation, without publishing anything to the fixture
     * inventory or registry. A semantic comparison is diagnostic, not admission.
     */
    @SuppressWarnings("unchecked")
    private void captureNumericCodec(ClassLoader loader, Class<?> editType, ItemStack nativeBag,
                                     NamespacedKey instanceKey, NamespacedKey arrayKey,
                                     int slot, Object edit, String owner) throws Throwable {
        Path output = Path.of("probe-numeric-codec-" + owner + ".txt");
        List<String> report = new ArrayList<>();
        try {
            Class<?> types = loader.loadClass("io.github.sefiraat.danktech2.shaded.morepersistentdatatypes.DataType");
            var codec = (PersistentDataType<byte[], ItemStack[]>) types.getField("ITEM_STACK_ARRAY").get(null);
            PersistentDataContainer original = nativeBag.getItemMeta().getPersistentDataContainer()
                .get(instanceKey, PersistentDataType.TAG_CONTAINER);
            ItemStack[] previous = Objects.requireNonNull(original.get(arrayKey, codec));
            report.add("SOURCE_OUTER " + encoded(nativeBag.serializeAsBytes()));
            report.add("SOURCE_ARRAY " + encoded(original.get(arrayKey, PersistentDataType.BYTE_ARRAY)));
            Method change = method(loader, "io.github.sefiraat.danktech2.diagnostics.PortablePackNumericPreparation",
                "change", ItemStack.class, editType);
            // Exercise the unchanged and changed array independently. Never use
            // the observed equality results to permit the production write.
            for (boolean update : List.of(false, true)) {
                String phase = update ? "EDIT" : "NOOP";
                ItemStack[] wanted = previous.clone();
                if (update) wanted[slot] = (ItemStack) invoke(change, previous[slot], edit);
                ItemStack outer = nativeBag.clone();
                ItemMeta meta = outer.getItemMeta();
                PersistentDataContainer nested = meta.getPersistentDataContainer()
                    .get(instanceKey, PersistentDataType.TAG_CONTAINER);
                nested.set(arrayKey, codec, wanted);
                report.add(phase + "_ENCODED_ARRAY " + encoded(nested.get(arrayKey, PersistentDataType.BYTE_ARRAY)));
                reportCodecSlots(report, phase + "_CODEC", wanted, nested.get(arrayKey, codec));
                meta.getPersistentDataContainer().set(instanceKey, PersistentDataType.TAG_CONTAINER, nested);
                if (!outer.setItemMeta(meta)) throw new AssertionError("Diagnostic outer rejected private array");
                byte[] after = outer.serializeAsBytes();
                report.add(phase + "_OUTER " + encoded(after));
                ItemStack readback = ItemStack.deserializeBytes(after);
                PersistentDataContainer readNested = readback.getItemMeta().getPersistentDataContainer()
                    .get(instanceKey, PersistentDataType.TAG_CONTAINER);
                report.add(phase + "_OUTER_NATIVE_EXACT " + Arrays.equals(after, readback.serializeAsBytes()));
                reportCodecSlots(report, phase + "_NATIVE", wanted, readNested.get(arrayKey, codec));
            }
        } finally {
            Files.writeString(output, String.join("\n", report) + "\n");
        }
    }

    private static void reportCodecSlots(List<String> report, String phase, ItemStack[] wanted, ItemStack[] actual) {
        report.add(phase + " EXPECTED_LENGTH=" + wanted.length + " ACTUAL_LENGTH=" + (actual == null ? -1 : actual.length));
        if (actual == null || actual.length != wanted.length) return;
        for (int i = 0; i < wanted.length; i++) {
            ItemStack a = wanted[i];
            ItemStack b = actual[i];
            if (a == null || b == null) {
                report.add(phase + " SLOT=" + i + " NULL_MATCH=" + (a == b));
                continue;
            }
            byte[] before = a.serializeAsBytes();
            byte[] after = b.serializeAsBytes();
            boolean exact = Arrays.equals(before, after);
            report.add(phase + " SLOT=" + i + " EXACT=" + exact
                + " AMOUNT_MATCH=" + (a.getAmount() == b.getAmount())
                + " MATERIAL_MATCH=" + (a.getType() == b.getType())
                + " ITEM_EQUALS=" + a.equals(b)
                + " META_EQUALS=" + Objects.equals(a.getItemMeta(), b.getItemMeta())
                + " PDC_EQUALS=" + a.getItemMeta().getPersistentDataContainer().equals(b.getItemMeta().getPersistentDataContainer()));
            if (!exact) {
                report.add(phase + " SLOT=" + i + " WANTED " + encoded(before));
                report.add(phase + " SLOT=" + i + " ACTUAL " + encoded(after));
                report.add(phase + " SLOT=" + i + " WANTED_MAP " + a.serialize());
                report.add(phase + " SLOT=" + i + " ACTUAL_MAP " + b.serialize());
            }
        }
    }

    private static String encoded(byte[] bytes) {
        return bytes == null ? "NULL" : Base64.getEncoder().encodeToString(bytes);
    }

    private ItemStack trashUpgrade() throws Throwable {
        TrashPackInstance data = new TrashPackInstance(ORIGINAL_ID, 1);
        data.setItem(0, richItem(Material.DIAMOND_SWORD, "filter_0"));
        data.setItem(17, richItem(Material.EMERALD, "filter_17"));
        ItemMeta current = Objects.requireNonNull(SlimefunItem.getById("DK2_TRASH_1")).getItem().getItemMeta();
        DataTypeMethods.setCustom(current, Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE, data);
        PersistentDataContainer initialData = current.getPersistentDataContainer().get(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER);
        opaque(initialData);
        current.getPersistentDataContainer().set(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER, initialData);
        ItemMeta sourceSnapshot = current.clone();
        for (int tier = 2; tier <= 9; tier++) {
            ItemMeta next = Objects.requireNonNull(SlimefunItem.getById("DK2_TRASH_" + tier)).getItem().getItemMeta();
            Component outputName = next.displayName();
            ItemMeta before = current.clone();
            invoke(upgrade, current, next, tier);
            PersistentDataContainer wanted = initialData.getAdapterContext().newPersistentDataContainer();
            initialData.copyTo(wanted, true);
            wanted.set(PersistentTrashInstanceType.TRASH_TIER, PersistentDataType.INTEGER, tier);
            PersistentDataContainer actual = next.getPersistentDataContainer().get(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER);
            check(wanted.equals(actual), "Trash tier " + tier + " changes only tier inside exact stored PDC");
            check(current.equals(before), "Trash tier " + tier + " leaves source metadata unchanged");
            check(Objects.equals(outputName, next.displayName()), "Trash tier " + tier + " retains output display name");
            TrashPackInstance decoded = readTrash(next);
            check(decoded.getId() == ORIGINAL_ID && decoded.getTier() == tier && Arrays.equals(data.getItems(), decoded.getItems()),
                "Trash tier " + tier + " preserves full long ID and filter array");
            current = next;
        }
        check(sourceSnapshot.getPersistentDataContainer().get(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER).equals(initialData),
            "initial historical Trash payload never mutated by upgrade chain");
        ItemMeta noData = new ItemStack(Material.NETHERITE_INGOT).getItemMeta();
        ItemMeta firstOutput = new ItemStack(Material.PAPER).getItemMeta();
        invoke(upgrade, noData, firstOutput, 1);
        TrashPackInstance first = readTrash(firstOutput);
        check(first.getTier() == 1 && first.getItems().length == 18 && Arrays.stream(first.getItems()).allMatch(Objects::isNull),
            "first Trash craft creates an empty historical 18-slot instance");
        ItemMeta malformed = new ItemStack(Material.PAPER).getItemMeta();
        PersistentDataContainer wrong = malformed.getPersistentDataContainer().getAdapterContext().newPersistentDataContainer();
        wrong.set(PersistentTrashInstanceType.TRASH_ID, PersistentDataType.STRING, "not-a-long");
        malformed.getPersistentDataContainer().set(Keys.TRASH_INSTANCE, PersistentDataType.TAG_CONTAINER, wrong);
        ItemMeta malformedBefore = malformed.clone();
        ItemMeta output = new ItemStack(Material.PAPER).getItemMeta();
        ItemMeta outputBefore = output.clone();
        expectRuntime(() -> invoke(upgrade, malformed, output, 2));
        check(malformed.equals(malformedBefore) && output.equals(outputBefore),
            "malformed existing Trash instance refused without replacing or mutating it");
        ItemStack result = Objects.requireNonNull(SlimefunItem.getById("DK2_TRASH_9")).getItem().clone();
        result.setItemMeta(current);
        return result;
    }

    private void refusedDeliveries(ItemStack original) throws Throwable {
        Inventory inventory = Bukkit.createInventory(null, 27, Component.text("Native capacity probe"));
        evidence.add("CAPACITY-INVENTORY " + inventory.getClass().getName());
        fill(inventory);
        inventory.setItem(0, original.clone());
        Map<Long, ItemStack> registry = registry(original);
        ItemStack[] before = snapshot(inventory);
        boolean accepted = (boolean) invoke(replace, original, inventory,
            (LongPredicate) candidate -> !registry.containsKey(candidate),
            (Consumer<ItemStack>) ignored -> { throw new AssertionError("Full inventory invoked save"); },
            (LongConsumer) ignored -> { throw new AssertionError("Full inventory invoked deletion"); });
        check(!accepted && Arrays.equals(before, inventory.getStorageContents()) && registry.equals(Map.of(ORIGINAL_ID, original)),
            "full native inventory refuses clone without any registry or inventory mutation");
        ItemStack oversized = original.clone();
        oversized.setAmount(65);
        fill(inventory);
        inventory.setItem(19, null);
        before = snapshot(inventory);
        accepted = (boolean) invoke(replace, oversized, inventory,
            (LongPredicate) candidate -> candidate != ORIGINAL_ID,
            (Consumer<ItemStack>) ignored -> { throw new AssertionError("Partial delivery invoked save"); },
            (LongConsumer) ignored -> { throw new AssertionError("Partial delivery invoked deletion"); });
        check(!accepted && Arrays.equals(before, inventory.getStorageContents()),
            "partial native insertion restores all storage slots before refusing clone");
    }

    private void refusedSaves(ItemStack original) throws Throwable {
        for (boolean throwAfterInsert : List.of(false, true)) {
            Map<Long, ItemStack> registry = registry(original);
            Inventory inventory = Bukkit.createInventory(null, 27);
            inventory.setItem(0, new ItemStack(Material.EMERALD, 37));
            ItemStack[] before = snapshot(inventory);
            expectRuntime(() -> invoke(replace, original, inventory,
                (LongPredicate) candidate -> !registry.containsKey(candidate),
                (Consumer<ItemStack>) replacement -> {
                    if (throwAfterInsert) {
                        registry.put(id(replacement), replacement.clone());
                        throw new IllegalStateException("Injected save failure after new record insertion");
                    }
                },
                (LongConsumer) registry::remove));
            check(Arrays.equals(before, inventory.getStorageContents()) && registry.equals(Map.of(ORIGINAL_ID, original)),
                (throwAfterInsert ? "failed" : "refused") + " registry save restores native inventory and keeps only original identity");
        }
    }

    private void malformedClone() throws Throwable {
        ItemStack malformed = new ItemStack(Material.PAPER);
        ItemMeta meta = malformed.getItemMeta();
        PersistentDataContainer bad = meta.getPersistentDataContainer().getAdapterContext().newPersistentDataContainer();
        bad.set(PersistentDankInstanceType.DANK_ID, PersistentDataType.STRING, "bad-id");
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, bad);
        malformed.setItemMeta(meta);
        ItemStack before = malformed.clone();
        Inventory inventory = Bukkit.createInventory(null, 27);
        expectRuntime(() -> invoke(replace, malformed, inventory,
            (LongPredicate) ignored -> { throw new AssertionError("Malformed clone reached registry"); },
            (Consumer<ItemStack>) ignored -> { throw new AssertionError("Malformed clone reached save"); },
            (LongConsumer) ignored -> { throw new AssertionError("Malformed clone reached delete"); }));
        check(malformed.equals(before) && Arrays.stream(inventory.getStorageContents()).allMatch(Objects::isNull),
            "malformed Dank ID refused before inventory or registry mutation");
    }

    private void staleGuiGuards(ItemStack original, ItemStack replacement, DankGUI retainedDankMenu,
                                AdminGUI retainedAdminMenu) throws Throwable {
        evidence.add("GUI-SCOPE Real Paper menu instances and registry; tracked Player-interface proxy, no connected player.");
        ConfigManager registry = ConfigManager.getInstance();
        ItemStack before = original.clone();
        List<String> playerApiCalls = new ArrayList<>();
        Player rejectedPlayer = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class},
            (proxy, api, args) -> {
                String name = api.getName();
                if (name.equals("sendMessage") || name.equals("closeInventory")) {
                    playerApiCalls.add(name);
                    return null;
                }
                throw new AssertionError("Stale GUI must refuse before invoking Player." + name);
            });
        List<String> actions = List.of("stale Admin left click", "stale Dank open", "stale empty-slot deposit",
            "stale existing-slot deposit", "stale withdraw one", "stale withdraw stack", "stale inventory deposit",
            "stale fill inventory", "stale final-item withdrawal and slot clear");
        for (int i = 0; i < actions.size(); i++) {
            playerApiCalls.clear();
            switch (i) {
                case 0 -> click(retainedAdminMenu, rejectedPlayer, 9, false, false);
                case 1 -> retainedDankMenu.open(rejectedPlayer);
                case 2 -> click(retainedDankMenu, rejectedPlayer, 20, false, false);
                case 3 -> click(retainedDankMenu, rejectedPlayer, 26, false, false);
                case 4 -> click(retainedDankMenu, rejectedPlayer, 35, false, false);
                case 5 -> click(retainedDankMenu, rejectedPlayer, 35, true, false);
                case 6 -> click(retainedDankMenu, rejectedPlayer, 35, false, true);
                case 7 -> click(retainedDankMenu, rejectedPlayer, 35, true, true);
                case 8 -> click(retainedDankMenu, rejectedPlayer, 28, false, false);
                default -> throw new AssertionError("Unexpected GUI action");
            }
            check(playerApiCalls.contains("sendMessage") && playerApiCalls.contains("closeInventory"),
                actions.get(i) + " reports refusal and closes the tracked API view");
            check(before.equals(original) && registry.checkDankDeletion(ORIGINAL_ID)
                && registry.getAllPacks().size() == 1 && registry.getAllPacks().contains(replacement),
                actions.get(i) + " leaves original payload and replacement registry unchanged before any cursor/inventory access");
        }
    }

    private static void click(ChestMenu menu, Player player, int slot, boolean right, boolean shift) {
        menu.getMenuClickHandler(slot).onClick(player, slot, menu.getItemInSlot(slot), new ClickAction(right, shift));
    }

    /** Native read-only semantic DKT1 evidence; not a live transfer or lease. */
    private void machineReceiptPreparation(ConfigManager registry, ItemStack pack) throws Throwable {
        Path disk = Path.of("plugins/DankTech2/dank_packs.yml");
        registry.saveAll();
        byte[] before = Files.readAllBytes(disk);
        List<String> memory = nativeImages(registry.getAllPacks().toArray(ItemStack[]::new));
        ItemStack[] menu = new ItemStack[45];
        menu[10] = pack.clone();
        menu[0] = richItem(Material.STONE, "machine-sentinel");
        menu[44] = richItem(Material.DIAMOND_SWORD, "machine-sentinel-last");
        List<String> original = nativeImages(menu);
        DankPackInstance data = DataTypeMethods.getCustom(pack.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        ItemStack out = data.getItem(0).clone();
        out.setAmount(3);
        ItemStack remainder = data.getItem(0).clone();
        remainder.setAmount(Math.min(data.getAmount(0) - 1, out.getMaxStackSize()) - 3);
        Method prepareReceipt = ConfigManager.class.getDeclaredMethod("prepareMachineTransferReceipt",
                ItemStack[].class, java.util.UUID.class, java.util.UUID.class,
                int.class, int.class, int.class, long.class, int.class, ItemStack.class, ItemStack.class);
        prepareReceipt.setAccessible(true);
        java.util.UUID operation = java.util.UUID.randomUUID();
        java.util.UUID world = Bukkit.getWorlds().get(0).getUID();
        Object receipt;
        try {
            receipt = invokeOn(prepareReceipt, registry, menu, operation, world,
                    17, 100, 25, data.getId(), 0, out, remainder);
        } catch (Throwable failure) {
            // Preserve the exact synthetic fixture inputs and their native round trips.
            // A refusal remains a failed positive test; do not normalize or retry the input.
            try {
                for (int i = 0; i < menu.length; i++) {
                    if (menu[i] != null) retainMachineImage("slot-" + i, menu[i]);
                }
                retainMachineImage("source-pack", pack);
                retainMachineImage("output", out);
                retainMachineImage("remainder", remainder);
                Files.write(Path.of("probe-numeric-machine-registry-before.bin"), before);
                Files.write(Path.of("probe-numeric-machine-registry-at-failure.bin"), Files.readAllBytes(disk));
            } catch (Exception diagnosticFailure) {
                failure.addSuppressed(diagnosticFailure);
            }
            throw failure;
        }
        Method menuAfter = receipt.getClass().getDeclaredMethod("menuAfter");
        Method registryAfter = receipt.getClass().getDeclaredMethod("registryAfter");
        menuAfter.setAccessible(true);
        registryAfter.setAccessible(true);
        // Retain and independently decode the complete native DKT1 document, not
        // just the detached slot array. Check the exact owner binding and states.
        Method encode = receipt.getClass().getDeclaredMethod("encode");
        Method decode = receipt.getClass().getDeclaredMethod("decode", byte[].class);
        Method digest = receipt.getClass().getDeclaredMethod("digest");
        Method menuBefore = receipt.getClass().getDeclaredMethod("menuBefore");
        Method registryBefore = receipt.getClass().getDeclaredMethod("registryBefore");
        for (Method method : List.of(encode, decode, digest, menuBefore, registryBefore)) {
            method.setAccessible(true);
        }
        byte[] document = (byte[]) encode.invoke(receipt);
        Files.write(Path.of("probe-numeric-machine-dkt1.bin"), document);
        Object decoded = invoke(decode, (Object) document);
        check(Arrays.equals(document, (byte[]) encode.invoke(decoded))
                && Arrays.equals((byte[]) digest.invoke(receipt), (byte[]) digest.invoke(decoded))
                && Arrays.deepEquals((byte[][]) menuBefore.invoke(receipt), (byte[][]) menuBefore.invoke(decoded))
                && Arrays.deepEquals((byte[][]) menuAfter.invoke(receipt), (byte[][]) menuAfter.invoke(decoded))
                && Arrays.equals(before, (byte[]) registryBefore.invoke(decoded))
                && Arrays.equals((byte[]) registryAfter.invoke(receipt), (byte[]) registryAfter.invoke(decoded)),
                "machine receipt native binary decode and reencode exact");
        Method requireBinding = receipt.getClass().getDeclaredMethod("requireBinding",
                Class.forName(receipt.getClass().getName() + "$Identity", true, receipt.getClass().getClassLoader()),
                byte[].class);
        requireBinding.setAccessible(true);
        var identityConstructor = requireBinding.getParameterTypes()[0].getDeclaredConstructor(
                java.util.UUID.class, java.util.UUID.class, int.class, int.class, int.class,
                long.class, int.class, int.class);
        identityConstructor.setAccessible(true);
        Object identity = identityConstructor.newInstance(operation, world, 17, 100, 25,
                data.getId(), 0, out.getAmount());
        invokeOn(requireBinding, decoded, identity, (byte[]) digest.invoke(receipt));
        Object foreign = identityConstructor.newInstance(operation, world, 18, 100, 25,
                data.getId(), 0, out.getAmount());
        try {
            invokeOn(requireBinding, decoded, foreign, (byte[]) digest.invoke(receipt));
            throw new AssertionError("Foreign machine receipt binding was accepted");
        } catch (java.io.IOException expected) {
            check(true, "machine receipt foreign coordinate binding rejected");
        }
        Method classify = receipt.getClass().getDeclaredMethod("classify", byte[][].class,
                byte[].class, byte[].class);
        classify.setAccessible(true);
        byte[] registryNew = (byte[]) registryAfter.invoke(decoded);
        byte[][] oldMenu = (byte[][]) menuBefore.invoke(decoded);
        byte[][] newMenu = (byte[][]) menuAfter.invoke(decoded);
        Object state = invokeOn(classify, decoded, oldMenu, before, before);
        Method allBefore = state.getClass().getDeclaredMethod("allBefore");
        Method allAfter = state.getClass().getDeclaredMethod("allAfter");
        Method conflict = state.getClass().getDeclaredMethod("conflict");
        for (Method method : List.of(allBefore, allAfter, conflict)) method.setAccessible(true);
        check((boolean) allBefore.invoke(state)
                && (boolean) allAfter.invoke(invokeOn(classify, decoded, newMenu, registryNew, registryNew)),
                "machine receipt native before and after classification exact");
        // Actual native codec readback of every occupied slot must classify
        // identically without replacing any raw receipt image.
        byte[][] rereadBefore = (byte[][]) menuBefore.invoke(decoded);
        byte[][] rereadAfter = (byte[][]) menuAfter.invoke(decoded);
        for (byte[][] image : List.of(rereadBefore, rereadAfter)) {
            for (int i = 0; i < image.length; i++) {
                if (image[i] != null) image[i] = ItemStack.deserializeBytes(image[i]).serializeAsBytes();
            }
        }
        check((boolean) allBefore.invoke(invokeOn(classify, decoded, rereadBefore, before, before))
                && (boolean) allAfter.invoke(invokeOn(classify, decoded, rereadAfter, registryNew, registryNew)),
                "machine receipt native codec readback retains exact payload and states");
        check(Arrays.equals(document, (byte[]) encode.invoke(decoded)),
                "machine receipt readback never rewrites original encoded evidence");
        Object mixed = invokeOn(classify, decoded, newMenu, before, registryNew);
        check(!(boolean) allBefore.invoke(mixed) && !(boolean) allAfter.invoke(mixed)
                && !(boolean) conflict.invoke(mixed), "machine receipt native mixed state remains partial");
        newMenu[0] = new ItemStack(Material.DIRT).serializeAsBytes();
        check((boolean) conflict.invoke(invokeOn(classify, decoded, newMenu, registryNew, registryNew)),
                "machine receipt native foreign slot conflict detected");
        byte[] corrupt = document.clone();
        corrupt[corrupt.length - 1] ^= 1;
        try {
            invoke(decode, (Object) corrupt);
            throw new AssertionError("Corrupt machine receipt was accepted");
        } catch (java.io.IOException expected) {
            check(true, "machine receipt corrupt digest rejected");
        }
        byte[][] after = (byte[][]) menuAfter.invoke(decoded);
        ItemStack changed = ItemStack.deserializeBytes(after[10]);
        DankPackInstance actual = DataTypeMethods.getCustom(changed.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        check((long) actual.getAmount(0) + out.getAmount() == data.getAmount(0)
                && actual.getAmount(1) == data.getAmount(1) && actual.getAmount(8) == data.getAmount(8)
                && Arrays.equals(after[16], out.serializeAsBytes()), "machine receipt native quantity and output exact");
        for (int i = 0; i < 45; i++) {
            if (i == 10 || i == 16) continue;
            check(Arrays.equals(after[i], menu[i] == null ? null : menu[i].serializeAsBytes()),
                    "machine receipt nonparticipant exact " + i);
        }
        YamlConfiguration prepared = new YamlConfiguration();
        prepared.loadFromString(new String((byte[]) registryAfter.invoke(receipt), java.nio.charset.StandardCharsets.UTF_8));
        check(Arrays.equals(after[10], prepared.getItemStack(data.getId() + ".item").serializeAsBytes())
                && data.getLastUser().equals(prepared.getString(data.getId() + ".last_user")),
                "machine receipt exact physical mirror and owner");
        // Wrong pack ID, full output, and mismatched offer must refuse without writes.
        expectRuntime(() -> {
            try { invokeOn(prepareReceipt, registry, menu, operation, world,
                    17, 100, 25, data.getId() - 1, 0, out, remainder); }
            catch (java.io.IOException refusal) { throw new IllegalStateException(refusal); }
        });
        menu[16] = new ItemStack(Material.DIRT);
        expectRuntime(() -> {
            try { invokeOn(prepareReceipt, registry, menu, operation, world,
                    17, 100, 25, data.getId(), 0, out, remainder); }
            catch (java.io.IOException refusal) { throw new IllegalStateException(refusal); }
        });
        menu[16] = null;
        try {
            invokeOn(prepareReceipt, registry, menu, operation, world,
                    17, 100, 25, data.getId(), 0, new ItemStack(Material.DIRT, 3), remainder);
            throw new AssertionError("Mismatched machine offer was accepted");
        } catch (java.io.IOException | IllegalArgumentException expected) {
            check(true, "machine receipt mismatched offer refused");
        }
        check(original.equals(nativeImages(menu)) && Arrays.equals(before, Files.readAllBytes(disk))
                && memory.equals(nativeImages(registry.getAllPacks().toArray(ItemStack[]::new))),
                "machine receipt preparation and refused offers leave all live evidence exact");
    }

    private void retainMachineImage(String label, ItemStack item) throws java.io.IOException {
        byte[] bytes = item.serializeAsBytes();
        Files.write(Path.of("probe-numeric-machine-" + label + "-original.bin"), bytes);
        byte[] readback = ItemStack.deserializeBytes(bytes).serializeAsBytes();
        Files.write(Path.of("probe-numeric-machine-" + label + "-roundtrip.bin"), readback);
        evidence.add("DIAGNOSTIC machine " + label + " exact=" + Arrays.equals(bytes, readback)
                + " bytes=" + bytes.length + "/" + readback.length);
    }

    /** Actual native bytes and historical codec; no claim of live unloader custody. */
    private void unloadPreparationGuards(ItemStack original) throws Throwable {
        Method unload = method(DankTech2.getInstance().getClass().getClassLoader(),
            "io.github.sefiraat.danktech2.diagnostics.DankUnloadPreparation", "prepare",
            ItemStack.class, int.class, ItemStack.class, ItemStack.class);
        byte[] before = original.serializeAsBytes();
        DankPackInstance data = DataTypeMethods.getCustom(original.getItemMeta(),
            Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        ItemStack template = data.getItem(0);
        int offer = Math.min(data.getAmount(0) - 1, template.getMaxStackSize());
        for (int moved : new int[]{0, 1, offer - 1, offer}) {
            ItemStack output = moved == 0 ? null : template.clone();
            if (output != null) output.setAmount(moved);
            ItemStack remainder = moved == offer ? null : template.clone();
            if (remainder != null) remainder.setAmount(offer - moved);
            ItemStack result = (ItemStack) invoke(unload, original, 0, output, remainder);
            DankPackInstance actual = DataTypeMethods.getCustom(result.getItemMeta(),
                Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
            check((long) actual.getAmount(0) + moved == Integer.MAX_VALUE
                && actual.getAmount(8) == 37 && actual.getAmount(1) == 1
                && actual.getId() == ORIGINAL_ID && actual.getLastUser().equals("ExactOwner"),
                "detached unloader count conserves accepted output " + moved);
            ItemMeta meta = result.getItemMeta();
            PersistentDataContainer nested = meta.getPersistentDataContainer()
                .get(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER);
            nested.set(PersistentDankInstanceType.DANK_AMOUNTS,
                PersistentDataType.INTEGER_ARRAY, data.getAmounts().clone());
            meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, nested);
            check(result.setItemMeta(meta) && Arrays.equals(before, result.serializeAsBytes())
                && Arrays.equals(before, original.serializeAsBytes()),
                "detached unloader inverse preserves all private metadata " + moved);
        }
        ItemStack sword = data.getItem(8).clone();
        ItemStack swordResult = (ItemStack) invoke(unload, original, 8, sword, null);
        check(DataTypeMethods.getCustom(swordResult.getItemMeta(), Keys.DANK_INSTANCE,
            PersistentDankInstanceType.TYPE).getAmount(8) == 36, "nonstackable offer removes exactly one");
        ItemStack kept = (ItemStack) invoke(unload, original, 1, null, null);
        check(Arrays.equals(before, kept.serializeAsBytes()), "reserve one is an exact no-op");
        expectRuntime(() -> invoke(unload, original, 0, template, null));
        expectRuntime(() -> invoke(unload, original, 0, new ItemStack(Material.DIRT, offer), null));
        expectRuntime(() -> invoke(unload, original, 1, data.getItem(1), null));
        expectRuntime(() -> invoke(unload, original, 2, null, null));
        expectRuntime(() -> invoke(unload, original, -1, null, null));
        ItemStack malformed = original.clone();
        ItemMeta malformedMeta = malformed.getItemMeta();
        PersistentDataContainer malformedNested = malformedMeta.getPersistentDataContainer()
            .get(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER);
        int[] counts = data.getAmounts().clone();
        counts[0] = -1;
        malformedNested.set(PersistentDankInstanceType.DANK_AMOUNTS, PersistentDataType.INTEGER_ARRAY, counts);
        malformedMeta.getPersistentDataContainer().set(Keys.DANK_INSTANCE,
            PersistentDataType.TAG_CONTAINER, malformedNested);
        check(malformed.setItemMeta(malformedMeta), "invalid reserve control prepared");
        byte[] malformedBefore = malformed.serializeAsBytes();
        expectRuntime(() -> invoke(unload, malformed, 0, null, null));
        check(Arrays.equals(malformedBefore, malformed.serializeAsBytes())
            && Arrays.equals(before, original.serializeAsBytes()), "refused offers mutate neither source");
    }

    private ItemStack pack() {
        DankPackInstance data = new DankPackInstance(ORIGINAL_ID, 9);
        data.setLastUser("ExactOwner");
        data.setItem(0, richItem(Material.COBBLESTONE, "stored_0"));
        data.setAmount(0, Integer.MAX_VALUE);
        data.setItem(1, new ItemStack(Material.IRON_INGOT));
        data.setAmount(1, 1);
        data.setItem(8, richItem(Material.DIAMOND_SWORD, "stored_8"));
        data.setAmount(8, 37);
        ItemStack pack = Objects.requireNonNull(SlimefunItem.getById("DK2_PACK_9")).getItem().clone();
        ItemMeta meta = pack.getItemMeta();
        meta.displayName(Component.text("Historical Dank Pack", NamedTextColor.DARK_PURPLE));
        meta.lore(List.of(Component.text("Retain exact original lore", NamedTextColor.GOLD)));
        DataTypeMethods.setCustom(meta, Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE, data);
        PersistentDataContainer nested = meta.getPersistentDataContainer().get(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER);
        opaque(nested);
        meta.getPersistentDataContainer().set(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER, nested);
        meta.getPersistentDataContainer().set(Keys.DANK_SELECTED_SLOT, PersistentDataType.INTEGER, 8);
        meta.getPersistentDataContainer().set(key("outside:opaque_long"), PersistentDataType.LONG, Long.MAX_VALUE);
        pack.setItemMeta(meta);
        verifyDank(pack);
        return pack;
    }

    private void verifyDank(ItemStack pack) {
        DankPackInstance data = DataTypeMethods.getCustom(pack.getItemMeta(), Keys.DANK_INSTANCE, PersistentDankInstanceType.TYPE);
        check(data != null && data.getTier() == 9 && data.getLastUser().equals("ExactOwner") && data.getAmount(0) == Integer.MAX_VALUE
            && data.getAmount(8) == 37 && data.getItems().length == 9 && data.getAmounts().length == 9,
            "Dank tier, exact owner, nine item/count slots and maximum count preserved");
        check(richItem(Material.COBBLESTONE, "stored_0").equals(data.getItem(0))
            && richItem(Material.DIAMOND_SWORD, "stored_8").equals(data.getItem(8)), "stored items retain rich nested metadata");
        PersistentDataContainer nested = pack.getItemMeta().getPersistentDataContainer().get(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER);
        check(Float.valueOf(0.125F).equals(nested.get(key("outside:float"), PersistentDataType.FLOAT))
            && Arrays.equals(new byte[] {0, -1, 2, 127}, nested.get(key("outside:bytes"), PersistentDataType.BYTE_ARRAY))
            && Long.valueOf(ORIGINAL_ID).equals(nested.get(key("outside:nested"), PersistentDataType.TAG_CONTAINER)
                .get(key("outside:counter"), PersistentDataType.LONG)), "unknown FLOAT, BYTE_ARRAY and nested LONG fields retain exact types and values");
    }

    private static ItemStack richItem(Material material, String identity) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Original " + identity, NamedTextColor.AQUA));
        meta.lore(List.of(Component.text("Historical lore", NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(key("outside:item"), PersistentDataType.STRING, identity);
        meta.getPersistentDataContainer().set(key("outside:counter"), PersistentDataType.LONG, ORIGINAL_ID);
        PersistentDataContainer extra = meta.getPersistentDataContainer().getAdapterContext().newPersistentDataContainer();
        extra.set(key("outside:bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {127, 0, -128, 42});
        meta.getPersistentDataContainer().set(key("outside:nested"), PersistentDataType.TAG_CONTAINER, extra);
        if (meta instanceof Damageable damage) {
            damage.setDamage(13);
            meta.addEnchant(Enchantment.UNBREAKING, 2, true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private static void opaque(PersistentDataContainer data) {
        data.set(key("outside:float"), PersistentDataType.FLOAT, 0.125F);
        data.set(key("outside:bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {0, -1, 2, 127});
        PersistentDataContainer nested = data.getAdapterContext().newPersistentDataContainer();
        nested.set(key("outside:counter"), PersistentDataType.LONG, ORIGINAL_ID);
        data.set(key("outside:nested"), PersistentDataType.TAG_CONTAINER, nested);
    }

    private static long id(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().get(Keys.DANK_INSTANCE, PersistentDataType.TAG_CONTAINER)
            .get(PersistentDankInstanceType.DANK_ID, PersistentDataType.LONG);
    }

    private static TrashPackInstance readTrash(ItemMeta meta) {
        return Objects.requireNonNull(DataTypeMethods.getCustom(meta, Keys.TRASH_INSTANCE, PersistentTrashInstanceType.TYPE));
    }

    private static Map<Long, ItemStack> registry(ItemStack original) {
        return new HashMap<>(Map.of(ORIGINAL_ID, original.clone()));
    }

    private static Chest freshChest() {
        World world = Objects.requireNonNull(Bukkit.getWorld("world"));
        world.getBlockAt(1, 100, 1).setType(Material.CHEST, false);
        return (Chest) world.getBlockAt(1, 100, 1).getState();
    }

    private static void fill(Inventory inventory) {
        for (int slot = 0; slot < inventory.getStorageContents().length; slot++) inventory.setItem(slot, new ItemStack(Material.STONE, 64));
    }

    private static ItemStack[] snapshot(Inventory inventory) {
        return Arrays.stream(inventory.getStorageContents()).map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);
    }

    private ItemStack nativeExpectation(ItemStack item) {
        // YAML aliases identify Java wrapper classes, not stored Minecraft item data. The exact
        // native byte round trip produces an ordinary item, as storing in a Craft inventory does.
        ItemStack expected = ItemStack.deserializeBytes(item.serializeAsBytes());
        check(item.serialize().equals(expected.serialize())
            && item.getItemMeta().getPersistentDataContainer().equals(expected.getItemMeta().getPersistentDataContainer()),
            "native expected-item round trip preserves every serialized component and all typed PDC");
        return expected;
    }

    private static NamespacedKey key(String value) {
        return Objects.requireNonNull(NamespacedKey.fromString(value));
    }

    private static Method method(ClassLoader loader, String className, String name, Class<?>... parameters) throws Exception {
        Method method = Class.forName(className, true, loader).getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static Object invokeOn(Method method, Object owner, Object... arguments) throws Throwable {
        try { return method.invoke(owner, arguments); } catch (InvocationTargetException failure) { throw failure.getCause(); }
    }

    private static Object invoke(Method method, Object... arguments) throws Throwable {
        try { return method.invoke(null, arguments); } catch (InvocationTargetException failure) { throw failure.getCause(); }
    }

    private void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        evidence.add("OK " + description);
    }

    @FunctionalInterface
    private interface Checked { void run() throws Throwable; }

    private static void expectRuntime(Checked action) throws Throwable {
        try { action.run(); } catch (RuntimeException expected) { return; }
        throw new AssertionError("Expected refusal with a runtime exception");
    }
}
