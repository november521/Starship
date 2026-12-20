package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Walker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** Camera, true local input and server position in an orbit crossing the +/-180 degree seam. */
final class MotionSmoke {
    private static int tick, frames, stableFrames, oldSession;
    private static Point previous, current;
    private static int rearFrames, frontFrames;
    private static float requestedYaw, requestedPitch;
    private static double pitchDrift, standingLegSpeed, standingTorsoDrift;
    private static double cameraDrift, yawDrift, verticalDrift, restDrift, step, maxStep, forward;
    private static final StringBuilder rows = new StringBuilder("tick,partial,expectedX,expectedZ,cameraX,cameraZ,delta,relativeYaw\n");

    private static void check(boolean valid, String description) {
        if (!valid) throw new IllegalStateException("Motion tick " + tick + " " + description);
    }

    static void render(Minecraft mc) {
        boolean rear = tick >= 491 && tick <= 506;
        boolean front = tick >= 550 && tick <= 563;
        if (tick < 80 || tick > 425 && !rear && !front || previous == null || current == null) return;
        var ship = CabinClient.active();
        if (ship == null) return;
        var camera = mc.gameRenderer.getMainCamera();
        double f = camera.getPartialTickTime();
        double angle = Mth.rotLerp((float) f, ship.yRotO, ship.heading());
        var hull = new Pose(Mth.lerp(f, ship.xOld, ship.getX()), Mth.lerp(f, ship.yOld, ship.getY()),
                Mth.lerp(f, ship.zOld, ship.getZ()), angle);
        var pos = camera.getPosition();
        var observed = hull.local(new Point(pos.x, pos.y, pos.z));
        if (rear || front) {
            check(camera.isDetached(), "expected third-person camera");
            if (rear) rearFrames++;
            else frontFrames++;
            check(Math.abs(observed.z() - (rear ? -3.86 : 3.86)) < .035, "camera through hull " + observed);
            return;
        }
        double x = Mth.lerp(f, previous.x(), current.x()), z = Mth.lerp(f, previous.z(), current.z());
        double error = Math.hypot(observed.x() - x, observed.z() - z);
        double relativeYaw = Mth.wrapDegrees(camera.getYRot() - angle - requestedYaw);
        pitchDrift = Math.max(pitchDrift, Math.abs(camera.getXRot() - requestedPitch));
        cameraDrift = Math.max(cameraDrift, error);
        yawDrift = Math.max(yawDrift, Math.abs(relativeYaw));
        if (tick > 85 && tick < 135) {
            stableFrames++;
            restDrift = Math.max(restDrift, Math.hypot(observed.x(), observed.z() + 1.5));
            verticalDrift = Math.max(verticalDrift, Math.abs(observed.y() - 1.62));
        }
        frames++;
        rows.append(String.format(Locale.ROOT, "%d,%.5f,%.8f,%.8f,%.8f,%.8f,%.9f,%.6f%n",
                tick, f, x, z, observed.x(), observed.z(), error, relativeYaw));
    }

