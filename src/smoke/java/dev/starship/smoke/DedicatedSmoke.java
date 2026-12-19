package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.ProfileFleet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Dedicated dist classloading and registry check. No client references. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.DEDICATED_SERVER)
public final class DedicatedSmoke {
    private static final String[] MODES = {"shell", "empty", "active", "four"};
    private static final TicketType<Integer> CONTROL = TicketType.create("starship:profile", Integer::compare);
    private static final long[] TICKS = new long[2400];
    private static int step = -200, mode;
    private static boolean profiling;
    private static long start;

    @SubscribeEvent public static void started(ServerStartedEvent event) throws IOException {
        if (!Boolean.getBoolean("starship.serverSmoke")) return;
        var server = event.getServer();
        if (!server.getWorldData().getLevelName().equals("g0-test-only")) throw new IllegalStateException();
        var ship = Starship.CABIN.get().create(server.overworld());
        if (ship == null || server.levelKeys().stream().noneMatch(key -> key.location().toString().equals("starship:workshop")))
            throw new IllegalStateException("G0 registration");
        if (Boolean.getBoolean("starship.serverProfile")) {
            server.overworld().getChunkSource().addRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
            Files.writeString(Path.of("timings.txt"), "G0 dedicated 20 Hz, 1200 warmup + 3 x 2400 ticks per condition\n");
            profiling = true;
            return;
        }
        Files.writeString(Path.of("result.txt"), "PASS dedicated startup and cabin registry");
        server.halt(false);
    }

    @SubscribeEvent public static void begin(ServerTickEvent.Pre event) {
        if (!profiling) return;
        start = System.nanoTime();
        if (step < 0 || mode == 4) return;
        if (step == 0) {
            ProfileFleet.start(event.getServer().overworld(), mode);
            System.out.println("G0 dedicated warmup " + MODES[mode]);
        }
        ProfileFleet.tick();
    }

    @SubscribeEvent public static void end(ServerTickEvent.Post event) throws IOException {
        if (!profiling || start == 0) return;
        long duration = System.nanoTime() - start;
        var server = event.getServer();
        var level = server.overworld();
        if (mode == 4) {
            if (++step == 1200) {
                if (!ProfileFleet.released(level)) throw new IllegalStateException("Leaked room or arrival lease");
                profiling = false;
                Files.writeString(Path.of("result.txt"), "PASS G0 dedicated, released after 1200 ticks" + ProfileFleet.info(level));
                server.halt(false);
            }
            return;
        }
        if (step >= 1200) TICKS[(step - 1200) % 2400] = duration;
        step++;
        if (step <= 1200 || (step - 1200) % 2400 != 0) return;
        Arrays.sort(TICKS);
        String line = String.format(Locale.ROOT, "%s run=%d tickP95ms=%.4f%s%n",
                MODES[mode], (step - 1200) / 2400, TICKS[2279] / 1e6, ProfileFleet.info(level));
        System.out.print(line);
        Files.writeString(Path.of("timings.txt"), line, StandardOpenOption.APPEND);
        if (step == 8400) {
            ProfileFleet.stop(level);
            step = 0;
            if (++mode == 4) level.getChunkSource().removeRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
        }
    }
}
