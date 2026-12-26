package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.function.IntConsumer;

/**
 * Local block light. Empty space costs one reference per 16³ section, independent of the
 * distance from the origin. Only changed lights and blockers seed the next propagation.
 */
public final class LocalLight {
    private static final class Page {
        final byte[] state, light;
        final BitSet pending = new BitSet(), changed = new BitSet();
        final int index;
        boolean dirty;
        int used;

        Page(int index, int capacity) {
            this.index = index;
            state = new byte[capacity];
            light = new byte[capacity];
        }
    }

    private final SpaceSize size;
    private final int row, plane, nx, nz;
    private final boolean compact;
    private final Page[] pages;
    private final ArrayDeque<Page> touched = new ArrayDeque<>();
    private int[] queue = new int[256];
    private int head, count, active;

    public LocalLight(SpaceSize size) {
        this.size = size;
        row = size.width();
        plane = row * size.length();
        nx = (row + 15) >> 4;
        nz = (size.length() + 15) >> 4;
        compact = size.volume() <= 4096;
        pages = new Page[compact ? 1 : nx * nz * ((size.height() + 15) >> 4)];
    }

    int allocated() { return active; }

    private int page(int x, int y, int z) {
        return compact ? 0 : ((y >> 4) * nz + (z >> 4)) * nx + (x >> 4);
    }

    private int offset(int x, int y, int z) {
        return compact ? y * plane + z * row + x : (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    private int index(int p, int local) {
        if (compact) return local;
        int x = p % nx * 16 + (local & 15);
        int z = p / nx % nz * 16 + (local >> 4 & 15);
        int y = p / (nz * nx) * 16 + (local >> 8);
        return y * plane + z * row + x;
    }

    public void set(Cell cell, boolean opaque, int emission) {
        if (emission < 0 || emission > 15 || !size.contains(cell)) throw new IllegalArgumentException("Invalid light source");
        int x = cell.x() - size.minX(), y = cell.y(), z = cell.z() - size.minZ();
        int index = page(x, y, z), i = offset(x, y, z);
        var p = pages[index];
        byte next = (byte) ((opaque ? 16 : 0) | emission);
        if ((p == null ? 0 : p.state[i]) == next) return;
        p = schedule(x, y, z);
        if (p.state[i] == 0) p.used++;
        if (next == 0) p.used--;
        p.state[i] = next;
    }

    public boolean opaque(int x, int y, int z) {
        if (!size.contains(x, y, z)) return false;
        x -= size.minX();
        z -= size.minZ();
        var p = pages[page(x, y, z)];
        return p != null && p.state[offset(x, y, z)] >= 16;
    }

    public int get(int x, int y, int z) {
        return size.contains(x, y, z) ? light(x - size.minX(), y, z - size.minZ()) : 0;
    }

    private int light(int x, int y, int z) {
        var p = pages[page(x, y, z)];
        return p == null ? 0 : p.light[offset(x, y, z)];
    }

    private Page schedule(int x, int y, int z) {
        int index = page(x, y, z);
        var p = pages[index];
        if (p == null) {
            pages[index] = p = new Page(index, compact ? size.volume() : 4096);
            active++;
        }
        int i = offset(x, y, z);
        if (p.pending.get(i)) return p;
        if (!p.dirty) {
            touched.add(p);
            p.dirty = true;
        }
        p.pending.set(i);
        if (count == queue.length) {
            int[] larger = new int[Math.multiplyExact(count, 2)];
            System.arraycopy(queue, head, larger, 0, count - head);
            System.arraycopy(queue, 0, larger, count - head, head);
            queue = larger;
            head = 0;
        }
        queue[(head + count++) & (queue.length - 1)] = y * plane + z * row + x;
        return p;
    }

    public void settle(IntConsumer update) {
        if (count == 0) return;
        while (count > 0) {
            int at = queue[head];
            head = (head + 1) & (queue.length - 1);
            count--;
            int x = at % row, y = at / plane, z = at / row % size.length();
            var p = pages[page(x, y, z)];
            int i = offset(x, y, z);
            p.pending.clear(i);
            int value = p.state[i] & 15;
            if (p.state[i] < 16) {
                if (x > 0) value = Math.max(value, light(x - 1, y, z) - 1);
                if (x + 1 < row) value = Math.max(value, light(x + 1, y, z) - 1);
                if (z > 0) value = Math.max(value, light(x, y, z - 1) - 1);
                if (z + 1 < size.length()) value = Math.max(value, light(x, y, z + 1) - 1);
                if (y > 0) value = Math.max(value, light(x, y - 1, z) - 1);
                if (y + 1 < size.height()) value = Math.max(value, light(x, y + 1, z) - 1);
            }
            if (p.light[i] == value) continue;
            if (p.light[i] == 0) p.used++;
            if (value == 0) p.used--;
            p.light[i] = (byte) value;
            p.changed.set(i);
            if (x > 0) schedule(x - 1, y, z);
            if (x + 1 < row) schedule(x + 1, y, z);
            if (z > 0) schedule(x, y, z - 1);
            if (z + 1 < size.length()) schedule(x, y, z + 1);
            if (y > 0) schedule(x, y - 1, z);
            if (y + 1 < size.height()) schedule(x, y + 1, z);
        }
        while (!touched.isEmpty()) {
            var p = touched.remove();
            for (int i = p.changed.nextSetBit(0); i >= 0; i = p.changed.nextSetBit(i + 1))
                update.accept(index(p.index, i));
            p.changed.clear();
            p.dirty = false;
            if (p.used == 0) {
                pages[p.index] = null;
                active--;
            }
        }
        // Loading a large ship should not permanently retain its initial propagation queue.
        if (queue.length > 16384) {
            queue = new int[1024];
            head = 0;
        }
    }
}
