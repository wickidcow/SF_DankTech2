package io.github.sefiraat.danktech2.managers;

import io.github.sefiraat.danktech2.diagnostics.NativeComponentOrderProof;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.UUID;

/** Raw machine transfer recovery evidence; only native root component order may vary at readback. No authority, lease, replay or writes. */
final class DankMachineTransferReceipt {
    static final int SIZE = 45, INPUT = 10, OUTPUT = 16;
    private static final int MAGIC = 0x444b5431; // DKT1, distinct from player migration DKR1
    private static final int ITEM_MAX = 1024 * 1024, MENU_MAX = 16 * ITEM_MAX;
    private static final int REGISTRY_MAX = 16 * ITEM_MAX, HASH = 32;
    static final int MAX_BYTES = MENU_MAX + 2 * ITEM_MAX + 2 * REGISTRY_MAX + 1024;

    record Identity(UUID operation, UUID world, int x, int y, int z, long packId, int slot, int moved) {
        Identity {
            if (operation == null || world == null || slot < 0 || slot >= 9 || moved <= 0) {
                throw new IllegalArgumentException("Invalid machine transfer identity");
            }
        }
    }

    enum Stage { BEFORE, AFTER, CONFLICT }
    // otherSlotsExact means raw equality or proved root-component order only; registry stages remain byte-exact.
    record State(Stage input, Stage output, Stage memory, Stage disk, boolean otherSlotsExact) {
        boolean allBefore() { return otherSlotsExact && input == Stage.BEFORE && output == Stage.BEFORE
            && memory == Stage.BEFORE && disk == Stage.BEFORE; }
        boolean allAfter() { return otherSlotsExact && input == Stage.AFTER && output == Stage.AFTER
            && memory == Stage.AFTER && disk == Stage.AFTER; }
        boolean conflict() { return !otherSlotsExact || input == Stage.CONFLICT || output == Stage.CONFLICT
            || memory == Stage.CONFLICT || disk == Stage.CONFLICT; }
    }

    private final Identity identity;
    private final byte[][] before;
    private final byte[] inputAfter, outputAfter, registryBefore, registryAfter;

    DankMachineTransferReceipt(Identity identity, byte[][] before, byte[] inputAfter, byte[] outputAfter,
                               byte[] registryBefore, byte[] registryAfter) {
        if (identity == null || before == null || before.length != SIZE) {
            throw new IllegalArgumentException("Invalid machine layout");
        }
        this.identity = identity;
        this.before = new byte[SIZE][];
        long total = 0;
        for (int i = 0; i < SIZE; i++) {
            byte[] item = before[i];
            if (item != null) {
                total += item.length;
                if (total > MENU_MAX) throw new IllegalArgumentException("Oversized machine menu");
                this.before[i] = copy(item, ITEM_MAX);
            }
        }
        if (total > MENU_MAX || this.before[INPUT] == null || this.before[OUTPUT] != null) {
            throw new IllegalArgumentException("Machine input missing, output occupied or menu oversized");
        }
        this.inputAfter = copy(inputAfter, ITEM_MAX);
        this.outputAfter = copy(outputAfter, ITEM_MAX);
        this.registryBefore = copy(registryBefore, REGISTRY_MAX);
        this.registryAfter = copy(registryAfter, REGISTRY_MAX);
        if (NativeComponentOrderProof.sameMachineImage(this.before[INPUT], this.inputAfter)
                || Arrays.equals(this.registryBefore, this.registryAfter)) {
            throw new IllegalArgumentException("Transfer must change input and registry");
        }
    }

    /** Independent identity and digest must be supplied by the authorized owner. */
    void requireBinding(Identity expected, byte[] expectedDigest) throws IOException {
        if (!identity.equals(expected) || expectedDigest == null || expectedDigest.length != HASH
                || !MessageDigest.isEqual(digest(), expectedDigest)) {
            throw new IOException("Machine receipt binding mismatch");
        }
    }

    byte[] digest() { byte[] encoded = encode(); return hash(encoded, encoded.length); }
    byte[][] menuBefore() {
        return Arrays.stream(before).map(b -> b == null ? null : b.clone()).toArray(byte[][]::new);
    }
    byte[][] menuAfter() {
        byte[][] after = menuBefore();
        after[INPUT] = inputAfter.clone();
        after[OUTPUT] = outputAfter.clone();
        return after;
    }
    byte[] registryBefore() { return registryBefore.clone(); }
    byte[] registryAfter() { return registryAfter.clone(); }

