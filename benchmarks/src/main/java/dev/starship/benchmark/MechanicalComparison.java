package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Behavior probe. No subject-specific corrections or simulated player motion. */
final class MechanicalComparison implements RoomExperiment {
    private static final BlockState RAM = Blocks.STICKY_PISTON.defaultBlockState()
            .setValue(PistonBaseBlock.FACING, Direction.EAST);
    private final UUID uid;
    private final StringBuilder log = new StringBuilder();
    private int elapsed;
    private ItemEntity load, honey, still, moving;
    private Vec3 before, start, surface, channel;

    MechanicalComparison(UUID player) { uid = player; }

    private static void put(ServerLevel level, BlockPos at, BlockState state) {
        if (!level.setBlockAndUpdate(at, state)) throw new IllegalStateException("Fixture write " + at + " " + state);
    }

    private static ItemEntity drop(ServerLevel level, BlockPos block, double dy) {
        var e = new ItemEntity(level, block.getX() + .5, block.getY() + dy, block.getZ() + .5,
                new ItemStack(Items.COPPER_INGOT, 7), 0, 0, 0);
        e.setNeverPickUp();
        if (!level.addFreshEntity(e)) throw new IllegalStateException("No item");
        return e;
    }

    private void record(int t, String message) {
        log.append(t).append(' ').append(message).append('\n');
        System.out.println("Mechanics " + t + " " + message);
    }

    private static int water(ServerLevel level, BlockPos p) {
        int count = 0;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            if (level.getBlockState(p.offset(x, 0, z)).is(Blocks.WATER)) count++;
        return count;
    }

