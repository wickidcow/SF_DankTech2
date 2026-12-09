package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

final class PackMigrationJournalChecks {
    private PackMigrationJournalChecks() {}
    private static int checks;
    interface Action { void run() throws Exception; }
    static void reject(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected refusal");
    }
    static void check(boolean result) { if (!result) throw new AssertionError("Journal invariant " + checks); checks++; }
    static void run(Path root) throws Exception {
        checks = 0;
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        UUID id = UUID.randomUUID(), player = UUID.randomUUID(), missing = UUID.randomUUID();
        byte[] map = new byte[32], p0 = {1}, p1 = {2}, r0 = {3}, r1 = {4};
        byte[] original = new PackMigrationReceipt(id, player, 40, Long.MAX_VALUE, map, 2140000000L, 1,
                p0, p1, r0, r1).encode();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
        var binding = new PackMigrationJournal.Binding(id, player, 40, Long.MAX_VALUE, map, digest);
        var wrongOp = new PackMigrationJournal.Binding(missing, player, 40, Long.MAX_VALUE, map, digest);
        byte[] wrongMap = map.clone(); wrongMap[0] = 1;
        var wrong = new PackMigrationJournal.Binding[] {
            wrongOp,
            new PackMigrationJournal.Binding(id, missing, 40, Long.MAX_VALUE, map, digest),
            new PackMigrationJournal.Binding(id, player, 0, Long.MAX_VALUE, map, digest),
            new PackMigrationJournal.Binding(id, player, 40, Long.MIN_VALUE, map, digest),
            new PackMigrationJournal.Binding(id, player, 40, Long.MAX_VALUE, wrongMap, digest),
            new PackMigrationJournal.Binding(id, player, 40, Long.MAX_VALUE, map, new byte[32])
        };
        Path receipt = root.resolve(id + ".receipt");
        for (var bad : wrong) reject(() -> PackMigrationJournal.publish(root, bad, original));
        check(!Files.exists(receipt) && !Files.exists(root.resolve(missing + ".receipt")));
        reject(() -> PackMigrationJournal.publish(root, null, original));
        var malformed = new byte[] {1, 2, 3};
        var malformedBinding = new PackMigrationJournal.Binding(id, player, 40, Long.MAX_VALUE, map,
                MessageDigest.getInstance("SHA-256").digest(malformed));
        reject(() -> PackMigrationJournal.publish(root, malformedBinding, malformed));
        check(!Files.exists(receipt));
        // Caller mutation of both digest arrays cannot change the admitted binding.
        map[0] = 5; digest[0] ^= 1;
        binding.mappingDigest()[0] = 9; binding.receiptDigest()[0] ^= 1;
        PackMigrationJournal.publish(root, binding, original);
        check(Arrays.equals(original, PackMigrationJournal.read(root, binding)));
        check(Files.getPosixFilePermissions(receipt).equals(PosixFilePermissions.fromString("rw-------")));
        reject(() -> PackMigrationJournal.publish(root, binding, original));
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
        for (var bad : wrong) reject(() -> PackMigrationJournal.read(root, bad));
        reject(() -> PackMigrationJournal.read(root, null));
        // A correctly checksummed receipt under the wrong UUID is not recoverable evidence.
        Path misplaced = root.resolve(missing + ".receipt");
        Files.copy(receipt, misplaced, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
        reject(() -> PackMigrationJournal.read(root, wrongOp));
        check(Arrays.equals(original, Files.readAllBytes(misplaced)));
        check(PackMigrationJournal.inspect(root, binding, p0, r0, r0) == PackMigrationReceipt.State.ALL_BEFORE);
        check(PackMigrationJournal.inspect(root, binding, p1, r1, r1) == PackMigrationReceipt.State.ALL_AFTER);
        check(PackMigrationJournal.inspect(root, binding, p1, r0, r0) == PackMigrationReceipt.State.PACK_AFTER_ONLY);
        check(PackMigrationJournal.inspect(root, binding, p0, r1, r1) == PackMigrationReceipt.State.REGISTRY_AFTER_ONLY);
        check(PackMigrationJournal.inspect(root, binding, p1, r0, r1) == PackMigrationReceipt.State.CONFLICT);
        check(PackMigrationJournal.inspect(root, binding, null, r0, r0) == PackMigrationReceipt.State.CONFLICT);
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
        Files.write(receipt, new byte[] {1});
        reject(() -> PackMigrationJournal.read(root, binding));
        reject(() -> PackMigrationJournal.publish(root, binding, original));
        check(Arrays.equals(new byte[] {1}, Files.readAllBytes(receipt)));
        Files.write(receipt, original);
        Files.setPosixFilePermissions(receipt, PosixFilePermissions.fromString("rw-r--r--"));
        reject(() -> PackMigrationJournal.read(root, binding));
        Files.setPosixFilePermissions(receipt, PosixFilePermissions.fromString("rw-------"));
        Files.delete(misplaced); // Test fixture only; production never retires receipts.
        Files.createSymbolicLink(misplaced, receipt);
        reject(() -> PackMigrationJournal.read(root, wrongOp));
        byte[] linkDocument = new PackMigrationReceipt(missing, player, 40, Long.MAX_VALUE, new byte[32],
                2140000000L, 1, p0, p1, r0, r1).encode();
        var linkBinding = new PackMigrationJournal.Binding(missing, player, 40, Long.MAX_VALUE, new byte[32],
                MessageDigest.getInstance("SHA-256").digest(linkDocument));
        reject(() -> PackMigrationJournal.publish(root, linkBinding, linkDocument));
        check(Files.isSymbolicLink(misplaced));
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
        Path alias = root.resolve("alias");
        Files.createSymbolicLink(alias, root);
        reject(() -> PackMigrationJournal.read(alias, binding));
        reject(() -> PackMigrationJournal.publish(alias, binding, original));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-x---"));
        reject(() -> PackMigrationJournal.read(root, binding));
        reject(() -> PackMigrationJournal.publish(root, binding, original));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        reject(() -> PackMigrationJournal.publish(root, binding, new byte[0]));
        reject(() -> PackMigrationJournal.publish(root, binding, new byte[36 * 1024 * 1024]));
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
    }
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]));
        System.out.println("DANK_JOURNAL_PASS controls=" + checks);
    }
}
