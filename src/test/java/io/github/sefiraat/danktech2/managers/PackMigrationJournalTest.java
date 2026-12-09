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
            byte[] bytes = {1, 2, 3};
            UUID id = UUID.randomUUID();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            PackMigrationJournalChecks.reject(() -> PackMigrationJournal.publish(root, id, bytes, digest));
            PackMigrationJournalChecks.check(!Files.exists(root.resolve(id + ".receipt")));
        }
    }
}
