package dev.starship.client;

import java.util.Arrays;

/**
 * Visible cells in ascending 16³ slot order. Each entry packs a slot and an exclusive
 * quad end into eight bytes. Fully occluded and fallback cells need no entry.
 */
final class QuadRanges {
    private long[] entries = new long[32];
    private int count;

    void append(int slot, int end) {
        if (slot < 0 || slot >= 4096 || count != 0 && (entries[count - 1] >>> 32) >= slot || end < total())
            throw new IllegalArgumentException("Out-of-order surface");
        if (end == total()) return;
        if (count == entries.length) entries = Arrays.copyOf(entries, count * 2);
        entries[count++] = ((long) slot << 32) | end;
    }

    int total() { return count == 0 ? 0 : (int) entries[count - 1]; }

    /** The low word of each entry is positive, so searching for a zero end finds the insertion point. */
    int match(int slot, int quads) {
        if (slot < 0 || slot >= 4096 || quads < 0) return -1;
        int at = ~Arrays.binarySearch(entries, 0, count, (long) slot << 32);
        int start = at == 0 ? 0 : (int) entries[at - 1];
        boolean found = at < count && entries[at] >>> 32 == slot;
        int available = found ? (int) entries[at] - start : 0;
        return available == quads ? start : -1;
    }
}
