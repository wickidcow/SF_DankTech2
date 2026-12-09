package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.util.Arrays;

final class PlayerInventoryImageChecks {
    @FunctionalInterface interface Checked { void run() throws IOException; }
    private static void refused(Checked check) throws IOException {
        try { check.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    static int run() throws IOException {
        int count = 0;
        byte[][] raw = new byte[41][];
        for (int i = 0; i < raw.length; i++) raw[i] = new byte[]{(byte)i, 1};
        PlayerInventoryImage before = new PlayerInventoryImage(raw, 3);
        for (int target : new int[]{0, 35, 40}) {
            byte[] old = raw[target].clone(), after = new byte[]{99, 1};
            var changed = before.replacement(target, old, after);
            byte[][] expected = raw.clone(); expected[target] = after.clone();
            changed.requireExact(new PlayerInventoryImage(expected, 3)); count++;
            for (int i = 0; i < 41; i++) {
                byte[][] foreign = expected.clone(); foreign[i] = new byte[]{100, 2};
                refused(() -> changed.requireExact(new PlayerInventoryImage(foreign, 3))); count++;
            }
            refused(() -> changed.requireExact(new PlayerInventoryImage(expected, 4))); count++;
            old[0] = 100; after[0] = 100;
            changed.requireExact(new PlayerInventoryImage(expected, 3)); count++;
            if (!Arrays.equals(before.selected(target), raw[target])) throw new AssertionError("Before changed"); count++;
        }
        raw[0][0] = 120;
        byte[] selected = before.selected(0); selected[0] = 121;
        if (!Arrays.equals(before.selected(0), new byte[]{0, 1})) throw new AssertionError("Aliased snapshot"); count++;
        refused(() -> before.replacement(36, new byte[]{36,1}, new byte[]{99})); count++;
        refused(() -> before.replacement(0, new byte[]{120,1}, new byte[]{99})); count++;
        refused(() -> before.replacement(0, new byte[]{0,1}, new byte[]{0,1})); count++;
        refused(() -> new PlayerInventoryImage(new byte[42][], 0)); count++;
        refused(() -> new PlayerInventoryImage(new byte[41][], 9)); count++;
        refused(() -> new PlayerInventoryImage(new byte[41][], 0).selected(40)); count++;
        byte[][] malformed = new byte[41][]; malformed[0] = new byte[0];
        refused(() -> new PlayerInventoryImage(malformed, 0)); count++;
        return count;
    }
    public static void main(String[] args) throws IOException { System.out.println("DANK_PLAYER_IMAGE_PASS checks=" + run()); }
}
