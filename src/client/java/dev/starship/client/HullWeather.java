package dev.starship.client;

import dev.starship.cabin.DockIndex;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/** Render-thread scratch for one LevelRenderer. Does not hold onto a world or ship. */
public final class HullWeather {
    private static final boolean MEASURE = Boolean.getBoolean("starship.smoke");
    interface Observer {
        void strip(int x, int z, int terrain, double roof, float partial);
        void lowered();
        void impact(double x, double y, double z, boolean hull);
        void sound(boolean covered);
    }
    static Observer observer;

    private float roundedBottom = Float.NaN, exactBottom;
    // tickRain consumes each candidate immediately and retains only the immutable position below it.
    private final BlockPos.MutableBlockPos candidate = new BlockPos.MutableBlockPos();
    private int ground;
    private boolean raised;

    public int clip(ClientLevel level, BlockPos at, int terrain, float partial, double cameraY,
                    double halfX, double halfZ) {
        double roof = DockIndex.rainHeight(level, at.getX() + .5, at.getZ() + .5, halfX, halfZ, partial);
        if (MEASURE && observer != null) observer.strip(at.getX(), at.getZ(), terrain, roof, partial);
        roundedBottom = Float.NaN;
        if (roof <= terrain) return terrain;
        // Vanilla's biome/light lookup and zero-height cull need an integer. Only the bottom pair
        // of vertices is brought back to the exact height, so rising does not leave a moving gap.
        int column = Mth.ceil(roof);
        roundedBottom = (float) (column - cameraY);
        exactBottom = (float) (roof - cameraY);
        return column;
    }

    public float vertex(float y) {
        if (y != roundedBottom) return y;
        if (MEASURE && observer != null && y != exactBottom) observer.lowered();
        return exactBottom;
    }

    /** Vanilla picks a column before picking its random sub-block impact point. */
    public BlockPos candidate(ClientLevel level, BlockPos terrain) {
        ground = terrain.getY();
        double roof = DockIndex.rainHeight(level, terrain.getX() + .5, terrain.getZ() + .5);
        raised = roof > ground;
        return raised ? candidate.set(terrain.getX(), Mth.ceil(roof), terrain.getZ()) : terrain;
    }

    /** Negative infinity keeps a vanilla hit. NaN rejects a sample that missed the edge. */
    public double impact(ClientLevel level, double x, double y, double z, double cameraY) {
        double roof = DockIndex.rainHeight(level, x, z);
        if (roof <= ground) {
            if (raised) return Double.NaN;
            if (MEASURE && observer != null) observer.impact(x, y, z, false);
            return Double.NEGATIVE_INFINITY;
        }
        if (Math.abs(cameraY - roof) > 11) return Double.NaN;
        if (MEASURE && observer != null) observer.impact(x, roof, z, true);
        return roof;
    }

    public boolean covered(ClientLevel level, double x, double y, double z) {
        boolean above = DockIndex.rainHeight(level, x, z) > y;
        if (MEASURE && observer != null) observer.sound(above);
        return above;
    }
}