    /** Classifies partial writes independently; never interprets them as permission to compensate. */
    State classify(byte[][] menu, byte[] memory, byte[] disk) {
        if (menu == null || menu.length != SIZE) {
            return new State(Stage.CONFLICT, Stage.CONFLICT, Stage.CONFLICT, Stage.CONFLICT, false);
        }
        boolean other = true;
        for (int i = 0; i < SIZE; i++) {
            if (i != INPUT && i != OUTPUT && !NativeComponentOrderProof.sameMachineImage(before[i], menu[i])) other = false;
        }
        return new State(itemStage(before[INPUT], inputAfter, menu[INPUT]), itemStage(null, outputAfter, menu[OUTPUT]),
            stage(registryBefore, registryAfter, memory), stage(registryBefore, registryAfter, disk), other);
    }

    private static Stage itemStage(byte[] before, byte[] after, byte[] actual) {
        boolean isBefore = NativeComponentOrderProof.sameMachineImage(before, actual);
        boolean isAfter = NativeComponentOrderProof.sameMachineImage(after, actual);
        if (isBefore == isAfter) return Stage.CONFLICT;
        return isBefore ? Stage.BEFORE : Stage.AFTER;
    }

    private static Stage stage(byte[] before, byte[] after, byte[] actual) {
        if (Arrays.equals(before, actual)) return Stage.BEFORE;
        if (Arrays.equals(after, actual)) return Stage.AFTER;
        return Stage.CONFLICT;
    }

    private int encodeLength() {
        int size = 4 + 32 + 12 + 8 + 8 + 4 * (SIZE + 4) + HASH;
        for (byte[] item : before) if (item != null) size += item.length;
        return size + inputAfter.length + outputAfter.length + registryBefore.length + registryAfter.length;
    }

    byte[] encode() {
        ByteBuffer out = ByteBuffer.allocate(encodeLength());
        out.putInt(MAGIC);
        putUuid(out, identity.operation()); putUuid(out, identity.world());
        out.putInt(identity.x()).putInt(identity.y()).putInt(identity.z()).putLong(identity.packId())
            .putInt(identity.slot()).putInt(identity.moved());
        for (byte[] item : before) put(out, item);
        put(out, inputAfter); put(out, outputAfter); put(out, registryBefore); put(out, registryAfter);
        out.put(hash(out.array(), out.position()));
        return out.array();
    }

    static DankMachineTransferReceipt decode(byte[] document) throws IOException {
        if (document == null || document.length < 4 + 32 + 12 + 8 + 8 + 4 * (SIZE + 4) + HASH + 5
                || document.length > MAX_BYTES) throw new IOException("Invalid machine receipt size");
        byte[] snapshot = document.clone();
        int end = snapshot.length - HASH;
        if (!MessageDigest.isEqual(hash(snapshot, end), Arrays.copyOfRange(snapshot, end, snapshot.length))) {
            throw new IOException("Machine receipt checksum mismatch");
        }
        ByteBuffer in = ByteBuffer.wrap(snapshot, 0, end);
        try {
            if (in.getInt() != MAGIC) throw new IOException("Unknown machine receipt format");
            Identity identity = new Identity(getUuid(in), getUuid(in), in.getInt(), in.getInt(), in.getInt(),
                in.getLong(), in.getInt(), in.getInt());
            byte[][] before = new byte[SIZE][];
            long total = 0;
            for (int i = 0; i < SIZE; i++) {
                before[i] = read(in, ITEM_MAX, true);
                if (before[i] != null) total += before[i].length;
                if (total > MENU_MAX) throw new IOException("Oversized machine menu");
            }
            var receipt = new DankMachineTransferReceipt(identity, before, read(in, ITEM_MAX, false),
                read(in, ITEM_MAX, false), read(in, REGISTRY_MAX, false), read(in, REGISTRY_MAX, false));
            if (in.hasRemaining()) throw new IOException("Trailing machine receipt bytes");
            return receipt;
        } catch (IllegalArgumentException | java.nio.BufferUnderflowException ex) {
            throw new IOException("Malformed machine receipt", ex);
        }
    }

    private static void put(ByteBuffer out, byte[] value) {
        out.putInt(value == null ? -1 : value.length);
        if (value != null) out.put(value);
    }
    private static byte[] read(ByteBuffer in, int max, boolean nullable) throws IOException {
        int n = in.getInt();
        if (nullable && n == -1) return null;
        if (n <= 0 || n > max || n > in.remaining()) throw new IOException("Invalid machine image size");
        byte[] value = new byte[n]; in.get(value); return value;
    }
    private static byte[] copy(byte[] value, int max) {
        if (value == null || value.length == 0 || value.length > max) {
            throw new IllegalArgumentException("Invalid machine image size");
        }
        return value.clone();
    }
    private static void putUuid(ByteBuffer out, UUID value) {
        out.putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits());
    }
    private static UUID getUuid(ByteBuffer in) { return new UUID(in.getLong(), in.getLong()); }
    private static byte[] hash(byte[] value, int length) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(value, 0, length); return md.digest();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
