package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DeckResidents;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Isolate carrier overhead from independent AI. Navigation has its own live test. */
final class CrowdSmoke {
    private record Sample(LivingEntity entity, Cell at) {}
    private static final List<Sample> bodies = new ArrayList<>();
    private static CabinEntity ship;
    private static DeckResidents.Metrics baseline;
    private static int samples;
    private static double worst;
    private static long start;
    private static int liveTicks;
    private static final List<Long> still = new ArrayList<>(), live = new ArrayList<>();

    private static void begin(ServerTickEvent.Pre event) { start = System.nanoTime(); }

    private static void end(ServerTickEvent.Post event) {
        long elapsed = System.nanoTime() - start;
        if (start == 0 || baseline == null) return;
        if (liveTicks == 0) {
            if (still.size() < 120) still.add(elapsed);
        } else if (++liveTicks > 40 && live.size() < 120) live.add(elapsed);
    }

    private static String timing(List<Long> samples) {
        check(samples.size() == 120, "short profile " + samples.size());
        samples.sort(null);
        return "median=" + samples.get(59) / 1e6 + " ms, p95=" + samples.get(113) / 1e6 + " ms";
    }

    private static void wake() {
        int enabled = 0;
        for (var sample : bodies) {
            if (sample.entity instanceof Mob mob) {
                mob.setNoAi(false);
                enabled++;
                // Force a first route even when vanilla idle goals would take a long time to fire.
                var target = ship.pose().world(new Point(-sample.at.x(), 1, sample.at.z() + .5));
                mob.getNavigation().moveTo(target.x(), target.y(), target.z(), 1);
            }
        }
        check(enabled == 96, "wrong mob count");
        liveTicks = 1;
    }

    private static String report() {
        var after = ship.residentMetrics();
        check(ship.running() && after.active() == 128 && after.anchorUpdates() > baseline.anchorUpdates(), "live " + after);
        for (var sample : bodies) {
            var e = sample.entity;
            check(e.isAlive() && DeckResidents.aboard(e) && e.getY() >= ship.getY() + .999, "lost entity " + e);
        }
        return "PASS 13712 blocks, 128 entities, 4 types, AI disabled, " + samples
                + " samples and selective queries, extra bounds updates=0, extra anchors=0, worst error=" + worst
                + ". Integrated server whole ticks (120 samples per phase), still " + timing(still)
                + ", 96 AI mobs + 32 stands " + timing(live)
                + ", position updates since activation=" + (after.anchorUpdates() - baseline.anchorUpdates());
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Crowd " + reason);
    }

    private static void setup(ServerPlayer pilot) {
        NeoForge.EVENT_BUS.addListener(CrowdSmoke::begin);
        NeoForge.EVENT_BUS.addListener(CrowdSmoke::end);
        var level = pilot.serverLevel();
        ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, .5, 0, 0);
        check(ship.prepare(false, CabinPlan.HANGAR) && level.addFreshEntity(ship), "setup");
        check(ship.board(pilot) && ship.control(pilot, "course"), "opening");
        ship.leave(pilot, false);
        HangarLink.fill(ship, level);
    }

    private static void populate(ServerPlayer pilot) {
        var level = pilot.serverLevel();
        check(ship.blocks().size() == HangarLink.SIZE && ship.board(pilot), "boarding");
        for (int x = -7; x <= 7; x += 2) for (int z = -8; z < 8; ++z) {
            LivingEntity e = switch (bodies.size() % 4) {
                case 0 -> EntityType.SHEEP.create(level);
                case 1 -> EntityType.PIG.create(level);
                case 2 -> EntityType.COW.create(level);
                default -> EntityType.ARMOR_STAND.create(level);
            };
            if (e instanceof Mob mob) mob.setNoAi(true);
            var at = ship.pose().world(new Point(x, 1, z + .5));
            e.setPos(at.x(), at.y(), at.z());
            check(level.addFreshEntity(e) && DeckResidents.aboard(e), "spawn " + bodies.size());
            bodies.add(new Sample(e, new Cell(x, 1, z)));
        }
    }

    private static void sample(ServerPlayer pilot) {
        check(ship.running() && ship.contains(pilot) && ship.blocks().size() == HangarLink.SIZE, "hull stopped");
        var pose = ship.pose();
        for (var sample : bodies) {
            var e = sample.entity;
            var c = sample.at;
            var p = pose.local(new Point(e.getX(), e.getY(), e.getZ()));
            worst = Math.max(worst, Math.max(Math.abs(p.y() - 1), Math.hypot(p.x() - c.x(), p.z() - c.z() - .5)));
            check(worst < .001 && !e.isRemoved(), "drift " + e + " " + p);
        }
        var subject = bodies.get(samples++ % bodies.size());
        var area = new AABB(ship.storage(subject.at)).deflate(.4);
        var found = pilot.serverLevel().getEntitiesOfClass(LivingEntity.class, area, DeckResidents::aboard);
        check(found.size() == 1 && found.getFirst() == subject.entity, "local query " + found);
        check(ship.residentMetrics().equals(baseline), "unnecessary updates " + baseline + " -> " + ship.residentMetrics());
    }

    static void step(Minecraft mc, int tick) throws IOException {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (tick == 15) mc.player.connection.sendCommand("tp @s 0 -24 0 0 0");
        if (tick == 45 || tick == 65 || tick == 121 || tick >= 135 && tick < 275) server.submit(() -> {
            var pilot = server.getPlayerList().getPlayer(id);
            if (tick == 45) setup(pilot);
            if (tick == 65) populate(pilot);
            if (tick == 121) {
                baseline = ship.residentMetrics();
                check(baseline.active() == 128 && baseline.anchorUpdates() >= 128, "baseline " + baseline);
                check(ship.control(pilot, "orbit"), "orbit");
            }
            if (tick >= 135) sample(pilot);
        }).join();
        if (tick == 212) ClientSmoke.shot(mc, "crowd");
        if (tick == 275) {
            var hull = CabinClient.active();
            check(hull != null && hull.blocks().size() == HangarLink.SIZE, "client hull");
            int count = mc.level.getEntitiesOfClass(LivingEntity.class, mc.player.getBoundingBox().inflate(20),
                    e -> e != mc.player).size();
            check(count == 128, "client population " + count);
            server.submit(CrowdSmoke::wake).join();
        }
        if (tick == 346) ClientSmoke.shot(mc, "crowd-ai");
        if (tick == 470) {
            Files.writeString(Path.of("result.txt"), server.submit(CrowdSmoke::report).join());
            mc.stop();
        }
    }

    private CrowdSmoke() {}
}