    @Override public String step(ServerLevel level, Chamber chamber) {
        int t = elapsed++;
        var foot = chamber.target(-2).below();
        var pilot = level.getPlayerByUUID(uid);
        var lamp = foot.north();
        var plate = foot.east(3);
        var ram = foot.west(2);
        // Leave one air cell below the honey so it cannot adhere to the entire floor.
        var glue = chamber.target(4).west(2);
        var tank = chamber.target(8).below().east(4);
        var flume = chamber.target(-8).below().west(5);
        if (pilot == null || !pilot.isAlive()) throw new IllegalStateException("Lost player");
        if (t == 0) {
            var offset = chamber.offsetFromPlate(pilot);
            if (!(offset.length() < .02)) throw new IllegalStateException("Check starting point " + offset);
            record(t, "footing=" + level.getEntitiesOfClass(Player.class, new AABB(foot)).contains(pilot)
                    + " player=" + pilot.position() + " plateOffset=" + offset + " deck=" + foot);
            put(level, foot, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
            put(level, lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
            put(level, plate, Blocks.OAK_PRESSURE_PLATE.defaultBlockState());
            put(level, glue, RAM);
            put(level, glue.east(), Blocks.HONEY_BLOCK.defaultBlockState());
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
                if (Math.abs(x) == 2 || Math.abs(z) == 2)
                    put(level, tank.offset(x, 0, z), Blocks.GLASS.defaultBlockState());
            put(level, tank, Blocks.WATER.defaultBlockState());
        }
        if (t == 4) {
            load = drop(level, plate, .35);
            honey = drop(level, glue.east(), 1.1);
        }
        if (t == 19) {
            record(t, "feet=" + level.getBlockState(foot).getValue(PressurePlateBlock.POWERED)
                    + " lamp=" + level.getBlockState(lamp).getValue(RedstoneLampBlock.LIT)
                    + " weight=" + level.getBlockState(plate).getValue(PressurePlateBlock.POWERED)
                    + " water=" + water(level, tank)
                    + " plateItem=" + level.getEntitiesOfClass(ItemEntity.class, new AABB(plate)).contains(load)
                    + " honeyGrounded=" + honey.onGround());
            load.discard();
            start = honey.position();
            put(level, glue.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
        if (t == 30) {
            record(t, "honeyExtended=" + level.getBlockState(glue.east(2)).is(Blocks.HONEY_BLOCK)
                    + " honeyTravel=" + honey.position().subtract(start) + " water=" + water(level, tank));
            put(level, glue.above(), Blocks.AIR.defaultBlockState());
            put(level, tank, Blocks.AIR.defaultBlockState());
        }
        if (t == 46) {
            record(t, "feet=" + level.getBlockState(foot).getValue(PressurePlateBlock.POWERED)
                    + " released=" + !level.getBlockState(plate).getValue(PressurePlateBlock.POWERED)
                    + " honeyReturned=" + level.getBlockState(glue.east()).is(Blocks.HONEY_BLOCK)
                    + " honeyNet=" + honey.position().subtract(start));
            if (!honey.isAlive() || honey.getItem().getCount() != 7) throw new IllegalStateException("Lost copper");
            honey.discard();
            put(level, foot, Blocks.AIR.defaultBlockState());
            put(level, ram, RAM);
            put(level, ram.east(), Blocks.QUARTZ_BLOCK.defaultBlockState());
        }
        if (t == 55) {
            before = pilot.position();
            record(t, "lampOff=" + !level.getBlockState(lamp).getValue(RedstoneLampBlock.LIT)
                    + " water=" + water(level, tank) + " pilot=" + before + " plateOffset=" + chamber.offsetFromPlate(pilot));
            put(level, ram.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
        if (t >= 56 && t <= 65 || t == 75) {
            record(t, "x=" + (pilot.getX() - before.x) + " y=" + (pilot.getY() - before.y)
                    + " z=" + (pilot.getZ() - before.z) + " target=" + level.getBlockState(foot));
        }
        if (t == 76) put(level, ram.above(), Blocks.AIR.defaultBlockState());
        if (t == 95) {
            record(t, "retracted=" + level.getBlockState(ram.east()).is(Blocks.QUARTZ_BLOCK)
                    + " pilotNet=" + pilot.position().subtract(before) + " water=" + water(level, tank));
            for (int i = -1; i <= 9; i++) {
                put(level, flume.offset(i, 0, 1), Blocks.GLASS.defaultBlockState());
                put(level, flume.offset(i, 0, -1), Blocks.GLASS.defaultBlockState());
            }
            put(level, flume.west(), Blocks.GLASS.defaultBlockState());
            put(level, flume.east(9), Blocks.GLASS.defaultBlockState());
            put(level, flume, Blocks.WATER.defaultBlockState());
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                put(level, tank.offset(x, 0, z), Blocks.WATER.defaultBlockState());
            // Cover every possible exit direction of the piston, without moving the player.
            // In the one-cell pilot fixture a lateral displacement missed the water entirely.
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                if (Math.max(Math.abs(x), Math.abs(z)) != 2) continue;
                for (int y = 0; y < 2; y++) put(level, foot.offset(x, y, z), Blocks.GLASS.defaultBlockState());
            }
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                for (int y = 0; y < 2; y++) put(level, foot.offset(x, y, z), Blocks.WATER.defaultBlockState());
        }
        if (t == 138) {
            still = drop(level, tank, .27);
            moving = drop(level, flume.east(), .27);
            channel = moving.position();
            surface = still.position();
        }
        if (t == 158 || t == 193 || t == 238) {
            record(t, "well=" + (water(level, foot) + water(level, foot.above()))
                    + " wetOffset=" + chamber.offsetFromPlate(pilot)
                    + " playerInWater=" + pilot.isInWater()
                    + " eyesInWater=" + pilot.getEyeInFluidType().equals(net.neoforged.neoforge.common.NeoForgeMod.WATER_TYPE.value())
                    + " stillInWater=" + still.isInWater() + " rise=" + still.position().subtract(surface)
                    + " movingInWater=" + moving.isInWater() + " current=" + moving.position().subtract(channel));
        }
        if (t != 238) return null;
        for (var e : new ItemEntity[]{still, moving}) {
            if (!e.isAlive() || e.getItem().getCount() != 7) throw new IllegalStateException("Lost wet copper");
            e.discard();
        }
        chamber.verify(level);
        try {
            Files.writeString(Path.of("mechanics.txt"), log);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        return "PASS " + Chamber.ENGINE + " chamber intact, three stacks of seven copper retained. See mechanics.txt for sensor, piston and fluid observations.";
    }
}
