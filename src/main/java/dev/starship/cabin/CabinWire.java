package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;

/** Protocol 22 addresses span every supported cabin. Room pages and saves use the plan's own grid. */
final class CabinWire {
    private static final SpaceSize GRID = new SpaceSize(69, 64, 22);

    private CabinWire() {}

    /** Clicks reserve zero for a missing cell. A mining event must contain a real cell. */
    static int hint(Cell cell) {
        return cell == null || !GRID.contains(cell) ? 0 : GRID.index(cell) + 1;
    }

    static Cell fromHint(int code) {
        return code > 0 && code <= GRID.volume() ? GRID.cell(code - 1) : null;
    }

    /** The seat flag already encodes presence, so seat indices start at zero. */
    static int seatIndex(Cell cell) { return GRID.index(cell); }

    static Cell seatCell(int index) {
        return index >= 0 && index < GRID.volume() ? GRID.cell(index) : null;
    }

    static boolean validFeet(Point feet) {
        return withinHull(feet.x(), feet.z()) && feet.y() >= -1e-6 && feet.y() <= GRID.height() - 1.49;
    }

    static boolean validCargo(float x, float y, float z) {
        return withinHull(x, z) && y >= -.001 && y <= GRID.height();
    }

    private static boolean withinHull(double x, double z) {
        return Math.abs(x) <= GRID.halfWidth() && z >= GRID.minZ() - Gangway.EXTRA && z <= GRID.halfLength();
    }
}
