package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.MachineBench;
import dev.starship.cabin.MechanicalChecks;
import dev.starship.cabin.ProfileFleet;
import dev.starship.cabin.WorkshopChecks;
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
    private static boolean profiling, machines, workshop;
    private static MachineBench bench;
    private static long start;
    private static int condition;

    @SubscribeEvent public static void started(ServerStartedEvent event) throws IOException {
        if (!Boolean.getBoolean("starship.serverSmoke")) return;
        var server = event.getServer();
        if (!server.getWorldData().getLevelName().equals("g0-test-only")) throw new IllegalStateException();
        var ship = Starship.CABIN.get().create(server.overworld());
        if (ship == null || server.levelKeys().stream().noneMatch(key -> key.location().toString().equals("starship:workshop")))
            throw new IllegalStateException("G0 registration");
        if (Boolean.getBoolean("starship.serverCrew")) {
            CrewServer.start(server);
            return;
        }
        if (Boolean.getBoolean("starship.serverWorkshop")) {
            server.overworld().getChunkSource().addRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
            workshop = true;
            step = -80;
            return;
        }
        if (Boolean.getBoolean("starship.serverMachines")) {
            server.overworld().getChunkSource().addRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
            machines = true;
            step = -80;
            return;
        }
        if (Boolean.getBoolean("starship.serverProfile")) {
            server.overworld().getChunkSource().addRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
            Files.writeString(Path.of("timings.txt"), "G0 dedicated 20 Hz, 1200 warmup + 3 x 2400 ticks per condition\n");
            profiling = true;
            return;
        }
        Files.writeString(Path.of("result.txt"), "PASS dedicated startup and cabin registry");
        server.halt(false);
    }

    @SubscribeEvent public static void crew(ServerTickEvent.Post event) throws IOException {
        if (CrewServer.active()) CrewServer.tick(event.getServer());
    }

    @SubscribeEvent public static void lifecycle(ServerTickEvent.Post event) throws IOException {
        if (!workshop || ++step < 0) return;
        var server = event.getServer();
        var world = server.overworld();
        try {
            if (step < 330) WorkshopChecks.step(world, step);
            else MechanicalChecks.step(world, step - 330);
            if (step < 570) return;
            ProfileFleet.stop(world);
            world.getChunkSource().removeRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
            if (!ProfileFleet.released(world)) throw new IllegalStateException("Column leak");
            Files.writeString(Path.of("result.txt"),
                    "PASS protected hull, bounds, owner, unknown data, dropper to hopper, deferred tick, sleep, plate contact, sticky extension/retraction, push, pin, slime launch, piston half-step and fluid tick recovery and release");
        } catch (RuntimeException failure) {
            ProfileFleet.stop(world);
            throw failure;
        }
        workshop = false;
        server.halt(false);
    }

    @SubscribeEvent public static void process(ServerTickEvent.Post event) throws IOException {
        if (!machines || ++step < 0) return;
        var server = event.getServer();
        var world = server.overworld();
        if (step == 0) {
            ProfileFleet.start(world, 2);
            bench = new MachineBench(ProfileFleet.first());
            bench.install();
        }
        ProfileFleet.tick();
        if (step == 20) bench.verifyLayout();
        if (step >= 20 && step % 5 == 0) bench.step();
        if (step % 100 == 0) System.out.println("G0 dedicated production " + step + " " + bench.report());
        if (step < 600 && (!bench.done() || step < 330)) return;
        Files.writeString(Path.of("diagnostics.txt"), bench.diagnose());
        String result = (bench.done() ? "PASS " : "FAIL ") + "dedicated moving machines " + bench.report();
        ProfileFleet.stop(world);
        world.getChunkSource().removeRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
        if (!ProfileFleet.released(world)) throw new IllegalStateException("Workshop did not release");
        Files.writeString(Path.of("result.txt"), result);
        machines = false;
        server.halt(false);
    }

    @SubscribeEvent public static void begin(ServerTickEvent.Pre event) {
        if (!profiling) return;
        start = System.nanoTime();
        if (step < 0 || mode == 4) return;
        if (step == 0) {
            condition = Boolean.getBoolean("starship.reverseProfile") ? MODES.length - mode - 1 : mode;
            ProfileFleet.start(event.getServer().overworld(), condition);
            System.out.println("G0 dedicated warmup " + MODES[condition]);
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
        String line = String.format(Locale.ROOT, "%s run=%d tickP95ms=%.4f tickP50ms=%.4f tickP99ms=%.4f%s%n",
                MODES[condition], (step - 1200) / 2400, TICKS[2279] / 1e6, TICKS[1199] / 1e6, TICKS[2375] / 1e6,
                ProfileFleet.info(level));
        System.out.print(line);
        Files.writeString(Path.of("timings.txt"), line, StandardOpenOption.APPEND);
        if (step == 8400) {
            ProfileFleet.stop(level);
            step = 0;
            if (++mode == 4) level.getChunkSource().removeRegionTicket(CONTROL, new ChunkPos(0, 0), 9, 1, true);
        }
    }
}
