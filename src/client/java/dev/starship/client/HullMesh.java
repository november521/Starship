package dev.starship.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Offline-lit geometry. Decoded once at resource reload, never once per ship or frame. */
record HullMesh(List<Batch> solid, List<Batch> glass) {
    private static final int GEOMETRY = 0x474E5232;
    private static final int COVERED = 0x474E5233;
    private static final int MAX_BATCHES = 4096;
    private static final int MAX_QUADS = 110_000;
    private static final float WHITE_TEXEL = 4f / 1024;
    private static final int GLOW = 1;
    private static final int ATLAS = 2;
    private static final int GLASS = 32;
    private static final int SKIN = 64;

    /** Four (x, y, z, u, v) corners and one (normal, distance) plane per face. */
    record Batch(int deck, int tier, int layerFlags, float minX, float minY, float minZ,
                 float maxX, float maxY, float maxZ, float[] vertices, int[] colors,
                 float[] planes, byte[] surface, long[] coverage) {
        int size() { return surface.length; }
        HullMotion motion() { return HullMotion.forDeck(deck, layerFlags); }
        boolean exposed() { return deck != 0 && (layerFlags & 1) != 0; }
        int recess() { return deck == 0 ? layerFlags : 0; }
        boolean lit(int face) { return (surface[face] & GLOW) != 0; }
        int channel(int face) { return surface[face] >> 2; }

        float distanceSquared(float x, float y, float z) {
            float dx = Math.max(0, Math.max(minX - x, x - maxX));
            float dy = Math.max(0, Math.max(minY - y, y - maxY));
            float dz = Math.max(0, Math.max(minZ - z, z - maxZ));
            return dx * dx + dy * dy + dz * dz;
        }
    }

