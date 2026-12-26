package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavMode;
import dev.starship.core.geometry.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** A normal, newly generated overworld. The only artificial scenery is a short instrumented
 * overpass at the start, with an independent camera looking across the flight line. */
final class NavigationTerrain {
    private static final FlightCapture camera = new FlightCapture("navigation");
    private static int bridge, stage, began, peak, throttled, columns, samples, lowest = Integer.MAX_VALUE, highest;
    private static int confirmed, missing, countdown, entryFrames, exitFrames, lastChunk = Integer.MIN_VALUE;
    private static double travelled;
    private static Pose start, origin;
    private static int lastTick, frame, rendered;
    private static long t0;
    private static final StringBuilder data = new StringBuilder("frame,millis,tick,stage,x,y,z,mode,value,epoch,terrainY,window\n");
    private static int ground, window, inView, drawnInView;
    private static long begunTick, previousFrame;
    private static CabinEntity measured;
    private static final StringBuilder timings = new StringBuilder("tick,mode,speedOrTicks,x,ms,cruiseTickets,arrivalColumns\n");
    private static final StringBuilder intervals = new StringBuilder("msSinceStart,stage,msPerFrame\n");

    private static void startTick(ServerTickEvent.Pre event) { begunTick = System.nanoTime(); }

    private static void endTick(ServerTickEvent.Post event) {
        long elapsed = System.nanoTime() - begunTick;
        if (begunTick == 0 || measured == null) return;
        var server = event.getServer();
        timings.append(server.getTickCount()).append(',').append(measured.navigation()).append(',')
                .append(measured.navigationValue()).append(',').append(measured.getX()).append(',').append(elapsed / 1e6)
                .append(',').append(dev.starship.platform.CruiseWindow.activeTickets(server)).append(',')
                .append(dev.starship.platform.ArrivalTickets.reservedColumns(server)).append('\n');
    }

    static void setup(ServerPlayer player) {
        var level = player.serverLevel();
        level.setBlockAndUpdate(new BlockPos(0, 133, 0), Blocks.SMOOTH_STONE.defaultBlockState());
        player.connection.teleport(.5, 134, .5, 0, 0);
        level.setWeatherParameters(24000, 0, false, false);
        level.setDayTime(1000);
    }

