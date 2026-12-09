package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;

/** Bounded, read-only evidence for the numeric migration; never a write lease. */
final class RegistryBeforeImage {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    private final byte[] bytes;
    private final BasicFileAttributes attributes;

    private RegistryBeforeImage(byte[] bytes, BasicFileAttributes attributes) {
        this.bytes = bytes;
        this.attributes = attributes;
    }

    static RegistryBeforeImage capture(Path file) throws IOException {
        var before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.fileKey() == null || before.size() > MAX_BYTES) {
            throw new IOException("Unqualified or oversized Dank registry file");
        }
        byte[] bytes;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        var after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (bytes.length > MAX_BYTES || bytes.length != before.size() || !sameFile(before, after)) {
            throw new IOException("Dank registry changed during capture");
        }
        // Do not allow a malformed UTF-8 record to become a replacement character.
        StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
        return new RegistryBeforeImage(bytes, after);
    }

    byte[] bytes() { return bytes.clone(); }

    String contents() { return new String(bytes, StandardCharsets.UTF_8); }

    boolean stillMatches(Path file) throws IOException {
        RegistryBeforeImage current = capture(file);
        return sameFile(attributes, current.attributes) && Arrays.equals(bytes, current.bytes);
    }

    private static boolean sameFile(BasicFileAttributes a, BasicFileAttributes b) {
        return a.isRegularFile() && b.isRegularFile() && a.fileKey() != null
            && Objects.equals(a.fileKey(), b.fileKey()) && a.size() == b.size()
            && a.lastModifiedTime().equals(b.lastModifiedTime());
    }
}
