package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.PendingBreaks;
import dev.starship.space.cabin.SpaceSize;
import dev.starship.space.cabin.LocalLight;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.core.BlockPos;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.world.level.block.state.BlockState;

/** Per-client edit index. No rendering API, vertex data or saved block entities on the server. */
public final class CabinSurface {
    private static final int SIDE = 16;
    public static final class Page {
        private final int x, y, z;
        private final BitSet present = new BitSet();
        private final SurfaceChanges changes = new SurfaceChanges();

        private Page(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public int revision() { return changes.revision(); }
        public int replacements() { return changes.replacements(); }
        public int nextEdit(int start) { return changes.next(start); }
        public void uploaded(int version) { changes.uploaded(version); }
        public boolean empty() { return present.isEmpty(); }

        public int slot(Cell cell) {
            return ((cell.y() - y) << 8) | ((cell.z() - z) << 4) | (cell.x() - x);
        }

        public Cell cell(int i) {
            return new Cell(x + (i & 15), y + (i >> 8), z + (i >> 4 & 15));
        }

        private void change(Cell cell, boolean exists) {
            int i = slot(cell);
            if (exists && present.get(i)) {
                changes.replace(i);
            } else {
                present.set(i, exists);
                changes.invalidate();
            }
        }

        public void visit(Consumer<Cell> consumer) {
            for (int i = present.nextSetBit(0); i >= 0; i = present.nextSetBit(i + 1))
                consumer.accept(cell(i));
        }
    }

    final PendingBreaks pending = new PendingBreaks();
    private final SpaceSize size;
    private LocalLight lighting;
    private final int width, depth;
    private final Page[] pages;
    private final Map<Cell, BlockState> dynamic = new HashMap<>();
    private final Map<Cell, BlockState> view = Collections.unmodifiableMap(dynamic);

    CabinSurface(SpaceSize size) {
        this.size = size;
        width = (size.width() + SIDE - 1) / SIDE;
        depth = (size.length() + SIDE - 1) / SIDE;
        pages = new Page[width * depth * ((size.height() + SIDE - 1) / SIDE)];
        for (int i = 0; i < pages.length; i++)
            pages[i] = new Page(size.minX() + (i % width) * SIDE, i / (width * depth) * SIDE,
                    size.minZ() + (i / width % depth) * SIDE);
    }

    public int count() { return pages.length; }
    public Page page(int index) { return pages[index]; }
    public Map<Cell, BlockState> dynamic() { return view; }

    private static boolean moving(BlockState state) {
        return state != null && !state.isAir() && (state.hasBlockEntity() || !state.getFluidState().isEmpty());
    }

    public int ambient() { return size.equals(SpaceSize.CABIN) ? 13 : 8; }

    /** A dynamic renderer receives one light sample, even when a model has six faces. */
    public int lightAt(Cell c) {
        if (lighting == null) return ambient();
        int x = c.x(), y = c.y(), z = c.z();
        int light = Math.max(ambient(), lighting.get(x, y, z));
        if (!lighting.opaque(x, y, z)) return light;
        light = Math.max(light, Math.max(lighting.get(x + 1, y, z), lighting.get(x - 1, y, z)));
        light = Math.max(light, Math.max(lighting.get(x, y + 1, z), lighting.get(x, y - 1, z)));
        return Math.max(light, Math.max(lighting.get(x, y, z - 1), lighting.get(x, y, z + 1)));
    }

    public LocalLight lighting() { return lighting; }

    void settle() {
        if (lighting != null) lighting.settle(index -> invalidate(size.cell(index)));
    }

    private void invalidate(Cell c) {
        int x = c.x() - size.minX(), y = c.y(), z = c.z() - size.minZ();
        // Face lighting and corner occlusion see up to one cell past a page boundary.
        for (int j = Math.max(0, y - 1) >> 4; j <= Math.min(size.height() - 1, y + 1) >> 4; j++)
            for (int k = Math.max(0, z - 1) >> 4; k <= Math.min(size.length() - 1, z + 1) >> 4; k++)
                for (int i = Math.max(0, x - 1) >> 4; i <= Math.min(size.width() - 1, x + 1) >> 4; i++)
                    pages[(j * depth + k) * width + i].changes.invalidate();
    }

    /** A machine animation must never invalidate all the floor tiles in its section. */
    void change(Cell c, BlockState before, BlockState after, CabinGrid mirror) {
        if (lighting == null) lighting = new LocalLight(size);
        int emission = after.isAir() ? 0 : mirror != null
                ? after.getLightEmission(mirror.getLevel(), mirror.pos(c))
                : after.hasBlockEntity() ? 0 : after.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        boolean solid = !after.hasBlockEntity() && !after.getBlock().hasDynamicShape()
                && after.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        boolean changedOcclusion = lighting.opaque(c.x(), c.y(), c.z()) != solid;
        lighting.set(c, solid, Math.clamp(emission, 0, 15));
        if (changedOcclusion) invalidate(c);
        if (before == after) return;
        boolean oldDynamic = moving(before), nextDynamic = moving(after);
        if (nextDynamic) dynamic.put(c, after);
        else if (oldDynamic) dynamic.remove(c);
        boolean wasStatic = before != null && !before.isAir() && !oldDynamic;
        boolean isStatic = !after.isAir() && !nextDynamic;
        if (!wasStatic && !isStatic) return;
        int x = c.x() - size.minX(), y = c.y(), z = c.z() - size.minZ();
        int at = ((y >> 4) * depth + (z >> 4)) * width + (x >> 4);
        pages[at].change(c, isStatic);
    }
}
