package dev.starship.client;

import dev.starship.core.design.DaylightSpec;
import dev.starship.cabin.DaylightDeck;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** DLT1 binary format. Read once per resource reload. Never allocate from unbounded counts. */
record ShipMesh(List<Part> solid, List<Part> glass) {
    static final int EMISSIVE = 1;
    static final int STAIR = 2;
    static final int HATCH = 4;
    static final int SEATS = 8;
    static final int INTERIOR = 16; // runtime only, never accepted from DLT1
    private static final int STRIDE = 6;
    private static final int MAX_VERTICES = 160_000;
    private static final int MAX_INDICES = 480_000;

    record Part(int flags, int r, int g, int b, int alpha, float[] vertices, int[] indices) {}

    /** DLT1 batches by material, so an inside wall and the outer armour can share a part.
     * Partition their indices once at resource load, retaining every original quad and vertex. */
    ShipMesh withCabinLighting() {
        var groups = new ArrayList<Part>();
        for (var p : solid) {
            if ((p.flags & (EMISSIVE | STAIR | HATCH)) != 0) {
                groups.add(p);
                continue;
            }
            int[] outside = new int[p.indices.length], inside = new int[p.indices.length];
            int out = 0, in = 0;
            for (int i = 0; i < p.indices.length; i += 4) {
                if ((p.flags & SEATS) != 0 || facesCabin(p, i)) {
                    System.arraycopy(p.indices, i, inside, in, 4);
                    in += 4;
                } else {
                    System.arraycopy(p.indices, i, outside, out, 4);
                    out += 4;
                }
            }
            if (out != 0) groups.add(new Part(p.flags, p.r, p.g, p.b, p.alpha, p.vertices, Arrays.copyOf(outside, out)));
            if (in != 0) groups.add(new Part(p.flags | INTERIOR, p.r, p.g, p.b, p.alpha, p.vertices, Arrays.copyOf(inside, in)));
        }
        return new ShipMesh(List.copyOf(groups), glass);
    }

    private static boolean facesCabin(Part part, int start) {
        // Sample the air side of the face. The ceiling lining is 1/16 above the walking volume.
        var room = DaylightSpec.INSTANCE.deck().walkingArea();
        double x = 0, y = 0, z = 0;
        for (int j = start; j < start + 4; j++) {
            int i = part.indices[j];
            var v = part.vertices;
            x += (v[i] + v[i + 3] * .08) * .25;
            y += (v[i + 1] + v[i + 4] * .08) * .25;
            z += (v[i + 2] + v[i + 5] * .08) * .25;
        }
        // The helm and console continue two rows past the aisle.
        return x > room.minX() && x < room.maxX() && y > room.minY() && y < room.maxY()
                && z > room.minZ() && z < DaylightDeck.SIZE.halfLength();
    }

    static ShipMesh read(InputStream raw) throws IOException {
        var solid = new ArrayList<Part>();
        var glass = new ArrayList<Part>();
        try (var in = new DataInputStream(new GZIPInputStream(raw))) {
            if (in.readInt() != 0x444C5431) throw new IOException("Expected DLT1 header");
            int count = in.readUnsignedShort();
            if (count == 0 || count > 64) throw new IOException("Invalid part count");
            int totalVertices = 0;
            int totalIndices = 0;
            for (int i = 0; i < count; i++) {
                int flags = in.readUnsignedByte();
                if ((flags & ~(EMISSIVE | STAIR | HATCH | SEATS)) != 0) throw new IOException("Unknown mesh flags");
                int r = in.readUnsignedByte();
                int g = in.readUnsignedByte();
                int b = in.readUnsignedByte();
                int a = in.readUnsignedByte();
                int n = in.readUnsignedShort();
                int indices = in.readInt();
                if (n < 3 || indices < 3 || indices % 3 != 0 || n > MAX_VERTICES - totalVertices
                        || indices > MAX_INDICES - totalIndices) throw new IOException("Invalid mesh size");
                totalVertices += n;
                totalIndices += indices;
                Part part = new Part(flags, r, g, b, a, vertices(in, n), quads(in, n, indices));
                (a == 255 ? solid : glass).add(part);
            }
            if (in.read() != -1) throw new IOException("Trailing mesh data");
        }
        return new ShipMesh(List.copyOf(solid), List.copyOf(glass));
    }

    private static float[] vertices(DataInputStream in, int count) throws IOException {
        float[] data = new float[count * STRIDE];
        for (int i = 0; i < data.length; i += STRIDE) {
            for (int j = 0; j < 3; j++) {
                float coordinate = in.readFloat();
                if (!Float.isFinite(coordinate)) throw new IOException("Non-finite vertex");
                data[i + j] = coordinate;
            }
            for (int j = 3; j < STRIDE; j++) data[i + j] = in.readByte() / 127f;
        }
        return data;
    }

    private static int[] quads(DataInputStream in, int vertices, int count) throws IOException {
        // Vanilla draws a quad as ABC + CDA. Blender often emits ABC + ACD.
        // Fuse only these exact index pairs, preserving winding, UV seams and normals.
        int[] out = new int[count / 3 * 4];
        int used = 0;
        boolean previousTriangle = false;
        for (int i = 0; i < count; i += 3) {
            for (int j = 0; j < 3; j++) {
                int index = in.readUnsignedShort();
                if (index >= vertices) throw new IOException("Invalid vertex reference");
                out[used + j] = index * STRIDE;
            }
            if (previousTriangle && out[used - 4] == out[used] && out[used - 2] == out[used + 1]) {
                out[used - 1] = out[used + 2];
                previousTriangle = false;
            } else {
                out[used + 3] = out[used + 2];
                used += 4;
                previousTriangle = true;
            }
        }
        return used == out.length ? out : Arrays.copyOf(out, used);
    }
}
