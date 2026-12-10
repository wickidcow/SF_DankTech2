package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

final class RegistryAtomicReplacementChecks {
    private RegistryAtomicReplacementChecks() {}
    private static int checks;
    interface Action { void run() throws Exception; }
    private static void reject(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected refusal");
    }
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Replacement invariant " + checks);
        checks++;
    }
    static void run(Path root) throws Exception {
        checks = 0;
        Path target = root.resolve("dank_packs.yml");
        byte[] before = "123:\n  last_user: player\n  item: before\n".getBytes(StandardCharsets.UTF_8);
        byte[] after = "123:\n  last_user: player\n  item: after\n".getBytes(StandardCharsets.UTF_8);
        byte[] foreign = "foreign: value\n".getBytes(StandardCharsets.UTF_8);
        RegistryAtomicReplacement.CustodyCheck held = () -> {};
        Files.write(target, before);
        var mode = PosixFilePermissions.fromString("rw-r-----");
        Files.setPosixFilePermissions(target, mode);
        reject(() -> RegistryAtomicReplacement.replace(root, foreign, after, held));
        reject(() -> RegistryAtomicReplacement.replace(root, before, before, held));
        reject(() -> RegistryAtomicReplacement.replace(root, before, new byte[] {(byte) 0xff}, held));
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, null));
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, () -> { throw new IOException("No custody"); }));
        check(Arrays.equals(before, Files.readAllBytes(target)));
        Path link = root.resolve("hardlink");
        Files.createLink(link, target);
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, held));
        check(Arrays.equals(before, Files.readAllBytes(link)));
        Files.delete(link);
        var xattrs = Files.getFileAttributeView(target, java.nio.file.attribute.UserDefinedFileAttributeView.class);
        if (xattrs != null) {
            xattrs.write("migration-test", java.nio.ByteBuffer.wrap(new byte[] {42}));
            reject(() -> RegistryAtomicReplacement.replace(root, before, after, held));
            check(xattrs.list().contains("migration-test"));
            xattrs.delete("migration-test");
        }
        Path alias = root.resolve("alias");
        Files.createSymbolicLink(alias, root);
        reject(() -> RegistryAtomicReplacement.replace(alias, before, after, held));
        Files.delete(alias);
        Files.move(target, link);
        Files.createSymbolicLink(target, link);
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, held));
        check(Files.isSymbolicLink(target) && Arrays.equals(before, Files.readAllBytes(link)));
        Files.delete(target);
        Files.move(link, target);
        var calls = new AtomicInteger();
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, () -> {
            if (calls.incrementAndGet() == 2) Files.write(target, foreign);
        }));
        check(Arrays.equals(foreign, Files.readAllBytes(target)));
        Files.write(target, before);
        calls.set(0);
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, () -> {
            if (calls.incrementAndGet() == 2) {
                Files.move(target, link);
                Files.write(target, before);
                Files.setPosixFilePermissions(target, mode);
            }
        }));
        check(Arrays.equals(before, Files.readAllBytes(target)));
        check(Arrays.equals(before, Files.readAllBytes(link)));
        Files.delete(link);
        calls.set(0);
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, () -> {
            if (calls.incrementAndGet() == 2) throw new IOException("Lost custody before publication");
        }));
        check(Arrays.equals(before, Files.readAllBytes(target)));
        calls.set(0);
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, () -> {
            if (calls.incrementAndGet() == 3) throw new IOException("Lost custody after publication");
        }));
        check(Arrays.equals(after, Files.readAllBytes(target)));
        reject(() -> RegistryAtomicReplacement.replace(root, before, after, held));
        check(Arrays.equals(after, Files.readAllBytes(target)));
        // Explicit inverse fixture only, not automatic replay/rollback.
        RegistryAtomicReplacement.replace(root, after, before, held);
        check(Arrays.equals(before, Files.readAllBytes(target)));
        RegistryAtomicReplacement.replace(root, before, after, held);
        check(Arrays.equals(after, Files.readAllBytes(target)));
        check(Files.getPosixFilePermissions(target).equals(mode));
        try (var entries = Files.list(root)) { check(entries.count() == 1); }
    }
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]));
        System.out.println("DANK_REGISTRY_ATOMIC_PASS controls=" + checks);
    }
}
