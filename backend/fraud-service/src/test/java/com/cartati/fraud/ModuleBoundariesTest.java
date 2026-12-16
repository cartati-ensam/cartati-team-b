package com.cartati.fraud;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * fraud-service holds two modules (ADR-0004): detection and token (P4 Safia). A module reaches the other only through its
 * service package, so each one can change safely and could become a separate service again.
 */
class ModuleBoundariesTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.cartati.fraud");

    private static final String[] INTERNALS = {"repository", "domain", "web", "client", "messaging"};

    @Test
    void tokenUsesTheOtherModuleOnlyThroughItsServices() {
        onlyThroughServices("token", "detection");
    }

    @Test
    void detectionUsesTheOtherModuleOnlyThroughItsServices() {
        onlyThroughServices("detection", "token");
    }

    @Test
    void sharedCodeDependsOnNoModule() {
        noClasses().that().resideInAPackage("..fraud.shared..")
                .should().dependOnClassesThat().resideInAnyPackage("..fraud.detection..", "..fraud.token..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    private static void onlyThroughServices(String from, String to) {
        String[] forbidden = new String[INTERNALS.length];
        for (int i = 0; i < INTERNALS.length; i++) {
            forbidden[i] = "..fraud." + to + "." + INTERNALS[i] + "..";
        }
        noClasses().that().resideInAPackage("..fraud." + from + "..")
                .should().dependOnClassesThat().resideInAnyPackage(forbidden)
                .because("a module reads another one through its service package only")
                .allowEmptyShould(true)   // a module may have no code yet
                .check(CLASSES);
    }
}
