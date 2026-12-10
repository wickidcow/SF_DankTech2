package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

final class PackMigrationTransactionChecks {
    private PackMigrationTransactionChecks() {}
    private static final byte[] BEFORE = {1, 2}, AFTER = {1, 3}, FOREIGN = {4};
    private static final byte[] OLD = "pack: before\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] NEW = "pack: after\n".getBytes(StandardCharsets.UTF_8);
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Paired transaction invariant " + checks);
        checks++;
    }
    interface Action { void run() throws Exception; }
    private static void reject(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected refusal");
    }
    private static final class Fixture implements PackMigrationTransaction.Owner {
        final Path registry, journal, target;
        final PackMigrationJournal.Binding binding;
        final byte[] document;
        byte[] physical = BEFORE.clone(), memory = OLD.clone();
        int memoryWrites, physicalWrites;
        boolean held = true, failMemory, failPhysical, wrongMemory, wrongPhysical, loseAfterPhysical;
        Fixture(Path root) throws Exception {
            registry = Files.createDirectory(root.resolve("registry"));
            journal = Files.createDirectory(PackMigrationRecoveryGate.journal(registry), PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
            target = Files.write(registry.resolve("dank_packs.yml"), OLD);
            UUID operation = UUID.randomUUID(), player = UUID.randomUUID();
            byte[] map = new byte[32];
            document = new PackMigrationReceipt(operation, player, 40, 9000000001L, map,
                    2000000000L, 1, BEFORE, AFTER, OLD, NEW).encode();
            binding = new PackMigrationJournal.Binding(operation, player, 40, 9000000001L, map,
                    MessageDigest.getInstance("SHA-256").digest(document));
        }
        public void requireHeld(PackMigrationJournal.Binding expected) throws IOException {
            if (!held || expected != binding) throw new IOException("Lost or wrong custody");
        }
        public byte[] physical() { return physical.clone(); }
        public byte[] memoryRegistry() { return memory.clone(); }
        public void replaceMemoryRegistry(byte[] expected, byte[] replacement) throws IOException {
            requireHeld(binding);
            check(Arrays.equals(expected, memory));
            check(Arrays.equals(NEW, Files.readAllBytes(target)));
            check(Arrays.equals(document, PackMigrationJournal.read(journal, binding)));
            memoryWrites++;
            if (failMemory) throw new IOException("Memory publication failed");
            memory = wrongMemory ? FOREIGN.clone() : replacement.clone();
        }
        public void replacePhysical(byte[] expected, byte[] replacement) throws IOException {
            requireHeld(binding);
            check(Arrays.equals(expected, physical));
            check(Arrays.equals(NEW, memory));
            physicalWrites++;
            if (failPhysical) throw new IOException("Physical publication failed");
            physical = wrongPhysical ? FOREIGN.clone() : replacement.clone();
            if (loseAfterPhysical) held = false;
        }
        void execute() throws IOException {
            PackMigrationTransaction.execute(registry, journal, binding, document, this);
        }
        boolean receiptExists() { return Files.exists(journal.resolve(binding.operation() + ".receipt")); }
        PackMigrationReceipt.State state() throws IOException {
            return PackMigrationJournal.inspect(journal, binding, physical, memory, Files.readAllBytes(target));
        }
    }
    static void run(Path root) throws Exception {
        checks = 0;
        Fixture ok = new Fixture(Files.createDirectory(root.resolve("ok")));
        ok.execute();
        check(ok.state() == PackMigrationReceipt.State.ALL_AFTER);
        check(ok.memoryWrites == 1 && ok.physicalWrites == 1);
        reject(ok::execute);
        check(ok.memoryWrites == 1 && ok.physicalWrites == 1);
        Fixture stale = new Fixture(Files.createDirectory(root.resolve("stale")));
        stale.physical = FOREIGN.clone();
        reject(stale::execute);
        check(!stale.receiptExists() && Arrays.equals(OLD, Files.readAllBytes(stale.target)));
        Fixture existing = new Fixture(Files.createDirectory(root.resolve("existing")));
        PackMigrationJournal.publish(existing.journal, existing.binding, existing.document);
        reject(existing::execute);
        check(existing.state() == PackMigrationReceipt.State.ALL_BEFORE);
        check(existing.memoryWrites == 0 && existing.physicalWrites == 0);
        Fixture pendingOther = new Fixture(Files.createDirectory(root.resolve("pendingOther")));
        Path foreignReceipt = Files.write(pendingOther.journal.resolve("other.receipt"), FOREIGN);
        reject(pendingOther::execute);
        check(!pendingOther.receiptExists() && pendingOther.memoryWrites == 0 && pendingOther.physicalWrites == 0);
        check(Arrays.equals(FOREIGN, Files.readAllBytes(foreignReceipt)));
        check(Arrays.equals(OLD, Files.readAllBytes(pendingOther.target)));
        Fixture memory = new Fixture(Files.createDirectory(root.resolve("memory")));
        memory.failMemory = true;
        reject(memory::execute);
        check(memory.receiptExists() && memory.state() == PackMigrationReceipt.State.CONFLICT);
        check(memory.physicalWrites == 0 && Arrays.equals(NEW, Files.readAllBytes(memory.target)));
        reject(memory::execute);
        Fixture physical = new Fixture(Files.createDirectory(root.resolve("physical")));
        physical.failPhysical = true;
        reject(physical::execute);
        check(physical.state() == PackMigrationReceipt.State.REGISTRY_AFTER_ONLY);
        check(physical.physicalWrites == 1 && Arrays.equals(BEFORE, physical.physical));
        reject(physical::execute);
        Fixture corrupt = new Fixture(Files.createDirectory(root.resolve("corrupt")));
        corrupt.wrongMemory = true;
        reject(corrupt::execute);
        check(corrupt.state() == PackMigrationReceipt.State.CONFLICT && corrupt.physicalWrites == 0);
        Fixture wrong = new Fixture(Files.createDirectory(root.resolve("wrong")));
        wrong.wrongPhysical = true;
        reject(wrong::execute);
        check(wrong.state() == PackMigrationReceipt.State.CONFLICT);
        Fixture lost = new Fixture(Files.createDirectory(root.resolve("lost")));
        lost.loseAfterPhysical = true;
        reject(lost::execute);
        check(lost.state() == PackMigrationReceipt.State.ALL_AFTER);
        check(lost.receiptExists());
        Fixture wrongOwner = new Fixture(Files.createDirectory(root.resolve("wrongOwner")));
        reject(() -> PackMigrationTransaction.execute(wrongOwner.registry, wrongOwner.journal,
                ok.binding, ok.document, wrongOwner));
        check(!wrongOwner.receiptExists() && wrongOwner.memoryWrites == 0 && wrongOwner.physicalWrites == 0);
        Fixture noLease = new Fixture(Files.createDirectory(root.resolve("noLease")));
        noLease.held = false;
        reject(noLease::execute);
        check(!noLease.receiptExists());
    }
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]));
        System.out.println("DANK_PAIRED_TRANSACTION_PASS checks=" + checks);
    }
}
