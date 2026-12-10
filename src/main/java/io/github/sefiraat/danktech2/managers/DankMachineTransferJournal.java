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
import java.util.Set;

/** POSIX-only write-once evidence in the existing startup-quarantined directory.
 * Caller must exclude all machine, pack and registry writers, including other journal writers.
 * The directory and ancestors must be operator-controlled; no automatic retirement or replay.
 */
final class DankMachineTransferJournal {
    private DankMachineTransferJournal() {}

    @FunctionalInterface interface Lease {
        void requireHeld(DankMachineTransferReceipt.Identity identity) throws IOException;
    }

    static void publish(Path dataDirectory, Path journalDirectory, DankMachineTransferReceipt.Identity identity,
                        byte[] digest, byte[] document, Lease lease) throws IOException {
        if (lease == null || dataDirectory == null || journalDirectory == null) throw new IOException("Missing machine custody lease or directory");
        byte[] snapshot = verify(identity, digest, document);
        lease.requireHeld(identity);
        PackMigrationRecoveryGate.requireNewOperation(dataDirectory, journalDirectory);
        Path root = privateDirectory(dataDirectory, journalDirectory);
        Path target = root.resolve(identity.operation() + ".machine-receipt");
        try (FileChannel parent = FileChannel.open(root, StandardOpenOption.READ)) {
            parent.force(true);
            lease.requireHeld(identity);
            PackMigrationRecoveryGate.requireClear(dataDirectory);
            try (FileChannel out = FileChannel.open(target,
                    Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS),
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                ByteBuffer bytes = ByteBuffer.wrap(snapshot);
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            parent.force(true);
            if (!MessageDigest.isEqual(snapshot, read(dataDirectory, root, identity, digest))) {
                throw new IOException("Machine receipt readback differs");
            }
            lease.requireHeld(identity);
        }
        // Any post-create exception retains the evidence and blocks ordinary startup/save.
    }

    static byte[] read(Path dataDirectory, Path journalDirectory, DankMachineTransferReceipt.Identity identity,
                       byte[] digest) throws IOException {
        if (identity == null || digest == null || digest.length != 32) throw new IOException("Missing machine binding");
        Path root = privateDirectory(dataDirectory, journalDirectory);
        Path target = root.resolve(identity.operation() + ".machine-receipt");
        PosixFileAttributes attrs = Files.readAttributes(target, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile() || !attrs.owner().equals(Files.getOwner(root, LinkOption.NOFOLLOW_LINKS))
                || !attrs.permissions().equals(PosixFilePermissions.fromString("rw-------"))) {
            throw new IOException("Machine receipt must be a private regular file");
        }
        try (FileChannel in = FileChannel.open(target, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long size = in.size();
            if (size <= 0 || size > DankMachineTransferReceipt.MAX_BYTES) throw new IOException("Invalid machine receipt size");
            ByteBuffer bytes = ByteBuffer.allocate((int) size);
            while (bytes.hasRemaining()) if (in.read(bytes) < 0) throw new IOException("Truncated machine receipt");
            if (in.read(ByteBuffer.allocate(1)) != -1) throw new IOException("Machine receipt grew during read");
            return verify(identity, digest, bytes.array());
        }
    }

    private static Path privateDirectory(Path dataDirectory, Path journalDirectory) throws IOException {
        if (dataDirectory == null || journalDirectory == null) throw new IOException("Missing machine journal directory");
        Path root = journalDirectory.toAbsolutePath().normalize();
        if (!PackMigrationRecoveryGate.journal(dataDirectory).equals(root) || !root.equals(root.toRealPath())
                || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                || !Files.getFileStore(root).supportsFileAttributeView("posix")
                || !Files.getPosixFilePermissions(root, LinkOption.NOFOLLOW_LINKS)
                    .equals(PosixFilePermissions.fromString("rwx------"))) {
            throw new IOException("Machine journal requires the private startup-guarded POSIX directory");
        }
        return root;
    }

    private static byte[] verify(DankMachineTransferReceipt.Identity identity, byte[] digest, byte[] document)
            throws IOException {
        if (document == null || document.length == 0 || document.length > DankMachineTransferReceipt.MAX_BYTES
                || digest == null || digest.length != 32 || identity == null) throw new IOException("Invalid machine evidence");
        byte[] snapshot = document.clone();
        DankMachineTransferReceipt.decode(snapshot).requireBinding(identity, digest.clone());
        return snapshot;
    }
}
