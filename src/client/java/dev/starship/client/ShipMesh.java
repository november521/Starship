package dev.starship.client;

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
    private static final int STRIDE = 6;
    private static final int MAX_VERTICES = 160_000;
    private static final int MAX_INDICES = 480_000;

    record Part(int flags, int r, int g, int b, int alpha, float[] vertices, int[] indices) {}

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
