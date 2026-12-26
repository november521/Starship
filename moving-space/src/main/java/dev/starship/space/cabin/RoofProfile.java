package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.stream.Stream;

/**
 * Immutable upper surface of a level hull. Each byte is the highest occupied
 * quarter-block above the bottom of the local bounds. Zero means open sky.
 * The profile is shared by all hulls of a design, independent of their poses.
 */
public final class RoofProfile {
    private static final int SCALE = 4;
    private final int width, depth;
    private final double x0, y0, z0;
    private final byte[] tops;

    public RoofProfile(Box bounds, Stream<Box> parts) {
        x0 = bounds.minX();
        y0 = bounds.minY();
        z0 = bounds.minZ();
        width = extent(bounds.maxX() - x0);
        depth = extent(bounds.maxZ() - z0);
        if (extent(bounds.maxY() - y0) > 255) throw new IllegalArgumentException("Hull exceeds byte height");
        tops = new byte[Math.multiplyExact(width, depth)];
        parts.sequential().forEach(part -> {
            if (!bounds.contains(part)) throw new IllegalArgumentException("Roof outside hull");
            int top = extent(part.maxY() - y0);
            int endX = extent(part.maxX() - x0), endZ = extent(part.maxZ() - z0);
            for (int z = cell(part.minZ() - z0); z < endZ; z++) {
                for (int x = cell(part.minX() - x0); x < endX; x++) {
                    int index = z * width + x;
                    if (top > Byte.toUnsignedInt(tops[index])) tops[index] = (byte) top;
                }
            }
        });
    }

    private static int extent(double value) { return (int) Math.ceil(value * SCALE); }
    private static int cell(double value) { return (int) Math.floor(value * SCALE); }

    private int code(int x, int z) {
        return x < 0 || z < 0 || x >= width || z >= depth ? 0 : Byte.toUnsignedInt(tops[z * width + x]);
    }

    private double decode(int height) {
        return height == 0 ? Double.NEGATIVE_INFINITY : y0 + height * .25;
    }

    /** Exact column for an impact or a gameplay query. */
    public double height(double x, double z) {
        return decode(code(cell(x - x0), cell(z - z0)));
    }

    /**
     * Vanilla rain and snow are one-block-wide vertical quads. Walk the cells
     * crossed by their horizontal span, including both ends. A centre-only test
     * misses fins as the ship turns. At the camera the vanilla normal can be NaN.
     */
    public double curtain(double x, double z, double halfX, double halfZ) {
        if (!Double.isFinite(halfX) || !Double.isFinite(halfZ)
                || halfX == 0 && halfZ == 0) return height(x, z);
        double fromX = (x - x0 - halfX) * SCALE, fromZ = (z - z0 - halfZ) * SCALE;
        double toX = (x - x0 + halfX) * SCALE, toZ = (z - z0 + halfZ) * SCALE;
        int ix = (int) Math.floor(fromX), iz = (int) Math.floor(fromZ);
        int endX = (int) Math.floor(toX), endZ = (int) Math.floor(toZ);
        if (Math.max(ix, endX) < 0 || Math.min(ix, endX) >= width
                || Math.max(iz, endZ) < 0 || Math.min(iz, endZ) >= depth) return Double.NEGATIVE_INFINITY;
        int sx = Integer.compare(endX, ix), sz = Integer.compare(endZ, iz);
        double dx = Math.abs(toX - fromX), dz = Math.abs(toZ - fromZ);
        // Compare the parametric distances by cross multiplication, including axis-aligned strips.
        double nextX = (sx > 0 ? ix + 1 - fromX : fromX - ix) * dz;
        double nextZ = (sz > 0 ? iz + 1 - fromZ : fromZ - iz) * dx;
        int top = code(ix, iz);
        while (ix != endX || iz != endZ) {
            boolean stepX = ix != endX && (iz == endZ || nextX <= nextZ);
            boolean stepZ = iz != endZ && (ix == endX || nextZ <= nextX);
            if (stepX) { ix += sx; nextX += dz; }
            if (stepZ) { iz += sz; nextZ += dx; }
            top = Math.max(top, code(ix, iz));
        }
        return decode(top);
    }

    /** One small cache per moving instance. Refresh the basis only when the yaw changes. */
    public static final class Rotation {
        private float yaw = Float.NaN;
        private double cos, sin;

        public double sample(RoofProfile roof, float angle, double dx, double dz, double halfX, double halfZ) {
            if (yaw != angle) {
                yaw = angle;
                double radians = Math.toRadians(angle);
                cos = Math.cos(radians);
                sin = Math.sin(radians);
                if (Math.abs(cos) < 1e-12) cos = 0;
                if (Math.abs(sin) < 1e-12) sin = 0;
            }
            double x = dx * cos + dz * sin, z = dz * cos - dx * sin;
            if (halfX == 0 && halfZ == 0) return roof.height(x, z);
            return roof.curtain(x, z, halfX * cos + halfZ * sin, halfZ * cos - halfX * sin);
        }
    }
}
