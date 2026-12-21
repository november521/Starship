package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Stall only the rendering client. The integrated server keeps flying the ordinary 60-block orbit. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CatchupSmoke {
    private record Gate(int until, CompletableFuture<Void> ready) {}
    private static volatile Gate gate;
    private static CabinEntity tracked;
    private static UUID id;
    private static int session, tick;
    private static double maxGap, serverGap, viewError;
    private static Point start;
    private static float yaw;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Catch-up tick " + tick + " " + why);
    }

    @SubscribeEvent public static void server(ServerTickEvent.Post event) {
        var waiting = gate;
        if (waiting != null && event.getServer().getTickCount() >= waiting.until()) {
            gate = null;
            waiting.ready().complete(null);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeProjection(ClientTickEvent.Post event) {
        if (tracked == null || tick < 115 || tick >= 190) return;
        var p = Minecraft.getInstance().player;
        if (p != null) maxGap = Math.max(maxGap, Math.sqrt(p.distanceToSqr(tracked)));
    }

    private static Point accepted(MinecraftServer server, UUID uid) {
        var p = server.getPlayerList().getPlayer(uid);
        var ship = CabinEntity.current(p);
        check(ship != null && ship.getUUID().equals(id) && ship.isPilot(p), "lost server crew");
        return ship.feet(p);
    }

    static String diagnostic(Minecraft mc, UUID shipId) {
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        var uid = p.getUUID();
        String details = "missing client entity";
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof CabinEntity ship) || !ship.getUUID().equals(shipId)) continue;
            details = "clientCrew=" + ship.contains(p) + " removed=" + ship.isRemoved() + " distance="
                    + Math.sqrt(ship.distanceToSqr(p)) + " near=" + ship.nearby(p, 6) + " epoch=" + ship.epoch();
            break;
        }
        return details + server.submit(() -> {
            var player = server.getPlayerList().getPlayer(uid);
            var active = CabinEntity.current(player);
            return " serverCrew=" + (active != null && active.getUUID().equals(shipId))
                    + " separation=" + (active == null ? -1 : Math.sqrt(active.distanceToSqr(player)));
        }).join();
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var uid = p.getUUID();
        if (time == 14) p.connection.sendCommand("tp @s 0.5 -55 0.5 0 0");
        if (time == 40) p.connection.sendCommand("starship g0 spawn");
        if (time == 75) {
            tracked = CabinClient.active();
            check(tracked != null && tracked.isPilot(p), "boarding");
            id = tracked.getUUID();
            session = tracked.session(p);
            p.connection.sendCommand("starship g0 orbit");
        }
        if (time >= 90 && time <= 190) {
            if (CabinClient.active() != tracked || session != tracked.session(p))
                throw new IllegalStateException("Lost attachment after stall, tick=" + time + " " + diagnostic(mc, id));
            var feet = tracked.feet(p);
            var expected = tracked.pose().world(feet);
            check(p.distanceToSqr(expected.x(), expected.y(), expected.z()) < .000001, "wrong projected feet");
            if (time == 115) {
                start = feet;
                yaw = Mth.wrapDegrees(p.getYRot() - tracked.heading());
                var before = p.position();
                var release = new CompletableFuture<Void>();
                server.submit(() -> { gate = new Gate(server.getTickCount() + 68, release); }).join();
                release.orTimeout(20, TimeUnit.SECONDS).join();
                serverGap = server.submit(() -> {
                    accepted(server, uid);
                    var ship = (CabinEntity) server.overworld().getEntity(id);
                    return ship.position().distanceTo(before);
                }).join();
                System.out.println("Catch-up server gap=" + serverGap + " before applying queued client packets");
                check(serverGap > 30, "no real stall");
            }
            if (time > 115 && time < 145) {
                viewError = Math.max(viewError, Math.abs(Mth.wrapDegrees(p.getYRot() - tracked.heading() - yaw)));
                check(Math.hypot(feet.x() - start.x(), feet.z() - start.z()) < .001, "moved on the deck");
            }
            if (time == 145) {
                check(maxGap > 17 && viewError < .025, "no packet gap or yaw popped " + maxGap + " " + viewError);
                p.setYRot(tracked.heading());
                mc.options.keyUp.setDown(true);
            }
            if (time == 155) mc.options.keyUp.setDown(false);
            if (time == 190) {
                var at = server.submit(() -> accepted(server, uid)).join();
                check(at.z() > start.z() + 1.8 && Math.hypot(feet.x() - at.x(), feet.z() - at.z()) < .001,
                        "cannot walk after stall " + feet + " " + at);
                ClientSmoke.shot(mc, "catchup-aboard");
                // Real teleport away must still let vanilla take control immediately.
                p.connection.sendCommand("tp @s -3 -55 32 0 0");
            }
        }
        if (time == 235) {
            check(CabinClient.active() == null && !p.isPassenger() && !tracked.contains(p), "stale local crew");
            check(server.submit(() -> CabinEntity.current(server.getPlayerList().getPlayer(uid)) == null).join(),
                    "stale server crew");
            check(Math.hypot(p.getX() + 2.5, p.getZ() - 32.5) < .1, "snapped back after teleport " + p.position());
            Files.writeString(Path.of("result.txt"), "PASS 68-tick render stall during orbit, serverGap=" + serverGap
                    + " maxGap=" + maxGap + " yawError=" + viewError + " deck, input and external teleport verified");
            tracked = null;
            mc.stop();
        }
    }

    private CatchupSmoke() {}
}
