#!/usr/bin/env python3
"""Keep the fail-closed load ahead of every registered handler; these are source guards."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
main = (root / 'src/main/java/io/github/sefiraat/danktech2/DankTech2.java').read_text()
manager = (root / 'src/main/java/io/github/sefiraat/danktech2/managers/ConfigManager.java').read_text()
loader = (root / 'src/main/java/io/github/sefiraat/danktech2/managers/PackRegistryFile.java').read_text()
startup = main.split('public void onEnable() {', 1)[1].split('public void onDisable()', 1)[0]
load = startup.index('this.configManager = new ConfigManager();')
for registration in ('setupSlimefun();', 'LegacyDoctorBridge.register(this);', 'new ListenerManager()', 'new RunnableManager()'):
    assert load < startup.index(registration), registration
constructor = manager.split('public ConfigManager() {', 1)[1].split('\n    }', 1)[0]
assert constructor.index('instance = null;') < constructor.index('getConfig(') < constructor.index('instance = this;')
assert constructor.index('PackMigrationRecoveryGate.requireClear(') < constructor.index('saveDefaultConfig()') < constructor.index('getConfig(')
assert startup.index('this.configManager = null;') < load
save = manager.split('private void saveConfig(', 1)[1].split('public void saveDankPack(', 1)[0]
assert save.index('PackMigrationRecoveryGate.requireClear(') < save.index('PackRegistryFile.save(')
read = manager.split('private FileConfiguration getConfig(', 1)[1].split('private void updateConfig(', 1)[0]
assert 'PackRegistryFile.load(file.toPath())' in read and 'throw new IllegalStateException(' in read
assert 'e.printStackTrace()' not in read
assert 'PackRegistryFile.save(configuration, file.toPath())' in manager
assert loader.index('configuration.saveToString()') < loader.index('Files.createTempFile(')
assert 'AtomicMoveNotSupportedException' in loader and 'output.force(true)' in loader
assert 'if (this.configManager != null)' in main
memory = manager.split('void replaceMigrationMemory(', 1)[1].split('private void requireMigrationManager()', 1)[0]
assert memory.index('PackMigrationJournal.read(') < memory.index('dankPacks = staged;')
assert memory.index('requireRegistryItems(current, inverse, null)') < memory.index('dankPacks = staged;')
assert memory.index('"final memory before"') < memory.index('dankPacks = staged;') < memory.index('"memory publication readback"')
assert memory.index('"final disk after"') < memory.index('dankPacks = staged;')
assert 'saveAll(' not in memory and 'PackRegistryFile.save(' not in memory
physical = (root / 'src/main/java/io/github/sefiraat/danktech2/managers/PlayerPackMigrationOwner.java').read_text()
write = physical.split('public void replacePhysical(', 1)[1].split('private void requireContext()', 1)[0]
assert write.index('PackMigrationJournal.read(') < write.index('setItem(binding.slot(), after)')
assert write.index('RegistryBeforeImage.capture(') < write.index('setItem(binding.slot(), after)')
assert write.index('setItem(binding.slot(), after)') < write.index('next.requireExact(capture())') < write.index('expectedInventory = next;')
assert 'saveData(' not in physical and 'setItemMeta(' not in physical
assert 'getItemOnCursor()' in physical and 'getTopInventory().getContents()' in physical
assert memory.index('menuGeneration = new Object();') < memory.index('dankPacks = staged;')
generation = manager.split('public boolean isCurrentMenuGeneration(', 1)[1].split('public void deletePack(', 1)[0]
assert 'captured != menuGeneration' in generation and 'PackMigrationRecoveryGate.requireClear(' in generation
dank = (root / 'src/main/java/io/github/sefiraat/danktech2/core/DankGUI.java').read_text()
load_menu = dank.split('private boolean loadInstance(', 1)[1].split('private void saveInstance(', 1)[0]
assert load_menu.index('isCurrentMenuGeneration(') < load_menu.index('DankPackAccess.loadExisting(')
admin = (root / 'src/main/java/io/github/sefiraat/danktech2/core/AdminGUI.java').read_text()
assert admin.index('isCurrentRegistryPack(') < admin.index('AdminPackClone.replace(')
assert admin.index('isCurrentRegistryPack(') < admin.index('new DankGUI(')
assert 'map(ItemStack::clone)' in admin and 'dank.clone(), true' in admin
registry_view = manager.split('public boolean isCurrentRegistryPack(', 1)[1].split('public void deletePack(', 1)[0]
assert registry_view.index('isCurrentMenuGeneration(') < registry_view.index('matchesRegistryMirror(')
assert 'captured.serializeAsBytes()' in registry_view and 'catch (RuntimeException malformed)' in registry_view
assert 'this(packInstance, itemStack, false);' in dank and 'registryView = registryView;' in dank
assert load_menu.index('isCurrentRegistryPack(') < load_menu.index('DankPackAccess.loadExisting(')
selection = manager.split('private int advanceSelectedSlot(', 1)[1].split('private static boolean sameNative(', 1)[0]
assert selection.index('isCurrentRegistryPack(') < selection.index('inventory.setItem(slot, replacement)')
assert selection.index('sameNative(inverse, before)') < selection.index('inventory.setItem(slot, replacement)')
assert selection.index('inventory.setItem(slot, replacement)') < selection.index('dankPacks.set(key + ".item", ItemStack.deserializeBytes(after))')
assert 'matchesRegistryMirror(key, user, before)' in selection and 'matchesRegistryMirror(key, user, after)' in selection
assert 'saveAll(' not in selection and 'saveDankPack(' not in selection
listener = (root / 'src/main/java/io/github/sefiraat/danktech2/listeners/PackListener.java').read_text()
assert 'advanceSelectedSlot(player, heldItem)' in listener
for machine_name, entry, first_read in (
        ('DankUnloader', 'public void tick(', 'BlockStorage.getInventory(block)'),
        ('DankCrafter', 'menu.addMenuClickHandler(CRAFT_SLOT, (player, slot, item, action) -> {', 'menu.getItemInSlot(OUTPUT_SLOT)')):
    machine = (root / ('src/main/java/io/github/sefiraat/danktech2/slimefun/machines/' + machine_name + '.java')).read_text()
    body = machine.split(entry, 1)[1]
    assert body.index('registry.isCurrentMenuGeneration(registry.captureMenuGeneration())') < body.index(first_read)
print('Pack registry initialization and staged-save boundaries passed.')