    static HullMesh read(InputStream raw) throws IOException {
        var opaque = new ArrayList<Batch>();
        var glass = new ArrayList<Batch>();
        var masked = new ArrayList<Batch>();
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            int magic = input.readInt();
            if (magic != GEOMETRY && magic != COVERED) throw new IOException("Expected GNR2 or GNR3 header");
            int batches = input.readUnsignedShort();
            if (batches < 1 || batches > MAX_BATCHES) throw new IOException("Invalid hull batch count");
            int total = 0;
            for (int i = 0; i < batches; i++) {
                int flags = input.readUnsignedByte();
                int deck = flags & 7;
                if ((flags >> 6) == 3 || deck > 4 || (flags & 24) == 24
                        || (flags >= 128 && deck != 0 && (HullMotion.forDeck(deck, 2) == null || (flags & 24) != 0))
                        || ((flags & SKIN) != 0 && deck != 0 && deck != 2 && deck != 4)) {
                    throw new IOException("Invalid hull batch flags");
                }
                int count = input.readUnsignedShort();
                if (count == 0 || count > MAX_QUADS - total) throw new IOException("Invalid hull face count");
                total += count;
                boolean cover = magic == COVERED && deck != 3 && (flags < 128 || deck == 0);
                var batch = readBatch(input, flags, count, cover);
                ((flags & GLASS) == 0 ? opaque : glass).add(batch);
                if (cover) masked.add(batch);
            }
            // Keep stream order. The geometry and direction tables share one
            // resource so a reload cannot attach masks from an older hull.
            for (var batch : masked) {
                long[] masks = batch.coverage;
                for (int j = 0; j < masks.length; j++) masks[j] = input.readLong();
            }
            if (input.read() != -1) throw new IOException("Trailing hull data");
        }
        return new HullMesh(List.copyOf(opaque), List.copyOf(glass));
    }

    private static float uv(DataInputStream input) throws IOException {
        int value = input.readUnsignedShort();
        if (value > 4096) throw new IOException("Invalid hull texture coordinate");
        return value / 4096f;
    }

    private static Batch readBatch(DataInputStream input, int batch, int count, boolean cover) throws IOException {
        float[] vertices = new float[count * 20];
        int[] colors = new int[count * 4];
        float[] planes = new float[count * 4];
        byte[] surface = new byte[count];
        float x0 = 64, y0 = 64, z0 = 64, x1 = -64, y1 = -64, z1 = -64;
        HullMotion motion = HullMotion.forDeck(batch & 7, batch >> 6);
        float radiusSquared = 0;
        for (int i = 0; i < count; i++) {
            int flags = input.readUnsignedByte();
            int channel = flags >> 2;
            if (motion != null && flags != GLOW) throw new IOException("Expected emissive display");
            if (channel > 6 || (channel > 0 && ((flags & 3) != (GLOW | ATLAS) || (batch & 7) != 1))) {
                throw new IOException("Invalid hull face flags");
            }
            surface[i] = (byte) flags;
            float u = WHITE_TEXEL, v = WHITE_TEXEL, s = u, t = v;
            if ((flags & ATLAS) != 0) {
                u = uv(input);
                v = uv(input);
                s = uv(input);
                t = uv(input);
                if (!(s > u && v > t) || (channel > 0 && s + 80f / 1024 > 1)) throw new IOException("Invalid hull sprite");
            }
            for (int j = 0; j < 4; j++) {
                int p = i * 20 + j * 5;
                float x = input.readShort() / 512f;
                float y = input.readShort() / 512f;
                float z = input.readShort() / 512f;
                if (Math.abs(x) > 14.5f || y < -14 || y > 15.5f || Math.abs(z) > 60) {
                    throw new IOException("Hull outside its envelope");
                }
                if (motion != null) {
                    float dz = z - motion.pivot;
                    radiusSquared = Math.max(radiusSquared, x * x + dz * dz);
                }
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                z0 = Math.min(z0, z);
                x1 = Math.max(x1, x);
                y1 = Math.max(y1, y);
                z1 = Math.max(z1, z);
                vertices[p] = x;
                vertices[p + 1] = y;
                vertices[p + 2] = z;
                vertices[p + 3] = j == 1 || j == 2 ? s : u;
                vertices[p + 4] = j < 2 ? v : t;
                int argb = Integer.rotateRight(input.readInt(), 8);
                int alpha = argb >>> 24;
                if (alpha == 0 || (alpha < 255) != ((batch & GLASS) != 0)) {
                    throw new IOException("Invalid hull opacity");
                }
                colors[i * 4 + j] = argb;
            }
            plane(vertices, i * 20, planes, i * 4);
        }
        if (motion != null) {
            // Accept all angles in the view test, including a satellite at either extreme.
            float radius = (float) Math.sqrt(radiusSquared) + .002f;
            if (radius > (motion == HullMotion.ORRERY ? 1.35f : .6f)) throw new IOException("Display radius");
            x0 = -radius;
            x1 = radius;
            z0 = motion.pivot - radius;
            z1 = motion.pivot + radius;
        }
        return new Batch(batch & 7, (batch >> 3) & 3, batch >> 6, x0, y0, z0, x1, y1, z1,
                vertices, colors, planes, surface, cover ? new long[count * 6] : null);
    }

    private static void plane(float[] v, int i, float[] p, int k) throws IOException {
        float a = v[i + 5] - v[i], b = v[i + 6] - v[i + 1], c = v[i + 7] - v[i + 2];
        float d = v[i + 10] - v[i], e = v[i + 11] - v[i + 1], f = v[i + 12] - v[i + 2];
        float x = b * f - c * e, y = c * d - a * f, z = a * e - b * d;
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length == 0) throw new IOException("Degenerate hull face");
        p[k] = x / length;
        p[k + 1] = y / length;
        p[k + 2] = z / length;
        // Allow for vertices on a warped loft by using the nearer of both supporting planes.
        float plane = (x * v[i] + y * v[i + 1] + z * v[i + 2]) / length;
        float fourth = (x * v[i + 15] + y * v[i + 16] + z * v[i + 17]) / length;
        p[k + 3] = Math.min(plane, fourth) - .008f;
    }
}
