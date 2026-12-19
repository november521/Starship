package dev.starship.cruise;

import dev.starship.core.geometry.Box;

/** Inclusive chunk columns. Both client and server use the same one-block collision margin. */
public record ChunkArea(int minX, int minZ, int maxX, int maxZ) {
    public ChunkArea {
        if (maxX < minX || maxZ < minZ || (long) maxX - minX >= 16 || (long) maxZ - minZ >= 16) {
            throw new IllegalArgumentException("Invalid approach area");
        }
    }

    public static ChunkArea around(Box bounds, int margin) {
        if (margin < 0) throw new IllegalArgumentException("Negative margin");
        return new ChunkArea(chunk(bounds.minX() - margin), chunk(bounds.minZ() - margin),
                chunk(bounds.maxX() + margin), chunk(bounds.maxZ() + margin));
    }

    private static int chunk(double coordinate) {
        return (int) Math.floor(coordinate) >> 4;
    }

    private int width() { return maxX - minX + 1; }
    public int size() { return width() * (maxZ - minZ + 1); }
    public int x(int index) { return minX + index % width(); }
    public int z(int index) { return minZ + index / width(); }
}
