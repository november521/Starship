package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import java.util.Arrays;
import java.util.Objects;

/**
 * Sparse 16-cube collision pages. Empty pages have no backing array. Solid sections use a
 * shared marker and expand on the first cavity. All coordinates passed to get are in bounds.
 */
final class ShapePages {
    private static final int CAPACITY = 16 * 16 * 16;
    private static final Page SOLID = new Page(0);
    private static final class Page {
        final CellShape[] cells;
        int used, full, overhang, outlines;
        Page(int count) { cells = new CellShape[count]; }
    }

    private final SpaceSize size;
    private final int nx, nz;
    private final Page[] pages;
    private final boolean compact;
    private int active, dense, overhang, outlines;

    ShapePages(SpaceSize size) {
        this.size = size;
        nx = (size.width() + 15) >> 4;
        nz = (size.length() + 15) >> 4;
        compact = size.volume() <= CAPACITY;
        pages = new Page[compact ? 1 : nx * nz * ((size.height() + 15) >> 4)];
    }

    private int page(int x, int y, int z) { return ((y >> 4) * nz + (z >> 4)) * nx + (x >> 4); }
    private int offset(int x, int y, int z) {
        return compact ? (y * size.length() + z) * size.width() + x : (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    CellShape get(int x, int y, int z) {
        x -= size.minX();
        z -= size.minZ();
        var p = pages[compact ? 0 : page(x, y, z)];
        if (p == null) return CellShape.EMPTY;
        if (p == SOLID) return CellShape.FULL;
        var shape = p.cells[offset(x, y, z)];
        return shape == null ? CellShape.EMPTY : shape;
    }

    void set(Cell c, CellShape shape) {
        Objects.requireNonNull(shape);
        if (!size.contains(c)) throw new IllegalArgumentException("Outside the space " + c);
        int x = c.x() - size.minX(), y = c.y(), z = c.z() - size.minZ();
        int index = compact ? 0 : page(x, y, z);
        int offset = offset(x, y, z);
        var p = pages[index];
        if (p == null) {
            if (shape == CellShape.EMPTY) return;
            pages[index] = p = new Page(compact ? size.volume() : CAPACITY);
            active++;
            dense++;
        } else if (p == SOLID) {
            if (shape == CellShape.FULL) return;
            pages[index] = p = new Page(compact ? size.volume() : CAPACITY);
            dense++;
            Arrays.fill(p.cells, CellShape.FULL);
            p.used = p.full = p.cells.length;
        }
        var old = p.cells[offset];
        if (old == shape) return;
        if (old == null) p.used++;
        else if (old == CellShape.FULL) p.full--;
        else {
            if (CellShape.extendsCell(old.solid())) { p.overhang--; overhang--; }
            if (CellShape.extendsCell(old.outline())) { p.outlines--; outlines--; }
        }
        if (shape == CellShape.EMPTY) {
            p.cells[offset] = null;
            p.used--;
        } else {
            p.cells[offset] = shape;
            if (shape == CellShape.FULL) p.full++;
            else {
                if (CellShape.extendsCell(shape.solid())) { p.overhang++; overhang++; }
                if (CellShape.extendsCell(shape.outline())) { p.outlines++; outlines++; }
            }
        }
        if (p.used == 0) {
            pages[index] = null;
            active--;
            dense--;
        } else if (p.full == p.cells.length) {
            pages[index] = SOLID;
            dense--;
        }
    }

    /** A distant fence must not widen every collision sweep on the ship. */
    boolean nearby(boolean selection, int x0, int y0, int z0, int x1, int y1, int z1) {
        if ((selection ? outlines : overhang) == 0) return false;
        if (compact) return true;
        int left = Math.max(0, (x0 - 1 - size.minX()) >> 4);
        int right = Math.min(nx - 1, (x1 + 1 - size.minX()) >> 4);
        int low = Math.max(0, (y0 - 1) >> 4), high = Math.min((size.height() - 1) >> 4, (y1 + 1) >> 4);
        int back = Math.max(0, (z0 - 1 - size.minZ()) >> 4);
        int front = Math.min(nz - 1, (z1 + 1 - size.minZ()) >> 4);
        for (int y = low; y <= high; y++) for (int z = back; z <= front; z++) for (int x = left; x <= right; x++) {
            var p = pages[(y * nz + z) * nx + x];
            if (p != null && (selection ? p.outlines : p.overhang) != 0) return true;
        }
        return false;
    }

    int active() { return active; }
    int allocated() { return dense; }
    int slots() { return pages.length; }
}
