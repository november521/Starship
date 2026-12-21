package dev.starship.space;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import dev.starship.space.motion.SpaceMotion;
import java.io.IOException;
import java.util.jar.JarFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Import the entire production artifact, including any accidentally misplaced classes. */
class SpaceArchitectureTest {
    private static JavaClasses space;

    @BeforeAll static void readArtifact() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.space.jar"))) {
            assertFalse(jar.stream().anyMatch(entry -> entry.getName().endsWith(".jar")),
                    "The space library must not bundle nested libraries");
            space = new ClassFileImporter().importJar(jar);
        }
    }

    @Test void coreApiCannotExposeConstantsFromOtherLayers() {
        // Inlined constants leave no dependency for the production JAR scan to find.
        var core = new ClassFileImporter().importPackages("dev.starship.core");
        assertTrue(core.contain(Point.class) && core.contain(Pose.class));
        classes().should().resideInAPackage("dev.starship.core.geometry").check(core);
    }

    @Test void artifactContainsTheMotionEngineAndOnlySpaceClasses() {
        assertTrue(space.contain(SpaceMotion.class), "Missing SpaceMotion in the production JAR");
        classes().should().resideInAPackage("dev.starship.space..").check(space);
    }

    @Test void onlyGeometryValuesCrossTheCoreBoundary() {
        classes().should().onlyDependOnClassesThat(
                resideInAnyPackage("java..", "dev.starship.space..")
                        .or(equivalentTo(Point.class))
                        .or(equivalentTo(Box.class))
                        .or(equivalentTo(Cell.class))
                        .or(equivalentTo(Pose.class)))
                .check(space);
    }

    @Test void spacePackagesHaveNoCycles() {
        slices().matching("dev.starship.space.(*)..").should().beFreeOfCycles().check(space);
    }
}
