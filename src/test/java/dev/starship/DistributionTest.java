package dev.starship;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DistributionTest {
    private static String read(JarFile jar, String path) throws IOException {
        var entry = jar.getJarEntry(path);
        assertNotNull(entry, path);
        try (var stream = jar.getInputStream(entry)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void jarIncludesAllProductionLayersAndNoTestOrBundledLibraryClasses() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.jar"))) {
            for (String path : Set.of("dev/starship/Starship.class", "dev/starship/ship/ShipEntity.class",
                    "dev/starship/space/motion/SpaceMotion.class", "dev/starship/space/cabin/Deck.class",
                    "dev/starship/cabin/CabinEntity.class", "dev/starship/client/CabinRenderer.class",
                    "data/starship/dimension/workshop.json", "dev/starship/cruise/TransferRoster.class",
                    "dev/starship/cabin/mixin/FurnaceAccess.class", "dev/starship/client/mixin/CabinMovement.class",
                    "starship.cabin.mixins.json", "starship.client.mixins.json",
                    "dev/starship/cruise/Voyage.class", "dev/starship/navigation/CruiseController.class",
                    "dev/starship/platform/ArrivalTickets.class", "dev/starship/client/CruiseHud.class",
                    "dev/starship/network/CruiseProtocol.class", "dev/starship/command/CruiseCommands.class",
                    "dev/starship/core/simulation/ShipSimulation.class", "dev/starship/client/ClientEvents.class",
                    "dev/starship/client/ShipRenderer.class", "dev/starship/core/design/daylight.properties",
                    "dev/starship/core/design/GungnirSpec.class", "assets/starship/models/gungnir.bin.gz",
                    "dev/starship/core/design/gungnir.properties", "assets/starship/textures/entity/gungnir.png",
                    "dev/starship/client/HullMesh.class", "assets/starship/models/daylight.bin.gz")) {
                assertNotNull(jar.getJarEntry(path), path);
            }
            jar.stream().map(entry -> entry.getName()).forEach(name -> {
                assertFalse(name.contains("/smoke/") || name.contains("/ProfileFleet") || name.endsWith("Test.class")
                        || name.endsWith(".jar") || name.endsWith(".java")
                        || (name.endsWith(".class") && !name.startsWith("dev/starship/")), name);
            });
            String metadata = read(jar, "META-INF/neoforge.mods.toml");
            assertTrue(metadata.contains("modId=\"starship\""));
            assertTrue(metadata.contains("starship.client.mixins.json"));
            assertTrue(metadata.contains("starship.cabin.mixins.json"));
            assertTrue(metadata.contains("白昼号"));
            assertTrue(metadata.contains("version=\"" + System.getProperty("starship.version") + "\""));
            assertFalse(metadata.contains("${"));
        }
    }

    @Test void jarShipsTheRepositoryLicenseAndDeclaresMit() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.jar"))) {
            var license = Files.readString(Path.of(System.getProperty("starship.license")));
            assertTrue(license.startsWith("MIT License"));
            assertEquals(license, read(jar, "META-INF/LICENSE"));
            assertTrue(read(jar, "META-INF/neoforge.mods.toml").contains("license=\"MIT\""));
        }
    }

    @Test void translationsHaveTheSameNonEmptyKeys() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.jar"))) {
            var zh = JsonParser.parseString(read(jar, "assets/starship/lang/zh_cn.json")).getAsJsonObject();
            var en = JsonParser.parseString(read(jar, "assets/starship/lang/en_us.json")).getAsJsonObject();
            assertTrue(zh.has("entity.starship.daylight"));
            assertTrue(zh.has("starship.read_only"));
            assertTrue(zh.has("key.starship.cruise"));
            assertTrue(zh.has("starship.cruise.waiting"));
            assertEquals(zh.keySet(), en.keySet());
            for (String key : zh.keySet()) {
                assertFalse(zh.get(key).getAsString().isBlank(), key);
                assertFalse(en.get(key).getAsString().isBlank(), key);
            }
        }
    }
}
