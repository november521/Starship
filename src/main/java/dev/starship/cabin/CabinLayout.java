package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A disposable visual/collision cache. Only decorations persist here. */
final class CabinLayout {
    final Deck deck = new Deck();
    private final Map<Cell, BlockState> cells = new HashMap<>();
    final Map<Cell, BlockState> view = Collections.unmodifiableMap(cells);

    static BlockState material(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        var state = item.getBlock().defaultBlockState();
        if (state.hasBlockEntity() || state.getRenderShape() != RenderShape.MODEL) return null;
        return state.getBlock() instanceof SlabBlock || state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                ? state : null;
    }

    static double height(BlockState state) {
        if (state.isAir()) return 0;
        if (state.getBlock() instanceof SlabBlock) return .5;
        if (state.is(Blocks.COMPARATOR)) return .125;
        if (state.is(Blocks.CHEST)) return .875;
        return 1;
    }

    boolean put(Cell cell, BlockState state) {
        var previous = cells.getOrDefault(cell, Blocks.AIR.defaultBlockState());
        if (previous == state) return false;
        if (state.isAir()) cells.remove(cell);
        else cells.put(cell, state);
        deck.set(cell, height(state));
        return true;
    }

    CompoundTag snapshot(int layer) {
        var data = new CompoundTag();
        cells.forEach((cell, state) -> {
            if (cell.y() == layer) data.putInt(Integer.toString(Deck.index(cell)), Block.getId(state));
        });
        return data;
    }

    void apply(int layer, CompoundTag data) {
        int area = Deck.WIDTH * Deck.LENGTH;
        for (int i = layer * area; i < (layer + 1) * area; i++) {
            put(Deck.cell(i), Block.stateById(data.getInt(Integer.toString(i))));
        }
    }

    CompoundTag save(boolean machines) {
        var data = new CompoundTag();
        cells.forEach((cell, state) -> {
            if (!machines || !Workshop.RIG.contains(cell))
                data.put(Integer.toString(Deck.index(cell)), NbtUtils.writeBlockState(state));
        });
        return data;
    }

    void load(CompoundTag data) {
        for (int i = 0; i < Deck.WIDTH * Deck.LENGTH * Deck.HEIGHT; i++) {
            String key = Integer.toString(i);
            if (data.contains(key))
                put(Deck.cell(i), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), data.getCompound(key)));
        }
    }
}
