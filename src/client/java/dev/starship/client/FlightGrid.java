package dev.starship.client;

import dev.starship.cruise.SurfaceTile;

/** Fixed geometry in metres, centred on a multiple of 32. Both resolutions
 * use the same sampler and edges. Texture addresses remain small near the
 * world border and floor division works west and north of zero. */
final class FlightGrid {
    static final int HALF = 100;
    static final int TILES = 12;
    static final int WIDTH = SurfaceTile.N * TILES;
    static final int WRAP = 16384;

    static int offset(int step) {
        int n = Math.abs(step);
        int blocks = n <= 40 ? n * 8 : n <= 56 ? 320 + (n - 40) * 16 : 576 + (n - 56) * 32;
        return step < 0 ? -blocks : blocks;
    }

    static int origin(double coordinate, int spacing) {
        return (int)Math.floor(coordinate / (SurfaceTile.SIZE * spacing)) - TILES / 2;
    }

    static int centre(double coordinate) { return (int)Math.floor(coordinate) & ~31; }
    static float phase(double coordinate) {
        return (float)(coordinate - Math.floor(coordinate / WRAP) * WRAP);
    }
    /** Tile-aligned dirty rectangle, independently tracked for each resolution.
     * A packet from outside the visible window must not trigger a texture upload. */
    static final class Window {
        int x, z, left, top, right, bottom;
        Window() { reset(); }

        void reset() { left = top = 0; right = bottom = TILES; }
        boolean dirty() { return right > left && bottom > top; }
        void clean() { left = top = TILES; right = bottom = 0; }

        void move(int x, int z) {
            if (this.x == x && this.z == z) return;
            this.x = x;
            this.z = z;
            reset();
        }

        void changed(int tileX, int tileZ) {
            int i = tileX - x, j = tileZ - z;
            if (i < 0 || i >= TILES || j < 0 || j >= TILES) return;
            left = Math.min(left, i);
            top = Math.min(top, j);
            right = Math.max(right, i + 1);
            bottom = Math.max(bottom, j + 1);
        }
    }

    private FlightGrid() {}
}
