package dev.starship.cruise;

/** Surface samples on a world-aligned grid. Heights are relative to the world, never to the aircraft.
 * An absent tile is distinct from an empty column in a void world. */
public record SurfaceTile(int x, int z, boolean distant, int[] samples) {
    public static final int N = 16, STEP = 8, SIZE = N * STEP, AREA = N * N;
    public static final int FAR = 4;
    public static final int RADIUS = 5;
    public static final int RETAIN = 12;
    public static final int EMPTY = 0;

    public SurfaceTile(int x, int z, int[] samples) { this(x, z, false, samples); }

    public SurfaceTile {
        if (samples.length != AREA) throw new IllegalArgumentException("Invalid surface tile");
    }

    public static int index(double block) { return (int) Math.floor(block / SIZE); }
    public static long key(int x, int z) { return (long) x << 32 | z & 0xffff_ffffL; }
    public long key() { return key(x, z); }
    public static int pack(int height, int rgb) {
        return Math.clamp(height + 513, 1, 2047) << 21 | (rgb >> 3 & 0x1fc000)
                | (rgb >> 2 & 0x3f80) | (rgb >> 1 & 127);
    }
    public static int y(int sample) { return (sample >>> 21) - 513; }
    public static int color(int sample) {
        return (sample << 3 & 0xfe0000) | (sample << 2 & 0xfe00) | (sample << 1 & 0xfe);
    }
}