    private static void build(ServerPlayer player) {
        var level = player.serverLevel();
        measured = CabinEntity.current(player);
        NeoForge.EVENT_BUS.addListener(NavigationTerrain::startTick);
        NeoForge.EVENT_BUS.addListener(NavigationTerrain::endTick);
        // This landmark is confined to the starting chunks. No chunks along the rest of the route are prepared.
        for (int z = -42; z <= 62; z++) {
            for (int x = 109; x <= 117; x++) {
                boolean edge = x == 109 || x == 117;
                level.setBlock(new BlockPos(x, 112, z),
                        (edge ? Blocks.QUARTZ_BLOCK : x == 113 && z % 5 < 3 ? Blocks.YELLOW_CONCRETE
                                : Blocks.GRAY_CONCRETE).defaultBlockState(), 3);
                if (edge) {
                    level.setBlock(new BlockPos(x, 113, z), (z % 6 == 0 ? Blocks.SEA_LANTERN :
                            Blocks.LIGHT_BLUE_STAINED_GLASS_PANE).defaultBlockState(), 3);
                }
            }
            if (z % 24 != 0) continue;
            for (int x : new int[]{110, 116}) {
                for (int y = 52; y < 112; y++) level.setBlock(new BlockPos(x, y, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                for (int y = 114; y < 122; y++) level.setBlock(new BlockPos(x, y, z), Blocks.CYAN_CONCRETE.defaultBlockState(), 3);
                level.setBlock(new BlockPos(x, 122, z), Blocks.SEA_LANTERN.defaultBlockState(), 3);
            }
        }
        var observer = EntityType.ARMOR_STAND.create(level);
        observer.moveTo(113.5, 113, -32.5, 0, 0);
        observer.setNoGravity(true);
        observer.setInvisible(true);
        check(level.addFreshEntity(observer), "camera");
        bridge = observer.getId();
    }

    static void step(Minecraft mc, CabinEntity ship, int tick) throws IOException {
        if (start == null) {
            start = ship.pose();
            fixture(mc, NavigationTerrain::build);
            began = tick;
        }
        int age = tick - began;
        lastTick = tick;
        check(age < 1600, "terrain timeout " + stage);
        var p = mc.player;
        var mode = ship.navigation();
        if (tick % 8 == 0) {
            fixture(mc, who -> window = dev.starship.platform.CruiseWindow.activeTickets(who.getServer()));
            System.out.println("G5 terrain " + tick + " step=" + stage + " d=" + travelled + " " + mode + " speed="
                    + ship.navigationValue() + " ground=" + ground + " window=" + window);
        }
        switch (stage) {
            case 0 -> {
                if (age < 40) return;
                check(mc.level.getEntity(bridge) != null, "bridge camera not tracked");
                t0 = System.nanoTime();
                mc.options.hideGui = false;
                p.setXRot(13);
                click(mc, "fast_cruise");
                stage++;
                began = tick;
            }
            case 1 -> {
                double d = forward(ship, start);
                check(ship.epoch() == 0 && d >= travelled - .02 && d - travelled <= 35 && !mode.jump(), "terrain continuity " + d);
                travelled = d;
                if (age > 15 && d < 1024) check(mode.cruise(), "early stop " + d);
                peak = Math.max(peak, ship.navigationValue());
                if (mode == NavMode.TERRAIN || mode == NavMode.VIEW) throttled++;
                var chunk = mc.level.getChunkSource().getChunkNow(p.getBlockX() >> 4, p.getBlockZ() >> 4);
                if (chunk == null) missing++;
                else {
                    if (p.chunkPosition().x != lastChunk) {
                        lastChunk = p.chunkPosition().x;
                        columns++;
                    }
                    ground = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, p.getBlockX() & 15, p.getBlockZ() & 15);
                    if (ground >= mc.level.getMinBuildHeight()) {
                        lowest = Math.min(ground, lowest);
                        highest = Math.max(ground, highest);
                        samples++;
                        int bx = p.getBlockX(), bz = p.getBlockZ();
                        boolean compiled = mc.levelRenderer.isSectionCompiled(new BlockPos(bx, ground, bz));
                        if (compiled) confirmed++;
                        var frustum = mc.levelRenderer.getFrustum();
                        int x0 = bx & ~15, y0 = ground & ~15, z0 = bz & ~15;
                        if (frustum != null && frustum.isVisible(new net.minecraft.world.phys.AABB(
                                x0, y0, z0, x0 + 16, y0 + 16, z0 + 16))) {
                            inView++;
                            if (compiled) drawnInView++;
                        }
                    }
                }
                if (d >= 56 && d < 171) {
                    var camera = mc.level.getEntity(bridge);
                    check(camera != null && !camera.isRemoved(), "lost bridge");
                    if (mc.getCameraEntity() != camera) mc.setCameraEntity(camera);
                    double delta = ship.getX() - camera.getX();
                    camera.setYRot((float) Math.toDegrees(Math.atan2(-delta, ship.getZ() - camera.getZ())));
                    camera.setXRot((float) -Math.toDegrees(Math.atan2(ship.getY() - camera.getEyeY(),
                            Math.hypot(delta, ship.getZ() - camera.getZ()))));
                    mc.options.hideGui = true;
                    if (d >= 88 && d < 95) ClientSmoke.shot(mc, "nav-bridge");
                } else if (d >= 171 && mc.getCameraEntity() != p) {
                    mc.setCameraEntity(p);
                    mc.options.hideGui = false;
                }
                if (d > 181 && d < 650) {
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    p.setYRot(ship.bow() + 47);
                    p.setXRot(18);
                    if (d > 335 && d < 341) ClientSmoke.shot(mc, "nav-overworld");
                }
                if (d >= 650) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    p.setYRot(ship.bow());
                    p.setXRot(10);
                    if (d > 766 && d < 772) ClientSmoke.shot(mc, "nav-horizon");
                }
                if (d < 1024) return;
                check(peak >= 300 && peak <= 640 && columns >= 64 && highest > lowest && missing == 0, "visibility");
                System.out.println("G5 terrain 1024 steps=" + age + " peak=" + peak + " slowdown=" + throttled
                        + " columns=" + columns + " compiled=" + confirmed + "/" + samples + " ground=" + lowest + ".." + highest);
                click(mc, "cruise");
                stage++;
                began = tick;
            }
            case 2 -> {
                if (mc.screen == null) return;
                if (++countdown < 25) return;
                origin = ship.pose();
                p.setXRot(0);
                button(mc, "confirm");
                stage++;
                began = tick;
            }
            case 3 -> {
                double d = forward(ship, origin);
                check(Math.abs(d) < .05 || Math.abs(d - 4096) < .05, "in-between");
                if (mode == NavMode.ENTRY && ++entryFrames == 4) ClientSmoke.shot(mc, "nav-enter");
                if (mode == NavMode.EXIT && ++exitFrames == 11) ClientSmoke.shot(mc, "nav-leave");
                if (age < 30 || mode != NavMode.MANUAL) return;
                check(ship.epoch() == 1 && entryFrames > 0 && exitFrames > 0 && Math.abs(d - 4096) < .05, "jump");
                tickets(mc, true);
                cargo(ship);
                stage++;
                began = tick;
            }
            case 4 -> {
                if (age == 10) {
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    p.setYRot(ship.bow() - 53);
                    p.setXRot(21);
                }
                if (age == 46) ClientSmoke.shot(mc, "nav-destination");
                if (age < 67) return;
                stage = 0;
                camera.close();
                fixture(mc, who -> measured = null);
                Files.writeString(Path.of("tick-times.csv"), timings);
                Files.writeString(Path.of("frame-times.csv"), intervals);
                Files.writeString(Path.of("flight.csv"), data);
                Files.writeString(Path.of("result.txt"), "PASS natural terrain " + travelled + "m " + columns
                        + " occupied columns, missing=" + missing + " height=" + lowest + ".." + highest
                        + " peak=" + peak / 10.0 + " slow=" + throttled + " compiled=" + confirmed + "/" + samples
                        + " inFrustum=" + drawnInView + "/" + inView
                        + " bridge observer + F5 + cockpit, 4096 jump at same height, frames=" + frame + " ship=" + ship.getUUID());
                mc.stop();
            }
        }
    }

    static void frame(Minecraft mc) throws IOException {
        if (stage == 0) return;
        long now = System.nanoTime();
        if (previousFrame > 0) intervals.append((now - t0) / 1e6).append(',').append(stage).append(',')
                .append((now - previousFrame) / 1e6).append('\n');
        previousFrame = now;
        if (lastTick == rendered) return;
        rendered = lastTick;
        var ship = dev.starship.client.CabinClient.active();
        check(ship != null, "missing render frame");
        data.append(frame++).append(',').append((System.nanoTime() - t0) / 1e6).append(',').append(lastTick)
                .append(',').append(stage).append(',').append(ship.getX()).append(',').append(ship.getY())
                .append(',').append(ship.getZ()).append(',').append(ship.navigation()).append(',').append(ship.navigationValue())
                .append(',').append(ship.epoch()).append(',').append(ground).append(',').append(window).append('\n');
        camera.record(mc);
    }

    private NavigationTerrain() {}
}
