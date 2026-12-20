package dev.starship.smoke;

import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.CameraType;
import net.minecraft.client.Screenshot;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.level.block.Blocks;

/** Continuous in-game camera take. After setup, movement and use come solely from the normal key bindings. */
final class WalkthroughSmoke {
    private static int tick = -200, frame = -1, captures;
    private static String directory;
    private static final AtomicReference<IOException> failure = new AtomicReference<>();
    private static final ThreadPoolExecutor writers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(12), Thread.ofPlatform().daemon().name("walkthrough-", 0).factory(),
            new ThreadPoolExecutor.CallerRunsPolicy());
    private static final StringBuilder trace = new StringBuilder("tick,x,y,z,yaw,crouching,supported,buttons\n");

    private static void check(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException("Walkthrough tick " + tick + " " + reason);
    }

    private static void markers(ServerLevel level) {
        // Ground references stay safely outside the radius-60 flight path.
        for (int i = 0; i < 32; i++) {
            double a = i * Math.PI / 16;
            for (int radius : new int[]{47, 73}) {
                int x = (int) Math.round(-radius * Math.sin(a));
                int z = -60 + (int) Math.round(radius * Math.cos(a));
                for (int y = 0; y <= 11; y++) {
                    var block = y == 11 ? Blocks.SEA_LANTERN : (y / 3) % 2 == 0
                            ? Blocks.WHITE_CONCRETE : Blocks.CYAN_CONCRETE;
                    level.setBlock(new BlockPos(x, -60 + y, z), block.defaultBlockState(), 18);
                }
            }
        }
    }

    static void render(Minecraft mc) throws IOException {
        if (tick < 0 || tick >= 560 || mc.level == null || directory == null) return;
        double time = tick + mc.gameRenderer.getMainCamera().getPartialTickTime();
        int next = (int) (time * 1.5);
        if (next <= frame) return;
        frame = next;
        if (failure.get() != null) throw failure.get();
        var destination = Path.of(directory, String.format(Locale.ROOT, "%05d.png", next));
        // Read the framebuffer on the render thread. Compress bounded, independent copies off-thread.
        var pixels = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        writers.execute(() -> {
            try (pixels) {
                pixels.writeToFile(destination);
            } catch (IOException error) {
                failure.compareAndSet(null, error);
            }
        });
        captures++;
    }

    private static float pan(int begin, int end, double from, double to) {
        double t = Math.clamp((tick - begin) / (double) (end - begin), 0, 1);
        return (float) Mth.lerp(t * t * (3 - 2 * t), from, to);
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time - 200;
        var p = mc.player;
        var keys = mc.options;
        var ship = CabinClient.active();
        if (tick == -180) p.connection.sendCommand("tp @s 0 -60 0 0 0");
        if (tick == -160) p.connection.sendCommand("starship g0 spawn");
        if (tick < -140) return;
        check(ship != null && !p.isPassenger(), "not freely aboard");
        var feet = ship.feet(p);
        switch (tick) {
            case -140 -> {
                directory = "take-" + System.currentTimeMillis();
                Files.createDirectory(Path.of(directory));
                var server = mc.getSingleplayerServer();
                server.submit(() -> markers(server.overworld())).join();
            }
            case -130 -> keys.keyUp.setDown(true);
            case -121 -> keys.keyUp.setDown(false);
            case -101 -> {
                check(feet.z() > .3 && feet.z() < .7, "missed course cell");
                p.connection.sendCommand("starship g0 course");
            }
            case -85 -> {
                check(ship.blocks().isEmpty(), "course intersected a player or partially installed");
                keys.keyDown.setDown(true);
            }
            case -76 -> keys.keyDown.setDown(false);
            case -56 -> {
                check(Math.abs(feet.z() + 1.5) < .001, "failed to return");
                p.connection.sendCommand("starship g0 course");
            }
            case -40 -> {
                check(ship.blocks().size() == 4 && ship.blocks().get(new Cell(0, 0, 0)).is(Blocks.SMOOTH_QUARTZ_STAIRS), "course missing");
                // A second invocation must leave the original course untouched.
                p.connection.sendCommand("starship g0 course");
            }
            case -24 -> {
                check(ship.blocks().size() == 4 && ship.blocks().containsKey(new Cell(2, 1, 0)), "layout " + ship.blocks());
                keys.hideGui = true;
            }
            case -12 -> p.connection.sendCommand("starship g0 orbit");
            case 82 -> keys.setCameraType(CameraType.THIRD_PERSON_BACK);
            case 102 -> keys.keyUp.setDown(true);
            case 116 -> keys.keyUp.setDown(false);
            case 128 -> {
                check(feet.y() == 1, "missed steps");
                keys.keyShift.setDown(true);
                keys.keyUp.setDown(true);
            }
            case 155 -> {
                check(feet.y() == 1 && feet.z() > 2.26, "unsafe edge");
                keys.keyShift.setDown(false);
            }
            case 168 -> keys.keyUp.setDown(false);
            case 211 -> keys.setCameraType(CameraType.FIRST_PERSON);
            case 180, 305 -> keys.keyLeft.setDown(true);
            case 189, 314 -> keys.keyLeft.setDown(false);
            case 239 -> keys.keyUp.setDown(true);
            case 257 -> {
                check(Math.abs(feet.z() - 1.3) < .001, "walked into arch");
                keys.keyShift.setDown(true);
            }
            case 272 -> keys.keyShift.setDown(false);
            case 278 -> check(ship.motion(p).crouching(), "stood up under arch");
            case 289 -> keys.keyUp.setDown(false);
            case 300 -> check(!ship.motion(p).crouching(), "stuck under arch");
            case 366 -> keys.setCameraType(CameraType.THIRD_PERSON_BACK);
            case 378 -> {
                keys.keySprint.setDown(true);
                keys.keyUp.setDown(true);
                keys.keyJump.setDown(true);
            }
            case 381 -> keys.keyJump.setDown(false);
            case 385 -> {
                keys.keyUp.setDown(false);
                keys.keySprint.setDown(false);
            }
            case 403 -> check(feet.y() == 1, "missed jump " + feet);
            case 408 -> keys.keyDown.setDown(true);
            case 422 -> keys.keyDown.setDown(false);
            case 433 -> keys.setCameraType(CameraType.FIRST_PERSON);
            case 440 -> p.connection.sendCommand("starship g0 rig");
            case 448 -> p.connection.sendCommand("starship g0 load");
            case 485 -> KeyMapping.click(keys.keyUse.getKey());
            case 500 -> check(p.containerMenu instanceof FurnaceMenu, "furnace");
            case 517 -> p.closeContainer();
            case 562 -> {
                writers.close();
                if (failure.get() != null) throw failure.get();
                check(captures >= 700, "too few frames " + captures);
                Files.writeString(Path.of(directory, "motion.csv"), trace);
                Files.writeString(Path.of("result.txt"), "PASS G0 walkthrough " + directory + " frames=" + captures);
                mc.stop();
                return;
            }
        }
        if (tick < -45) return;
        double furnaceYaw = Math.toDegrees(Math.atan2(feet.x() + 2, 2.5 - feet.z()));
        double furnacePitch = Math.toDegrees(Math.atan2(p.getEyeHeight() - .5, Math.hypot(feet.x() + 2, 2.5 - feet.z())));
        float yaw = pan(27, 77, 94, 0) + pan(190, 235, 0, -180) + pan(320, 362, 0, 180)
                + pan(441, 479, 0, furnaceYaw) + pan(523, 559, 0, 95 - furnaceYaw);
        float pitch = pan(27, 73, 7, 2) + pan(440, 479, 0, furnacePitch - 2) + pan(523, 559, 0, 5 - furnacePitch);
        p.setYRot(ship.heading() + yaw);
        p.setXRot(pitch);
        if (tick < 0 || tick >= 560) return;
        String buttons = (keys.keyUp.isDown() ? "W " : "") + (keys.keyDown.isDown() ? "S " : "")
                + (keys.keyLeft.isDown() ? "A " : "") + (keys.keyJump.isDown() ? "Jump " : "")
                + (keys.keySprint.isDown() ? "Ctrl " : "") + (keys.keyShift.isDown() ? "Shift" : "");
        trace.append(tick).append(',').append(feet.x()).append(',').append(feet.y()).append(',').append(feet.z())
                .append(',').append(ship.heading()).append(',').append(ship.motion(p).crouching())
                .append(',').append(ship.supported(p)).append(',').append(buttons.trim()).append('\n');
        if (tick % 20 == 0) System.out.println("G0 walk " + tick + " " + feet);
    }

    private WalkthroughSmoke() {}
}
