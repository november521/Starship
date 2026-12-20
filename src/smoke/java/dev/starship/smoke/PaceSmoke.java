package dev.starship.smoke;

import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import static dev.starship.space.cabin.Walker.*;

/** A/B the same bound keys against a real vanilla floor and an orbiting cabin with identical clearance. */
final class PaceSmoke {
    private static final int PERIOD = 36, FIRST = 60;
    private static final String[] CASES = {
            "forward", "reverse", "sprint", "crouch", "strafe", "diagonal", "coastJump", "return", "sprintJump", "airTurn"
    };
    private static final int LENGTH = CASES.length * PERIOD, SECOND = FIRST + LENGTH + 80;
    private static final Point[] ground = new Point[LENGTH];
    private static final StringBuilder rows = new StringBuilder("case,tick,keys,vanillaX,vanillaY,vanillaZ,cabinX,cabinY,cabinZ,horizontalError,verticalError\n");
    private static Point start;
    private static double worst, vertical, cumulative;

    private static int drive(int stage, int t) {
        return switch (stage) {
            case 0 -> t < 13 ? FORWARD : 0;
            case 1 -> t < 13 ? BACK : 0;
            case 2 -> t < 12 ? FORWARD | SPRINT : 0;
            case 3 -> t < 21 ? SNEAK | BACK : 0;
            case 4 -> t < 9 ? RIGHT : 0;
            case 5 -> t < 10 ? LEFT | BACK : 0;
            case 6 -> t < 5 ? FORWARD : t == 5 ? JUMP : 0;
            case 7 -> t < 12 ? BACK : 0;
            case 8 -> (t < 9 ? SPRINT | FORWARD : 0) | (t == 3 ? JUMP : 0);
            case 9 -> t < 3 ? BACK : t == 3 ? JUMP | BACK : t < 13 ? LEFT : 0;
            default -> 0;
        };
    }

    private static void input(Minecraft mc, int keys) {
        var o = mc.options;
        o.keyUp.setDown((keys & FORWARD) != 0);
        o.keyDown.setDown((keys & BACK) != 0);
        o.keyLeft.setDown((keys & LEFT) != 0);
        o.keyRight.setDown((keys & RIGHT) != 0);
        o.keySprint.setDown((keys & SPRINT) != 0);
        o.keyShift.setDown((keys & SNEAK) != 0);
        o.keyJump.setDown((keys & JUMP) != 0);
    }

    static void step(Minecraft mc, int time) throws IOException {
        var p = mc.player;
        if (time == 10) {
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                for (int y : new int[]{-51, -47})
                    for (int x = -8; x <= 8; x++)
                        for (int z = -8; z <= 8; z++)
                            server.overworld().setBlock(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 18);
            }).join();
        }
        if (time == 30) p.connection.sendCommand("tp @s 0.5 -50 0.5 0 0");
        if (time == SECOND - 60) p.connection.sendCommand("starship g0 spawn");
        if (time == SECOND - 30) p.connection.sendCommand("starship g0 orbit");
        boolean aboard = time >= SECOND;
        int index = time - (aboard ? SECOND : FIRST);
        if (index < 0 || index > LENGTH) return;
        var ship = CabinClient.active();
        if (p.isPassenger() || p.getAbilities().flying || aboard != (ship != null))
            throw new IllegalStateException("Wrong reference frame " + time);
        var at = aboard ? ship.feet(p) : new Point(p.getX(), p.getY(), p.getZ());
        if (index > 0) {
            int i = index - 1;
            int stage = i / PERIOD, t = i % PERIOD;
            Point delta = new Point(at.x() - start.x(), at.y() - start.y(), at.z() - start.z());
            if (!aboard) {
                ground[i] = delta;
            } else {
                if (Math.abs(at.x()) > 3.19 || Math.abs(at.z()) > 3.69)
                    throw new IllegalStateException("Pace test touched a wall " + stage + " " + at);
                var base = ground[i];
                double error = Math.hypot(base.x() - delta.x(), base.z() - delta.z());
                double dy = Math.abs(base.y() - delta.y());
                worst = Math.max(worst, error);
                vertical = Math.max(vertical, dy);
                cumulative += error;
                rows.append(CASES[stage]).append(',').append(t + 1).append(',').append(drive(stage, t))
                        .append(',').append(base.x()).append(',').append(base.y()).append(',').append(base.z())
                        .append(',').append(delta.x()).append(',').append(delta.y()).append(',').append(delta.z())
                        .append(',').append(error).append(',').append(dy).append('\n');
                if (t == PERIOD - 1) System.out.println("G0 pace " + CASES[stage] + " " + base + " " + delta);
            }
        }
        if (index % PERIOD == 0) {
            if (aboard ? !ship.supported(p) : !p.onGround()) throw new IllegalStateException("No footing " + time);
            start = at;
        }
        input(mc, drive(index / PERIOD, index % PERIOD));
        if (aboard && index == LENGTH) {
            Files.writeString(Path.of("pace.csv"), rows);
            String result = "G0 vanilla/cabin pace samples=" + LENGTH + " maxHorizontal=" + worst
                    + " meanHorizontal=" + cumulative / LENGTH + " maxVertical=" + vertical;
            System.out.println(result);
            if (worst > .001 || vertical > .001) throw new IllegalStateException(result);
            Files.writeString(Path.of("result.txt"), "PASS " + result);
            mc.stop();
        }
    }

    private PaceSmoke() {}
}
