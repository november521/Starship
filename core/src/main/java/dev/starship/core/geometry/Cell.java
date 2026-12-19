package dev.starship.core.geometry;

/** X denotes the centre of the cell. Y and Z denote its lower edges. */
public record Cell(int x, int y, int z) {
    public Box bounds(double floor) {
        return new Box(x - 0.5, floor + y, z, x + 0.5, floor + y + 1, z + 1.0);
    }
}
