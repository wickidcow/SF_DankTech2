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
    interface Action { void run() throws Exception; }
    static void reject(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    static void check(boolean result) { if (!result) throw new AssertionError("Journal invariant"); }
    static void run(Path root) throws Exception {
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        UUID id = UUID.randomUUID();
        byte[] original = {1, 2, 3};
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
        Path receipt = root.resolve(id + ".receipt");
        PackMigrationJournal.publish(root, id, original, digest);
        check(Arrays.equals(original, PackMigrationJournal.read(root, id, digest)));
        check(Files.getPosixFilePermissions(receipt).equals(PosixFilePermissions.fromString("rw-------")));
        reject(() -> PackMigrationJournal.publish(root, id, original, digest));
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
        reject(() -> PackMigrationJournal.read(root, id, new byte[32]));
        UUID missing = UUID.randomUUID();
        reject(() -> PackMigrationJournal.publish(root, missing, original, new byte[32]));
        check(!Files.exists(root.resolve(missing + ".receipt")));
        reject(() -> PackMigrationJournal.read(root, missing, digest));
        Files.write(receipt, new byte[] {1});
        reject(() -> PackMigrationJournal.read(root, id, digest));
        reject(() -> PackMigrationJournal.publish(root, id, original, digest));
        check(Arrays.equals(new byte[] {1}, Files.readAllBytes(receipt)));
        Files.write(receipt, original);
        Files.setPosixFilePermissions(receipt, PosixFilePermissions.fromString("rw-r--r--"));
        reject(() -> PackMigrationJournal.read(root, id, digest));
        Files.setPosixFilePermissions(receipt, PosixFilePermissions.fromString("rw-------"));
        UUID link = UUID.randomUUID();
        Files.createSymbolicLink(root.resolve(link + ".receipt"), receipt);
        reject(() -> PackMigrationJournal.read(root, link, digest));
        reject(() -> PackMigrationJournal.publish(root, link, original, digest));
        check(Arrays.equals(original, Files.readAllBytes(receipt)));
        Path alias = root.resolve("alias");
        Files.createSymbolicLink(alias, root);
        reject(() -> PackMigrationJournal.publish(alias, missing, original, digest));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-x---"));
        reject(() -> PackMigrationJournal.publish(root, missing, original, digest));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        reject(() -> PackMigrationJournal.publish(root, missing, new byte[0], digest));
        reject(() -> PackMigrationJournal.publish(root, missing, new byte[36 * 1024 * 1024], digest));
        check(!Files.exists(root.resolve(missing + ".receipt")));
    }
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]));
        System.out.println("DANK_JOURNAL_PASS controls=20");
    }
}
