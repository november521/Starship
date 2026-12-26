package probe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;
import java.util.jar.JarFile;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@Mod("starshipcheck")
public class InstalledCheck {
    static final ResourceLocation CABIN = ResourceLocation.fromNamespaceAndPath("starship", "test_cabin");
    static String hash;
    public InstalledCheck() throws IOException {
        // Fail during mod loading, before a dedicated game server has bound any socket.
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isDedicatedServer()) {
            var props = new Properties();
            try (var in = Files.newInputStream(Path.of("server.properties"))) {
                props.load(in);
            }
            check("127.0.0.1".equals(props.getProperty("server-ip"))
                    && "0".equals(props.getProperty("server-port"))
                    && "true".equals(props.getProperty("online-mode"))
                    && "false".equals(props.getProperty("enable-rcon"))
                    && "false".equals(props.getProperty("enable-query"))
                    && "Starship-Local-Probe".equals(props.getProperty("level-name")), "Unsafe test server");
        }
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try { start(e); } catch (Exception failure) { throw new IllegalStateException(failure); }
        });
    }
    static void check(boolean condition, String details) {
        if (!condition) throw new IllegalStateException(details);
    }
    static void start(ServerStartedEvent event) throws Exception {
        var file = ModList.get().getModFileById("starship").getFile().getFilePath().toRealPath();
        check(Files.isSameFile(file, Path.of("mods", System.getProperty("probe.name"))), "not from mods/ " + file);
        hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        check(hash.equals(System.getProperty("probe.sha256")), "Unexpected installed binary");
        try (var jar = new JarFile(file.toFile())) {
            check(jar.stream().noneMatch(e -> e.getName().contains("Smoke") || e.getName().contains("MachineBench")), "tests bundled");
        }
        System.out.println("G0 JAR " + file + " hash " + hash);
        check(BuiltInRegistries.ENTITY_TYPE.getOptional(CABIN).isPresent(), "test cabin not found");
        var server = event.getServer();
        var commands = server.getCommands().getDispatcher().getRoot().getChild("starship").getChild("g0");
        check(commands.getChild("spawn") != null && commands.getChild("hangar") != null && commands.getChild("help") != null, "g0 not registered");
        if (server.isDedicatedServer()) {
            check(server.getWorldData().getLevelName().equals("Starship-Local-Probe"), "wrong test");
            check(server.getLocalIp().equals("127.0.0.1") && server.getPort() == 0, "Non-local server");
            Files.writeString(Path.of("result.txt"), "PASS installed JAR dedicated launch, registration and commands " + hash);
            server.halt(false);
        }
    }
}
