package dev.starship.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HullCoverTest {
    private static final int[] LIMIT = {15, 16, 60};

    private static byte[] asset() throws IOException {
        try (var raw = HullCoverTest.class.getResourceAsStream("/assets/starship/models/gungnir.bin.gz")) {
            assertNotNull(raw);
            return raw.readAllBytes();
        }
    }

    @Test void aShortVisibilityTableCannotPassAsAnOlderMesh() throws IOException {
        byte[] data = asset();
        assertThrows(IOException.class, () -> HullMesh.read(new ByteArrayInputStream(data, 0, data.length - 100)));
    }

    @Test void everyCornerFitsTheSelectedConservativeCone() throws IOException {
        var mesh = HullMesh.read(new ByteArrayInputStream(asset()));
        var parts = Stream.concat(mesh.solid().stream(), mesh.glass().stream()).toList();
        var random = new Random(67583);
        int sectors = 0, covered = 0;
        var used = new boolean[384];
        for (var b : parts) {
            assertEquals(b.deck() != 3 && b.motion() == null, b.coverage() != null);
            if (b.coverage() == null) continue;
            assertEquals(b.size() * 6, b.coverage().length);
            for (var mask : b.coverage()) if (mask != 0) covered++;
            assertEquals(-1, HullCover.sector(b, 0, 10.12f, -11.5f));
            assertEquals(-1, HullCover.sector(b, 15, -16, 60));
            float[] lo = {b.minX(), b.minY(), b.minZ()};
            float[] hi = {b.maxX(), b.maxY(), b.maxZ()};
            for (int i = 0; i < 40; i++) {
                float extent = i < 20 ? 135 : 33;
                float[] eye = {random.nextFloat(-extent, extent), random.nextFloat(-extent, extent),
                        random.nextFloat(-extent, extent)};
                int sector = HullCover.sector(b, eye[0], eye[1], eye[2]);
                if (sector < 0) continue;
                sectors++;
                used[sector] = true;
                int k = sector / 128;
                int direction = (sector & 64) == 0 ? 1 : -1;
                assertTrue(eye[k] * direction > LIMIT[k]);
                for (int bits = 0; bits < 8; bits++) {
                    double depth = direction * (eye[k] - ((bits & 1 << k) == 0 ? lo[k] : hi[k]));
                    assertTrue(depth > 0);
                    for (int row = 1; row <= 2; row++) {
                        int a = (k + row) % 3;
                        float corner = (bits & 1 << a) == 0 ? lo[a] : hi[a];
                        double slope = (eye[a] - corner) / depth;
                        int index = row == 1 ? (sector >> 3) & 7 : sector & 7;
                        assertEquals(index * .25 - .875, slope, .125 + .078125);
                    }
                }
            }
        }
        assertTrue(sectors > 16_000 && covered > 60_000);
        for (var present : used) assertTrue(present);
    }
}
