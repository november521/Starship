package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.client.CabinClient;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Optional independent, tick-end check for existing navigation, rejoin and crew smoke runs.
 * Includes offscreen peers and the pilot, whose hand rendering is intentionally suppressed. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CrewLightAudit {
    private static final boolean ENABLED = Boolean.getBoolean("starship.lightAudit");
    private static final Map<Integer, String> previous = new HashMap<>();
    private static int tick;
    private static final Map<Integer, Integer> drawn = new HashMap<>();

    @SubscribeEvent public static void player(RenderPlayerEvent.Pre e) {
        if (ENABLED) drawing(e.getEntity(), e.getPartialTick(), e.getPackedLight(), "body");
    }

    @SubscribeEvent public static void hand(RenderHandEvent e) {
        if (ENABLED) drawing(Minecraft.getInstance().player, e.getPartialTick(), e.getPackedLight(), "hand");
    }

    private static void drawing(Player p, float partial, int actual, String source) {
        var mc = Minecraft.getInstance();
        if (p == null || p.level() != mc.level || mc.screen != null || mc.getOverlay() != null) return;
        var ship = CabinEntity.current(p);
        int id = ship != null && ship.plan().starship() ? ship.getId() : -1;
        if (drawn.getOrDefault(p.getId(), Integer.MIN_VALUE) == id) return;
        if (id != -1 && ship.surface() != null) {
            var eye = p.getLightProbePosition(partial);
            var pose = new Pose(Mth.lerp(partial, ship.xOld, ship.getX()), Mth.lerp(partial, ship.yOld, ship.getY()),
                    Mth.lerp(partial, ship.zOld, ship.getZ()), Mth.rotLerp(partial, ship.yRotO, ship.heading()));
            var drawnEye = pose.local(new Point(eye.x, eye.y, eye.z));
            var end = p.getLightProbePosition(1);
            var currentEye = ship.pose().local(new Point(end.x, end.y, end.z));
            if (ship.tickCount == 0) {
                if (Math.abs(Mth.wrapDegrees(ship.heading() - ship.yRotO)) > .001)
                    throw new IllegalStateException("Uninitialised ship yaw on first render " + pose + " / " + ship.pose());
                int here = ship.surface().probeLight(currentEye.x(), currentEye.y(), currentEye.z());
                if (here >= 0 && !p.isSpectator() && !p.isRemoved()
                        && actual != LightTexture.pack(p.isOnFire() ? 15 : here, 0))
                    throw new IllegalStateException("First cabin light " + actual + " at " + drawnEye + " vs " + here);
            }
            System.out.println("LIGHT FIRST " + tick + " " + p.getScoreboardName() + " " + source
                    + " age=" + ship.tickCount + " partial=" + partial + " projected=" + CabinClient.projected(p)
                    + " drawn=" + drawnEye + " current=" + currentEye + " feet=" + ship.feet(p)
                    + " pose=" + pose + " target=" + ship.pose());
        }
        var d = mc.getEntityRenderDispatcher();
        int expected = id == -1 ? d.getRenderer(p).getPackedLightCoords(p, partial) : d.getPackedLightCoords(p, partial);
        if (actual != expected) throw new IllegalStateException("First " + source + " draw " + actual + " vs " + expected);
        drawn.put(p.getId(), id);
        System.out.println("LIGHT DRAW " + tick + " " + p.getScoreboardName() + " " + source
                + (id == -1 ? " world " : " cabin ") + LightTexture.block(actual) + "/" + LightTexture.sky(actual));
    }

    // The loading screen can hide the first render. Exercise the real dispatcher before
    // vanilla's first entity tick replaces the spawn rotation with its current value.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(ClientTickEvent.Pre event) {
        if (!ENABLED || !System.getProperty("starship.g0", "").endsWith("-reload")) return;
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (mc.level == null || p == null || p.isRemoved() || p.isSpectator()) return;
        var ship = CabinEntity.current(p);
        if (ship == null || !ship.plan().starship() || ship.tickCount != 0 || ship.surface() == null) return;
        var eye = p.getLightProbePosition(1);
        var local = ship.pose().local(new Point(eye.x, eye.y, eye.z));
        int level = ship.surface().probeLight(local.x(), local.y(), local.z());
        if (level < 0) return;
        int expected = LightTexture.pack(p.isOnFire() ? 15 : level, 0);
        for (int i = 0; i <= 4; ++i) {
            float partial = i * .25f;
            int actual = mc.getEntityRenderDispatcher().getPackedLightCoords(p, partial);
            float yaw = Mth.rotLerp(partial, ship.yRotO, ship.heading());
            System.out.println("LIGHT SPAWN " + ship.plan() + " age=0 partial=" + partial + " yaw=" + yaw
                    + " target=" + ship.heading() + " light=" + LightTexture.block(actual) + "/" + LightTexture.sky(actual));
            if (Math.abs(Mth.wrapDegrees(yaw - ship.heading())) > .001 || actual != expected)
                throw new IllegalStateException("Spawn light " + actual + " vs " + expected + " at " + partial);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void after(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getOverlay() != null) return;
        var d = mc.getEntityRenderDispatcher();
        tick++;
        for (var p : mc.level.players()) {
            var ship = CabinEntity.current(p);
            int raw = d.getRenderer(p).getPackedLightCoords(p, 1);
            int actual = d.getPackedLightCoords(p, 1);
            int expected = raw;
            String where = "world";
            if (ship != null && ship.plan().starship() && ship.surface() != null && !p.isSpectator() && !p.isRemoved()) {
                var eye = p.getLightProbePosition(1);
                var v = ship.pose().local(new Point(eye.x, eye.y, eye.z));
                var c = new Cell(Mth.floor(v.x() + .5), Mth.floor(v.y()), Mth.floor(v.z()));
                if (ship.plan().size.contains(c)) {
                    expected = LightTexture.pack(p.isOnFire() ? 15 : ship.surface().lightAt(c), 0);
                    where = ship.plan() + " y=" + c.y() + " " + ship.navigation() + " epoch=" + ship.epoch()
                            + (ship.driving(p) ? " driver" : " aboard");
                }
            }
            String status = where + " light=" + LightTexture.block(actual) + "/" + LightTexture.sky(actual);
            if (expected != actual) throw new IllegalStateException("Light mismatch " + status + " " + p + " " + expected);
            if (!status.equals(previous.put(p.getId(), status)) || tick % 100 == 0)
                System.out.println("LIGHT AUDIT " + tick + " " + p.getScoreboardName() + " " + status
                        + " upstream=" + LightTexture.block(raw) + "/" + LightTexture.sky(raw));
        }
    }
}
