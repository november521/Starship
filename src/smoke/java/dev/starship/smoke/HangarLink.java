package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.LinkMeter;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Repeatable edit sequence after the ordinary two-player crew test. All timings are server ticks. */
final class HangarLink {
    static final int SIZE = 13_712;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private final ServerPlayer pilot, mate;
    private final List<LinkMeter> links;
    private final StringBuilder trace = LinkMeter.header();
    private CabinEntity ship;
    private int last;

    HangarLink(ServerPlayer pilot, ServerPlayer mate) {
        this.pilot = pilot;
        this.mate = mate;
        links = List.of(new LinkMeter(pilot), new LinkMeter(mate));
        for (var p : List.of(pilot, mate)) {
            p.connection.teleport(.5, -40, .5, 0, 0);
            p.connection.resetPosition();
        }
    }

    static Cell patch(int i) { return new Cell((i & 7) - 4, 1 + (i >> 3), 12); }

    private static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalStateException("Dedicated hangar " + msg);
    }

    private static void put(CabinEntity ship, ServerLevel level, Cell cell, Block block) {
        var at = ship.storage(cell);
        var state = block.defaultBlockState();
        if (level.getBlockState(at) != state) check(level.setBlock(at, state, FLAGS), "set " + cell);
    }

    private void build() {
        var level = pilot.serverLevel();
        ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, .5, 0, 0);
        check(ship.prepare(false, CabinPlan.HANGAR) && level.addFreshEntity(ship), "setup");
        check(ship.board(pilot) && ship.control(pilot, "course"), "opening");
        ship.leave(pilot, false);
        fill(ship, level);
    }

    static void fill(CabinEntity ship, ServerLevel level) {
        for (int y = 0; y < 8; y++) for (int z = -32; z < 32; z++) for (int x = -15; x <= 15; x++) {
            var cell = new Cell(x, y, z);
            if (Math.abs(x) < 8 && z >= -12 && z < 12 && y > 0 && y < 7) {
                if (ship.blocks().containsKey(cell)) put(ship, level, cell, Blocks.AIR);
            } else {
                put(ship, level, cell, y == 0 || y == 7 ? Blocks.SMOOTH_STONE : Blocks.SMOOTH_QUARTZ);
            }
        }
    }

    private void sample(int end, String name, int expected) throws IOException {
        for (var meter : links) meter.sample(trace, name, last == 0 ? 0 : end - last, expected);
        last = end;
        Files.writeString(Path.of("link.csv"), trace);
    }

    private void edit(int time, int width) {
        if (time % 5 != 0) return;
        Block material = time == 95 && width == 48 ? Blocks.LIGHT_BLUE_CONCRETE
                : time % 10 == 0 ? Blocks.GRAY_CONCRETE : Blocks.WHITE_CONCRETE;
        for (int i = 0; i < width; i++) {
            check(!ship.blocks().get(patch(i)).is(material), "unchanged edit");
            put(ship, pilot.serverLevel(), patch(i), material);
        }
    }

    boolean step(int t) throws IOException {
        if (t == 100) {
            sample(t, "start", 0);
            build();
        }
        if (t == 108) check(ship.blocks().size() == SIZE && ship.board(pilot) && ship.board(mate), "boarding");
        if (t >= 120) check(ship.contains(pilot) && ship.contains(mate) && ship.isPilot(pilot)
                && ship.blocks().size() == SIZE && ship.activeRoom() && ship.supported(pilot)
                && ship.supported(mate), "crew or room at " + t);
        if (t == 220) sample(t, "build", -SIZE);
        if (t == 320) {
            sample(t, "idle", 0);
            check(ship.control(pilot, "orbit"), "turn");
        }
        if (t > 320 && t < 920) check(ship.running(), "stopped at " + t);
        if (t == 420) sample(t, "turn", 0);
        if (t >= 420 && t < 520) edit(t - 420, 1);
        if (t == 520) sample(t, "single", 20);
        if (t >= 520 && t < 620) edit(t - 520, 48);
        if (t == 620) sample(t, "bulk", 20 * 48);
        if (t == 920) sample(t, "coast", 0);
        if (t == 940) {
            check(!ship.running() && ship.distanceToSqr(.5, -40, .5) < .001, "arrival");
            for (int i = 0; i < 48; i++) check(ship.blocks().get(patch(i)).is(Blocks.LIGHT_BLUE_CONCRETE), "wrong block");
            for (var player : List.of(pilot, mate)) ship.leave(player, true);
            ship.discard();
            return true;
        }
        return false;
    }
}
