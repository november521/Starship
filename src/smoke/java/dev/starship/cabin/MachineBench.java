package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Test-only power source and item inserter. No mod internals, ticking or recipe shortcuts. */
public final class MachineBench {
    public static final Cell MOTOR = new Cell(-1, 0, -1);
    public static final Cell MILL = new Cell(-1, 1, -1);
    public static final Cell SMELTER = new Cell(1, 0, 1);
    public static final Cell CHARGER = new Cell(0, 0, 2);
    public static final Cell POWER = new Cell(0, 1, 2);
    private static final List<Direction> SIDES = new ArrayList<>();

    static {
        SIDES.add(null);
        SIDES.addAll(List.of(Direction.values()));
    }

    private final CabinEntity cabin;
    private int millInput, smeltInput, chargeInput;
    private int gravel, iron, charged;
    private long energy;

    public MachineBench(CabinEntity cabin) {
        this.cabin = cabin;
        for (String name : List.of("create", "mekanism", "ae2"))
            if (!ModList.get().isLoaded(name)) throw new IllegalStateException("Missing optional fixture mod " + name);
    }

    public void install() {
        place(MOTOR, "create:creative_motor");
        place(MILL, "create:millstone");
        place(SMELTER, "mekanism:energized_smelter");
        place(CHARGER, "ae2:charger");
        place(POWER, "ae2:creative_energy_cell");
    }

    private void place(Cell cell, String name) {
        var room = cabin.workshop();
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(name)).orElseThrow();
        if (cell.equals(SMELTER)) {
            var stack = new ItemStack(block);
            var player = ProfileFleet.pilot();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var pos = room.pos(cell).below();
            var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, .5, 0), Direction.UP, pos, false);
            var result = player.gameMode.useItemOn(player, room.level, stack, InteractionHand.MAIN_HAND, hit);
            if (!result.consumesAction()) throw new IllegalStateException("Machine placement: " + result);
            return;
        }
        var state = block.defaultBlockState();
        if (cell.equals(MOTOR)) state = state.setValue(BlockStateProperties.FACING, Direction.UP);
        if (!room.level.setBlockAndUpdate(room.pos(cell), state))
            throw new IllegalStateException("Block did not place " + name + " at " + cell);
    }

    public void verifyLayout() {
        var room = cabin.workshop();
        for (var c : List.of(MOTOR, MILL, SMELTER, CHARGER, POWER)) {
            if (room.machine(c) == null || room.machine(c).isRemoved() || !CabinLayout.device(room.state(c)))
                throw new IllegalStateException("Missing machine " + c + " " + room.state(c));
            System.out.println("G0 real machine " + c + " " + room.state(c) + " " + room.machine(c).getClass().getName());
        }
    }

    private IItemHandler inventory(Cell c, Direction side) {
        var room = cabin.workshop();
        return room.level.getCapability(Capabilities.ItemHandler.BLOCK, room.pos(c), side);
    }

    private int insert(Cell c, String name) {
        var stack = new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElseThrow());
        for (var side : SIDES) {
            var inventory = inventory(c, side);
            if (inventory != null && ItemHandlerHelper.insertItem(inventory, stack, false).isEmpty()) {
                System.out.println("G0 machine inserted " + name + " at " + c + " side=" + side);
                return 1;
            }
        }
        return 0;
    }

    private long supply(Cell c) {
        var room = cabin.workshop();
        for (var side : Direction.values()) {
            var port = room.level.getCapability(Capabilities.EnergyStorage.BLOCK, room.pos(c), side);
            if (port != null && port.canReceive()) {
                int fed = port.receiveEnergy(100_000, false);
                if (fed > 0) return fed;
            }
        }
        return 0;
    }

    private int extract(Cell c, String name) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElseThrow();
        for (var side : SIDES) {
            var inventory = inventory(c, side);
            if (inventory == null) continue;
            for (int i = 0; i < inventory.getSlots(); i++) {
                if (!inventory.getStackInSlot(i).is(item)) continue;
                var taken = inventory.extractItem(i, 64, false);
                if (!taken.isEmpty()) {
                    System.out.println("G0 machine extracted " + taken + " at " + c + " side=" + side);
                    return taken.getCount();
                }
            }
        }
        return 0;
    }

    /** Stage exactly one job per device, quit with the inputs still in the machines. */
    public void stageForRestart() {
        verifyLayout();
        if (insert(MILL, "minecraft:cobblestone") != 1 || insert(SMELTER, "minecraft:raw_iron") != 1
                || insert(CHARGER, "ae2:certus_quartz_crystal") != 1)
            throw new IllegalStateException("Cannot stage the restart jobs");
    }

    public void resumeExistingJobs() {
        verifyLayout();
        // Prevent step() from supplying any new items. Actual outputs must come from the saved machines.
        millInput = smeltInput = chargeInput = 1;
    }

    public void step() {
        if (!cabin.activeRoom()) throw new IllegalStateException("Room not active");
        energy += supply(SMELTER);
        if (millInput == 0) millInput = insert(MILL, "minecraft:cobblestone");
        if (smeltInput == 0) smeltInput = insert(SMELTER, "minecraft:raw_iron");
        if (chargeInput == 0) chargeInput = insert(CHARGER, "ae2:certus_quartz_crystal");
        gravel += extract(MILL, "minecraft:gravel");
        iron += extract(SMELTER, "minecraft:iron_ingot");
        charged += extract(CHARGER, "ae2:charged_certus_quartz_crystal");
        if (gravel > millInput || iron > smeltInput || charged > chargeInput)
            throw new IllegalStateException("Duplicate output " + report());
    }

    public boolean done() { return gravel == 1 && iron == 1 && charged == 1 && energy > 0; }

    public String report() {
        return "Create gravel=" + gravel + "/" + millInput + " Mekanism iron=" + iron + "/" + smeltInput
                + " suppliedFE=" + energy + " AE2 charged=" + charged + "/" + chargeInput;
    }

    public String diagnose() {
        var room = cabin.workshop();
        var b = new StringBuilder();
        for (var c : List.of(MOTOR, MILL, SMELTER, CHARGER, POWER)) {
            var machine = room.machine(c);
            b.append(c).append(" ").append(room.state(c)).append(" ");
            if (machine != null) b.append(machine.saveWithFullMetadata(cabin.registryAccess()));
            b.append("\n");
        }
        return b.toString();
    }
}
