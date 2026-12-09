package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/** Refuse startup or new transactions while any pending migration evidence exists. */
final class PackMigrationRecoveryGate {
    private PackMigrationRecoveryGate() {}

    static Path journal(Path dataDirectory) {
        return dataDirectory.toAbsolutePath().normalize().resolve("doctor-pack-migration-pending");
    }

    static void requireClear(Path dataDirectory) throws IOException {
        Path pending = journal(dataDirectory);
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(pending, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException absent) {
            return; // No journal on a fresh or previously reconciled installation.
        }
        if (!attributes.isDirectory()) throw new IOException("Invalid pending Dank migration directory");
        try (var entries = Files.newDirectoryStream(pending)) {
            if (entries.iterator().hasNext()) {
                throw new IOException("Pending Dank migration evidence requires operator reconciliation: " + pending);
            }
        }
    }

    static void requireNewOperation(Path dataDirectory, Path journalDirectory) throws IOException {
        if (!journal(dataDirectory).equals(journalDirectory.toAbsolutePath().normalize())) {
            throw new IOException("Migration journal must use the startup-guarded directory");
        }
        requireClear(dataDirectory);
    }
}
