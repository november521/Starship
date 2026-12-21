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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collision and visual state only. Machines own their inventories. */
final class CabinLayout {
    private static final TagKey<Block> EXCLUDED = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("starship", "cabin_excluded"));
    private CabinPlan plan = CabinPlan.TRIAL;
    Deck deck = new Deck();

    CabinPlan plan() { return plan; }

    void configure(CabinPlan next) {
        if (next == plan) return;
        if (!cells.isEmpty()) throw new IllegalStateException("Cannot resize an occupied grid");
        plan = next;
        deck = new Deck(plan.size, plan.opening);
    }
    private final Map<Cell, BlockState> cells = new HashMap<>();
    private int wet;
    boolean hasFluids() { return wet != 0; }
    final Map<Cell, BlockState> view = Collections.unmodifiableMap(cells);

    static BlockState material(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        var state = item.getBlock().defaultBlockState();
        return allowed(state) ? state : null;
    }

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
        var clicked = cells.get(hit.block());
        if (clicked != null && clicked.canBeReplaced()) return new Placement(hit.block(), material);
        var adjacent = cells.get(target);
        return plan.size.contains(target) && (adjacent == null || adjacent.canBeReplaced()) ? new Placement(target, material) : null;
    }

    /** A data pack may opt specific blocks out. No class, namespace, cube or machine filter. */
    static boolean allowed(BlockState state) {
        return !state.is(EXCLUDED);
    }

    /** Build the movement cache only on edits. During save load, defer mod shapes until neighbours exist. */
    static CellShape shape(BlockState state, CabinGrid grid, Cell cell) {
        if (state.isAir()) return CellShape.EMPTY;
        if (grid == null && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft"))
            return CellShape.FULL;
        BlockGetter level = grid == null ? EmptyBlockGetter.INSTANCE : grid.getLevel();
        var pos = grid == null ? BlockPos.ZERO : grid.pos(cell);
        var collision = state.getCollisionShape(level, pos);
        var outline = state.getShape(level, pos);
        // Fluids take part in a bucket's source ray, never in the solid-block attack ray.
        if (outline.isEmpty() && !state.getFluidState().isEmpty()) {
            if (collision.isEmpty()) return CellShape.EMPTY;
            return new CellShape(boxes(collision), List.of());
        }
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
            double x0 = Math.max(-1, x), y0 = Math.max(-1, y), z0 = Math.max(-1, z);
            double x1 = Math.min(2, a), y1 = Math.min(2, b), z1 = Math.min(2, c);
            if (x0 < x1 && y0 < y1 && z0 < z1) result.add(new Box(x0, y0, z0, x1, y1, z1));
        });
        return result;
    }

    boolean put(Cell cell, BlockState state) { return put(cell, state, null); }

    boolean put(Cell cell, BlockState state, CabinGrid grid) {
        var previous = cells.getOrDefault(cell, Blocks.AIR.defaultBlockState());
        if (previous == state && (state.isAir() || grid == null)) return false;
        var next = shape(state, grid, cell);
        if (previous == state && next.equals(deck.shape(cell))) return false;
        if (previous.getFluidState().isEmpty() != state.getFluidState().isEmpty()) {
            wet += state.getFluidState().isEmpty() ? -1 : 1;
            deck.fluids(wet == 0 ? null : grid);
        }
        if (state.isAir()) cells.remove(cell);
        else cells.put(cell, state);
        deck.set(cell, next);
        return true;
    }

    void rebuild(CabinGrid grid) {
        cells.forEach((c, state) -> deck.set(c, shape(state, grid, c)));
        deck.fluids(hasFluids() ? grid : null);
    }

    CompoundTag save() {
        var data = new CompoundTag();
        cells.forEach((cell, state) -> data.put(Integer.toString(plan.size.index(cell)), NbtUtils.writeBlockState(state)));
        return data;
    }

    void clear() {
        cells.keySet().forEach(c -> deck.set(c, 0));
        cells.clear();
        wet = 0;
        deck.fluids(null);
    }

    boolean load(CompoundTag data) {
        clear();
        for (String key : data.getAllKeys()) {
            int i;
            try { i = Integer.parseInt(key); }
            catch (NumberFormatException invalid) { return false; }
            if (i < 0 || i >= plan.size.volume() || !Integer.toString(i).equals(key)) return false;
            put(plan.size.cell(i), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), data.getCompound(key)));
        }
        return cells.size() == data.size() && save().equals(data);
    }
}
