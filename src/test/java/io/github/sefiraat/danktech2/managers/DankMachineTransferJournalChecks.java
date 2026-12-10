package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;

final class DankMachineTransferJournalChecks {
    private static int checks;
    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Machine journal check " + checks);
        checks++;
    }
    private static void refuses(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Unexpected machine journal acceptance " + checks);
    }
    static void run() throws Exception {
        checks = 0;
        Path data = Files.createTempDirectory("dank-machine-journal").toRealPath();
        try {
            Path journal = PackMigrationRecoveryGate.journal(data);
            Files.createDirectory(journal);
            byte[][] slots = new byte[45][]; slots[10] = new byte[]{1};
            var id = new DankMachineTransferReceipt.Identity(new UUID(1,2), new UUID(3,4), 12, -2, -20, 123L, 4, 3);
            var receipt = new DankMachineTransferReceipt(id, slots, new byte[]{2}, new byte[]{3}, new byte[]{4}, new byte[]{5});
            byte[] doc = receipt.encode(), digest = receipt.digest();
            var path = journal.resolve(id.operation() + ".machine-receipt");
            DankMachineTransferJournal.Lease held = actual -> {
                if (!actual.equals(id)) throw new IOException("Wrong lease identity");
            };
            refuses(() -> DankMachineTransferJournal.publish(data, data, id, digest, doc, held));
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, new byte[32], doc, held));
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc, null));
            check(!Files.exists(path));
            if (!Files.getFileStore(journal).supportsFileAttributeView("posix")) {
                refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc, held));
                check(!Files.exists(path));
                System.out.println(checks + " machine journal checks passed (unsupported filesystem refusal only)");
                return;
            }
            Files.setPosixFilePermissions(journal, PosixFilePermissions.fromString("rwxr-x---"));
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc, held));
            Files.setPosixFilePermissions(journal, PosixFilePermissions.fromString("rwx------"));
            // Refuse before creation if actual owner is unavailable.
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc,
                ignored -> { throw new IOException("No custody"); }));
            check(!Files.exists(path));
            int[] heldCalls = {0};
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc, actual -> {
                held.requireHeld(actual);
                if (++heldCalls[0] == 3) throw new IOException("Custody retired after durable publication");
            }));
            check(heldCalls[0] == 3 && Files.exists(path));
            check(Arrays.equals(doc, Files.readAllBytes(path)));
            check(Arrays.equals(doc, DankMachineTransferJournal.read(data, journal, id, digest)));
            refuses(() -> PackMigrationRecoveryGate.requireClear(data));
            refuses(() -> DankMachineTransferJournal.publish(data, journal, id, digest, doc, held));
            check(Arrays.equals(doc, Files.readAllBytes(path)));
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-r-----"));
            refuses(() -> DankMachineTransferJournal.read(data, journal, id, digest));
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
            Files.write(path, Arrays.copyOf(doc, doc.length-1));
            refuses(() -> DankMachineTransferJournal.read(data, journal, id, digest));
            refuses(() -> PackMigrationRecoveryGate.requireClear(data));
            check(Files.size(path) == doc.length - 1);
            // Only the disposable test clears this failed receipt; production must reconcile it.
            Files.delete(path);
            PackMigrationRecoveryGate.requireClear(data);
            DankMachineTransferJournal.publish(data, journal, id, digest, doc, held);
            check(Arrays.equals(doc, DankMachineTransferJournal.read(data, journal, id, digest)));
            refuses(() -> DankMachineTransferJournal.read(data, journal, id, new byte[32]));
            Files.delete(path);
            Files.createSymbolicLink(path, data.resolve("missing"));
            refuses(() -> DankMachineTransferJournal.read(data, journal, id, digest));
            refuses(() -> PackMigrationRecoveryGate.requireClear(data));
            check(Files.isSymbolicLink(path));
            System.out.println(checks + " machine journal checks passed");
        } finally {
            try (var paths = Files.walk(data)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
    public static void main(String[] args) throws Exception { run(); }
}
