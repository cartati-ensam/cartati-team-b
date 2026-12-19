package com.cartati.fraud.token.web;

import java.nio.file.Files;
import java.nio.file.Path;

final class ContractFiles {

    private ContractFiles() {}

    /** CONTRACTS_DIR (CI, tag contracts-sprint-2) ou ../cartati-platform/contracts en local. Un contrat absent fait ÉCHOUER le test. */
    static String specUrl(String fileName) {
        String dir = System.getenv("CONTRACTS_DIR");
        Path base = (dir != null && !dir.isBlank())
            ? Path.of(dir)
            : Path.of("..", "..", "..", "cartati-platform", "contracts");
        Path spec = base.resolve(fileName).toAbsolutePath().normalize();
        if (!Files.exists(spec)) {
            throw new IllegalStateException("Contract not found: " + spec + " (set CONTRACTS_DIR)");
        }
        return spec.toUri().toString();
    }
}
