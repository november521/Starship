package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** Real vanilla movement, camera and key edges in a fresh flat test world. */
final class GungnirTransitSmoke {
    private static final int[] DEPTH = {4, 8, 12};
    private static final double[] OFFSET = {0, .32, -1.53};
    private static final float[] YAW = {-179, 56, 179}, PITCH = {70, -20, -70};
    private static final int[] FLOOR = {3, 2, 1, 0, 1, 2, 3};
    private static final StringBuilder trace = new StringBuilder(
            "tick,phase,x,y,z,yaw,pitch,aboard,levitation,eyeHeight\n");
    private static final StringBuilder frames = new StringBuilder(
            "frame,ms,tick,phase,x,y,z,yaw,pitch,lookError,capture\n");
    private static final boolean CAPTURE = Boolean.getBoolean("starship.transitCapture");
    private static final double Y = -48;
    private static CabinEntity ship;
    private static int time, trial, start, arrived, liftStart, lastFloor, changes, frame, readings, braking;
    private static float expectedYaw, expectedPitch;
    private static double exitY, maxDescentStep, fastest, lowestHealth;
    private static int falling;
    private static double lastY, maxStep, maxError, maxOffset, maxHandoff, maxCameraError, minEye = 2;
    private static double lastCameraY, maxDrop;
    private static String phase = "";
    private static long begin;
    private static int cancelTest, renewed;
    private static String stats;
    private static Point previous;
    private static boolean watchCamera, clip;
    private static ByteBuffer pixels;
    private static FileChannel video;
    private static int captureIndex;

    private static void check(boolean condition, String why) {
        if (!condition) throw new IllegalStateException("G1 transit " + time + " " + phase + " " + why);
    }

