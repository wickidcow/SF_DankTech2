package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

/** Server-independent controls shared by the standalone probe and Maven tests. */
final class PackMigrationReceiptChecks {
    private static final UUID OP = new UUID(1, 2);
    private static final UUID PLAYER = new UUID(3, 4);
    private static final byte[] MAP = new byte[32];
    private static final byte[] P0 = {1, 2, 3};
    private static final byte[] P1 = {1, 2, 4};
    private static final byte[] R0 = {5, 6, 7};
    private static final byte[] R1 = {5, 6, 8};
    private static int checks;

    public static void main(String[] args) throws Exception {
        checks = 0;
        var receipt = make(40, P0, P1, R0, R1);
        var bytes = receipt.encode();
        var parsed = PackMigrationReceipt.decode(bytes);
        check(Arrays.equals(bytes, parsed.encode()));
        check(parsed.matches(OP, PLAYER, 40, Long.MAX_VALUE, MAP));
        check(parsed.reserve() == 2_140_000_000L && parsed.changedSlots() == 9);
        check(parsed.classify(P0, R0, R0) == PackMigrationReceipt.State.ALL_BEFORE);
        check(parsed.classify(P1, R1, R1) == PackMigrationReceipt.State.ALL_AFTER);
        check(parsed.classify(P1, R0, R0) == PackMigrationReceipt.State.PACK_AFTER_ONLY);
        check(parsed.classify(P0, R1, R1) == PackMigrationReceipt.State.REGISTRY_AFTER_ONLY);
        for (byte[] physical : new byte[][] {P0, P1, null, new byte[] {99}}) {
            check(parsed.classify(physical, R0, R1) == PackMigrationReceipt.State.CONFLICT);
            check(parsed.classify(physical, R1, R0) == PackMigrationReceipt.State.CONFLICT);
        }
        check(parsed.classify(null, R0, R0) == PackMigrationReceipt.State.CONFLICT);
        check(parsed.classify(P1, null, R1) == PackMigrationReceipt.State.CONFLICT);
        check(!parsed.matches(new UUID(0, 0), PLAYER, 40, Long.MAX_VALUE, MAP));
        check(!parsed.matches(OP, OP, 40, Long.MAX_VALUE, MAP));
        check(!parsed.matches(OP, PLAYER, 0, Long.MAX_VALUE, MAP));
        check(!parsed.matches(OP, PLAYER, 40, Long.MIN_VALUE, MAP));
        byte[] wrongMap = MAP.clone();
        wrongMap[0] = 1;
        check(!parsed.matches(OP, PLAYER, 40, Long.MAX_VALUE, wrongMap));
        for (int slot : new int[] {-1, 36, 37, 38, 39, 41, Integer.MAX_VALUE}) {
            reject(() -> make(slot, P0, P1, R0, R1));
        }
        for (int slot : new int[] {0, 35, 40}) check(make(slot, P0, P1, R0, R1).matches(OP, PLAYER, slot, Long.MAX_VALUE, MAP));
        reject(() -> make(0, P0, P0, R0, R1));
        reject(() -> make(0, P0, P1, R0, R0));
        reject(() -> make(0, new byte[0], P1, R0, R1));
        reject(() -> make(0, new byte[1024 * 1024 + 1], P1, R0, R1));
        byte[] original = P0.clone();
        var immutable = make(0, original, P1, R0, R1);
        original[0] = 99;
        immutable.packBefore()[0] = 99;
        immutable.registryAfter()[0] = 99;
        check(immutable.classify(P0, R0, R0) == PackMigrationReceipt.State.ALL_BEFORE);
        check(immutable.classify(P1, R1, R1) == PackMigrationReceipt.State.ALL_AFTER);
        for (int position : new int[] {0, 5, 80, 92, bytes.length - 33, bytes.length - 1}) {
            byte[] corrupt = bytes.clone();
            corrupt[position] ^= 1;
            reject(() -> PackMigrationReceipt.decode(corrupt));
        }
        for (int size : new int[] {0, 1, 32, bytes.length - 1}) {
            reject(() -> PackMigrationReceipt.decode(Arrays.copyOf(bytes, size)));
        }
        reject(() -> PackMigrationReceipt.decode(null));
        for (int invalidLength : new int[] {-1, 0, Integer.MAX_VALUE, 1024 * 1024 + 1}) {
            byte[] forged = bytes.clone();
            ByteBuffer.wrap(forged).putInt(92, invalidLength);
            rehash(forged);
            reject(() -> PackMigrationReceipt.decode(forged));
        }
        byte[] trailing = Arrays.copyOf(bytes, bytes.length + 1);
        rehash(trailing);
        reject(() -> PackMigrationReceipt.decode(trailing));
        byte[] wrongMagic = bytes.clone();
        wrongMagic[0] ^= 1;
        rehash(wrongMagic);
        reject(() -> PackMigrationReceipt.decode(wrongMagic));
        byte[] wrongSlot = bytes.clone();
        ByteBuffer.wrap(wrongSlot).putInt(36, 39);
        rehash(wrongSlot);
        reject(() -> PackMigrationReceipt.decode(wrongSlot));
        System.out.println("DANK_RECEIPT_PASS checks=" + checks);
    }

    private static PackMigrationReceipt make(int slot, byte[] p0, byte[] p1, byte[] r0, byte[] r1) {
        return new PackMigrationReceipt(OP, PLAYER, slot, Long.MAX_VALUE, MAP,
                2_140_000_000L, 9, p0, p1, r0, r1);
    }

    private static void rehash(byte[] bytes) throws Exception {
        int end = bytes.length - 32;
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(bytes, end));
        System.arraycopy(hash, 0, bytes, end, hash.length);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Receipt control " + (checks + 1));
        checks++;
    }

    private static void reject(Action action) throws Exception {
        try {
            action.run();
        } catch (IllegalArgumentException | IOException expected) {
            checks++;
            return;
        }
        throw new AssertionError("Unexpected receipt admission " + (checks + 1));
    }

    @FunctionalInterface
    private interface Action { void run() throws Exception; }
}