    private static double discrepancy(Minecraft mc, CabinEntity ship) {
        var server = mc.getSingleplayerServer();
        var actor = mc.player.getUUID();
        var id = ship.getUUID();
        var predicted = current;
        return server.submit(() -> {
            var p = server.getPlayerList().getPlayer(actor);
            var s = (CabinEntity) server.overworld().getEntity(id);
            var local = s.feet(p);
            var projected = s.pose().world(local);
            check(p.distanceToSqr(projected.x(), projected.y(), projected.z()) < 1e-8, "world pose diverged");
            return Math.hypot(predicted.x() - local.x(), predicted.z() - local.z()) + Math.abs(predicted.y() - local.y());
        }).join();
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var keys = mc.options;
        if (tick == 15) p.connection.sendCommand("tp @s -120 -55 -130 179 0");
        if (tick == 40) p.connection.sendCommand("starship g0 spawn");
        if (tick < 65) return;
        var ship = CabinClient.active();
        if (tick <= 431 || tick >= 475) {
            check(ship != null && !p.isPassenger(), "lost free standing");
            previous = current;
            current = ship.feet(p);
            if (previous != null && tick <= 431) {
                step = Math.hypot(current.x() - previous.x(), current.z() - previous.z());
                maxStep = Math.max(maxStep, step);
            }
        }
        if (tick >= 90 && tick <= 134 || tick >= 490 && tick <= 509) {
            standingLegSpeed = Math.max(standingLegSpeed, p.walkAnimation.speed());
            standingTorsoDrift = Math.max(standingTorsoDrift, Math.abs(Mth.wrapDegrees(p.yBodyRot - ship.heading())));
        }
        switch (tick) {
            case 65 -> {
                p.setYRot(ship.heading());
                p.setXRot(0);
                p.connection.sendCommand("starship g0 orbit");
                oldSession = ship.session(p);
                Samples.begin();
            }
            case 135 -> {
                check(ship.heading() < -120, "did not cross the yaw seam");
                keys.keyUp.setDown(true);
            }
            case 136 -> {
                forward = step;
                check(step > .08 && current.z() > -1.41, "no first-tick response " + step);
            }
            case 140 -> keys.keySprint.setDown(true);
            case 142 -> keys.keySprint.setDown(false);
            case 145 -> {
                check(ship.motion(p).sprinting() && step > .24, "sprint");
                check(p.walkAnimation.speed() > .4f, "legs idle while sprinting");
                keys.keyUp.setDown(false);
            }
            case 166 -> {
                check(discrepancy(mc, ship) < .001, "prediction after sprint");
                keys.keyLeft.setDown(true);
                keys.keyUp.setDown(true);
            }
            case 201 -> {
                check(Math.abs(current.x() - 3.2) < .001 && Math.abs(current.z() - 3.7) < .001, "corner " + current);
                keys.keyLeft.setDown(false);
                keys.keyUp.setDown(false);
                keys.keyShift.setDown(true);
                keys.keyDown.setDown(true);
            }
            case 213 -> {
                check(ship.motion(p).crouching() && p.getEyeHeight() < 1.45 && step < .08, "crouch");
                keys.keyShift.setDown(false);
            }
            case 220 -> {
                check(!ship.motion(p).crouching() && p.getEyeHeight() > 1.5, "stand");
                keys.keyJump.setDown(true);
            }
            case 222 -> {
                check(current.y() > .6 && !ship.supported(p), "jump");
                keys.keyJump.setDown(false);
            }
            case 236 -> keys.keyDown.setDown(false);
            case 258 -> {
                check(ship.supported(p) && discrepancy(mc, ship) < .001, "landing");
                keys.keyRight.setDown(true);
            }
            case 274 -> keys.keyRight.setDown(false);
            case 296 -> keys.keyUp.setDown(true);
            case 298 -> keys.keyUp.setDown(false);
            case 300 -> keys.keyUp.setDown(true);
            case 306 -> {
                check(ship.motion(p).sprinting(), "double tap sprint");
                keys.keyUp.setDown(false);
            }
            case 340 -> {
                check(discrepancy(mc, ship) < .001, "rest after double tap");
                p.connection.sendCommand("starship g0 stop");
            }
            case 373 -> {
                check(step < .001 && discrepancy(mc, ship) < .001, "stop");
                p.connection.sendCommand("starship g0 orbit");
            }
            // Mouse movement must be immediate and must survive turning through the yaw seam.
            case 385, 395, 405 -> {
                double dx = tick == 385 ? 600 : tick == 395 ? -1400 : 800;
                double dy = tick == 385 ? 200 : tick == 395 ? -300 : 100;
                p.turn(dx, dy);
                requestedYaw += (float) (dx * .15);
                requestedPitch += (float) (dy * .15);
            }
            case 422 -> {
                Samples.finish(mc, "cabin-camera");
                ClientSmoke.shot(mc, "motion-after-turn");
            }
            case 431 -> p.connection.sendCommand("starship g0 leave");
            case 449 -> {
                check(ship == null && p.getAbilities().flying, "exit");
                p.connection.sendCommand("starship g0 board");
            }
            case 475 -> {
                check(ship.session(p) != oldSession, "reused session");
                PacketDistributor.sendToServer(new CabinInput(ship.getId(), ship.epoch(), oldSession, 1000,
                        Walker.JUMP | Walker.FORWARD, 0, 0, CabinInput.MOVE, 255, 255, ship.revision()));
            }
            case 480 -> check(ship.supported(p) && current.z() == -1.5, "obsolete input accepted");
            case 485 -> {
                p.setYRot(ship.heading());
                p.setXRot(0);
                keys.setCameraType(CameraType.THIRD_PERSON_BACK);
                p.connection.sendCommand("starship g0 orbit");
            }
            case 500 -> ClientSmoke.shot(mc, "motion-third-person");
            case 510 -> {
                keys.keyUp.setDown(true);
                keys.setCameraType(CameraType.THIRD_PERSON_FRONT);
            }
            case 542 -> keys.keyUp.setDown(false);
            case 565 -> keys.setCameraType(CameraType.FIRST_PERSON);
            case 573 -> {
                check(frontFrames > 4 && rearFrames > 4, "missing F5 data");
                Files.writeString(Path.of("camera.csv"), rows);
                String result = String.format(Locale.ROOT,
                        "frames=%d standing=%d rear=" + rearFrames + " front=" + frontFrames + " rest=%.8f vertical=%.8f camera=%.8f yaw=%.6f pitch=%.6f idleLeg=%.6f idleTorso=%.6f firstStep=%.4f maxStep=%.4f",
                        frames, stableFrames, restDrift, verticalDrift, cameraDrift, yawDrift, pitchDrift, standingLegSpeed, standingTorsoDrift, forward, maxStep);
                System.out.println("G0 motion " + result);
                check(frames >= 100 && stableFrames > 5, "insufficient frame data " + result);
                check(cameraDrift < .01 && yawDrift < .05 && verticalDrift < .002 && restDrift < .001,
                        "camera mismatch " + result);
                check(pitchDrift < .01 && standingLegSpeed < .01 && standingTorsoDrift < .05, "gait or pitch " + result);
                check(maxStep < .4, "speed spike " + result);
                Files.writeString(Path.of("result.txt"), "PASS G0 camera, prediction, sprint, crouch, jump, session " + result);
                mc.stop();
            }
        }
    }

    private MotionSmoke() {}
}
