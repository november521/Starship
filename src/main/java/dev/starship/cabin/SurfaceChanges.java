package dev.starship.cabin;

import java.util.BitSet;

/** Coalesces replacements since the last successful upload by this page's single renderer. */
final class SurfaceChanges {
    private static final int LIMIT = 32;
    private BitSet pending;
    private int count;
    private int revision;
    private boolean rebuild = true;

    int revision() { return revision; }

    void invalidate() {
        rebuild = true;
        revision++;
    }

    void replace(int slot) {
        revision++;
        if (rebuild) return;
        if (pending == null) pending = new BitSet();
        if (!pending.get(slot)) {
            if (++count > LIMIT) rebuild = true;
            else pending.set(slot);
        }
    }

    int replacements() { return rebuild ? 0 : count; }

    int next(int start) { return replacements() > 0 ? pending.nextSetBit(start) : -1; }

    void uploaded(int version) {
        if (version != revision) return;
        rebuild = false;
        if (pending != null) pending.clear();
        count = 0;
    }
}
