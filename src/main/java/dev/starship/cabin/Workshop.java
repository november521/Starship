package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.BlockState;

/** Server-side access to a cabin's real blocks. The example rig is optional and can be dismantled. */
final class Workshop implements AutoCloseable {
    // Kept solely to load Alpha.8 saves.
    static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("starship", "workshop"));
    static final Cell FURNACE = new Cell(-2, 0, 2);
    static final Cell HOPPER = new Cell(-2, 1, 2);
    static final Cell FEED = new Cell(-2, 2, 2);
    static final Cell SUPPORT = new Cell(-1, 1, 2);
    static final Cell SENSOR = new Cell(-1, 2, 2);
    static final Cell LIGHT = new Cell(0, 2, 2);
    static final Cell CARGO = new Cell(2, 0, 2);
    static final List<Cell> RIG = List.of(FURNACE, HOPPER, FEED, SUPPORT, SENSOR, LIGHT, CARGO);
    static final List<BlockState> INITIAL = List.of(Blocks.FURNACE.defaultBlockState(),
            Blocks.HOPPER.defaultBlockState(), Blocks.CHEST.defaultBlockState(), Blocks.IRON_BLOCK.defaultBlockState(),
            Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST),
            Blocks.REDSTONE_LAMP.defaultBlockState(), Blocks.CHEST.defaultBlockState());

    static final List<Cell> COURSE = List.of(new Cell(0, 0, 1), new Cell(0, 0, 0),
            new Cell(2, 2, 0), new Cell(2, 1, 0));
    private static final List<BlockState> COURSE_STATES = List.of(Blocks.IRON_BLOCK.defaultBlockState(),
            Blocks.SMOOTH_QUARTZ_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH),
            Blocks.IRON_BLOCK.defaultBlockState(),
            Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));

    final CabinColumn column;
    final ServerLevel level;

    private Workshop(CabinColumn column) {
        this.column = column;
        this.level = (ServerLevel) column.getLevel();
    }

    static Workshop open(CabinEntity cabin, CompoundTag saved) {
        var level = (ServerLevel) cabin.level();
        if (level.getMinBuildHeight() > 63 || level.getMaxBuildHeight() <= 67) return null;
        if (!saved.isEmpty() && (saved.getInt("Format") != 1 || !saved.hasUUID("Owner")
                || !cabin.getUUID().equals(saved.getUUID("Owner")))) return null;
        int slot = RoomIndex.get(level).allocate(cabin.getUUID());
        if (slot < 0 || !saved.isEmpty() && saved.getInt("Slot") != slot) return null;
        return new Workshop(CabinColumn.open(cabin, slot, saved));
    }

    BlockPos pos(Cell c) { return column.pos(c); }
    BlockState state(Cell c) { return column.getBlockState(pos(c)); }
    BlockEntity machine(Cell c) { return column.getBlockEntity(pos(c)); }
    private Container container(Cell c) { return (Container) machine(c); }

    private boolean place(List<Cell> cells, List<BlockState> blocks) {
        for (var c : cells) if (!state(c).isAir() || column.cabin.occupied(c, 1)) return false;
        for (int i = 0; i < cells.size(); ++i) {
            if (!level.setBlockAndUpdate(pos(cells.get(i)), blocks.get(i))) {
                for (int j = i - 1; j >= 0; --j)
                    if (state(cells.get(j)).is(blocks.get(j).getBlock())) level.removeBlock(pos(cells.get(j)), false);
                return false;
            }
        }
        return true;
    }

    boolean installCourse() { return place(COURSE, COURSE_STATES); }

    boolean installDemo() {
        if (!place(RIG, INITIAL)) return false;
        var pick = new ItemStack(Items.IRON_PICKAXE);
        pick.set(DataComponents.CUSTOM_NAME, Component.literal("G0 · " + column.cabin.getStringUUID().substring(0, 8)));
        pick.setDamageValue(17);
        var chest = container(CARGO);
        chest.setItem(0, pick);
        for (int slot = 1; slot < 14; slot++) chest.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        return true;
    }

    boolean load() {
        if (!state(FEED).is(Blocks.CHEST) || !state(HOPPER).is(Blocks.HOPPER)
                || !state(FURNACE).is(Blocks.FURNACE) || state(FURNACE).getValue(AbstractFurnaceBlock.LIT)) return false;
        for (Cell c : List.of(FEED, HOPPER, FURNACE))
            if (!(machine(c) instanceof Container inventory) || !inventory.isEmpty()) return false;
        container(FURNACE).setItem(1, new ItemStack(Items.COAL));
        container(FEED).setItem(0, new ItemStack(Items.RAW_IRON, 8));
        return true;
    }

    /** Capture changes synchronously even if the world saves between a machine tick and the next ship tick. */
    boolean update(CabinLayout layout) {
        boolean structural = false;
        for (int i = column.dirty.nextSetBit(0); i >= 0; i = column.dirty.nextSetBit(i + 1)) {
            var c = Deck.cell(i);
            var next = state(c);
            var old = layout.view.getOrDefault(c, Blocks.AIR.defaultBlockState());
            var before = layout.deck.shape(c);
            if (layout.put(c, next, column) && (old.getBlock() != next.getBlock()
                    || !before.equals(layout.deck.shape(c)))) structural = true;
        }
        return structural;
    }

    @Override public void close() { column.close(); }
}
