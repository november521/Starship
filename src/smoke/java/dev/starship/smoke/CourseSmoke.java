package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Place the course via real key bindings. Exercise a 1.5-block tunnel, F5, step edges and a moving platform. */
final class CourseSmoke {
    private static final Cell CEILING = new Cell(0, 1, 0), STEP = new Cell(0, 0, 1);
    private static int tick, lowFrames, detached;
    private static double headroom = 3;
    private static boolean lowerTread, upperTread;
    private static final StringBuilder path = new StringBuilder("tick,x,y,z,height,eye,crouch,ground,sprint\n");

    private static void check(boolean pass, String message) {
        if (!pass) throw new IllegalStateException("Course tick " + tick + " " + message);
    }

    private static void aimUse(Minecraft mc, CabinEntity ship, double y, double z) {
        var p = mc.player;
        var at = ship.feet(p);
        p.setYRot(ship.heading() + (z < at.z() ? 180 : 0));
        p.setXRot((float) Math.toDegrees(Math.atan2(at.y() + p.getEyeHeight() - y, Math.abs(z - at.z()))));
        var preview = ship.preview(p, false);
        check(preview != null && preview.placement(), "no guide toward " + y + ", " + z + " from " + at);
        System.out.println("G0 course preview " + preview);
        if (tick == 237) check(preview.bounds().maxY() == 1 && preview.bounds().minZ() == 1, "double slab preview");
        KeyMapping.click(mc.options.keyUse.getKey());
    }

