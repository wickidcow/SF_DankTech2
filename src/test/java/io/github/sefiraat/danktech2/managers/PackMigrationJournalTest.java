package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.UUID;

class PackMigrationJournalTest {
    @Test
    void receiptPublicationAndRefusal(@TempDir Path directory) throws Exception {
        Path root = directory.toRealPath();
        if (Files.getFileStore(root).supportsFileAttributeView("posix")) {
            PackMigrationJournalChecks.run(root);
        } else {
            UUID id = UUID.randomUUID(), player = UUID.randomUUID();
            byte[] map = new byte[32];
            byte[] bytes = new PackMigrationReceipt(id, player, 40, 1L, map, 1L, 1,
                    new byte[] {1}, new byte[] {2}, new byte[] {3}, new byte[] {4}).encode();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            var binding = new PackMigrationJournal.Binding(id, player, 40, 1L, map, digest);
            PackMigrationJournalChecks.reject(() -> PackMigrationJournal.publish(root, binding, bytes));
            PackMigrationJournalChecks.check(!Files.exists(root.resolve(id + ".receipt")));
        }
    }
}
