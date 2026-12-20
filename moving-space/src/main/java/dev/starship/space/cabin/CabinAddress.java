package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;

/**
 * Stable chunk addresses for the cells of a single G0 cabin. The reserved strip is outside
 * playable terrain, but fits signed 26-bit BlockPos and 22-bit SectionPos coordinates.
 * These coordinates must never be used as entity positions, spawn targets or terrain tickets.
 */
public record CabinAddress(int slot) {
    public static final int CAPACITY = 1_000_000;
    public static final int FLOOR = 64;
    private static final int SIDE = 1000;
    private static final int STRIDE = 8;
    private static final int X0 = 31_000_000 / 16;
    private static final int Z0 = 32_000;

    public CabinAddress {
        if (slot < 0 || slot >= CAPACITY) throw new IllegalArgumentException("Invalid cabin address");
    }

    /** Include empty neighbours so that a failed lookup cannot start normal terrain generation. */
    public static boolean reserved(int chunkX, int chunkZ) {
        return chunkX >= X0 - STRIDE && chunkX < X0 + SIDE * STRIDE
                && chunkZ >= Z0 - STRIDE && chunkZ < Z0 + SIDE * STRIDE;
    }

    public int chunkX() { return X0 + slot % SIDE * STRIDE; }
    public int chunkZ() { return Z0 + slot / SIDE * STRIDE; }
    public int x() { return chunkX() * 16 + 8; }
    public int z() { return chunkZ() * 16 + 8; }

    public Cell cell(int x, int y, int z) {
        return new Cell(x - x(), y - FLOOR, z - z());
    }

    /** Deck X is centered. Y and Z measure from the lower face of a cell. */
    public Point local(double x, double y, double z) {
        return new Point(x - x() - .5, y - FLOOR, z - z());
    }
}
