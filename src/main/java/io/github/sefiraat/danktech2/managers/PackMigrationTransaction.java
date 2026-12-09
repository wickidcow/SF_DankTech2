package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Paired write sequencing for an independently approved and exclusively held pack.
 * No gameplay caller: the owner must exclude all pack and registry writers, including
 * saves and transfers, until durable reconciliation is complete, even across restart.
 */
final class PackMigrationTransaction {
    private PackMigrationTransaction() {}

    interface Owner {
        void requireHeld(PackMigrationJournal.Binding binding) throws IOException;
        byte[] physical() throws IOException;
        byte[] memoryRegistry() throws IOException;
        // Conditional owner writes, never unconditionally overwrite foreign state.
        void replacePhysical(byte[] expected, byte[] replacement) throws IOException;
        void replaceMemoryRegistry(byte[] expected, byte[] replacement) throws IOException;
    }

    /**
     * Starts a NEW operation only. Journal creation is exclusive; an existing or
     * incomplete receipt blocks this entry point. Any exception requires explicit
     * reconciliation under continuing custody, not automatic retry or rollback.
     * Success means exact current readback, NOT durable player-file persistence.
     */
    static void execute(Path registryDirectory, Path journalDirectory,
            PackMigrationJournal.Binding binding, byte[] approvedDocument, Owner owner) throws IOException {
        if (owner == null || binding == null || approvedDocument == null
                || approvedDocument.length == 0 || approvedDocument.length > 35 * 1024 * 1024
                || registryDirectory == null || journalDirectory == null) {
            throw new IOException("Missing paired migration evidence");
        }
        byte[] document = approvedDocument.clone();
        PackMigrationReceipt receipt = PackMigrationReceipt.decode(document);
        byte[] packBefore = receipt.packBefore(), packAfter = receipt.packAfter();
        byte[] registryBefore = receipt.registryBefore(), registryAfter = receipt.registryAfter();
        owner.requireHeld(binding);
        PackMigrationRecoveryGate.requireNewOperation(registryDirectory, journalDirectory);
        Path target = registryDirectory.resolve("dank_packs.yml");
        requireState(owner, binding, target, packBefore, registryBefore, registryBefore);
        PackMigrationJournal.publish(journalDirectory, binding, document);
        // No payload write until the exact authorized receipt has durable readback.
        requireState(owner, binding, target, packBefore, registryBefore, registryBefore);
        RegistryAtomicReplacement.replace(registryDirectory, registryBefore, registryAfter,
                () -> owner.requireHeld(binding));
        requireState(owner, binding, target, packBefore, registryBefore, registryAfter);
        owner.replaceMemoryRegistry(registryBefore.clone(), registryAfter.clone());
        requireState(owner, binding, target, packBefore, registryAfter, registryAfter);
        owner.replacePhysical(packBefore.clone(), packAfter.clone());
        requireState(owner, binding, target, packAfter, registryAfter, registryAfter);
        // Keep receipt; do not claim player persistence or retire authorization.
        if (!Arrays.equals(document, PackMigrationJournal.read(journalDirectory, binding))) {
            throw new IOException("Paired migration receipt changed");
        }
        owner.requireHeld(binding);
    }

    private static void requireState(Owner owner, PackMigrationJournal.Binding binding,
            Path target, byte[] physical,
            byte[] memory, byte[] disk) throws IOException {
        owner.requireHeld(binding);
        if (!Arrays.equals(physical, owner.physical())
                || !Arrays.equals(memory, owner.memoryRegistry())
                || !Arrays.equals(disk, RegistryBeforeImage.capture(target).bytes())) {
            throw new IOException("Paired migration state differs; retain receipt for reconciliation");
        }
        owner.requireHeld(binding);
    }
}
