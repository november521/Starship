package dev.starship;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.io.IOException;
import java.util.jar.JarFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** Check the actual distribution. A misplaced source folder must not silently bypass the rules. */
class ArchitectureTest {
    private static JavaClasses mod;

    @BeforeAll static void readArtifact() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.jar"))) {
            mod = new ClassFileImporter().importJar(jar);
        }
    }

    @Test void simulationUsesOnlyTheJdk() {
        classes().that().resideInAPackage("dev.starship.core..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "dev.starship.core..")
                .check(mod);
    }

    @Test void dedicatedServerCodeNeverLinksClientClasses() {
        noClasses().that().resideOutsideOfPackage("dev.starship.client..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.starship.client..", "net.minecraft.client..", "com.mojang.blaze3d..",
                        "net.neoforged.neoforge.client..", "org.lwjgl..")
                .check(mod);
    }

    @Test void cruiseOnlyUsesGeometryAndTheJdkAndCannotCoupleBackIntoTheCore() {
        classes().that().resideInAPackage("dev.starship.cruise..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", "dev.starship.cruise..", "dev.starship.core.geometry..").check(mod);
        noClasses().that().resideInAPackage("dev.starship.core..")
                .should().dependOnClassesThat().resideInAPackage("dev.starship.cruise..").check(mod);
        noClasses().that().resideInAPackage("dev.starship.navigation..")
                .should().dependOnClassesThat().resideInAnyPackage("dev.starship.ship..",
                        "dev.starship.command..", "dev.starship.network..", "dev.starship.storage..").check(mod);
    }

    @Test void worldAndStorageAdaptersHaveNoUpstreamDependencies() {
        noClasses().that().resideInAnyPackage("dev.starship.storage..", "dev.starship.platform..")
                .should().dependOnClassesThat().resideInAnyPackage("dev.starship", "dev.starship.ship..",
                        "dev.starship.network..", "dev.starship.command..").check(mod);
        noClasses().that().resideInAPackage("dev.starship.ship..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.starship", "dev.starship.network..", "dev.starship.command..").check(mod);
    }

    @Test void deckDefinitionsStayIndependentOfLiveShipsAndGameState() {
        String definitions = "dev\\.starship\\.cabin\\.(CabinPlan|\\w+Deck|\\w+Skin|\\w+Helm)(\\$.*)?";
        noClasses().that().haveNameMatching(definitions)
                .should().dependOnClassesThat().resideInAnyPackage("net.minecraft..", "net.neoforged..")
                .orShould().dependOnClassesThat().haveNameMatching(
                        "dev\\.starship\\.cabin\\.(CabinEntity|CabinInput|NavIntent|CabinDelta|BreakDelta|CargoDelta)(\\$.*)?")
                .check(mod);
        // The existing Daylight exit search still reads CrewDelta.LIMIT.
        noClasses().that().haveNameMatching(definitions)
                .and().doNotHaveFullyQualifiedName("dev.starship.cabin.DaylightDeck")
                .should().dependOnClassesThat().haveFullyQualifiedName("dev.starship.cabin.CrewDelta")
                .check(mod);
    }

    @Test void genericConsoleControlsDoNotReadWorldOrCrewState() {
        noClasses().that().resideInAPackage("dev.starship.client.ui..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "net.minecraft.world.level..", "net.minecraft.client.multiplayer..", "net.minecraft.client.player..")
                .check(mod);
        noClasses().that().resideInAPackage("dev.starship.client.ui..")
                .and().doNotHaveFullyQualifiedName("dev.starship.client.ui.HullPlot")
                .should().dependOnClassesThat().resideInAPackage("dev.starship.cabin..")
                .check(mod);
    }

    @Test void packagesHaveNoCycles() {
        slices().matching("dev.starship.(*)..").should().beFreeOfCycles().check(mod);
        slices().matching("dev.starship.core.(*)..").should().beFreeOfCycles().check(mod);
    }

    @Test void testCabinIsAnOptInAdapterAndTheSpaceSolverStaysIndependent() {
        classes().that().resideInAPackage("dev.starship.space..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..", "dev.starship.space..", "dev.starship.core.geometry..").check(mod);
        noClasses().that().resideInAnyPackage("dev.starship.ship..", "dev.starship.navigation..",
                        "dev.starship.storage..", "dev.starship.platform..")
                .should().dependOnClassesThat().resideInAPackage("dev.starship.cabin..").check(mod);
        noClasses().that().resideInAPackage("dev.starship.cabin..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.starship", "dev.starship.command..", "dev.starship.network..").check(mod);
    }

    @Test void flightAndInteriorRemainIndependent() {
        noClasses().that().resideInAPackage("dev.starship.core.flight..")
                .should().dependOnClassesThat().resideInAPackage("dev.starship.core.interior..").check(mod);
        noClasses().that().resideInAPackage("dev.starship.core.interior..")
                .should().dependOnClassesThat().resideInAPackage("dev.starship.core.flight..").check(mod);
        classes().that().resideInAPackage("dev.starship.core.geometry..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "dev.starship.core.geometry..")
                .check(mod);
    }
}
