package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DaylightDeck;
import dev.starship.cabin.GungnirDeck;
import dev.starship.cabin.NavMode;
import dev.starship.client.CabinClient;
import dev.starship.client.FlightGroundProbe;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.Voyage;
import dev.starship.platform.ArrivalTickets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** An actual pilot selects the panel at speed or walks the full length of
 * Daylight. Follow the vanilla fall through chunk handover and ground contact. */
final class DescentSmoke {
    private static final StringBuffer trace = new StringBuffer(
            "tick,mode,routeX,routeY,routeZ,physicalX,physicalZ,x,y,z,hp,slow,onGround,wet,aboard,epoch,tickets\n");
    private static final StringBuilder frames = new StringBuilder("ns,x,y,z,yaw,pitch,ground,record\n");
    private static final FlightCapture film = new FlightCapture("descent");
    private static final boolean VIDEO = Boolean.getBoolean("starship.transitCapture");
    private static final boolean IMPACT = System.getProperty("starship.g0", "").endsWith("-impact");
    private static volatile boolean fallDeath;
    private static UUID recovery;
    private static net.minecraft.world.phys.Vec3 impact;
    private static int recoveryTick;
    private static volatile CabinEntity serverShip;
    private static Pose start;
    private static volatile Pose release;
    private static boolean large, record, hatch;
    private static int began, issued, departed, landed, edge, walking, frame, groundBefore, falling;
    private static volatile int releaseTick, stopTick;
    private static volatile int full;
    private static long due;
    private static double maxLook, lastY, minY = 500, vertical;
    private static float yaw, pitch;

    // Keep PNG compression off the render thread during the timed fall.
    private static final java.util.List<CompletableFuture<Void>> captures = new java.util.ArrayList<>();

    static void saveLater(Minecraft mc, String tag) {
        var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());
        captures.add(CompletableFuture.runAsync(() -> {
            try (image) {
                image.writeToFile(Path.of(tag + ".png"));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, net.minecraft.Util.ioPool()));
    }

    static boolean recording() { return record; }
    static void frame(Minecraft mc) throws IOException {
        long now = System.nanoTime();
        var eye = mc.gameRenderer.getMainCamera();
        var pos = eye.getPosition();
        boolean save = VIDEO && now >= due;
        if (save) {
            film.record(mc);
            due = Math.max(now, due + 50_000_000);
        }
        frames.append(now).append(',').append(pos.x).append(',').append(pos.y).append(',').append(pos.z)
                .append(',').append(eye.getYRot()).append(',').append(eye.getXRot()).append(',')
                .append(FlightGroundProbe.frames()).append(',').append(save ? frame++ : -1).append('\n');
    }

    private static void server(ServerTickEvent.Post event) {
        if (serverShip == null || event.getServer().getPlayerCount() == 0) return;
        var server = event.getServer();
        var p = server.getPlayerList().getPlayers().getFirst();
        var s = serverShip;
        boolean aboard = CabinEntity.current(p) == s;
        var at = s.navigationPose();
        if (s.navigationValue() == 2560 && aboard) {
            check(ArrivalTickets.reservedColumns(server) == 0, "reserved before drop");
            full++;
        }
        if (!aboard && release == null) {
            release = at;
            releaseTick = server.getTickCount();
            System.out.println("RELEASE " + at + " physical=" + s.pose() + " player=" + p.position());
        }
        if (!aboard) {
            check(!p.hasEffect(MobEffects.SLOW_FALLING) && !p.hasEffect(MobEffects.LEVITATION), "server effect on drop");
            if (!IMPACT) DropPool.prepare(p);
            else if (!fallDeath && p.isDeadOrDying()) {
                var cause = p.getLastDamageSource();
                fallDeath = cause != null && cause.is(net.minecraft.world.damagesource.DamageTypes.FALL);
                System.out.println("Natural landing " + p.position() + " hp=" + p.getHealth() + " cause=" + cause);
            }
        }
        if (!aboard && s.epoch() == 1 && stopTick == 0) stopTick = server.getTickCount();
        trace.append(server.getTickCount()).append(',').append(s.navigation()).append(',').append(at.x()).append(',')
                .append(at.y()).append(',').append(at.z()).append(',').append(s.getX()).append(',').append(s.getZ())
                .append(',').append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ()).append(',')
                .append(p.getHealth()).append(',').append(p.hasEffect(MobEffects.SLOW_FALLING)).append(',')
                .append(p.onGround()).append(',').append(p.isInWaterOrBubble()).append(',').append(aboard).append(',')
                .append(s.epoch()).append(',').append(ArrivalTickets.reservedColumns(server)).append('\n');
    }

