package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Receipt storage only; never authorizes, replays or retires a migration. */
final class PackMigrationJournal {
    private static final int MAX_BYTES = 35 * 1024 * 1024;
    private PackMigrationJournal() {}

    /** Independent expected identity, not a grant of authorization or proof of custody. */
    record Binding(UUID operation, UUID player, int slot, long packId, byte[] mappingDigest, byte[] receiptDigest) {
        Binding {
            if (operation == null || player == null || !((slot >= 0 && slot < 36) || slot == 40)
                    || mappingDigest == null || mappingDigest.length != 32
                    || receiptDigest == null || receiptDigest.length != 32) {
                throw new IllegalArgumentException("Invalid migration binding");
            }
            mappingDigest = mappingDigest.clone();
            receiptDigest = receiptDigest.clone();
        }
        @Override public byte[] mappingDigest() { return mappingDigest.clone(); }
        @Override public byte[] receiptDigest() { return receiptDigest.clone(); }
    }

    static void publish(Path directory, Binding binding, byte[] document) throws IOException {
        byte[] snapshot = verified(document, binding);
        Path root = privateDirectory(directory);
        Path target = root.resolve(binding.operation().toString() + ".receipt");
        // Refuse unsupported directory fsync before creating anything. The directory must already exist durably.
        try (FileChannel parent = FileChannel.open(root, StandardOpenOption.READ)) {
            parent.force(true);
            // CREATE_NEW is exclusive: never replace an existing or partially written receipt.
            try (FileChannel out = FileChannel.open(target,
                    java.util.Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS),
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                ByteBuffer bytes = ByteBuffer.wrap(snapshot);
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            parent.force(true);
            if (!MessageDigest.isEqual(snapshot, read(root, binding))) {
                throw new IOException("Receipt readback mismatch");
            }
        }
        // Any failure after CREATE_NEW leaves the file for explicit operator reconciliation.
    }

    static byte[] read(Path directory, Binding binding) throws IOException {
        if (binding == null) throw new IOException("Missing receipt binding");
        Path root = privateDirectory(directory);
        Path target = root.resolve(binding.operation().toString() + ".receipt");
        PosixFileAttributes attributes = Files.readAttributes(target, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || !attributes.owner().equals(Files.getOwner(root, LinkOption.NOFOLLOW_LINKS))
                || !attributes.permissions().equals(PosixFilePermissions.fromString("rw-------"))) {
            throw new IOException("Receipt is not a private regular file");
        }
        try (FileChannel in = FileChannel.open(target, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long size = in.size();
            if (size <= 0 || size > MAX_BYTES) throw new IOException("Invalid receipt size");
            ByteBuffer bytes = ByteBuffer.allocate((int) size);
            while (bytes.hasRemaining()) {
                if (in.read(bytes) < 0) throw new IOException("Truncated receipt");
            }
            if (in.read(ByteBuffer.allocate(1)) != -1) throw new IOException("Receipt grew during read");
            return verified(bytes.array(), binding);
        }
    }

    /** Evidence only; snapshots must come from an independently held owner lease. */
    static PackMigrationReceipt.State inspect(Path directory, Binding binding, byte[] physical,
            byte[] memoryRegistry, byte[] diskRegistry) throws IOException {
        return PackMigrationReceipt.decode(read(directory, binding)).classify(physical, memoryRegistry, diskRegistry);
    }

    private static Path privateDirectory(Path directory) throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                || !Files.getFileStore(root).supportsFileAttributeView("posix")
                || !Files.getPosixFilePermissions(root, LinkOption.NOFOLLOW_LINKS)
                    .equals(PosixFilePermissions.fromString("rwx------"))) {
            throw new IOException("Receipt journal requires a private, nonsymlink POSIX directory");
        }
        return root;
    }

    private static byte[] verified(byte[] document, Binding binding) throws IOException {
        if (document == null || document.length == 0 || document.length > MAX_BYTES
                || binding == null) throw new IOException("Invalid receipt evidence");
        byte[] snapshot = document.clone();
        try {
            if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(snapshot), binding.receiptDigest())) {
                throw new IOException("Receipt digest mismatch");
            }
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        PackMigrationReceipt receipt = PackMigrationReceipt.decode(snapshot);
        if (!receipt.matches(binding.operation(), binding.player(), binding.slot(), binding.packId(), binding.mappingDigest())) {
            throw new IOException("Receipt identity mismatch");
        }
        return snapshot;
    }
}
