package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

class PackMigrationRecoveryGateTest {
    @Test
    void refusesPendingEvidenceWithoutModification(@TempDir Path root) throws Exception {
        PackMigrationRecoveryGateChecks.run(root);
    }
}
