package io.github.sefiraat.danktech2.managers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RegistryAtomicReplacementTest {
    @Test
    void conditionalDiskReplacement(@TempDir Path directory) throws Exception {
        Path root = directory.toRealPath();
        if (Files.getFileStore(root).supportsFileAttributeView("posix")
                && Files.getFileStore(root).supportsFileAttributeView("unix")) {
            RegistryAtomicReplacementChecks.run(root);
        } else {
            Path registry = root.resolve("dank_packs.yml");
            byte[] before = {65};
            Files.write(registry, before);
            assertThrows(IOException.class, () -> RegistryAtomicReplacement.replace(root,
                    before, new byte[] {66}, () -> {}));
            assertArrayEquals(before, Files.readAllBytes(registry));
        }
    }
}
