package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DockChecks;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** Exterior movement uses actual vanilla input and the half-block step, never /board or /leave. */
final class DockSmoke {
    private static UUID id;
    private static Pose origin;
    private static int tick, entries, exits, skipped, phase, dwell;
    private static boolean attached;
    private static double largest, releaseHeight, exitY, initialYaw;
    private static Vec3 lastPos;
    private static final StringBuilder history = new StringBuilder("tick,x,y,z,yaw,ground,aboard,localX,localY,localZ,pilot\n");

    private static void check(boolean pass, String cause) {
        if (!pass) {
            try { Files.writeString(Path.of("crossings.csv"), history); }
            catch (IOException e) { throw new IllegalStateException(e); }
            throw new IllegalStateException("Dock at " + tick + ": " + cause);
        }
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(Path.of("hangar-dock.txt"));
        var world = data.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "unexpected name");
        id = UUID.fromString(data.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("test save not opened"); });
        return world;
    }

    private static void done(Minecraft mc, String outcome) throws IOException {
        Files.writeString(Path.of("crossings.csv"), history);
        Files.writeString(Path.of("result.txt"), "PASS " + outcome + " entries=" + entries + " exits=" + exits
                + " largestTransition=" + largest + " releaseHeight=" + releaseHeight + " uuid=" + id);
        mc.stop();
    }

    private static void takeHelm(Minecraft mc, CabinEntity ship) throws IOException {
        var p = mc.player;
        var o = mc.options;
        double length = ship.plan().size.halfLength();
        var here = ship.feet(p);
        if (phase == 0 || phase == 2) {
            double target = phase == 0 ? length - 2.9 : -length + 2.2;
            double dz = target - here.z();
            double dx = -here.x();
            p.setYRot(ship.heading() + (float) Math.toDegrees(Math.atan2(-dx, dz)));
            p.setXRot(0);
            boolean driving = Math.hypot(dx, dz) > .34;
            o.keyUp.setDown(driving);
            if (!driving && ++dwell >= 8) {
                dwell = 0;
                if (phase == 0) {
                    var targetCell = new Cell(0, 1, ship.plan().size.maxZ() + 1);
                    FreedomSmoke.use(mc, ship, targetCell, 1.5);
                    ClientSmoke.shot(mc, "helm");
                    phase = 1;
                } else {
                    p.setYRot(ship.heading());
                    phase = 3;
                }
            }
        } else if (phase == 1 && ++dwell > 8) {
            check(ship.isPilot(p), "right-click helm failed " + here);
            phase = 2;
            dwell = 0;
        }
        check(skipped < 1600, "did not reach helm " + here);
    }

    static void step(Minecraft mc, int frame, String scenario) throws IOException {
        final int time = frame - skipped;
        tick = time;
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var o = mc.options;
        var active = CabinClient.active();
        boolean bay = scenario.equals("dockbay"), turn = scenario.equals("dockturn");
        if (scenario.equals("dock-rejoin")) {
            if (time == 90) {
                check(active != null && active.getUUID().equals(id) && active.isPilot(p)
                        && active.plan() == CabinPlan.OPEN_HANGAR && active.blocks().size() == 7, "lost dock or role");
                done(mc, "open hangar rejoined, owner at helm, machines restored");
            }
            return;
        }
        if (time == 12) {
            initialYaw = turn ? 37 : 0;
            p.connection.sendCommand("tp @s 0.5 -60 0.5 " + (int) initialYaw + " 0");
        }
        if (time == 42) p.connection.sendCommand(bay ? "starship g0 dock_hangar" : "starship g0 dock");
        if (time < 65) return;

        var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(60));
        check(ships.size() == 1, "missing dock " + ships.size() + " p=" + p.position() + " grounded=" + p.onGround());
        var ship = ships.getFirst();
        if (time == 65) {
            id = ship.getUUID();
            origin = ship.pose();
            check(active == null && ship.plan() == (bay ? CabinPlan.OPEN_HANGAR : CabinPlan.DOCK), "spawn changed membership");
            o.hideGui = true;
        }
        var local = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
        check(!p.isPassenger() && !p.getAbilities().flying, "unwanted flight or vehicle");
        boolean onboard = active != null;
        history.append(time).append(',').append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ())
                .append(',').append(p.getYRot()).append(',').append(p.onGround()).append(',').append(onboard)
                .append(',').append(local.x()).append(',').append(local.y()).append(',').append(local.z())
                .append(',').append(ship.isPilot(p)).append('\n');
        if (onboard != attached) {
            largest = Math.max(largest, lastPos.distanceTo(p.position()));
            if (onboard) {
                entries++;
                check(!ship.isPilot(p), "walk-in granted pilot");
                check(Math.abs(local.z() - ship.plan().opening.edge()) < 1.1, "snapped to centre " + local);
            } else {
                exits++;
                exitY = p.getY();
                releaseHeight = Math.max(releaseHeight, local.y());
            }
            attached = onboard;
        }
        lastPos = p.position();
        if (turn && time >= 150 && time <= 179)
            server.submit(() -> DockChecks.move((CabinEntity) server.overworld().getEntity(id), origin, time - 149)).join();

        if ((time == 201 || time == 367) && phase != 3) {
            check(onboard, "left before helm");
            skipped++;
            takeHelm(mc, active);
            return;
        }
        switch (time) {
            case 68 -> ClientSmoke.shot(mc, "doorway");
            case 75 -> {
                if (!turn) p.connection.sendCommand("tp @s " + (bay ? 5 : 2.7) + " -60 0.5 0 0");
            }
            case 90 -> { if (!turn) o.keyUp.setDown(true); }
            case 125 -> {
                o.keyUp.setDown(false);
                if (!turn) {
                    check(!onboard && p.getZ() < 3.8 && p.getZ() > 3, "passed through closed panel " + p.position());
                    p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
                }
            }
            case 150 -> {
                p.setYRot((float) initialYaw);
                p.setXRot(0);
                o.keyUp.setDown(true);
            }
            case 179 -> o.keyUp.setDown(false);
            case 190 -> {
                check(onboard && entries == 1 && exits == 0 && ship.supported(p), "entry failed " + local);
                check(Math.abs(p.getYRot() - initialYaw) < 8, "camera turned");
                p.connection.sendCommand("starship g0 orbit");
                ClientSmoke.shot(mc, "walk-in");
            }
            case 200 -> {
                check(onboard && !ship.isPilot(p) && Math.abs(ship.heading() - initialYaw) < 6, "unauthorized turn");
                phase = 0;
            }
            case 212 -> {
                check(ship.isPilot(p), "creator unable to take helm");
                p.connection.sendCommand("starship g0 rig");
                p.setYRot(ship.heading());
            }
            case 230 -> {
                check(ship.blocks().size() == 7, "equipment after natural entry");
                if (bay) {
                    Files.writeString(Path.of("hangar-dock.txt"), server.getWorldData().getLevelName() + "\n" + id);
                    done(mc, "large walk-in hangar, solid wall, no automatic helm");
                    return;
                }
                o.keyShift.setDown(true);
                o.keyDown.setDown(true);
            }
            case 304 -> {
                check(onboard && ship.motion(p).crouching() && Math.abs(local.z() - ship.plan().opening.edge()) < .08,
                        "crouch guard " + local);
                o.keyShift.setDown(false);
            }
            case 317 -> o.keyDown.setDown(false);
            case 330 -> {
                check(!onboard && entries == 1 && exits == 1 && p.onGround() && Math.abs(p.getY() + 60) < .01,
                        "walk-off did not reach ground " + p.position());
                check(Math.abs(exitY + 59.5) < .25, "teleported to roof");
                o.keyUp.setDown(true);
            }
            case 356 -> o.keyUp.setDown(false);
            case 366 -> {
                check(onboard && entries == 2 && exits == 1 && !ship.isPilot(p), "reentry " + local);
                phase = 0;
            }
            case 375 -> {
                p.setYRot(ship.heading());
                o.keyDown.setDown(true);
                if (turn) p.connection.sendCommand("starship g0 orbit");
            }
            case 385 -> o.keyJump.setDown(true);
            case 387 -> o.keyJump.setDown(false);
            case 400 -> o.keyDown.setDown(false);
            case 415 -> {
                check(!onboard && entries == 2 && exits == 2 && p.onGround(), "expected single jump-off " + local);
                check(largest < 1 && releaseHeight > .12, "discontinuity " + largest + " jump height=" + releaseHeight);
                if (turn) {
                    done(mc, "oblique walk-in on moving ramp, crouch guard, jump-off during turn");
                    return;
                }
                server.submit(() -> DockChecks.obstruct((CabinEntity) server.overworld().getEntity(id), true)).join();
                p.setYRot(ship.heading());
                o.keyUp.setDown(true);
            }
            case 470 -> {
                check(onboard && local.z() <= -4.29 && ship.blocks().size() == 9, "crossed placed obstruction " + local);
                server.submit(() -> DockChecks.obstruct((CabinEntity) server.overworld().getEntity(id), false)).join();
            }
            case 489 -> {
                o.keyUp.setDown(false);
                check(onboard && local.z() > -2.3 && entries == 3 && exits == 2,
                        "failed after unblocking " + local + " cells=" + ship.blocks().size()
                                + " input=" + p.input.forwardImpulse + " entries=" + entries + " exits=" + exits);
                done(mc, "wall, walking, helm, crouch, walk-off, jump-off, blocked and reopened hatch");
            }
        }
    }
}
