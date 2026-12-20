package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import java.util.List;

/** Immutable boxes relative to the lower corner of a block. A wire is selectable but cannot trip a walker. */
public record CellShape(List<Box> solid, List<Box> outline) {
    public static final CellShape EMPTY = new CellShape(List.of(), List.of());
    public static final CellShape FULL = prism(0, 1);

    public CellShape {
        solid = List.copyOf(solid);
        outline = List.copyOf(outline);
        for (Box b : solid) checkBounds(b);
        for (Box b : outline) checkBounds(b);
    }

    private static void checkBounds(Box b) {
        if (b.minX() < 0 || b.minY() < 0 || b.minZ() < 0 || b.maxX() > 1 || b.maxY() > 1 || b.maxZ() > 1)
            throw new IllegalArgumentException("Shape exceeds a cell");
    }

    public static CellShape prism(double bottom, double top) {
        var boxes = List.of(new Box(0, bottom, 0, 1, top, 1));
        return new CellShape(boxes, boxes);
    }

    public static Box translate(Cell c, Box b) {
        double x = c.x() - .5;
        return new Box(b.minX() + x, b.minY() + c.y(), b.minZ() + c.z(),
                b.maxX() + x, b.maxY() + c.y(), b.maxZ() + c.z());
    }

    public boolean intersects(Cell cell, Box body) {
        double eps = 1e-8;
        for (var part : solid) {
            var b = translate(cell, part);
            if (b.minX() < body.maxX() - eps && b.maxX() > body.minX() + eps
                    && b.minY() < body.maxY() - eps && b.maxY() > body.minY() + eps
                    && b.minZ() < body.maxZ() - eps && b.maxZ() > body.minZ() + eps) return true;
        }
        return false;
    }

    public Box bounds(Cell cell) {
        if (outline.isEmpty()) return null;
        double x = 1, y = 1, z = 1, a = 0, b = 0, c = 0;
        for (var part : outline) {
            x = Math.min(x, part.minX());
            y = Math.min(y, part.minY());
            z = Math.min(z, part.minZ());
            a = Math.max(a, part.maxX());
            b = Math.max(b, part.maxY());
            c = Math.max(c, part.maxZ());
        }
        return translate(cell, new Box(x, y, z, a, b, c));
    }
}
