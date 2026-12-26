package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DockIndex;
import dev.starship.cabin.GungnirDeck;
import dev.starship.client.CabinClient;
import dev.starship.client.GungnirDraws;
import dev.starship.client.WeatherChecks;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.ModList;

final class GungnirRainSmoke {
    private static final boolean IRIS = "g1-rain-iris".equals(System.getProperty("starship.g0"));
    private static final StringBuilder report = new StringBuilder();
    private static CompletableFuture<String> pending;
    private static Point last;
    private static int flightChecks;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("G1 rain " + why);
    }

    private static void move(Minecraft mc, CabinEntity ship, double x, double y, double z, float yaw, float pitch) {
        var to = ship.pose().world(new Point(x, y, z));
        mc.player.connection.sendCommand("tp @s " + to.x() + " " + to.y() + " " + to.z() + " "
                + (ship.heading() + yaw) + " " + pitch);
    }

    private static void sample(Minecraft mc, String name, boolean outside) throws IOException {
        check(pending == null, "unfinished server check");
        var p = mc.player;
        var level = mc.level;
        var at = p.blockPosition();
        int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ());
        boolean wet = p.isInWaterOrRain();
        check(level.getRainLevel(1) > .98 && height == -60 && !p.isInWater(), "bad fixture " + name);
        WeatherChecks.camera(!outside, name);
        boolean column = level.isRainingAt(at);
        var uuid = p.getUUID();
        var server = mc.getSingleplayerServer();
        pending = server.submit(() -> {
            var who = server.getPlayerList().getPlayer(uuid);
            var world = server.overworld();
            boolean wetServer = who.isInWaterOrRain();
            boolean columnServer = world.isRainingAt(who.blockPosition());
            var line = name + " " + at.toShortString() + " clientWet=" + wet + " serverWet=" + wetServer
                    + " clientRain=" + column + " serverRain=" + columnServer + " terrain=" + height;
            System.out.println("G1 rain " + line);
            check(wet == outside && column == outside && wetServer == outside && columnServer == outside, line);
            return line;
        });
        ClientSmoke.shot(mc, name);
    }

    static void step(Minecraft mc, int tick) throws IOException {
        if (pending != null && pending.isDone()) {
            report.append(pending.join()).append('\n');
            pending = null;
        }
        var p = mc.player;
        if (tick == 12) {
            GungnirDraws.watch();
            WeatherChecks.start();
            var requested = System.getProperty("starship.weatherGraphics", "");
            var graphics = mc.options.graphicsMode().get();
            var particles = mc.options.particles().get();
            check(requested.isEmpty() || requested.equalsIgnoreCase(graphics.name()), "graphics " + graphics);
            check(!requested.equals("fast") || particles == ParticleStatus.MINIMAL, "particle setting " + particles);
            report.append("graphics=").append(graphics.name()).append(" particles=").append(particles.name()).append('\n');
            if (Boolean.getBoolean("starship.sableSmoke")) {
                check(ModList.get().isLoaded("sable"), "Sable requested but missing");
                report.append("Sable loaded\n");
            }
            p.connection.sendCommand("gamerule snowAccumulationHeight 0");
            p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
            p.connection.sendCommand("time set 4000");
            p.connection.sendCommand("gamerule doDaylightCycle false");
            p.connection.sendCommand("weather rain 1200");
        }
        if (tick == 68) p.connection.sendCommand("starship g1 gungnir");
        if (tick < 110) return;
        if (tick >= 555) mc.setWindowActive(true);
        if (tick > 788) {
            if (tick == 815) {
                var pos = BlockPos.containing(last.x(), -60, last.z());
                check(pending == null && mc.level.isRainingAt(pos) && !Double.isFinite(DockIndex.rainHeight(mc.level,
                        last.x(), last.z())), "stale client shelter");
                var result = "PASS G1 rain, snow, bridge flight, index removal, flightTicks=" + flightChecks
                        + " " + GungnirDraws.result(IRIS) + "\n" + report + WeatherChecks.result() + "\n";
                Files.writeString(Path.of("result.txt"), result);
                mc.stop();
            }
            return;
        }
        if (tick >= 615 && tick < 716) {
            check(mc.level.isRaining() && !p.isInWaterOrRain() && CabinClient.active() != null, "wet underway " + tick);
            flightChecks++;
        }
        var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(115));
        check(ships.size() == 1 && ships.getFirst().plan() == CabinPlan.GUNGNIR, "spawn " + ships.size());
        var ship = ships.getFirst();
        switch (tick) {
            case 115 -> move(mc, ship, 9.5, -8, -22.5, 0, -21);
            case 147 -> sample(mc, "rain-open", true);
            case 156 -> stacked(mc, ship);
            case 159 -> move(mc, ship, 9.5, -8, -.5, 85, -6);
            case 189 -> sample(mc, "rain-under", false);
            case 203 -> move(mc, ship, 15.5, 0, -.5, -90, 12);
            case 231 -> sample(mc, "rain-d4", false);
            case 243 -> move(mc, ship, 0, 7, -.5, -90, 7);
            case 271 -> sample(mc, "rain-d3", false);
            case 283 -> move(mc, ship, 18, 12, -.5, -90, 9);
            case 311 -> sample(mc, "rain-d2", false);
            case 323 -> move(mc, ship, 11.8, 19, -.5, 90, 5);
            case 351 -> sample(mc, "rain-d1", false);
            case 368 -> {
                check(pending == null && CabinClient.active() == ship, "bridge");
                report.append(WeatherChecks.benchmark(mc.level, ship, false)).append('\n');
                report.append(WeatherChecks.benchmark(mc.level, ship, true)).append('\n');
                p.connection.sendCommand("gamemode spectator");
            }
            case 380 -> move(mc, ship, 1.5, 24, -.5, -90, 22);
            case 414 -> sample(mc, "rain-top", true);
            case 426 -> move(mc, ship, 2.5, -7.5, -9.5, 135, -2);
            case 452 -> sample(mc, "rain-edge", false);
            case 466 -> climate(mc, "snowy_plains");
            case 474 -> move(mc, ship, 9.5, -6, -15.5, 18, -18);
            case 501 -> snow(mc, "snow-open", false);
            case 505 -> {
                var server = mc.getSingleplayerServer();
                pending = server.submit(() -> {
                    var level = server.overworld();
                    var rule = level.getGameRules().getRule(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT);
                    int saved = rule.get();
                    try {
                        rule.set(1, server);
                        return precipitation(level, true, true);
                    } finally {
                        rule.set(saved, server);
                    }
                });
            }
            case 512 -> move(mc, ship, 11.8, 19, -.5, 90, 5);
            case 536 -> snow(mc, "snow-d1", true);
            case 551 -> {
                climate(mc, "plains");
                p.connection.sendCommand("gamemode survival");
            }
            case 580 -> {
                check(CabinClient.active() == ship, "return from spectator");
                GungnirSmoke.aim(mc, ship, GungnirDeck.Chair.STARBOARD);
            }
            case 589 -> KeyMapping.click(mc.options.keyUse.getKey());
            case 608 -> {
                check(ship.driving(p), "driver");
                mc.options.keyJump.setDown(true);
                mc.options.keyRight.setDown(true);
                mc.options.keyUp.setDown(true);
            }
            case 615 -> WeatherChecks.flight(true);
            case 678 -> {
                check(ship.driving(p) && ship.heading() > 20 && ship.getY() > -40, "turn or ascent");
                p.setYRot(ship.bow());
                p.setXRot(0);
                report.append(WeatherChecks.benchmark(mc.level, ship, false)).append('\n');
            }
            case 688 -> sample(mc, "rain-turn", false);
            case 716 -> {
                WeatherChecks.flight(false);
                mc.options.keyJump.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keyUp.setDown(false);
                mc.options.keyShift.setDown(true);
            }
            case 726 -> mc.options.keyShift.setDown(false);
            case 739 -> {
                check(!ship.driving(p) && ship.heading() > 45 && flightChecks >= 90, "flight checks " + flightChecks);
                p.connection.sendCommand("tp @s -9.5 -60 6.5 85 -6");
            }
            case 775 -> sample(mc, "rain-departed", true);
            case 788 -> {
                check(pending == null && CabinClient.active() == null, "departure");
                var server = mc.getSingleplayerServer();
                var id = ship.getUUID();
                pending = server.submit(() -> {
                    var level = server.overworld();
                    var vessel = (CabinEntity) level.getEntity(id);
                    var center = vessel.pose().world(new Point(11, 0, -.5));
                    var at = BlockPos.containing(center.x(), -60, center.z());
                    check(!level.isRainingAt(at), "final footprint");
                    var exposed = precipitation(level, false, false);
                    vessel.discard();
                    check(level.isRainingAt(at), "stale server shelter after discard");
                    return exposed + "\nserver shelter removed at " + at.toShortString();
                });
                last = ship.pose().world(new Point(11, 0, -.5));
            }
        }
    }

    // Put a second vessel over the first for a single server task. No extra tracking ticks.
    private static void stacked(Minecraft mc, CabinEntity ship) {
        check(pending == null, "before overlap");
        var server = mc.getSingleplayerServer();
        var id = ship.getUUID();
        pending = server.submit(() -> {
            var level = server.overworld();
            var lower = (CabinEntity) level.getEntity(id);
            var point = lower.pose().world(new Point(11, 0, -.5));
            var at = BlockPos.containing(point.x(), lower.getY() + 35, point.z());
            double x = at.getX() + .5, z = at.getZ() + .5;
            double first = DockIndex.rainHeight(level, x, z);
            check(Double.isFinite(first) && level.isRainingAt(at), "underlying hull");
            var upper = Starship.CABIN.get().create(level);
            upper.moveTo(lower.getX(), lower.getY() + 48, lower.getZ(), lower.heading(), 0);
            check(upper.prepare(false, CabinPlan.GUNGNIR) && level.addFreshEntity(upper), "upper hull spawn");
            try {
                check(DockIndex.rainHeight(level, x, z) == first + 48 && !level.isRainingAt(at), "upper roof");
            } finally {
                upper.discard();
            }
            check(DockIndex.rainHeight(level, x, z) == first && level.isRainingAt(at), "uncover lower hull");
            return "stacked roof " + first + " -> " + (first + 48) + " -> " + first
                    + "\n" + precipitation(level, false, true);
        });
    }

    // Invoke vanilla's precipitation ticks directly in the actual server world. Both controls
    // have the same biome. Undo the temporary blocks before the next tracking update.
    private static String precipitation(ServerLevel level, boolean snow, boolean docked) {
        var below = new BlockPos(-10, -60, 6);
        var outside = new BlockPos(-10, -60, -16);
        check(level.isEmptyBlock(below) && level.isEmptyBlock(outside), "precipitation fixture");
        try {
            if (!snow) {
                level.setBlockAndUpdate(below, Blocks.CAULDRON.defaultBlockState());
                level.setBlockAndUpdate(outside, Blocks.CAULDRON.defaultBlockState());
            }
            int samples = snow ? 1 : 512;
            for (int i = 0; i < samples; i++) {
                level.tickPrecipitation(below);
                level.tickPrecipitation(outside);
            }
            var wet = snow ? Blocks.SNOW : Blocks.WATER_CAULDRON;
            var dry = snow ? Blocks.AIR : Blocks.CAULDRON;
            check(level.getBlockState(outside).is(wet), "no precipitation in open control " + wet);
            check(level.getBlockState(below).is(docked ? dry : wet), "precipitation at dock " + level.getBlockState(below));
            return (snow ? "snow layer" : "cauldron") + " samples=" + samples + " docked=" + docked
                    + " below=" + level.getBlockState(below).getBlock() + " outside=" + level.getBlockState(outside).getBlock();
        } finally {
            level.removeBlock(below, false);
            level.removeBlock(outside, false);
        }
    }

    private static void climate(Minecraft mc, String biome) {
        // Include a margin for biome interpolation. Each command stays below the vanilla volume cap.
        mc.player.connection.sendCommand("fillbiome -24 -64 -20 7 -45 19 minecraft:" + biome);
        mc.player.connection.sendCommand("fillbiome -24 -44 -20 7 -25 19 minecraft:" + biome);
    }

    private static void snow(Minecraft mc, String name, boolean sheltered) throws IOException {
        var pos = mc.player.blockPosition();
        check(mc.level.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.SNOW, "cold biome " + pos);
        check(mc.level.getRainLevel(1) > .98 && !mc.player.isInWaterOrRain(), "dry snow");
        WeatherChecks.camera(sheltered, name);
        report.append(name).append(" SNOW covered=").append(sheltered).append('\n');
        ClientSmoke.shot(mc, name);
    }
    private GungnirRainSmoke() {}
}
