package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.junit.jupiter.api.Assertions.*;

class RegistryBeforeImageTest {
    @TempDir Path directory;

    @Test
    void exactEvidenceIsDefensiveAndChangedBytesOrFileIdentityDefer() throws Exception {
        Path file = directory.resolve("dank_packs.yml");
        Files.writeString(file, "'9223372036854775807':\n  last_user: Owner Ω\n");
        byte[] before = Files.readAllBytes(file);
        var captured = RegistryBeforeImage.capture(file);
        assertArrayEquals(before, captured.bytes());
        assertTrue(captured.contents().contains("Ω"));
        captured.bytes()[0] = 0;
        assertArrayEquals(before, captured.bytes());
        assertTrue(captured.stillMatches(file));
        Files.writeString(file, "changed");
        assertFalse(captured.stillMatches(file));
        Path replacement = directory.resolve("replacement");
        Files.write(replacement, before);
        Files.move(replacement, file, StandardCopyOption.REPLACE_EXISTING);
        assertFalse(captured.stillMatches(file));
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void rejectsMissingNonRegularSymlinkMalformedAndOversizedWithoutWriting() throws Exception {
        Path file = directory.resolve("dank_packs.yml");
        assertThrows(IOException.class, () -> RegistryBeforeImage.capture(file));
        assertThrows(IOException.class, () -> RegistryBeforeImage.capture(directory));
        byte[] malformed = {(byte) 0xff};
        Files.write(file, malformed);
        assertThrows(IOException.class, () -> RegistryBeforeImage.capture(file));
        assertArrayEquals(malformed, Files.readAllBytes(file));
        try (var output = new RandomAccessFile(file.toFile(), "rw")) {
            output.setLength(RegistryBeforeImage.MAX_BYTES + 1L);
        }
        assertThrows(IOException.class, () -> RegistryBeforeImage.capture(file));
        assertEquals(RegistryBeforeImage.MAX_BYTES + 1L, Files.size(file));
        Path link = directory.resolve("link.yml");
        Files.createSymbolicLink(link, file.getFileName());
        assertThrows(IOException.class, () -> RegistryBeforeImage.capture(link));
        assertTrue(Files.isSymbolicLink(link));
    }
}