    static void step(Minecraft mc, CabinEntity ship, int tick, String scenario, String world) throws IOException {
        if (recovery != null) {
            revisit(mc, tick - recoveryTick);
            return;
        }
        var p = mc.player;
        if (start == null) {
            large = ship.plan() == CabinPlan.GUNGNIR;
            start = ship.pose();
            began = tick;
            fixture(mc, who -> {
                serverShip = CabinEntity.current(who);
                NeoForge.EVENT_BUS.addListener(DescentSmoke::server);
            });
        }
        int age = tick - began;
        check(age < 2050, "descent timeout " + p.position() + " release=" + release);
        if (age == 6) click(mc, "cruise");
        if (age == 14) {
            input(mc, 0, "12288");
            button(mc, "speed.256");
            button(mc, "auto");
            button(mc, "engage");
            p.setXRot(18);
        }
        if (tick % 30 == 0) System.out.println("DROP " + age + " " + p.position() + " full=" + full + " walk=" + walking
                + " local=" + (ship == null ? "-" : ship.feet(p)) + " falling=" + falling + " stop=" + (stopTick - releaseTick));
        if (ship != null) {
            check(departed == 0, "recaptured");
            if (full < 78) return;
            check(ship.navigationValue() == 2560 && ship.automatic(), "lost full speed");
            record = true;
            if (large && scenario.contains("-well")) {
                well(mc, ship);
            } else if (large) {
                if (issued == 0) {
                    issued = tick;
                    p.setYRot(ship.bow() + 23.75f);
                    p.setXRot(43.25f);
                    click(mc, "panel");
                }
                int menu = tick - issued;
                if (menu == 8) ClientSmoke.shot(mc, "release-menu");
                if (menu == 12) selectExit(mc);
                check(menu < 26, "panel release stalled");
            } else walk(mc, ship);
            yaw = p.getYRot();
            pitch = p.getXRot();
            groundBefore = FlightGroundProbe.frames();
            return;
        }
        var o = mc.options;
        o.keyUp.setDown(false);
        o.keyShift.setDown(false);
        if (departed == 0) {
            if (Math.hypot(p.getX() - start.x(), p.getZ() - start.z()) <= 1000) {
                check(++edge <= 2, "returned to physical origin " + p.position());
                return;
            }
            departed = tick;
            check(large || hatch, "door never opened");
            lastY = p.getY();
        }
        int t = tick - departed;
        if (t < 23) {
            double err = Math.max(Math.abs(p.getXRot() - pitch), Math.abs(Mth.wrapDegrees(p.getYRot() - yaw)));
            maxLook = Math.max(maxLook, err);
            check(err < .05, "look jump " + err);
        }
        if (t == 6 || t == 25 || t == 45 || t == 65 || t == 90
                || scenario.contains("-well") && t >= 80 && t <= 105 && t % 5 == 0)
            ClientSmoke.shot(mc, "release-" + t);
        if (t == 23) {
            check(FlightGroundProbe.frames() > groundBefore + 5, "map dropped " + groundBefore + "/" + FlightGroundProbe.frames());
        }
        if (scenario.contains("-well")) {
            if (t >= 23 && t <= 67) p.setXRot(Mth.approach(p.getXRot(), t < 51 ? -76 : 65, 9));
            if (t == 48) ClientSmoke.shot(mc, "release-overhead");
        } else if (t >= 23 && t < 32) {
            p.setXRot(Mth.approach(p.getXRot(), 65, 4));
        }
        if (t % 25 == 0) Files.writeString(Path.of("descent.csv"), trace.toString());
        check(!p.hasEffect(MobEffects.SLOW_FALLING) && !p.hasEffect(MobEffects.LEVITATION), "unrequested effect");
        check(p.getHealth() == 20 || IMPACT && p.isDeadOrDying(), "damage before landing " + p.position());
        if (IMPACT) check(!p.isInWaterOrBubble() && t < 700, "expected natural dry ground " + p.position());
        if (landed == 0 && lastY - p.getY() > .01) falling++;
        vertical = Math.max(vertical, lastY - p.getY());
        minY = Math.min(minY, p.getY());
        lastY = p.getY();
        if (landed == 0 && !(IMPACT ? p.isDeadOrDying() : p.isInWaterOrBubble())) return;
        o.keyJump.setDown(p.isInWaterOrBubble());
        if (landed == 0) {
            landed = tick;
            ClientSmoke.shot(mc, "release-land");
            check(falling > 65 && minY < 165 && vertical > 2.4 && vertical < 4, "fall " + falling + "/" + vertical);
        }
        int surface = tick - landed;
        if (surface == 20) record = false;
        if (surface == 60 && !IMPACT) p.setXRot(-89);
        if (surface == 95 && !IMPACT) ClientSmoke.shot(mc, "release-ship");
        if (surface == 110 && !IMPACT) p.setXRot(5);
        if (surface < (IMPACT || scenario.contains("-quick") ? 25 : 170) || stopTick == 0) return;
        if (IMPACT) check(fallDeath && mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen, "fall was protected");
        tickets(mc, true);
        fixture(mc, who -> {
            var s = serverShip;
            boolean loaded = !s.isRemoved() && who.serverLevel().getEntity(s.getUUID()) == s;
            // The last player may die and lose their chunk tickets. Verify the UUID and cargo
            // on a real visit after respawning, independently of the old instance.
            if (IMPACT) System.out.println("Ground ship in memory=" + loaded + " removal=" + s.getRemovalReason()
                    + " running=" + s.running() + " epoch=" + s.epoch());
            check((loaded || IMPACT) && !s.running() && s.epoch() == 1
                    && s.navigation() == NavMode.MANUAL && stopTick >= releaseTick, "uncrewed arrival " + s.pose() + "/" + s.navigation());
            check(Voyage.distance(s.pose(), release) < .01 && CabinEntity.current(who) == null, "anchor or crew leak");
            check(who.getHealth() == (IMPACT ? 0 : 20) && !who.hasEffect(MobEffects.SLOW_FALLING), "unexpected health or potion");
            if (loaded) check(s.blocks().values().stream().anyMatch(v -> v.is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK)), "gold");
            var goal = s.pose().world(large ? GungnirDeck.WELL : new Point(4.1, 0, DaylightDeck.HATCH_Z));
            check(Math.hypot(goal.x() - who.getX(), goal.z() - who.getZ()) < 2, "wrong drop column");
        });
        var finalShip = serverShip;
        serverShip = null;
        record = false;
        film.close();
        captures.forEach(CompletableFuture::join);
        Files.writeString(Path.of("navigation.txt"), world + "\n" + finalShip.getUUID() + "\n" + release.x() + "\n"
                + release.y() + "\n" + release.z() + "\n" + release.yaw());
        Files.writeString(Path.of("descent.csv"), trace.toString());
        Files.writeString(Path.of("frames.csv"), frames);
        String result = "PASS " + scenario + " full=" + full + " falling=" + falling + " edge=" + edge + " ticks=" + (landed - departed)
                + " maxLookError=" + maxLook + " maxVertical=" + vertical + " stopDelay=" + (stopTick - releaseTick)
                + " depth=" + (release.y() - minY) + " at=" + release
                + (IMPACT ? " health=0 cause=minecraft:fall natural ground" : " health=20") + " gold tickets";
        Files.writeString(Path.of("drop-result.txt"), result);
        if (IMPACT) {
            recovery = finalShip.getUUID();
            recoveryTick = tick;
            impact = p.position();
            p.respawn();
            return;
        }
        Files.writeString(Path.of("result.txt"), result);
        HighFlightSmoke.leave(mc);
    }

    private static void revisit(Minecraft mc, int age) throws IOException {
        check(age < 300, "respawn timeout");
        if (age == 30) {
            fixture(mc, who -> {
                check(who.isAlive() && who.getHealth() == 20 && CabinEntity.current(who) == null
                        && who.position().distanceTo(impact) > 1000, "did not respawn at spawn");
                who.connection.teleport(impact.x, impact.y + .01, impact.z, 0, -80);
            });
        }
        if (age < 135) return;
        fixture(mc, who -> {
            check(who.isAlive() && who.position().distanceTo(impact) < 2 && CabinEntity.current(who) == null, "return");
            var s = (CabinEntity) who.serverLevel().getEntity(recovery);
            check(s != null && !s.isRemoved() && !s.running() && s.epoch() == 1 && Voyage.distance(s.pose(), release) < .01
                    && s.blocks().values().stream().anyMatch(v -> v.is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK)),
                    "ship or cargo missing after death");
        });
        tickets(mc, true);
        Files.writeString(Path.of("result.txt"), Files.readString(Path.of("drop-result.txt")) + " respawn, revisit same ship and cargo");
        HighFlightSmoke.leave(mc);
    }

    static void selectExit(Minecraft mc) {
        var screen = mc.screen;
        check(screen != null && screen.getClass().getSimpleName().equals("CabinPanel"), "panel");
        check(NavigationSmoke.press(mc, "disembark"), "exit button");
    }

    /** Walk from the actual pilot seat down all three lifts to the glass, without a location command. */
    private static void well(Minecraft mc, CabinEntity ship) throws IOException {
        int n = ++walking;
        var p = mc.player;
        var o = mc.options;
        if (n == 1) o.keyShift.setDown(true);
        if (n == 5) o.keyShift.setDown(false);
        if (n < 15) return;
        var at = ship.feet(p);
        check(!ship.driving(p) && n < 198, "missed moving well " + at);
        // Capture the available up/down hints while stationary on each landing, before the next key press.
        if (n == 68 || n == 82 || n == 97 || n == 112)
            ClientSmoke.shot(mc, "release-lift-d" + (GungnirDeck.room(at) + 1));
        if (n < 40) {
            p.setYRot(ship.heading());
            p.setXRot(16);
            o.keyUp.setDown(at.z() < -.75);
        } else if (n < 70) {
            p.setYRot(ship.heading() - 90);
            o.keyUp.setDown(at.x() < GungnirDeck.pad(0).x() - .25);
        } else if (n < 115) {
            o.keyUp.setDown(false);
            if ((n - 70) % 15 == 0)
                check(GungnirDeck.lift(at) == (n - 70) / 15, "missed moving lift " + n + " " + at);
            o.keyShift.setDown((n - 70) % 15 < 4);
        } else {
            check(GungnirDeck.room(at) == 3, "missed D4 " + at);
            o.keyUp.setDown(at.x() < GungnirDeck.WELL.x() - .25);
            p.setXRot(Math.min(65, 16 + (n - 115) * 1.35f));
            if (n == 162) {
                check(GungnirDeck.exit(at), "missed moving glass " + at);
                ClientSmoke.shot(mc, "release-glass");
            }
            if (n == 170) o.keyShift.setDown(true);
        }
    }

    private static void walk(Minecraft mc, CabinEntity ship) {
        int n = ++walking;
        var p = mc.player;
        var o = mc.options;
        if (n == 1) o.keyShift.setDown(true);
        if (n == 5) o.keyShift.setDown(false);
        if (n < 15) return;
        var at = ship.feet(p);
        check(!ship.driving(p) && n < 275, "walk to door " + at);
        if (n < 40) {
            p.setYRot(ship.heading() + 90);
            o.keyUp.setDown(at.x() > .35);
        } else if (at.z() > DaylightDeck.HATCH_Z + .34) {
            p.setYRot(ship.heading() + 180);
            o.keyUp.setDown(true);
        } else {
            p.setYRot(ship.heading() - 90);
            p.setXRot(35);
            o.keyUp.setDown(true);
            hatch |= ship.hatchOpen();
            check(Math.abs(at.z() - DaylightDeck.HATCH_Z) < .7, "walked past door " + at);
        }
    }

    static void reloaded(Minecraft mc, int tick, String world, UUID id) throws IOException {
        mc.options.keyJump.setDown(mc.player.isInWaterOrBubble());
        if (tick < 150) return;
        var s = Files.readAllLines(Path.of("navigation.txt"));
        var saved = new Pose(Double.parseDouble(s.get(2)), Double.parseDouble(s.get(3)), Double.parseDouble(s.get(4)), 0);
        fixture(mc, p -> {
            var ship = (CabinEntity)p.serverLevel().getEntity(id);
            check(ship != null && Voyage.distance(saved, ship.pose()) < .01 && ship.epoch() == 1
                    && ship.navigation() == NavMode.MANUAL && !ship.running(), "missing ship on reload");
            check(ship.blocks().values().stream().anyMatch(b -> b.is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK)),
                    "missing cargo on reload");
            check(CabinEntity.current(p) == null && !p.hasEffect(MobEffects.SLOW_FALLING) && p.getHealth() == 20, "player restored aboard");
        });
        tickets(mc, true);
        Files.writeString(Path.of("result.txt"), "PASS uncrewed ship and cargo at actual drop, player on surface " + world);
        HighFlightSmoke.leave(mc);
    }

    private DescentSmoke() {}
}
