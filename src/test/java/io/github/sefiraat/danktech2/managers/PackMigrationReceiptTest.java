package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;

class PackMigrationReceiptTest {
    @Test
    void pairedEvidenceFailsClosedOnUnknownOrMixedState() throws Exception {
        PackMigrationReceiptChecks.main(new String[0]);
    }
}
