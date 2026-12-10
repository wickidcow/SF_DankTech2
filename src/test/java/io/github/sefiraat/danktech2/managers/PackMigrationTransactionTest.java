package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

class PackMigrationTransactionTest {
    @Test
    void verifiesPairedWriteAndFailureBoundaries(@TempDir Path root) throws Exception {
        PackMigrationTransactionChecks.run(root);
    }
}
