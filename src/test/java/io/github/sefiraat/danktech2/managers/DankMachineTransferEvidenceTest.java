package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;

class DankMachineTransferEvidenceTest {
    @Test void exactImagesAndMixedStates() throws Exception { DankMachineTransferReceiptChecks.run(); }
    @Test void durablePendingJournal() throws Exception { DankMachineTransferJournalChecks.run(); }
}
