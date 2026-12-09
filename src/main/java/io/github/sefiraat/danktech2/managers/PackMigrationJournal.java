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

    static void publish(Path directory, UUID operation, byte[] document, byte[] approvedDigest) throws IOException {
        byte[] snapshot = verified(document, approvedDigest);
        Path root = privateDirectory(directory);
        Path target = root.resolve(operation.toString() + ".receipt");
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
            if (!MessageDigest.isEqual(snapshot, read(root, operation, approvedDigest))) {
                throw new IOException("Receipt readback mismatch");
            }
        }
        // Any failure after CREATE_NEW leaves the file for explicit operator reconciliation.
    }

    static byte[] read(Path directory, UUID operation, byte[] approvedDigest) throws IOException {
        Path root = privateDirectory(directory);
        Path target = root.resolve(operation.toString() + ".receipt");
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
            return verified(bytes.array(), approvedDigest);
        }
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

    private static byte[] verified(byte[] document, byte[] approvedDigest) throws IOException {
        if (document == null || document.length == 0 || document.length > MAX_BYTES
                || approvedDigest == null || approvedDigest.length != 32) throw new IOException("Invalid receipt evidence");
        byte[] snapshot = document.clone();
        try {
            if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(snapshot), approvedDigest.clone())) {
                throw new IOException("Receipt digest mismatch");
            }
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        return snapshot;
    }
}
