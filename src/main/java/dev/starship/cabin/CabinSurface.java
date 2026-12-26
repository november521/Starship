package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.PendingBreaks;
import dev.starship.space.cabin.SpaceSize;
import dev.starship.space.cabin.LocalLight;
import net.minecraft.util.Mth;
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
    private final LocalLight emptyLight;
    private LocalLight lighting;
    private final int width, depth;
    private final Page[] pages;
    private final Map<Cell, BlockState> dynamic = new HashMap<>();
    private final Map<Cell, BlockState> view = Collections.unmodifiableMap(dynamic);

    CabinSurface(SpaceSize size) {
        this.size = size;
        // Immutable after construction. Only edited ships need a private propagation queue and pages.
        emptyLight = size.equals(GungnirDeck.SIZE) ? Presets.GUNGNIR
                : size.equals(DaylightDeck.SIZE) ? Presets.DAYLIGHT : null;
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

    public int ambient() { return size.equals(SpaceSize.CABIN) || size.equals(GungnirDeck.SIZE) || size.equals(DaylightDeck.SIZE) ? 13 : 8; }

    /** A dynamic renderer receives one light sample, even when a model has six faces. */
    public int lightAt(Cell c) {
        return lightAt(c.x(), c.y(), c.z());
    }

    /** Local eye position. X is centred, Y and Z start at cell edges. Outside probes keep world light. */
    public int probeLight(double x, double y, double z) {
        int i = Mth.floor(x + .5), j = Mth.floor(y), k = Mth.floor(z);
        return size.contains(i, j, k) ? lightAt(i, j, k) : -1;
    }

    private int lightAt(int x, int y, int z) {
        if (lighting == null) return emptyLight == null ? ambient() : Math.max(ambient(), emptyLight.get(x, y, z));
        int light = Math.max(ambient(), lighting.get(x, y, z));
        if (!lighting.opaque(x, y, z)) return light;
        light = Math.max(light, Math.max(lighting.get(x + 1, y, z), lighting.get(x - 1, y, z)));
        light = Math.max(light, Math.max(lighting.get(x, y + 1, z), lighting.get(x, y - 1, z)));
        return Math.max(light, Math.max(lighting.get(x, y, z - 1), lighting.get(x, y, z + 1)));
    }

    private static final class Presets {
        static final LocalLight GUNGNIR = settled(GungnirDeck.SIZE);
        static final LocalLight DAYLIGHT = settled(DaylightDeck.SIZE);

        private static LocalLight settled(SpaceSize size) {
            var light = newField(size);
            light.settle(ignored -> {});
            return light;
        }
    }

    private static LocalLight newField(SpaceSize size) {
        var light = new LocalLight(size);
        if (size.equals(GungnirDeck.SIZE))
            GungnirDeck.ceilingLights(cell -> light.set(cell, false, 15));
        if (size.equals(DaylightDeck.SIZE)) {
            for (int z = -12; z < 11; z += 2) for (int x : new int[]{-2, 2})
                light.set(new Cell(x, 2, z), false, 15);
        }
        return light;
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
        if (lighting == null) lighting = newField(size);
        int emission = after.isAir() ? 0 : mirror != null
                ? after.getLightEmission(mirror.getLevel(), mirror.pos(c))
                : after.hasBlockEntity() ? 0 : after.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        boolean solid = !after.hasBlockEntity() && !after.getBlock().hasDynamicShape()
                && after.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        // Only fixture cells reach 15 in the unedited field. Removing an opaque cover (or
        // replacing it with transparent glass) must bring the built-in strip back immediately.
        if (!solid && emptyLight != null && emptyLight.get(c.x(), c.y(), c.z()) == 15) emission = 15;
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