    // The same ship stays parked for all approaches. Change only the test platform below it.
    private static void fixture(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        int floor = (int) Y - DEPTH[trial];
        server.submit(() -> {
            var world = server.overworld();
            var p = server.getPlayerList().getPlayer(id);
            if (trial == 0) {
                p.setGameMode(GameType.CREATIVE);
                var cabin = Starship.CABIN.get().create(world);
                cabin.moveTo(.5 - GungnirDeck.WELL.x(), Y, .5 - GungnirDeck.WELL.z(), 0, 0);
                check(cabin.prepareDock(p, CabinPlan.GUNGNIR) && world.addFreshEntity(cabin), "spawn");
            }
            p.setGameMode(GameType.SURVIVAL);
            p.connection.teleport(.5, -60, -6, 0, 0);
            p.connection.resetPosition();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                if (trial > 0) world.setBlockAndUpdate(new BlockPos(x, floor + 3, z), Blocks.AIR.defaultBlockState());
                if (floor > -60) world.setBlockAndUpdate(new BlockPos(x, floor - 1, z), Blocks.STONE.defaultBlockState());
            }
            return true;
        }).join();
        arrived = 0;
        previous = null;
        start = time;
        phase = "";
        watchCamera = clip = false;
    }

    private static void turn(Minecraft mc, double dx, double dy) {
        var p = mc.player;
        float yaw = p.getYRot(), pitch = p.getXRot();
        p.turn(dx, dy);
        expectedYaw += p.getYRot() - yaw;
        expectedPitch += p.getXRot() - pitch;
    }

    private static double error(float yaw, float pitch) {
        return Math.max(Math.abs(Mth.wrapDegrees(yaw - expectedYaw)), Math.abs(pitch - expectedPitch));
    }

    private static void record(Minecraft mc, Point local, boolean aboard) {
        var p = mc.player;
        double err = error(p.getYRot(), p.getXRot());
        check(err < .05, "look reset " + err + " yaw=" + p.getYRot() + " pitch=" + p.getXRot());
        maxError = Math.max(maxError, err);
        trace.append(time).append(',').append(phase).append(',').append(local.x()).append(',')
                .append(local.y()).append(',').append(local.z()).append(',').append(p.getYRot()).append(',')
                .append(p.getXRot()).append(',').append(aboard).append(',').append(p.hasEffect(MobEffects.LEVITATION))
                .append(',').append(p.getEyeHeight()).append('\n');
        watchCamera = true;
    }

    // Optional raw recording in the isolated test instance. Compressing screenshots
    // on the render thread would itself turn a smooth landing into a low-FPS clip.
    private static int capture(Minecraft mc) throws IOException {
        var target = mc.getMainRenderTarget();
        if (video == null) {
            video = FileChannel.open(Path.of("transit.rgba"), StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            pixels = ByteBuffer.allocateDirect(target.width * target.height * 4);
            Files.writeString(Path.of("size.txt"), target.width + "x" + target.height);
        }
        int previousFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
            GL11.glReadPixels(0, 0, target.width, target.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels.clear());
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousFramebuffer);
        }
        while (pixels.hasRemaining()) video.write(pixels);
        return captureIndex++;
    }

    static void render(Minecraft mc) throws IOException {
        if (!watchCamera || mc.player == null || mc.screen != null || ship == null) return;
        var camera = mc.gameRenderer.getMainCamera();
        var eye = camera.getPosition();
        double err = error(camera.getYRot(), camera.getXRot());
        maxCameraError = Math.max(maxCameraError, err);
        if (liftStart == 0) {
            if (lastCameraY != 0) {
                if (phase.startsWith("drop")) maxDescentStep = Math.max(maxDescentStep, lastCameraY - eye.y);
                else maxDrop = Math.max(maxDrop, lastCameraY - eye.y);
            }
            lastCameraY = eye.y;
        } else {
            double h = eye.y - Y;
            double distance = Double.POSITIVE_INFINITY;
            for (int i = 0; i < 4; i++)
                distance = Math.min(distance, Math.abs(h - GungnirDeck.pad(i).y() - 1.62));
            check(distance < .015, "camera between floors or ducked " + h);
            readings++;
        }
        String name = clip && CAPTURE ? Integer.toString(capture(mc)) : "";
        frames.append(frame++).append(',').append((System.nanoTime() - begin) / 1e6).append(',').append(time)
                .append(',').append(phase).append(',').append(eye.x).append(',').append(eye.y - Y).append(',')
                .append(eye.z).append(',').append(camera.getYRot()).append(',').append(camera.getXRot())
                .append(',').append(err).append(',').append(name).append('\n');
    }

    static void step(Minecraft mc, int tick) throws IOException {
        time = tick;
        var p = mc.player;
        if (tick == 12) {
            begin = System.nanoTime();
            mc.options.hideGui = true;
            p.connection.sendCommand("gamerule sendCommandFeedback false");
            p.connection.sendCommand("tp @s 0.5 -60 -6");
            p.connection.sendCommand("time set 2000");
            p.connection.sendCommand("gamerule doDaylightCycle false");
        }
        if (tick < 65) return;
        if (cancelTest > 0) {
            cancel(mc, tick - cancelTest);
            return;
        }
        if (tick == 65) fixture(mc);
        int age = tick - start;
        if (age < 30) return;
        if (ship == null) ship = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(100)).getFirst();
        if (age == 30) {
            check(Math.abs(ship.wellDepth() - DEPTH[trial]) < .01, "wrong well depth " + ship.wellDepth());
            expectedYaw = YAW[trial];
            expectedPitch = PITCH[trial];
            p.connection.sendCommand("tp @s " + (.5 + OFFSET[trial]) + " " + (Y - DEPTH[trial])
                    + " 0.5 " + expectedYaw + " " + expectedPitch);
            phase = "well" + DEPTH[trial];
            lastCameraY = 0;
        }
        if (age < 36) return;
        var local = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
        boolean aboard = CabinClient.active() == ship;
        if (liftStart != 0) {
            lift(mc, local, aboard);
            return;
        }
        check(age < (arrived == 0 ? 170 : 240), "timeout " + local);
        if (arrived == 0) {
            check(aboard || p.hasEffect(MobEffects.LEVITATION), "missing lift " + local);
            if (previous != null) {
                double dy = local.y() - previous.y();
                check(dy >= -1e-5 && dy <= .181, "vertical step " + dy);
                if (previous.y() >= -.9 && dy > 1e-6) braking++;
                if (aboard) {
                    double delta = Math.hypot(dy, Math.hypot(local.x() - previous.x(), local.z() - previous.z()));
                    maxHandoff = Math.max(maxHandoff, delta);
                    check(delta <= .03, "handoff " + delta);
                }
                maxStep = Math.max(maxStep, dy);
            }
            previous = local;
            if (aboard) {
                arrived = tick;
                check(Math.abs(local.y()) < .001 && GungnirDeck.exit(local), "missed glass " + local);
                check(Math.abs(local.x() - GungnirDeck.WELL.x() - Math.clamp(OFFSET[trial], -.45, .45)) < .005,
                        "recentred " + local);
                System.out.println("G1 transit landed " + DEPTH[trial] + " " + local);
            }
        }
        int dwell = tick - arrived;
        if (arrived > 0 && dwell >= 4) {
            check(!p.hasEffect(MobEffects.LEVITATION), "residual effect");
            if (dwell < 14) check(aboard && Math.abs(local.y()) < 1e-5, "rebound");
        }
        if (arrived == 0 || dwell < 12) {
            clip = trial == 1;
            record(mc, local, aboard);
            if (trial == 1) turn(mc, 4, 2.65);
            if (trial == 2) turn(mc, 3, 0);
            return;
        }
        clip = watchCamera = false;
        if (trial < 2) {
            if (dwell == 14) {
                phase = "drop" + DEPTH[trial];
                exitY = p.getY();
                lastCameraY = 0;
                falling = 0;
                fastest = 0;
                lowestHealth = p.getHealth();
                mc.options.keyShift.setDown(true);
            }
            if (dwell == 19) mc.options.keyShift.setDown(false);
            if (dwell < 15) return;
            if (dwell >= 21) check(!aboard, "recaptured during release");
            check(error(p.getYRot(), p.getXRot()) < .05 && !p.hasEffect(MobEffects.LEVITATION), "exit angle or pull");
            check(!p.hasEffect(MobEffects.SLOW_FALLING), "unrequested slow falling");
            check(exitY - p.getY() < 1.35 && p.getY() <= exitY + .001, "skipped descent " + p.getY());
            if (exitY > p.getY()) falling++;
            fastest = Math.max(fastest, exitY - p.getY());
            lowestHealth = Math.min(lowestHealth, p.getHealth());
            exitY = p.getY();
            record(mc, local, aboard);
            if (dwell < 41 || !p.onGround()) return;
            check(!aboard && falling >= 8 && falling < 20 && fastest > .55
                    && Math.abs(p.getY() - (Y - DEPTH[trial])) < .01
                    && (trial == 0 || lowestHealth < 20), "exit footing or fall damage " + local
                    + " ticks=" + falling + " speed=" + fastest + " hp=" + lowestHealth);
            System.out.println("G1 transit free fall " + DEPTH[trial] + " ticks=" + falling
                    + " hp=" + lowestHealth + " fastest=" + fastest);
            watchCamera = false;
            trial++;
            fixture(mc);
        } else {
            var pad = ship.pose().world(GungnirDeck.pad(3));
            expectedYaw = 49;
            expectedPitch = -12;
            p.connection.sendCommand("tp @s " + (pad.x() + .277) + " " + pad.y() + " " + (pad.z() - .238)
                    + " " + expectedYaw + " " + expectedPitch);
            liftStart = time + 18;
            lastFloor = 3;
            phase = "lift";
        }
    }

    private static void lift(Minecraft mc, Point local, boolean aboard) throws IOException {
        int t = time - liftStart;
        if (t < 0) return;
        check(aboard, "lost pad " + local);
        var p = mc.player;
        int floor = GungnirDeck.lift(ship.feet(p));
        check(floor >= 0 && ship.supported(p), "not supported " + local);
        if (floor != lastFloor) {
            check(++changes < FLOOR.length && FLOOR[changes] == floor && t >= 16, "double/reverse step " + t);
            lastFloor = floor;
            System.out.println("G1 transit D" + (floor + 1) + " " + local + " yaw=" + p.getYRot());
        }
        var pad = GungnirDeck.pad(floor);
        double delta = Math.hypot(local.x() - pad.x() - .277, local.z() - pad.z() + .238);
        maxOffset = Math.max(maxOffset, delta);
        minEye = Math.min(minEye, p.getEyeHeight());
        check(delta < .001 && Math.abs(local.y() - pad.y()) < .001, "changed offset " + local);
        check(!p.isCrouching() && !ship.motion(p).crouching() && minEye > 1.61, "eye dipped");
        record(mc, local, true);
        // Both keys, then six independent presses. Long holds must never repeat.
        int segment = (t - 16) / 24;
        boolean hold = t >= 16 && segment < 6 && (t - 16) % 24 < 14;
        mc.options.keyJump.setDown(t < 6 || hold && segment < 3);
        mc.options.keyShift.setDown(t < 6 || hold && segment >= 3);
        if (t >= 16 && segment < 6 && (t - 16) % 24 == 21)
            check(changes == segment + 1 && floor == FLOOR[segment + 1], "missed key " + segment);
        clip = t >= 49 && t <= 88;
        turn(mc, 5, 1.3);
        if (t < 170) return;
        clip = watchCamera = false;
        if (video != null) video.close();
        Files.writeString(Path.of("ticks.csv"), trace);
        Files.writeString(Path.of("frames.csv"), frames);
        stats = String.format(Locale.ROOT,
                "frames=%d liftFrames=%d changes=%d maxOffset=%.9f minEye=%.6f maxLookError=%.5f maxCameraError=%.5f "
                        + "maxRise=%.6f decelSamples=%d maxHandoff=%.7f maxCameraDrop=%.6f",
                frame, readings, changes, maxOffset, minEye, maxError, maxCameraError, maxStep, braking, maxHandoff, maxDrop);
        stats += " maxDescentStep=" + maxDescentStep;
        System.out.println("G1 transit " + stats);
        check(changes == 6 && readings > 30 && maxCameraError <= .5 && maxDrop <= .03 && maxDescentStep > .02 && maxDescentStep <= 1.35 && braking >= 18, stats);
        cancelTest = time;
        p.connection.sendCommand("tp @s 0.5 -60 -6.5");
    }

    private static void cancel(Minecraft mc, int age) throws IOException {
        var p = mc.player;
        check(age < 145, "interruption timeout " + p.position());
        if (age == 15) {
            check(CabinClient.active() == null, "external teleport ignored");
            p.connection.sendCommand("tp @s 0.5 -60 0.5 147 33");
        }
        if (age < 25) return;
        if (renewed == 0 && p.getY() > Y - 1.55) {
            check(ship.wellRider() == p.getId(), "not in glass opening");
            // A second source can extend the same instance with the same amplifier.
            // The well must release the player without removing that external effect.
            p.connection.sendCommand("effect give @s minecraft:levitation 30 3 true");
            renewed = age;
        }
        if (renewed == 0 || age - renewed < 8) return;
        var levitation = p.getEffect(MobEffects.LEVITATION);
        check(levitation != null && levitation.getDuration() > 400, "removed another source's effect");
        check(ship.wellRider() == -1 && CabinClient.active() == null && p.getY() < Y - 7,
                "failed to return to approach " + p.position());
        check(Math.abs(p.getYRot() - 147) < .01 && Math.abs(p.getXRot() - 33) < .01, "abort look");
        Files.writeString(Path.of("result.txt"), "PASS wells 4/8/12, free fall 4/8 with normal damage, off-axis, free look, dual key, "
                + "6 edges, holds, external teleport, mid-glass abort, renewed levitation retained, " + stats);
        mc.stop();
    }

    private GungnirTransitSmoke() {}
}
