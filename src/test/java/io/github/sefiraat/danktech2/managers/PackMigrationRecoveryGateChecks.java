package io.github.sefiraat.danktech2.managers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

final class PackMigrationRecoveryGateChecks {
    private PackMigrationRecoveryGateChecks() {}
    private static int checks;
    private static void check(boolean result) {
        if (!result) throw new AssertionError("Recovery gate check " + checks);
        checks++;
    }
    interface Action { void run() throws Exception; }
    private static void reject(Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected recovery refusal");
    }
    static void run(Path root) throws Exception {
        checks = 0;
        Path fresh = root.resolve("fresh");
        PackMigrationRecoveryGate.requireClear(fresh);
        check(!Files.exists(fresh));
        Path data = Files.createDirectory(root.resolve("data"));
        Path journal = PackMigrationRecoveryGate.journal(data);
        PackMigrationRecoveryGate.requireClear(data);
        check(!Files.exists(journal));
        Files.createDirectory(journal);
        PackMigrationRecoveryGate.requireNewOperation(data, journal);
        reject(() -> PackMigrationRecoveryGate.requireNewOperation(data, root.resolve("elsewhere")));
        Path registry = Files.write(data.resolve("dank_packs.yml"), new byte[]{1, 2, 3});
        Path partial = Files.write(journal.resolve(".partial"), new byte[]{9, 8});
        reject(() -> PackMigrationRecoveryGate.requireClear(data));
        reject(() -> PackMigrationRecoveryGate.requireNewOperation(data, journal));
        check(Arrays.equals(Files.readAllBytes(partial), new byte[]{9, 8}));
        check(Arrays.equals(Files.readAllBytes(registry), new byte[]{1, 2, 3}));
        Files.delete(partial);
        Path unexpected = Files.createDirectory(journal.resolve("unexpected"));
        reject(() -> PackMigrationRecoveryGate.requireClear(data));
        check(Files.isDirectory(unexpected));
        Files.delete(unexpected);
        Files.delete(journal);
        Files.write(journal, new byte[]{7});
        reject(() -> PackMigrationRecoveryGate.requireClear(data));
        check(Arrays.equals(Files.readAllBytes(journal), new byte[]{7}));
        Files.delete(journal);
        Path other = Files.createDirectory(root.resolve("other"));
        Files.createSymbolicLink(journal, other);
        reject(() -> PackMigrationRecoveryGate.requireClear(data));
        check(Files.isSymbolicLink(journal));
        Files.delete(journal);
        Files.createSymbolicLink(journal, root.resolve("missing"));
        reject(() -> PackMigrationRecoveryGate.requireClear(data));
        check(Files.isSymbolicLink(journal));
        Files.delete(journal);
        PackMigrationRecoveryGate.requireClear(data);
        check(Arrays.equals(Files.readAllBytes(registry), new byte[]{1, 2, 3}));
    }
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]));
        System.out.println("DANK_RECOVERY_GATE_PASS checks=" + checks);
    }
}
