package dev.starship.client;

/**
 * Index the 6 x 8 x 8 conservative angular masks generated in Gungnir/occlusion.py.
 * The eye must be outside the sampled volume along the chosen major axis. An
 * ambiguous direction, including a camera in or near a batch, falls back to the
 * ordinary visibility and back-face tests. There is no last-frame state.
 */
final class HullCover {
    private static final float HALF_BIN = .125f;
    private static final float PADDING = .078125f;
    private static final float GUARD = .0001f;

    static int sector(HullMesh.Batch b, float eyeX, float eyeY, float eyeZ) {
        float dx = eyeX - (b.minX() + b.maxX()) * .5f;
        float dy = eyeY - (b.minY() + b.maxY()) * .5f;
        float dz = eyeZ - (b.minZ() + b.maxZ()) * .5f;
        float ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        float rx = (b.maxX() - b.minX()) * .5f;
        float ry = (b.maxY() - b.minY()) * .5f;
        float rz = (b.maxZ() - b.minZ()) * .5f;
        if (ax >= ay && ax >= az) {
            if (Math.abs(eyeX) <= 15) return -1;
            return sector(dx > 0 ? 0 : 1, ax, rx, dy, ry, dz, rz);
        }
        if (ay >= az) {
            if (Math.abs(eyeY) <= 16) return -1;
            return sector(dy > 0 ? 2 : 3, ay, ry, dz, rz, dx, rx);
        }
        if (Math.abs(eyeZ) <= 60) return -1;
        return sector(dz > 0 ? 4 : 5, az, rz, dx, rx, dy, ry);
    }

    private static int sector(int side, float depth, float radius, float u, float ru, float v, float rv) {
        if (depth <= radius + .01f) return -1;
        float scale = 1 / depth;
        float near = depth - radius;
        int x = bin(u * scale, ru, radius, near);
        if (x < 0) return -1;
        int y = bin(v * scale, rv, radius, near);
        return y < 0 ? -1 : (side << 6) | (x << 3) | y;
    }

    // For any point in the group the change of slope u/d from the centre
    // is bounded above by (halfU + |u/d| * halfD) / (d - halfD).
    private static int bin(float slope, float transverse, float radius, float near) {
        int slot = Math.min(7, (int) ((slope + 1) * 4));
        float centre = slot * .25f - .875f;
        float spare = HALF_BIN + PADDING - GUARD - Math.abs(slope - centre);
        return transverse + Math.abs(slope) * radius <= spare * near ? slot : -1;
    }

    private HullCover() {}
}
