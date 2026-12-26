package dev.starship.cabin;

import com.mojang.authlib.GameProfile;
import dev.starship.Starship;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ArrivalTickets;
import dev.starship.space.cabin.Route;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Four ordinary orbit routes sharing a centre. Pilots, inventory and columns must never cross. */
public final class Formation {
    public static final int HEIGHT = 180, CELLS = 13712 + 16;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int[] AISLES = {-10, -5, 1, 6};
    private static final Item[] INPUT = {Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER, Items.STONE};
    private static final Item[] OUTPUT = {Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.SMOOTH_STONE};
    private final List<Hangar> ships = new ArrayList<>();
    private final ServerLevel level;
    private int time, beforeSleep, waiting;
    private final List<Integer> progress = new ArrayList<>();

    public Formation(ServerLevel level) { this.level = level; }

    private static void check(boolean ok, String problem) {
        if (!ok) throw new IllegalStateException(problem);
    }

    private final class Hangar {
        final int number;
        final FakePlayer pilot;
        final CabinEntity ship;
        final Pose origin;

        Hangar(int index) {
            number = index;
            var centre = new Pose(8, HEIGHT, 8, index * 90);
            var at = centre.world(new Point(0, 0, 60));
            origin = new Pose(at.x(), at.y(), at.z(), centre.yaw());
            ship = Starship.CABIN.get().create(level);
            ship.moveTo(at.x(), at.y(), at.z(), (float) centre.yaw(), 0);
            check(ship.prepare(false, CabinPlan.HANGAR), "Hull not clear " + number + " " + origin);
            check(level.addFreshEntity(ship), "Failed to spawn " + number);
            pilot = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "FleetProbe" + index)) {
                @Override public boolean hasPermissions(int rank) { return rank <= 2; }
                @Override public boolean isCreative() { return true; }
            };
            pilot.setPos(ship.position());
            level.getServer().getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(pilot)));
            level.addNewPlayer(pilot);
            check(ship.board(pilot) && ship.control(pilot, "course"), "Failed to open " + number);
            ship.leave(pilot, false);
            var air = Blocks.AIR.defaultBlockState();
            for (int y = 0; y < 8; y++) for (int z = -32; z < 32; z++) for (int x = -15; x <= 15; x++) {
                var cell = new Cell(x, y, z);
                if (Math.abs(x) < 8 && z >= -12 && z < 12 && y > 0 && y < 7) {
                    if (ship.blocks().containsKey(cell)) put(cell, air);
                    continue;
                }
                Block material = y == 4 ? Blocks.SEA_LANTERN : y == 1 ? Blocks.GRAY_CONCRETE
                        : y == 0 || y == 7 ? Blocks.SMOOTH_STONE : Blocks.SMOOTH_QUARTZ;
                put(cell, material.defaultBlockState());
            }
            for (int z : AISLES) {
                put(new Cell(4, 1, z), Blocks.HOPPER.defaultBlockState());
                put(new Cell(4, 2, z), Blocks.FURNACE.defaultBlockState());
                put(new Cell(4, 3, z), Blocks.HOPPER.defaultBlockState());
                put(new Cell(3, 2, z), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
            }
        }

        void put(Cell cell, BlockState state) {
            var p = ship.storage(cell);
            if (level.getBlockState(p) != state)
                check(level.setBlock(p, state, FLAGS), "Unable to place " + cell);
        }

        Container inventory(int x, int y, int z) {
            var at = ship.storage(new Cell(x,y,z));
            if (at == null || !(level.getBlockEntity(at) instanceof Container c))
                throw new IllegalStateException("Unavailable machine " + number + " " + at);
            return c;
        }

        void board() {
            check(ship.blocks().size() == CELLS && ship.board(pilot), "Reboard " + number + " " + ship.blocks().size());
            verify(0);
        }

        void run(boolean load) {
            if (load) for (int z : AISLES) {
                inventory(4, 3, z).setItem(0, new ItemStack(INPUT[number], 4));
                inventory(3, 2, z).setItem(0, new ItemStack(Items.COAL));
            }
            check(ship.control(pilot, "orbit"), "Orbit " + number);
        }

        void verify(int elapsed) {
            var expected = Route.ORBIT.at(origin, elapsed);
            var actual = ship.pose();
            check(!ship.isRemoved() && ship.activeRoom() && ship.contains(pilot) && ship.isPilot(pilot)
                    && ship.blocks().size() == CELLS && ship.supported(pilot)
                    && ship.distanceToSqr(expected.x(), expected.y(), expected.z()) < .000001
                    && Math.abs(Math.IEEEremainder(actual.yaw() - expected.yaw(), 360)) < .001,
                    "Route " + number + " step " + elapsed + " actual " + actual + " expected " + expected);
        }

        int products(boolean ending) {
            int sum = 0;
            for (int z : AISLES) {
                var furnace = inventory(4, 2, z);
                var bottom = inventory(4, 1, z);
                var raw = INPUT[number];
                var product = OUTPUT[number];
                int total = bottom.countItem(product) + furnace.countItem(product)
                        + furnace.countItem(raw) + inventory(4, 3, z).countItem(raw);
                check(total == 4, "Missing, crossed or duplicated cargo in " + number + "/" + z + " count=" + total);
                int ready = bottom.countItem(product);
                check(!ending || ready == 4, "Not unloaded " + number + "/" + z);
                sum += ready;
            }
            return sum;
        }

        void remove() {
            level.removePlayerImmediately(pilot, Entity.RemovalReason.DISCARDED);
            level.getServer().getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(pilot.getUUID())));
            ship.discard();
        }
    }

    private int checkCargo(boolean ending) {
        int sum = 0;
        for (var ship : ships) sum += ship.products(ending);
        return sum;
    }

    private void columns(int expected) {
        int actual = CabinColumns.of(level).size();
        check(actual == expected, "Expected " + expected + " columns, found " + actual);
        System.out.println("Formation " + time + " columns=" + actual);
    }

    /** Drive from one server post event, independent of the render frame rate. */
    public int step() {
        // A fresh normal world may still be streaming the edges of the course. Do not force-load
        // terrain, spawn at an unloaded site or change the live clearance rules for this test.
        if (time == 0) {
            int ready = 0;
            for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++)
                if (level.getChunkSource().getChunkNow(x, z) != null && level.hasChunk(x, z)) ready++;
            if (waiting % 100 == 0 || ready == 169)
                System.out.println("Formation course loaded=" + ready + "/169 after " + waiting + " ticks");
            check(waiting++ < 2000, "Course did not load");
            if (ready < 169) return -1;
        }
        int t = time++;
        if (t < 80 && t % 20 == 0) ships.add(new Hangar(t / 20));
        if (t < 80 && t % 20 == 6) ships.get(t / 20).board();
        if (t == 100 || t == 840) {
            for (var ship : ships) {
                if (t == 840) ship.board();
                ship.run(t == 100);
            }
            columns(60);
            if (t == 840) check(checkCargo(false) == beforeSleep, "Production during sleep");
        }
        if (t >= 100 && t <= 700 || t >= 840 && t <= 1440) {
            int elapsed = t - (t <= 700 ? 100 : 840);
            for (var ship : ships) ship.verify(elapsed);
            if (elapsed % 20 == 0) {
                int n = checkCargo(elapsed == 600 && t == 1440);
                if (!progress.isEmpty()) check(n >= progress.getLast(), "Outputs went backwards");
                progress.add(n);
                if (elapsed % 200 == 0) System.out.println("Formation " + t + " products=" + n);
            }
            if (elapsed == 600) {
                for (var ship : ships) ship.ship.leave(ship.pilot, false);
                columns(60);
            }
        }
        // Crews have left. Idle columns still tick for 100 ticks, then the grid is suspended.
        if (t == 799) {
            beforeSleep = checkCargo(false);
            check(beforeSleep > 0 && beforeSleep < 64, "No production in flight or no jobs to save");
        }
        if (t == 815 || t == 1555) columns(0);
        if (t == 1580) for (var ship : ships) ship.remove();
        if (t == 1610) {
            columns(0);
            check(ArrivalTickets.reservedColumns(level.getServer()) == 0, "Arrival leases");
            check(progress.size() == 62 && progress.getLast() == 64, "Incomplete production");
        }
        return t;
    }
}
