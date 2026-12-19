package com.cartati.switching.clearing;

import java.nio.file.Files;
import java.nio.file.Path;

final class ClearingContractFiles {

    private ClearingContractFiles() {}

    /** CONTRACTS_DIR (CI, tag des contrats) ou ../cartati-platform/contracts en local. Un contrat absent FAIT ÉCHOUER le test. */
    static Path path(String fileName) {
        String dir = System.getenv("CONTRACTS_DIR");
        Path base = (dir != null && !dir.isBlank()) ? Path.of(dir) : Path.of("..", "..", "..", "cartati-platform", "contracts");
        Path file = base.resolve(fileName).toAbsolutePath().normalize();
        if (!Files.exists(file)) {
            throw new IllegalStateException("Contract not found: " + file + " (set CONTRACTS_DIR)");
        }
        return file;
    }
}
