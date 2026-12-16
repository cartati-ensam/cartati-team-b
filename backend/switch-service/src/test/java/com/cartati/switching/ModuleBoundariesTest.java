package com.cartati.switching;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * switch-service holds two modules (ADR-0004): routing (P3 Azar) and clearing (P4 Safia). A module reaches the other only through its
 * service package, so each one can change safely and could become a separate service again.
 */
class ModuleBoundariesTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.cartati.switching");

    private static final String[] INTERNALS = {"repository", "domain", "web", "client", "messaging"};

    @Test
    void clearingUsesTheOtherModuleOnlyThroughItsServices() {
        onlyThroughServices("clearing", "routing");
    }

    @Test
    void routingUsesTheOtherModuleOnlyThroughItsServices() {
        onlyThroughServices("routing", "clearing");
    }

    @Test
    void sharedCodeDependsOnNoModule() {
        noClasses().that().resideInAPackage("..switching.shared..")
                .should().dependOnClassesThat().resideInAnyPackage("..switching.routing..", "..switching.clearing..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    private static void onlyThroughServices(String from, String to) {
        String[] forbidden = new String[INTERNALS.length];
        for (int i = 0; i < INTERNALS.length; i++) {
            forbidden[i] = "..switching." + to + "." + INTERNALS[i] + "..";
        }
        noClasses().that().resideInAPackage("..switching." + from + "..")
                .should().dependOnClassesThat().resideInAnyPackage(forbidden)
                .because("a module reads another one through its service package only")
                .allowEmptyShould(true)   // a module may have no code yet
                .check(CLASSES);
    }
}
