package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Real ticking devices on all three backends. No mod-specific classes, tick calls, or injected FE. */
final class FactoryComparison implements RoomExperiment {
    private static final int JOBS = 4;
    private static final int[] ROWS = {-10, -6, -2, 2, 6, 9};
    private static final Direction[] SIDES = {null, Direction.UP, Direction.DOWN, Direction.NORTH,
            Direction.EAST, Direction.SOUTH, Direction.WEST};
    private final UUID uid;
    private final ItemStack battery;
    private final List<Row> lines = new ArrayList<>();
    private final StringBuilder log = new StringBuilder();
    private int elapsed, allComplete = -1;

    FactoryComparison(UUID uid, ItemStack battery) {
        this.uid = uid;
        this.battery = battery;
    }

    private static void check(boolean valid, String failure) {
        if (!valid) throw new IllegalStateException(failure);
    }

    private static Block block(String key) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(key)).orElseThrow();
    }

    private static Item item(String key) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(key)).orElseThrow();
    }

    /** On client thread, before starting. The empty and full cube share a registry ID. */
    static ItemStack chargedCube(Minecraft mc) {
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(), true, mc.level.registryAccess());
        Item cube = item("mekanism:creative_energy_cube");
        for (var stack : CreativeModeTabs.searchTab().getDisplayItems()) {
            if (!stack.is(cube)) continue;
            var energy = stack.getCapability(Capabilities.EnergyStorage.ITEM);
            if (energy != null && energy.getEnergyStored() > 0) return stack.copy();
        }
        throw new IllegalStateException("No full creative energy cube");
    }

    private static void put(ServerLevel level, BlockPos at, BlockState state) {
        check(level.isEmptyBlock(at) && level.setBlockAndUpdate(at, state), "Fixture write " + at);
    }

    /** Use the block item so Mekanism receives the cube's own filled data components. */
    private static void place(ServerLevel level, ServerPlayer player, BlockPos at, ItemStack stack) {
        var before = player.getMainHandItem();
        var floor = at.below();
        var hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, .5, 0), Direction.UP, floor, false);
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var result = player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit);
            check(result.consumesAction() && level.getBlockEntity(at) != null, "Place " + stack + " at " + at);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, before);
        }
    }

    private static Container container(ServerLevel level, BlockPos at) {
        if (level.getBlockEntity(at) instanceof Container c) return c;
        throw new IllegalStateException("Missing container " + at);
    }

    private static final class Process {
        final Item input, output;
        final BlockPos pos;
        int sent, collected, last = -1, moving;

        Process(BlockPos pos, Item input, Item output) {
            this.pos = pos;
            this.input = input;
            this.output = output;
        }

        void checkPorts(ServerLevel level, int tick) {
            // Never queue a second job before the previous output is physically removed.
            for (var side : SIDES) {
                var cap = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
                if (cap == null) continue;
                for (int i = 0; i < cap.getSlots(); i++) {
                    if (!cap.getStackInSlot(i).is(output)) continue;
                    var stack = cap.extractItem(i, 64, false);
                    if (stack.isEmpty()) continue;
                    check(stack.is(output), "Unexpected item from " + pos);
                    collected += stack.getCount();
                    if (tick >= 40 && tick < 840) moving += stack.getCount();
                    last = tick;
                    check(collected <= sent, "Duplicate output at " + pos);
                }
                if (sent < JOBS && collected == sent
                        && ItemHandlerHelper.insertItem(cap, new ItemStack(input), false).isEmpty()) sent++;
            }
        }

        boolean done() { return collected == JOBS; }

        String report() { return collected + "/" + sent + "/" + moving + "/" + last; }
    }

    private static final class Row {
        final int index;
        final BlockPos motor, power, cube, cable, furnace, raw, fuel, cooked;
        final Process mill, smelter, charger;
        int copper, inMotion;

        Row(Chamber room, int index) {
            this.index = index;
            var base = room.target(ROWS[index]).below();
            motor = base.west(6);
            mill = new Process(motor.above(), Items.COBBLESTONE, Items.GRAVEL);
            charger = new Process(base.west(3), item("ae2:certus_quartz_crystal"),
                    item("ae2:charged_certus_quartz_crystal"));
            power = charger.pos.above();
            smelter = new Process(base.east(index % 2 == 0 ? 3 : 1), Items.RAW_IRON, Items.IRON_INGOT);
            cable = smelter.pos.south();
            cube = cable.south();
            cooked = base.east(6);
            furnace = cooked.above();
            raw = furnace.above();
            fuel = furnace.west();
        }

        void install(ServerLevel level, ServerPlayer pilot, ItemStack battery) {
            put(level, motor, block("create:creative_motor").defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.UP));
            put(level, mill.pos, block("create:millstone").defaultBlockState());
            put(level, charger.pos, block("ae2:charger").defaultBlockState());
            put(level, power, block("ae2:creative_energy_cell").defaultBlockState());
            place(level, pilot, cube, battery.copy());
            place(level, pilot, cable, new ItemStack(block("mekanism:basic_universal_cable")));
            place(level, pilot, smelter.pos, new ItemStack(block("mekanism:energized_smelter")));
            put(level, cooked, Blocks.HOPPER.defaultBlockState());
            put(level, furnace, Blocks.FURNACE.defaultBlockState());
            put(level, raw, Blocks.HOPPER.defaultBlockState());
            put(level, fuel, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
            container(level, raw).setItem(0, new ItemStack(Items.RAW_COPPER, JOBS));
            container(level, fuel).setItem(0, new ItemStack(Items.COAL, 1));
            verify(level);
        }

        void verify(ServerLevel level) {
            for (var at : List.of(motor, mill.pos, smelter.pos, cable, cube, charger.pos, power, cooked, furnace, raw, fuel)) {
                var machine = level.getBlockEntity(at);
                check(machine != null && !machine.isRemoved(), "Invalid device at " + at);
            }
        }

        void tick(ServerLevel level, int tick) {
            mill.checkPorts(level, tick);
            smelter.checkPorts(level, tick);
            charger.checkPorts(level, tick);
            int collected = container(level, cooked).countItem(Items.COPPER_INGOT);
            check(collected >= copper && collected <= JOBS, "Invalid copper count " + index);
            if (tick >= 40 && tick < 840) inMotion += collected - copper;
            copper = collected;
            int total = copper + container(level, raw).countItem(Items.RAW_COPPER)
                    + container(level, furnace).countItem(Items.RAW_COPPER)
                    + container(level, furnace).countItem(Items.COPPER_INGOT);
            check(total == JOBS, "Copper total " + total + " in row " + index);
        }

        boolean done() {
            return mill.done() && smelter.done() && charger.done() && copper == JOBS;
        }

        String report() {
            return "row=" + index + " mill=" + mill.report() + " smelter=" + smelter.report()
                    + " charger=" + charger.report() + " copper=" + copper + "/" + JOBS + "/" + inMotion
                    + " cableSeam=" + (cube.getZ() >> 4 != smelter.pos.getZ() >> 4);
        }
    }

    void move(ServerLevel level, Chamber room) {
        if (elapsed >= 40 && elapsed < 240) room.step(level, 1);
        if (elapsed >= 240 && elapsed < 840) room.step(level, 2);
    }

    private void record(int tick, String line) {
        log.append(tick).append(' ').append(line).append('\n');
        System.out.println("Factory " + tick + " " + line);
    }

    @Override public String step(ServerLevel level, Chamber room) {
        int t = elapsed++;
        var player = (ServerPlayer) level.getPlayerByUUID(uid);
        check(player != null && player.isAlive(), "Lost test player");
        if (t == 0) {
            record(t, "start=" + room.offsetFromPlate(player));
            for (int i = 0; i < ROWS.length; i++) {
                var line = new Row(room, i);
                lines.add(line);
                line.install(level, player, battery);
            }
        }
        if (t >= 40 && t < 240) room.sampleShift();
        if (t == 239) {
            room.finishStage(level, 1);
            record(t, Chamber.ENGINE.equals("terrain") ? "static-control" : "translation-verified");
        }
        if (t >= 240 && t < 840) room.sampleAngle();
        if (t == 839) {
            room.finishStage(level, 2);
            record(t, Chamber.ENGINE.equals("terrain") ? "static-control" : "rotation-verified");
        }
        if (t >= 20 && t % 5 == 0) for (var line : lines) line.tick(level, t);
        if (t % 200 == 0) for (var line : lines) {
            line.verify(level);
            record(t, line.report());
        }
        if (allComplete == -1 && lines.stream().allMatch(Row::done)) allComplete = t;
        if (t < 6000 && (t < 940 || allComplete < 0 || t < allComplete + 100)) return null;
        room.verify(level);
        for (var line : lines) {
            line.verify(level);
            record(t, "final " + line.report());
        }
        record(t, "finished=" + allComplete + " steps=" + t + " end=" + room.offsetFromPlate(player));
        try {
            Files.writeString(Path.of("factory.txt"), log);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        check(allComplete > 0 && t >= allComplete + 100, "Incomplete real production. Inspect factory.txt");
        return "PASS " + Chamber.ENGINE + " 66 devices, 6 rows, 4 jobs each, 24 gravel + 24 iron + 24 charged + 24 copper";
    }
}
