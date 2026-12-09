package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.util.Arrays;

/** Strict disk replacement primitive, not a transaction, lease or replay authorization. */
final class RegistryAtomicReplacement {
    private RegistryAtomicReplacement() {}

    /** Caller must hold real exclusive registry AND physical-pack custody throughout. */
    @FunctionalInterface
    interface CustodyCheck { void requireHeld() throws IOException; }

    /**
     * Only for independently approved receipt images; no non-atomic fallback.
     * An exception after the move leaves the new bytes in place for reconciliation.
     * Never retry or reverse automatically. No live caller yet.
     */
    static void replace(Path directory, byte[] expected, byte[] replacement,
            CustodyCheck custody) throws IOException {
        if (directory == null || custody == null || expected == null || replacement == null
                || expected.length == 0 || replacement.length == 0
                || expected.length > RegistryBeforeImage.MAX_BYTES
                || replacement.length > RegistryBeforeImage.MAX_BYTES) {
            throw new IOException("Unqualified registry replacement");
        }
        byte[] before = expected.clone(), after = replacement.clone();
        if (Arrays.equals(before, after)) throw new IOException("Unchanged registry replacement");
        StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(after));
        custody.requireHeld();
        Path root = directory.toAbsolutePath().normalize();
        if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                || !Files.getFileStore(root).supportsFileAttributeView("posix")) {
            throw new IOException("Unqualified registry directory");
        }
        Path target = root.resolve("dank_packs.yml");
        var original = RegistryBeforeImage.capture(target);
        var attributes = qualify(target);
        if (!Arrays.equals(before, original.bytes())) throw new IOException("Stale registry bytes");
        try (FileChannel parent = FileChannel.open(root, StandardOpenOption.READ)) {
            parent.force(true); // Refuse unsupported directory synchronization before staging.
            Path staged = Files.createTempFile(root, ".dank-migration-", ".tmp",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            boolean moved = false;
            try {
                try (FileChannel out = FileChannel.open(staged, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                    ByteBuffer bytes = ByteBuffer.wrap(after);
                    while (bytes.hasRemaining()) out.write(bytes);
                    Files.setPosixFilePermissions(staged, attributes.permissions());
                    out.force(true);
                }
                var stagedAttributes = qualify(staged);
                if (!sameAccess(attributes, stagedAttributes)
                        || !Arrays.equals(after, RegistryBeforeImage.capture(staged).bytes())) {
                    throw new IOException("Registry staging readback or access mismatch");
                }
                custody.requireHeld();
                if (!original.stillMatches(target) || !sameAccess(attributes, qualify(target))) {
                    throw new IOException("Registry changed before replacement");
                }
                // This is not a filesystem CAS against uncooperative external writers.
                // The independently held custody is mandatory; a check alone is not custody.
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                moved = true;
                parent.force(true);
                custody.requireHeld();
                if (!Arrays.equals(after, RegistryBeforeImage.capture(target).bytes())
                        || !sameAccess(attributes, qualify(target))) {
                    throw new IOException("Registry replacement readback mismatch");
                }
            } finally {
                if (!moved) Files.deleteIfExists(staged);
            }
        }
    }

    private static PosixFileAttributes qualify(Path file) throws IOException {
        var attributes = Files.readAttributes(file, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.fileKey() == null
                || !Integer.valueOf(1).equals(Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS))
                || (((Integer) Files.getAttribute(file, "unix:mode", LinkOption.NOFOLLOW_LINKS)) & 07000) != 0) {
            throw new IOException("Registry must be an ordinary single-link file without special mode bits");
        }
        var userAttributes = Files.getFileAttributeView(file, UserDefinedFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (userAttributes != null && !userAttributes.list().isEmpty()) {
            throw new IOException("Registry has unsupported extended attributes");
        }
        return attributes;
    }

    private static boolean sameAccess(PosixFileAttributes a, PosixFileAttributes b) {
        return a.owner().equals(b.owner()) && a.group().equals(b.group())
                && a.permissions().equals(b.permissions());
    }
}
