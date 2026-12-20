package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collision and visual state only. Machines own their inventories. */
final class CabinLayout {
    static final int SIZE = Deck.WIDTH * Deck.LENGTH * Deck.HEIGHT;
    private static final TagKey<Block> DEVICES = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("starship", "cabin_devices"));
    final Deck deck = new Deck();
    private final Map<Cell, BlockState> cells = new HashMap<>();
    final Map<Cell, BlockState> view = Collections.unmodifiableMap(cells);

    static BlockState material(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        var state = item.getBlock().defaultBlockState();
        return allowed(state) ? state : null;
    }

    static boolean device(BlockState state) { return state != null && state.is(DEVICES); }

    record Placement(Cell cell, BlockState state) {}

    /** Match the vanilla slab face rule, including a second slab on the far side of the target face. */
    Placement placement(Deck.Hit hit, BlockState material) {
        var target = hit.adjacent();
        if (target == null || material == null) return null;
        if (material.getBlock() instanceof SlabBlock) {
            int dy = target.y() - hit.block().y();
            boolean upperHalf = hit.contact().y() - hit.block().y() > .5;
            var clicked = cells.get(hit.block());
            if (clicked != null && clicked.is(material.getBlock())) {
                var type = clicked.getValue(SlabBlock.TYPE);
                if (type == SlabType.BOTTOM && (dy > 0 || dy == 0 && upperHalf)
                        || type == SlabType.TOP && (dy < 0 || dy == 0 && !upperHalf))
                    return new Placement(hit.block(), clicked.setValue(SlabBlock.TYPE, SlabType.DOUBLE));
            }
            var adjacent = cells.get(target);
            if (adjacent != null && adjacent.is(material.getBlock()) && adjacent.getValue(SlabBlock.TYPE) != SlabType.DOUBLE)
                return new Placement(target, adjacent.setValue(SlabBlock.TYPE, SlabType.DOUBLE));
            if (dy < 0 || dy == 0 && upperHalf) material = material.setValue(SlabBlock.TYPE, SlabType.TOP);
        }
        return Deck.inside(target) && !cells.containsKey(target) ? new Placement(target, material) : null;
    }

    static boolean allowed(BlockState state) {
        if (!state.getFluidState().isEmpty()) return false;
        if (device(state)) return true;
        if (state.hasBlockEntity()) return false;
        var block = state.getBlock();
        if (state.getRenderShape() != RenderShape.MODEL || state.is(Blocks.BEDROCK)) return false;
        if (block instanceof StairBlock) return BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft");
        return block instanceof SlabBlock || ((block.getClass() == Block.class || block instanceof RotatedPillarBlock
                || block instanceof TransparentBlock) && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    /** Build the movement cache only on edits. During save load, defer mod shapes until neighbours exist. */
    static CellShape shape(BlockState state, CabinColumn column, Cell cell) {
        if (state.isAir()) return CellShape.EMPTY;
        if (column == null && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft"))
            return CellShape.FULL;
        BlockGetter level = column == null ? EmptyBlockGetter.INSTANCE : column.getLevel();
        var pos = column == null ? BlockPos.ZERO : column.pos(cell);
        var collision = state.getCollisionShape(level, pos);
        var outline = state.getShape(level, pos);
        if (collision == Shapes.block() && outline == collision) return CellShape.FULL;
        var solid = boxes(collision);
        var selection = outline == collision ? solid : boxes(outline);
        return new CellShape(solid, selection.isEmpty() ? CellShape.FULL.outline() : selection);
    }

    private static List<Box> boxes(VoxelShape shape) {
        if (shape.isEmpty()) return List.of();
        if (shape == Shapes.block()) return CellShape.FULL.solid();
        var result = new ArrayList<Box>();
        shape.forAllBoxes((x, y, z, a, b, c) -> {
            double x0 = Math.max(0, x), y0 = Math.max(0, y), z0 = Math.max(0, z);
            double x1 = Math.min(1, a), y1 = Math.min(1, b), z1 = Math.min(1, c);
            if (x0 < x1 && y0 < y1 && z0 < z1) result.add(new Box(x0, y0, z0, x1, y1, z1));
        });
        return result;
    }

    boolean put(Cell cell, BlockState state) { return put(cell, state, null); }

    boolean put(Cell cell, BlockState state, CabinColumn column) {
        var previous = cells.getOrDefault(cell, Blocks.AIR.defaultBlockState());
        if (previous == state) return false;
        if (state.isAir()) cells.remove(cell);
        else cells.put(cell, state);
        deck.set(cell, shape(state, column, cell));
        return true;
    }

    void rebuild(CabinColumn column) {
        cells.forEach((c, state) -> deck.set(c, shape(state, column, c)));
    }

    CompoundTag save() {
        var data = new CompoundTag();
        cells.forEach((cell, state) -> data.put(Integer.toString(Deck.index(cell)), NbtUtils.writeBlockState(state)));
        return data;
    }

    void clear() {
        cells.keySet().forEach(c -> deck.set(c, 0));
        cells.clear();
    }

    boolean load(CompoundTag data) {
        clear();
        for (int i = 0; i < SIZE; i++) {
            String key = Integer.toString(i);
            if (data.contains(key))
                put(Deck.cell(i), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), data.getCompound(key)));
        }
        return cells.size() == data.size() && save().equals(data);
    }
}
