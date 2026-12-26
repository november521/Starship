package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;

/** Integer grid centred on X and on a Z face. Block indices are stable within a given size. */
public record SpaceSize(int width, int length, int height) {
    public static final SpaceSize CABIN = new SpaceSize(7, 8, 3);
    public static final SpaceSize HANGAR = new SpaceSize(31, 64, 8);

    public SpaceSize {
        if (width < 1 || width > 4095 || (width & 1) == 0 || length < 2 || length > 4096
                || (length & 1) != 0 || height < 2 || height > 512 || (long) width * length * height > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid space dimensions " + width + " x " + length + " x " + height);
    }

    public int volume() { return width * length * height; }
    public int minX() { return -(width / 2); }
    public int minZ() { return -(length / 2); }
    public int maxX() { return width / 2; }
    public int maxZ() { return length / 2 - 1; }
    public double halfWidth() { return width * .5; }
    public double halfLength() { return length * .5; }

    public boolean contains(int x, int y, int z) {
        return x >= minX() && x <= maxX() && z >= minZ() && z <= maxZ() && y >= 0 && y < height;
    }

    public boolean contains(Cell cell) { return contains(cell.x(), cell.y(), cell.z()); }

    public int index(Cell cell) {
        if (!contains(cell)) throw new IllegalArgumentException("Outside the space " + cell);
        return (cell.y() * length + cell.z() - minZ()) * width + cell.x() - minX();
    }

    public Cell cell(int i) {
        if (i < 0 || i >= volume()) throw new IllegalArgumentException("Bad space index " + i);
        return new Cell(i % width + minX(), i / (width * length), i / width % length + minZ());
    }

    public Box hull() {
        double x = halfWidth() + .5, z = halfLength() + .5;
        return new Box(-x, -.5, -z, x, height + .5, z);
    }

    public double radiusSquared(double padding) {
        double x = halfWidth() + padding, z = halfLength() + padding;
        return x * x + z * z + (height + padding) * (height + padding);
    }
}
