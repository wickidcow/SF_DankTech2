package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

final class DankMachineTransferReceiptChecks {
    private static int checks;
    private static final int IN = DankMachineTransferReceipt.INPUT, OUT = DankMachineTransferReceipt.OUTPUT;
    private static byte[] b(int n) { return new byte[]{(byte) n}; }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Machine transfer receipt check " + checks);
        checks++;
    }
    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void refuses(Action action) throws Exception {
        try { action.run(); } catch (IOException | IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("Unexpected acceptance at " + checks);
    }
    static void run() throws Exception {
        checks = 0;
        var id = new DankMachineTransferReceipt.Identity(new UUID(1,2), new UUID(3,4), -100, -64, 999,
            Long.MAX_VALUE - 7, 8, 64);
        byte[][] menu = new byte[45][];
        menu[IN] = b(1); menu[0] = b(2); menu[44] = b(3);
        var receipt = new DankMachineTransferReceipt(id, menu, b(4), b(5), b(6), b(7));
        byte[] encoded = receipt.encode(), digest = receipt.digest();
        var restored = DankMachineTransferReceipt.decode(encoded);
        restored.requireBinding(id, digest);
        check(Arrays.equals(encoded, restored.encode()));
        check(Arrays.deepEquals(menu, restored.menuBefore()));
        check(Arrays.equals(b(4), restored.menuAfter()[IN]));
        check(Arrays.equals(b(5), restored.menuAfter()[OUT]));
        menu[0][0] = 99; restored.menuBefore()[0][0] = 98;
        restored.menuAfter()[IN][0] = 97; restored.registryAfter()[0] = 96;
        check(Arrays.equals(encoded, restored.encode()));
        check(Arrays.equals(encoded, receipt.encode()));
        var stages = DankMachineTransferReceipt.Stage.values();
        for (int mask = 0; mask < 16; mask++) {
            byte[][] actual = restored.menuBefore();
            if ((mask & 1) != 0) actual[IN] = b(4);
            if ((mask & 2) != 0) actual[OUT] = b(5);
            byte[] memory = b((mask & 4) != 0 ? 7 : 6), disk = b((mask & 8) != 0 ? 7 : 6);
            var s = restored.classify(actual, memory, disk);
            check(s.input() == stages[mask & 1]); check(s.output() == stages[(mask >> 1) & 1]);
            check(s.memory() == stages[(mask >> 2) & 1]); check(s.disk() == stages[(mask >> 3) & 1]);
            check(!s.conflict()); check(s.allBefore() == (mask == 0)); check(s.allAfter() == (mask == 15));
            for (int i = 0; i < 45; i++) {
                byte[][] changed = actual.clone(); changed[i] = b(100);
                var foreign = restored.classify(changed, memory, disk);
                check(foreign.conflict() && !foreign.allBefore() && !foreign.allAfter());
            }
            check(restored.classify(actual, b(100), disk).conflict());
            check(restored.classify(actual, memory, b(100)).conflict());
        }
        check(restored.classify(new byte[44][], b(6), b(6)).conflict());
        refuses(() -> restored.requireBinding(new DankMachineTransferReceipt.Identity(id.operation(), id.world(),
            id.x(), id.y(), id.z()+1, id.packId(), id.slot(), id.moved()), digest));
        refuses(() -> restored.requireBinding(id, new byte[32]));
        for (int i = 0; i < encoded.length; i++) {
            byte[] corrupt = encoded.clone(); corrupt[i] ^= 1;
            refuses(() -> DankMachineTransferReceipt.decode(corrupt));
            byte[] truncated = Arrays.copyOf(encoded, i);
            refuses(() -> DankMachineTransferReceipt.decode(truncated));
        }
        // A valid checksum cannot make malformed lengths, magic, or an occupied output valid.
        for (int offset : new int[]{0, 64, 69, 73}) {
            byte[] forged = encoded.clone(); ByteBuffer.wrap(forged).putInt(offset, Integer.MAX_VALUE);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(forged, forged.length-32));
            System.arraycopy(hash, 0, forged, forged.length-32, 32);
            refuses(() -> DankMachineTransferReceipt.decode(forged));
        }
        byte[][] occupied = restored.menuBefore(); occupied[OUT] = b(10);
        refuses(() -> new DankMachineTransferReceipt(id, occupied, b(4), b(5), b(6), b(7)));
        refuses(() -> new DankMachineTransferReceipt(id, restored.menuBefore(), b(1), b(5), b(6), b(7)));
        refuses(() -> new DankMachineTransferReceipt(id, restored.menuBefore(), b(4), b(5), b(6), b(6)));
        refuses(() -> new DankMachineTransferReceipt(id, restored.menuBefore(), new byte[0], b(5), b(6), b(7)));
        refuses(() -> new DankMachineTransferReceipt(id, restored.menuBefore(), new byte[1024*1024+1], b(5), b(6), b(7)));
        byte[][] huge = restored.menuBefore(); for (int i = 0; i < 17; i++) huge[i] = new byte[1024*1024];
        huge[OUT] = null; huge[17] = new byte[1024*1024]; huge[18] = new byte[1024*1024];
        refuses(() -> new DankMachineTransferReceipt(id, huge, b(4), b(5), b(6), b(7)));
        System.out.println(checks + " machine transfer receipt checks passed");
    }
    public static void main(String[] args) throws Exception { run(); }
}