    static void render(Minecraft mc) {
        var ship = CabinClient.active();
        if (ship == null || tick < 105 || tick > 210) return;
        var camera = mc.gameRenderer.getMainCamera();
        double f = camera.getPartialTickTime();
        var pose = new Pose(Mth.lerp(f, ship.xOld, ship.getX()), Mth.lerp(f, ship.yOld, ship.getY()),
                Mth.lerp(f, ship.zOld, ship.getZ()), Mth.rotLerp((float) f, ship.yRotO, ship.heading()));
        var v = camera.getPosition();
        Point eye = pose.local(new Point(v.x, v.y, v.z));
        if (eye.z() >= -.02 && eye.z() <= 1.02 && !camera.isDetached()) {
            lowFrames++;
            headroom = Math.min(headroom, 1.5 - eye.y());
            check(eye.y() < 1.495, "camera inside low slab " + eye);
        }
        if (tick >= 191 && tick < 207) {
            detached++;
            check(camera.isDetached() && Math.abs(eye.z() - 1.14) < .025, "rear camera entered overhang " + eye);
        }
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var keys = mc.options;
        if (tick == 15) p.connection.sendCommand("tp @s 50 -55 52 179 0");
        if (tick == 35) p.connection.sendCommand("starship g0 spawn");
        if (tick < 60) return;
        var ship = CabinClient.active();
        check(ship != null && ship.contains(p) && !p.isPassenger(), "lost free-standing player");
        var state = ship.motion(p);
        var at = state.feet();
        var b = state.playerBounds();
        if (b.maxZ() > 1e-6 && b.minZ() < .999999)
            check(b.maxY() <= 1.50001 && p.getBbHeight() <= 1.50001, "body through slab " + state);
        path.append(tick).append(',').append(at.x()).append(',').append(at.y()).append(',').append(at.z())
                .append(',').append(p.getBbHeight()).append(',').append(p.getEyeHeight()).append(',')
                .append(state.crouching()).append(',').append(state.supported()).append(',').append(state.sprinting()).append('\n');
        if (tick >= 378 && tick <= 396) {
            check(state.supported(), "lifted off stairs " + state);
            if (at.y() == .5) lowerTread = true;
            if (at.y() == 1 && lowerTread) upperTread = true;
        }
        switch (tick) {
            case 60 -> {
                p.connection.sendCommand("starship g0 orbit");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:iron_block");
            }
            case 70 -> aimUse(mc, ship, 3, .5);
            case 78 -> p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:stone_slab");
            case 86 -> aimUse(mc, ship, 2, .5);
            case 95 -> {
                check(ship.blocks().get(CEILING).getValue(SlabBlock.TYPE) == SlabType.TOP, "upper slab");
                p.setYRot(ship.heading());
                p.setXRot(0);
                keys.keyUp.setDown(true);
            }
            case 107 -> {
                check(Math.abs(at.z() + .3) < .001 && !state.crouching(), "standing obstacle " + at);
                keys.keyShift.setDown(true);
            }
            case 119 -> {
                check(at.z() > .3 && state.crouching(), "failed to enter " + state);
                keys.keyShift.setDown(false);
                keys.keyUp.setDown(false);
            }
            case 130 -> {
                check(state.crouching() && p.getEyeHeight() < 1.4, "stood before exit");
                keys.keyJump.setDown(true);
            }
            case 135 -> {
                check(state.crouching() && state.supported() && at.y() == 0, "jump through slab");
                keys.keyJump.setDown(false);
                keys.keyUp.setDown(true);
            }
            case 157 -> keys.keyUp.setDown(false);
            case 177 -> {
                check(!state.crouching() && p.getEyeHeight() > 1.5 && at.z() > 2.7, "still crouched " + state);
                keys.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case 198 -> ClientSmoke.shot(mc, "course-clearance");
            case 208 -> keys.setCameraType(CameraType.FIRST_PERSON);
            case 219 -> aimUse(mc, ship, 0, 1.5);
            case 237 -> {
                check(ship.blocks().get(STEP).getValue(SlabBlock.TYPE) == SlabType.BOTTOM, "lower slab");
                aimUse(mc, ship, .5, 1.5);
            }
            case 254 -> {
                check(ship.blocks().get(STEP).getValue(SlabBlock.TYPE) == SlabType.DOUBLE, "double slab");
                p.setYRot(ship.heading());
                p.setXRot(0);
                keys.keyDown.setDown(true);
            }
            case 257 -> {
                // Take three real steps before jumping the gap. A jump from rest falls short.
                check(at.z() < 3.1 && at.z() > 2.8 && state.supported(), "unexpected run-up " + at);
                keys.keyJump.setDown(true);
            }
            case 259 -> keys.keyJump.setDown(false);
            case 262 -> keys.keyDown.setDown(false);
            case 280 -> {
                check(state.supported() && at.y() == 1, "land on double slab " + at);
                keys.keyShift.setDown(true);
                keys.keyUp.setDown(true);
            }
            case 310 -> {
                check(at.z() > 2.26 && at.z() < 2.3 && at.y() == 1 && state.supported(), "edge guard " + at);
                keys.keyShift.setDown(false);
            }
            case 320 -> keys.keyUp.setDown(false);
            case 342 -> {
                check(at.y() == 0 && at.z() > 3.6 && state.supported(), "failed to step off " + at);
                check(lowFrames > 10 && detached > 4, "not enough camera samples");
                var server = mc.getSingleplayerServer();
                var id = ship.getUUID();
                var who = p.getUUID();
                var other = server.submit(() -> ((CabinEntity) server.overworld().getEntity(id))
                        .motion(server.getPlayerList().getPlayer(who))).join();
                check(state.equals(other), "predicted landing mismatch " + state + " vs " + other);
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:stone_stairs");
                p.connection.sendCommand("starship g0 help");
                p.connection.sendCommand("starship g0 status");
            }
            case 356 -> aimUse(mc, ship, 0, 2.5);
            case 375 -> {
                var stair = ship.blocks().get(new Cell(0, 0, 2));
                check(stair != null && stair.getBlock() instanceof StairBlock
                        && stair.getValue(StairBlock.FACING) == Direction.NORTH, "stairs facing " + stair);
                p.setYRot(ship.heading() + 180);
                p.setXRot(0);
                keys.keyUp.setDown(true);
            }
            case 384 -> keys.keyUp.setDown(false);
            case 399 -> {
                check(upperTread && at.y() == 1, "missed stair tread " + state);
                p.setYRot(ship.heading());
                keys.keyUp.setDown(true);
                keys.keyShift.setDown(true);
            }
            case 439 -> {
                keys.keyUp.setDown(false);
                keys.keyShift.setDown(false);
            }
            case 467 -> {
                check(at.y() == 0 && at.z() > 3.6 && state.supported() && !state.crouching(),
                        "sneak should allow descending half-block stairs " + state);
                Files.writeString(Path.of("course.csv"), path);
                Files.writeString(Path.of("result.txt"), "PASS G0 moving obstacle course, real use key, upper and double slab, "
                        + "forced crouch, jump, edge guard, F5, landing, ascend and descend stairs. framesUnder=" + lowFrames
                        + " minHeadroom=" + headroom + " framesF5=" + detached);
                mc.stop();
            }
        }
    }

    private CourseSmoke() {}
}
