package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;

import static dev.starship.space.cabin.Walker.*;

/** Real bound keys on the ground and in the turning hangar. Never set a velocity or a predicted position. */
final class FootingSmoke {
    private enum Case {
        STONE(Blocks.STONE), ICE(Blocks.PACKED_ICE), BLUE(Blocks.BLUE_ICE),
        SOUL(Blocks.SOUL_SAND), HONEY(Blocks.HONEY_BLOCK), HONEY_JUMP(Blocks.HONEY_BLOCK),
        SLIME(Blocks.SLIME_BLOCK), SOFT_LANDING(Blocks.SLIME_BLOCK), SEAM(Blocks.PACKED_ICE), LADDER(Blocks.STONE);

        final Block block;
        Case(Block block) { this.block = block; }

        int input(int t) {
            return switch (this) {
                case HONEY_JUMP, SLIME -> t == 0 ? JUMP : 0;
                case SOFT_LANDING -> t == 0 ? JUMP : t >= 6 && t < 22 ? SNEAK : 0;
                case LADDER -> t < 24 ? FORWARD : t < 34 ? SNEAK : 0;
                default -> t < 16 ? FORWARD : 0;
            };
        }
    }
    private static final int FIRST = 30, PERIOD = 88, BEGIN = 27, COUNT = 48;
    private static final Case[] TESTS = Case.values();
    private static final int SECOND = FIRST + TESTS.length * PERIOD + 92;
    private static final Point[][] ground = new Point[TESTS.length][COUNT];
    private static final StringBuilder results = new StringBuilder(
            "case,tick,keys,groundX,groundY,groundZ,cabinX,cabinY,cabinZ,horizontalError,verticalError\n");
    private static double worst, vertical, mismatch, maxX, maxY;
    private static Point start;
    private static UUID shipId;
    private static float heading;
    private static int tick;

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Footing tick " + tick + " " + message);
    }

    private static void put(ServerLevel level, CabinEntity ship, int x, int y, int z, BlockState state) {
        var pos = ship == null ? new BlockPos(x, y - 51, z) : ship.storage(new Cell(x, y, z));
        check(pos != null, "inactive storage");
        if (level.getBlockState(pos) != state)
            check(level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE), "fixture " + pos);
    }

    private static void prepare(ServerLevel level, CabinEntity ship, ServerPlayer player, Case test) {
        if (ship != null) ship.leave(player, false);
        // Cover every candidate in the central landing area so reboarding uses the top of the floor.
        for (int x = -3; x <= 3; x++) for (int z = -4; z < 13; z++) {
            var block = test == Case.SEAM && z >= 0 ? Blocks.STONE : test.block;
            put(level, ship, x, 0, z, block.defaultBlockState());
        }
        if (ship != null) for (int y = 1; y <= 2; y++) put(level, ship, 2, y, 0, Blocks.AIR.defaultBlockState());
        if (test == Case.LADDER) {
            for (int y = 1; y < 7; y++) {
                put(level, ship, 0, y, -1, Blocks.STONE.defaultBlockState());
                put(level, ship, 0, y, -2, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
            }
        }
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var player = mc.player;
        var server = mc.getSingleplayerServer();
        var uid = player.getUUID();
        if (time == 12) player.connection.sendCommand("tp @s 0.5 -50 -1.5 0 0");
        // Keep the swept hull clear of the ground fixture at y=-51, including its six-block ladder.
        if (time == SECOND - 76) player.connection.sendCommand("tp @s 82 -25 70 0 0");
        if (time == SECOND - 60) player.connection.sendCommand("starship g0 hangar");
        if (time == SECOND - 36) player.connection.sendCommand("starship g0 course");
        boolean aboard = time >= SECOND;
        int index = time - (aboard ? SECOND : FIRST);
        if (index < 0 || index >= TESTS.length * PERIOD) return;
        int scene = index / PERIOD, stage = index % PERIOD;
        var test = TESTS[scene];
        var ship = CabinClient.active();
        if (stage == 0) {
            if (aboard) {
                check(ship != null, "no test hangar");
                shipId = ship.getUUID();
            }
            server.submit(() -> prepare(server.overworld(), aboard ? (CabinEntity) server.overworld().getEntity(shipId) : null,
                    server.getPlayerList().getPlayer(uid), test)).join();
        }
        if (stage == 7) {
            if (aboard) {
                server.submit(() -> {
                    var vessel = (CabinEntity) server.overworld().getEntity(shipId);
                    var pilot = server.getPlayerList().getPlayer(uid);
                    check(vessel.board(pilot) && vessel.control(pilot, "orbit"), "reboard " + test);
                }).join();
            } else player.connection.sendCommand("tp @s 0.5 -50 -1.5 0 0");
        }
        int t = stage - BEGIN;
        if (t < 0) return;
        check((ship != null) == aboard && !player.isPassenger() && !player.getAbilities().flying, "frame mismatch");
        var at = aboard ? ship.feet(player) : new Point(player.getX() - .5, player.getY() + 51, player.getZ());
        if (t == 0) {
            check(aboard ? ship.supported(player) : player.onGround(), "no support " + test + " " + at);
            check(Math.abs(at.x()) < .001 && Math.abs(at.z() + 1.5) < .001, "wrong start " + test + " " + at);
            start = at;
            maxX = maxY = 0;
            heading = aboard ? ship.heading() : 0;
            player.setYRot(heading);
            player.setXRot(0);
        }
        if (t > 0 && t <= COUNT) {
            var delta = new Point(at.x() - start.x(), at.y() - start.y(), at.z() - start.z());
            if (!aboard) ground[scene][t - 1] = delta;
            else {
                var base = ground[scene][t - 1];
                double dx = Math.hypot(delta.x() - base.x(), delta.z() - base.z());
                double dy = Math.abs(delta.y() - base.y());
                maxX = Math.max(maxX, dx);
                maxY = Math.max(maxY, dy);
                worst = Math.max(worst, dx);
                vertical = Math.max(vertical, dy);
                results.append(test).append(',').append(t).append(',').append(test.input(t - 1))
                        .append(',').append(base.x()).append(',').append(base.y()).append(',').append(base.z())
                        .append(',').append(delta.x()).append(',').append(delta.y()).append(',').append(delta.z())
                        .append(',').append(dx).append(',').append(dy).append('\n');
            }
            if (t == COUNT) {
                System.out.println("G0 surface " + test + " " + (aboard ? "orbit" : "ground") + " end=" + delta
                        + " maxHorizontal=" + maxX + " vertical=" + maxY);
                if (aboard) check(Math.abs(Mth.wrapDegrees(ship.heading() - heading)) > 1,
                        "did not turn " + test + " " + ship.position() + " heading " + heading + " to " + ship.heading());
                if (test == Case.LADDER) check(ground[scene][23].y() > 2, "ladder not climbed");
                if (test == Case.SLIME) check(ground[scene][15].y() > .3, "slime did not bounce");
                if (test == Case.SOFT_LANDING) check(ground[scene][15].y() == 0, "crouched rebound");
                if (test == Case.HONEY_JUMP) check(ground[scene][0].y() > .2 && ground[scene][0].y() < .22, "jump");
            }
        }
        PaceSmoke.input(mc, t < COUNT ? test.input(t) : 0);
        // Reading the framebuffer and writing a PNG can block the client for more than the input grace
        // period. Keep the server's neutral-input fallback out of this same-key trajectory comparison.
        if (aboard && t == COUNT && (test == Case.LADDER || test == Case.BLUE))
            ClientSmoke.shot(mc, "surface-" + test);
        if (aboard && stage == PERIOD - 1) {
            var other = server.submit(() -> {
                var vessel = (CabinEntity) server.overworld().getEntity(shipId);
                return vessel.feet(server.getPlayerList().getPlayer(uid));
            }).join();
            mismatch = Math.max(mismatch, Math.max(Math.abs(at.y() - other.y()), Math.hypot(at.x() - other.x(), at.z() - other.z())));
            Files.writeString(Path.of("footing.csv"), results);
            if (scene == TESTS.length - 1) {
                String message = "ground vs orbit " + COUNT * TESTS.length + " samples maxHorizontal="
                        + worst + " maxVertical=" + vertical + " serverDifference=" + mismatch;
                check(worst < .001 && vertical < .001 && mismatch < .001, message);
                Files.writeString(Path.of("result.txt"), "PASS " + message);
                mc.stop();
            }
        }
    }

    private FootingSmoke() {}
}
