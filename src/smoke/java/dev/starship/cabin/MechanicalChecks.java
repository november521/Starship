package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Native sensor scheduling, neighboring block events and entity contact on the same orbit. */
public final class MechanicalChecks {
    private static final Cell FOOT = new Cell(0, 0, -2);
    private static final Cell LIGHT = new Cell(0, 0, -3);
    private static final Cell WEIGHT = new Cell(2, 0, 1);
    private static final Cell RAM = new Cell(-3, 0, 0);
    private static final Cell LOAD = new Cell(-2, 0, 0);
    private static final Cell END = new Cell(-1, 0, 0);
    private static final Cell POWER = new Cell(-3, 1, 0);
    private static final Cell PUSHER = new Cell(-2, 0, -2);
    private static final Cell HEAD = new Cell(-1, 0, -2);
    private static final Cell WALL = new Cell(1, 0, -2);
    private static final Cell SIGNAL = new Cell(-2, 1, -2);
    private static final BlockState EAST = Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
    private static ItemEntity dropped;
    private static final Cell SOURCE = new Cell(1, 0, 3);
    private static float progress;

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Mechanics: " + message);
    }

    private static void put(Workshop room, Cell c, Block block) { put(room, c, block.defaultBlockState()); }
    private static void put(Workshop room, Cell c, BlockState state) {
        check(room.level.setBlockAndUpdate(room.pos(c), state), "write " + state + " at " + c + " over " + room.state(c));
    }

    public static void step(ServerLevel level, int t) {
        var ship = ProfileFleet.first();
        var pilot = ProfileFleet.pilot();
        var room = ship.workshop();
        if (t <= 102 || t > 211) check(room != null && ship.contains(pilot), "lost test cabin");
        switch (t) {
            case 0 -> {
                check(ship.control(pilot, "orbit"), "orbit");
                put(room, FOOT, Blocks.STONE_PRESSURE_PLATE);
                put(room, LIGHT, Blocks.REDSTONE_LAMP);
                put(room, WEIGHT, Blocks.OAK_PRESSURE_PLATE);
                var p = room.pos(WEIGHT);
                dropped = new ItemEntity(level, p.getX() + .5, p.getY() + .35, p.getZ() + .5,
                        new ItemStack(Items.COPPER_INGOT, 7), 0, 0, 0);
                dropped.setNeverPickUp();
                check(level.addFreshEntity(dropped) && LooseCargo.aboard(dropped), "item admission");
                put(room, RAM, EAST);
                put(room, LOAD, Blocks.QUARTZ_BLOCK);
                put(room, POWER, Blocks.REDSTONE_BLOCK);
            }
            case 12 -> {
                check(room.state(FOOT).getValue(PressurePlateBlock.POWERED)
                        && room.state(LIGHT).getValue(RedstoneLampBlock.LIT), "feet at " + ship.feet(pilot));
                check(room.state(WEIGHT).getValue(PressurePlateBlock.POWERED), "item plate");
                check(room.state(RAM).getValue(PistonBaseBlock.EXTENDED) && room.state(LOAD).is(Blocks.PISTON_HEAD)
                        && room.state(END).is(Blocks.QUARTZ_BLOCK), "extend " + room.state(RAM) + " " + room.state(LOAD) + " " + room.state(END));
                dropped.discard();
                dropped = null;
                put(room, POWER, Blocks.AIR);
            }
            case 45 -> {
                check(!room.state(WEIGHT).getValue(PressurePlateBlock.POWERED), "item plate stuck");
                check(room.state(FOOT).getValue(PressurePlateBlock.POWERED), "feet released early");
                check(room.state(RAM) == EAST && room.state(LOAD).is(Blocks.QUARTZ_BLOCK) && room.state(END).isAir(), "retract");
                put(room, FOOT, Blocks.AIR);
                put(room, PUSHER, EAST);
                put(room, HEAD, Blocks.QUARTZ_BLOCK);
                put(room, WALL, Blocks.STONE);
                put(room, SIGNAL, Blocks.REDSTONE_BLOCK);
            }
            case 56 -> {
                check(room.state(PUSHER) == EAST && room.state(HEAD).is(Blocks.QUARTZ_BLOCK) && room.state(FOOT).isAir()
                        && Math.abs(ship.feet(pilot).x()) < 1e-5, "pinning stroke " + room.state(PUSHER) + " " + room.state(HEAD)
                        + " " + room.state(FOOT) + " " + room.state(WALL) + " feet=" + ship.feet(pilot));
                check(!room.state(LIGHT).getValue(RedstoneLampBlock.LIT), "lamp did not reset");
                put(room, SIGNAL, Blocks.AIR);
                put(room, WALL, Blocks.AIR);
            }
            case 61 -> put(room, SIGNAL, Blocks.REDSTONE_BLOCK);
            case 72 -> {
                var p = ship.feet(pilot);
                check(room.state(FOOT).is(Blocks.QUARTZ_BLOCK) && p.x() >= .8 - 1e-6 && p.x() < .83
                        && Math.abs(p.z() + 1.5) < 1e-5 && Math.abs(p.y()) < 1e-5,
                        "contact " + p + " " + room.state(PUSHER) + " " + room.state(HEAD) + " " + room.state(FOOT));
                System.out.println("G0 mechanics PASS stone, oak, lamp, sticky extension/retraction, pin rejected, displaced " + p);
                put(room, SIGNAL, Blocks.AIR);
            }
            case 86 -> check(room.state(FOOT).isAir() && room.state(HEAD).is(Blocks.QUARTZ_BLOCK)
                    && ship.feet(pilot).x() > .79 && ship.running(), "contact retract");
            case 88 -> {
                put(room, HEAD, EAST);
                put(room, FOOT, Blocks.SLIME_BLOCK);
                put(room, new Cell(-1, 1, -2), Blocks.REDSTONE_BLOCK);
            }
            case 101 -> {
                var p = ship.feet(pilot);
                check(room.state(WALL).is(Blocks.SLIME_BLOCK) && p.x() > 2.45 && p.x() <= 3.2
                        && Math.abs(p.z() + 1.5) < 1e-5, "slime push " + p + " " + room.state(WALL));
                System.out.println("G0 slime PASS pilot launch along local X " + p);
            }
            case 102 -> {
                ship.control(pilot, "stop");
                ship.leave(pilot, false);
            }
            case 200 -> {
                put(room, POWER, Blocks.REDSTONE_BLOCK);
                put(room, SOURCE, Blocks.WATER);
            }
            case 201 -> {
                var piston = (net.minecraft.world.level.block.piston.PistonMovingBlockEntity) room.machine(END);
                progress = piston.getProgress(1);
                check(progress == .5f, "missed half step " + progress);
            }
            case 208 -> check(room == null && ship.blocks().get(END).is(Blocks.MOVING_PISTON)
                    && CabinColumns.of(level).size() == 0, "mid-stroke sleep");
            case 211 -> {
                pilot.setPos(ship.position());
                check(ship.board(pilot), "resume");
                room = ship.workshop();
                var piston = (net.minecraft.world.level.block.piston.PistonMovingBlockEntity) room.machine(END);
                check(piston.getProgress(1) == progress, "replayed a half step " + piston.getProgress(1));
                check(level.getFluidTicks().hasScheduledTick(room.pos(SOURCE), net.minecraft.world.level.material.Fluids.WATER),
                        "water tick lost");
            }
            case 236 -> {
                check(room.state(LOAD).is(Blocks.PISTON_HEAD) && room.state(END).is(Blocks.QUARTZ_BLOCK)
                        && room.machine(END) == null, "unfinished piston on wake");
                check(!level.getFluidState(room.pos(SOURCE).west()).isEmpty(), "no resumed flow");
                System.out.println("G0 wake PASS piston progress=" + progress + ", quartz and water tick restored");
            }
        }
    }

    private MechanicalChecks() {}
}
