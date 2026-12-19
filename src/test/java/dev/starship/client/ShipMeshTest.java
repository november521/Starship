package dev.starship.client;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShipMeshTest {
    private ShipMesh daylight() throws IOException {
        try (var raw = getClass().getResourceAsStream("/assets/starship/models/daylight.bin.gz")) {
            assertNotNull(raw);
            return ShipMesh.read(raw);
        }
    }

    private static boolean contains(Box box, float x, float y, float z) {
        double tolerance = 1e-5;
        return x >= box.minX() - tolerance && x <= box.maxX() + tolerance
                && y >= box.minY() - tolerance && y <= box.maxY() + tolerance
                && z >= box.minZ() - tolerance && z <= box.maxZ() + tolerance;
    }

    @Test void sidePanesHaveAllFourCornersOnTheSpecifiedWindowEdges() throws IOException {
        var mesh = daylight();
        assertEquals(8, DaylightSpec.WINDOWS.size());
        for (Box window : DaylightSpec.WINDOWS) {
            var corners = new HashSet<Integer>();
            for (var part : mesh.glass()) {
                var v = part.vertices();
                for (int i = 0; i < v.length; i += 6) {
                    if (!contains(window, v[i], v[i + 1], v[i + 2])) continue;
                    var y = v[i + 1];
                    var z = v[i + 2];
                    assertTrue(Math.abs(y - window.minY()) < 1e-5 || Math.abs(y - window.maxY()) < 1e-5);
                    assertTrue(Math.abs(z - window.minZ()) < 1e-5 || Math.abs(z - window.maxZ()) < 1e-5);
                    corners.add(Math.round(y) * 100 + Math.round(z));
                }
            }
            assertEquals(4, corners.size(), window.toString());
        }
    }

    @Test void furnitureIsInsideTheTwelveReservedCellsAndOpenDoorClearsTheBoardingPath() throws IOException {
        var cells = new HashSet<Cell>();
        var deck = DaylightSpec.INSTANCE.deck();
        var motion = DaylightSpec.HATCH_TRAVEL;
        int doorVertices = 0;
        for (var part : daylight().solid()) {
            var v = part.vertices();
            for (int i = 0; i < v.length; i += 6) {
                float x = v[i], y = v[i + 1], z = v[i + 2];
                if ((part.flags() & ShipMesh.SEATS) != 0) {
                    assertTrue(deck.furniture().stream().anyMatch(box -> contains(box, x, y, z)));
                    // A vertex on a shared face belongs to neither cell's interior.
                    if (Math.abs(z - Math.rint(z)) > 1e-5) {
                        cells.add(new Cell(Math.round(x), 0, (int) Math.floor(z)));
                    }
                }
                if ((part.flags() & ShipMesh.HATCH) != 0) {
                    doorVertices++;
                    assertTrue(z + motion.z() >= deck.entry().z() + 1);
                    assertTrue(x + motion.x() < DaylightSpec.INSTANCE.hull().maxX());
                }
            }
        }
        assertTrue(doorVertices > 0);
        assertEquals(12, cells.size());
        for (Cell cell : cells) assertFalse(deck.accepts(cell), cell.toString());
    }

    @Test void daylightFitsItsPhysicalEnvelope() throws IOException {
        try (var raw = getClass().getResourceAsStream("/assets/starship/models/daylight.bin.gz")) {
            assertNotNull(raw);
            var mesh = ShipMesh.read(raw);
            var hull = DaylightSpec.INSTANCE.hull();
            var parts = Stream.concat(mesh.solid().stream(), mesh.glass().stream()).toList();
            assertEquals(19, parts.size());
            assertFalse(mesh.glass().isEmpty());
            assertEquals(10024, parts.stream().mapToInt(p -> p.indices().length / 4).sum());
            for (var part : parts) {
                float[] v = part.vertices();
                for (int i = 0; i < v.length; i += 6) {
                    assertTrue(v[i] >= hull.minX() && v[i] <= hull.maxX(), "hull width");
                    assertTrue(v[i + 1] >= hull.minY() && v[i + 1] <= hull.maxY(), "hull height");
                    assertTrue(v[i + 2] >= hull.minZ() && v[i + 2] <= hull.maxZ(), "hull length");
                }
            }
        }
    }

    private static ByteArrayInputStream triangle(int count, float x, int lastIndex, boolean extra) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new GZIPOutputStream(buffer))) {
            out.writeInt(0x444C5431);
            out.writeShort(1);
            out.writeByte(0);
            out.writeInt(0xFFFFFFFF);
            out.writeShort(3);
            out.writeInt(count);
            out.writeFloat(x);
            out.write(new byte[3 * 15 - 4]);
            out.writeShort(0);
            out.writeShort(1);
            out.writeShort(lastIndex);
            if (extra) out.writeByte(1);
        }
        return new ByteArrayInputStream(buffer.toByteArray());
    }

    @Test void renderingUsesARepeatedFourthCorner() throws IOException {
        var part = ShipMesh.read(triangle(3, 0, 2, false)).solid().getFirst();
        assertArrayEquals(new int[]{0, 6, 12, 12}, part.indices());
    }

    @Test void malformedMeshesFailBeforeRendering() {
        assertThrows(IOException.class, () -> ShipMesh.read(new ByteArrayInputStream(new byte[0])));
        assertThrows(IOException.class, () -> ShipMesh.read(triangle(2147483646, 0, 2, false)));
        assertThrows(IOException.class, () -> ShipMesh.read(triangle(3, Float.NaN, 2, false)));
        assertThrows(IOException.class, () -> ShipMesh.read(triangle(3, 0, 3, false)));
        assertThrows(IOException.class, () -> ShipMesh.read(triangle(3, 0, 2, true)));
    }
}
