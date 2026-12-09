package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Exact paired before/after evidence for one Dank pack. No file or inventory is
 * written here. A checksum is corruption detection, not authorization; an
 * independent owner/custody lease and durable journal must precede any write.
 */
final class PackMigrationReceipt {
    private static final int MAGIC = 0x444b5231; // DKR1
    private static final int DIGEST = 32;
    private static final int PACK_MAX = 1024 * 1024;
    private static final int REGISTRY_MAX = 16 * 1024 * 1024;
    private static final int HEADER = 4 + 16 + 16 + 4 + 8 + DIGEST + 8 + 4;
    private static final int MAX_BYTES = HEADER + 4 * 4 + 2 * PACK_MAX + 2 * REGISTRY_MAX + DIGEST;

    enum State { ALL_BEFORE, ALL_AFTER, PACK_AFTER_ONLY, REGISTRY_AFTER_ONLY, CONFLICT }

    private final UUID operation;
    private final UUID player;
    private final int slot;
    private final long packId;
    private final byte[] mappingDigest;
    private final long reserve;
    private final int changedSlots;
    private final byte[] packBefore;
    private final byte[] packAfter;
    private final byte[] registryBefore;
    private final byte[] registryAfter;

    PackMigrationReceipt(UUID operation, UUID player, int slot, long packId, byte[] mappingDigest,
            long reserve, int changedSlots, byte[] packBefore, byte[] packAfter,
            byte[] registryBefore, byte[] registryAfter) {
        this.operation = Objects.requireNonNull(operation);
        this.player = Objects.requireNonNull(player);
        // Bukkit PlayerInventory storage indices plus the offhand; not a GUI slot.
        if (!((slot >= 0 && slot < 36) || slot == 40) || reserve < 0
                || changedSlots < 1 || changedSlots > 9 || mappingDigest == null
                || mappingDigest.length != DIGEST) {
            throw new IllegalArgumentException("Unqualified Dank migration receipt identity");
        }
        this.slot = slot;
        this.packId = packId;
        this.mappingDigest = mappingDigest.clone();
        this.reserve = reserve;
        this.changedSlots = changedSlots;
        this.packBefore = copy(packBefore, PACK_MAX);
        this.packAfter = copy(packAfter, PACK_MAX);
        this.registryBefore = copy(registryBefore, REGISTRY_MAX);
        this.registryAfter = copy(registryAfter, REGISTRY_MAX);
        if (Arrays.equals(this.packBefore, this.packAfter)
                || Arrays.equals(this.registryBefore, this.registryAfter)) {
            throw new IllegalArgumentException("Receipt requires two changed images");
        }
    }

    /** All identity fields must match fresh independent authorization evidence. */
    boolean matches(UUID operation, UUID player, int slot, long packId, byte[] mappingDigest) {
        return this.operation.equals(operation) && this.player.equals(player) && this.slot == slot
                && this.packId == packId && Arrays.equals(this.mappingDigest, mappingDigest);
    }

    /** Mixed states are evidence only: never replay, retire, or infer stock custody from them. */
    State classify(byte[] physical, byte[] memoryRegistry, byte[] diskRegistry) {
        if (Arrays.equals(packBefore, physical) && Arrays.equals(registryBefore, memoryRegistry)
                && Arrays.equals(registryBefore, diskRegistry)) return State.ALL_BEFORE;
        if (Arrays.equals(packAfter, physical) && Arrays.equals(registryAfter, memoryRegistry)
                && Arrays.equals(registryAfter, diskRegistry)) return State.ALL_AFTER;
        if (Arrays.equals(packAfter, physical) && Arrays.equals(registryBefore, memoryRegistry)
                && Arrays.equals(registryBefore, diskRegistry)) return State.PACK_AFTER_ONLY;
        if (Arrays.equals(packBefore, physical) && Arrays.equals(registryAfter, memoryRegistry)
                && Arrays.equals(registryAfter, diskRegistry)) return State.REGISTRY_AFTER_ONLY;
        return State.CONFLICT;
    }

    long reserve() { return reserve; }
    int changedSlots() { return changedSlots; }
    byte[] packBefore() { return packBefore.clone(); }
    byte[] packAfter() { return packAfter.clone(); }
    byte[] registryBefore() { return registryBefore.clone(); }
    byte[] registryAfter() { return registryAfter.clone(); }

    byte[] encode() {
        var output = ByteBuffer.allocate(HEADER + 4 * 4 + packBefore.length + packAfter.length
                + registryBefore.length + registryAfter.length + DIGEST);
        output.putInt(MAGIC);
        putUuid(output, operation);
        putUuid(output, player);
        output.putInt(slot).putLong(packId).put(mappingDigest).putLong(reserve).putInt(changedSlots);
        for (byte[] bytes : new byte[][] {packBefore, packAfter, registryBefore, registryAfter}) {
            output.putInt(bytes.length).put(bytes);
        }
        output.put(digest(output.array(), output.position()));
        return output.array();
    }

    static PackMigrationReceipt decode(byte[] document) throws IOException {
        if (document == null || document.length < HEADER + 4 * 5 + DIGEST || document.length > MAX_BYTES) {
            throw new IOException("Invalid receipt length");
        }
        // Snapshot caller-owned bytes once before validation to avoid a mutable-input race.
        byte[] bytes = document.clone();
        int end = bytes.length - DIGEST;
        if (!MessageDigest.isEqual(digest(bytes, end), Arrays.copyOfRange(bytes, end, bytes.length))) {
            throw new IOException("Receipt checksum mismatch");
        }
        ByteBuffer input = ByteBuffer.wrap(bytes, 0, end);
        try {
            if (input.getInt() != MAGIC) throw new IOException("Unknown receipt format");
            UUID operation = getUuid(input);
            UUID player = getUuid(input);
            int slot = input.getInt();
            long id = input.getLong();
            byte[] map = new byte[DIGEST];
            input.get(map);
            long reserve = input.getLong();
            int slots = input.getInt();
            byte[] before = read(input, PACK_MAX);
            byte[] after = read(input, PACK_MAX);
            byte[] oldRegistry = read(input, REGISTRY_MAX);
            byte[] newRegistry = read(input, REGISTRY_MAX);
            if (input.hasRemaining()) throw new IOException("Trailing receipt data");
            return new PackMigrationReceipt(operation, player, slot, id, map, reserve, slots,
                    before, after, oldRegistry, newRegistry);
        } catch (IllegalArgumentException | java.nio.BufferUnderflowException failure) {
            throw new IOException("Malformed migration receipt", failure);
        }
    }

    private static byte[] read(ByteBuffer input, int maximum) throws IOException {
        int length = input.getInt();
        if (length <= 0 || length > maximum || length > input.remaining()) {
            throw new IOException("Invalid receipt image length");
        }
        byte[] bytes = new byte[length];
        input.get(bytes);
        return bytes;
    }

    private static byte[] copy(byte[] bytes, int maximum) {
        if (bytes == null || bytes.length == 0 || bytes.length > maximum) {
            throw new IllegalArgumentException("Unqualified receipt image");
        }
        return bytes.clone();
    }

    private static void putUuid(ByteBuffer buffer, UUID value) {
        buffer.putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits());
    }

    private static UUID getUuid(ByteBuffer buffer) {
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static byte[] digest(byte[] bytes, int length) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(bytes, 0, length);
            return sha.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
