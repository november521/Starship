package dev.starship.client;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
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
            assertEquals(10024, parts.stream().mapToInt(ShipMeshTest::triangleCount).sum());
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

    @Test void daylightCabinLightingPreservesGeometryAndLeavesExteriorPassesAlone() throws IOException {
        var source = daylight();
        var lit = source.withCabinLighting();
        assertSame(source.glass(), lit.glass());
        var cabin = lit.solid().stream().filter(p -> (p.flags() & ShipMesh.INTERIOR) != 0).toList();
        assertTrue(cabin.stream().anyMatch(p -> (p.flags() & ShipMesh.SEATS) != 0));
        assertTrue(cabin.stream().anyMatch(p -> (p.flags() & ShipMesh.SEATS) == 0));
        assertTrue(cabin.stream().noneMatch(p -> (p.flags() & (ShipMesh.HATCH | ShipMesh.STAIR | ShipMesh.EMISSIVE)) != 0));
        for (var p : source.solid()) {
            var split = lit.solid().stream().filter(s -> s.vertices() == p.vertices()).toList();
            assertEquals(triangleCount(p), split.stream().mapToInt(ShipMeshTest::triangleCount).sum());
            assertArrayEquals(java.util.Arrays.stream(p.indices()).sorted().toArray(),
                    split.stream().flatMapToInt(s -> java.util.Arrays.stream(s.indices())).sorted().toArray());
            if ((p.flags() & ShipMesh.SEATS) != 0)
                assertTrue(split.stream().allMatch(s -> (s.flags() & ShipMesh.INTERIOR) != 0));
        }
    }

    @Test void oppositeSidesOfOneMaterialUseDifferentLight() {
        // Four faces of the same material, including reversed faces and the 1/16 ceiling offset.
        float[] v = {3.5f, 1, 0, -1, 0, 0,   3.5f, 1, 0, 1, 0, 0,
                0, 3.0625f, 0, 0, -1, 0,    0, 3.8f, 0, 0, 1, 0};
        var p = new ShipMesh.Part(0, 255, 255, 255, 255, v,
                new int[]{0,0,0,0, 6,6,6,6, 12,12,12,12, 18,18,18,18});
        var lit = new ShipMesh(java.util.List.of(p), java.util.List.of()).withCabinLighting();
        assertEquals(2, lit.solid().size());
        for (var part : lit.solid()) {
            assertArrayEquals((part.flags() & ShipMesh.INTERIOR) != 0
                    ? new int[]{0,0,0,0, 12,12,12,12} : new int[]{6,6,6,6, 18,18,18,18}, part.indices());
        }
    }

    private static int triangleCount(ShipMesh.Part part) {
        int count = 0;
        var indices = part.indices();
        for (int i = 0; i < indices.length; i += 4) count += indices[i + 2] == indices[i + 3] ? 1 : 2;
        return count;
    }

    @Test void gungnirEnvelopeAndRuntimeMeshBudget() throws IOException {
        try (var raw = getClass().getResourceAsStream("/assets/starship/models/gungnir.bin.gz")) {
            assertNotNull(raw);
            var mesh = HullMesh.read(raw);
            var hull = GungnirSpec.INSTANCE.hull();
            var parts = Stream.concat(mesh.solid().stream(), mesh.glass().stream()).toList();
            int[] totals = new int[5];
            assertFalse(mesh.glass().isEmpty());
            assertTrue(parts.size() < 2300);
            for (var part : parts) {
                totals[part.deck()] += part.size();
                assertTrue(contains(hull, part.minX(), part.minY(), part.minZ()));
                assertTrue(contains(hull, part.maxX(), part.maxY(), part.maxZ()));
                float[] v = part.vertices();
                for (int i = 0; i < v.length; i += 5) {
                    assertTrue(contains(hull, v[i], v[i + 1], v[i + 2]));
                    assertTrue(part.distanceSquared(v[i], v[i + 1], v[i + 2]) == 0);
                    assertTrue(v[i + 3] >= 0 && v[i + 3] <= 1 && v[i + 4] >= 0 && v[i + 4] <= 1);
                }
                for (int i = 0; i < part.planes().length; i += 4) {
                    var p = part.planes();
                    assertEquals(1, p[i]*p[i] + p[i+1]*p[i+1] + p[i+2]*p[i+2], 1e-5);
                }
            }
            for (int total : totals) assertTrue(total > 1000);
            assertTrue(totals[0] <= 39_000);
            assertTrue(java.util.Arrays.stream(totals).sum() <= 78_000);
            assertTrue(mesh.solid().stream().anyMatch(p -> p.tier() == 2));
            assertTrue(mesh.glass().stream().anyMatch(p -> p.deck() == 4));
        }
    }

    @Test void opticalEffectsStayInsideTheirHousingForAWholeCycle() throws IOException {
        try (var raw = getClass().getResourceAsStream("/assets/starship/models/gungnir.bin.gz")) {
            var mesh = HullMesh.read(raw);
            var moving = Stream.concat(mesh.solid().stream(), mesh.glass().stream())
                    .filter(b -> b.motion() != null).toList();
            assertEquals(3, moving.size());
            assertEquals(2, moving.stream().filter(b -> b.motion() == HullMotion.ORRERY).count());
            assertEquals(1, moving.stream().filter(b -> b.motion() == HullMotion.PLASMA).count());
            for (var b : moving) {
                var motion = b.motion();
                assertEquals(0, Math.sin(motion.angle(HullMotion.PERIOD)), 1e-5);
                float[] v = b.vertices();
                for (int tick = 0; tick < HullMotion.PERIOD; tick += 13) {
                    float a = motion.angle(tick);
                    for (int i = 0; i < v.length; i += 5) {
                        double depth = v[i+2] - motion.pivot;
                        double x = v[i] * Math.cos(a) + depth * Math.sin(a);
                        double z = -v[i] * Math.sin(a) + depth * Math.cos(a) + motion.pivot;
                        assertTrue(b.minX() <= x && x <= b.maxX());
                        assertTrue(b.minZ() <= z && z <= b.maxZ());
                    }
                }
            }
        }
    }

    @Test void enclosedDeckAndBoundaryViews() {
        assertEquals(1, HullView.compartment(0, 10.12f, -11.5f));
        assertEquals(2, HullView.compartment(1, 3.12f, 9));
        assertEquals(3, HullView.compartment(-2, -1.88f, -29));
        assertEquals(4, HullView.compartment(0, -8.88f, -22));
        assertEquals(0, HullView.compartment(0, -10.5f, -22));
        assertEquals(0, HullView.compartment(4.49f, 3.12f, 9));
        assertEquals(0, HullView.compartment(0, 16f, -11.5f));
    }

    private static ByteArrayInputStream tinyHull(int flags, int count, int faceFlags, int alpha,
                                                  int x, boolean degenerate, boolean extra) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeInt(0x474E5232);
            out.writeShort(1);
            out.writeByte(flags);
            out.writeShort(count);
            out.writeByte(faceFlags);
            for (int i = 0; i < 4; i++) {
                out.writeShort(x + (i == 1 || i == 2 ? 512 : 0));
                out.writeShort(i > 1 && !degenerate ? 512 : 0);
                out.writeShort(0);
                out.writeInt(0x66554400 | alpha);
            }
            if (extra) out.writeByte(1);
        }
        return new ByteArrayInputStream(bytes.toByteArray());
    }

    @Test void hullCodecRejectsInvalidBatchesSurfacesAndOutOfRangeCoordinates() throws IOException {
        var mesh = HullMesh.read(tinyHull(0, 1, 1, 255, 0, false, false));
        assertEquals(0xff665544, mesh.solid().getFirst().colors()[0]);
        assertTrue(mesh.solid().getFirst().lit(0));
        assertEquals(1, mesh.solid().getFirst().planes()[2]);
        for (int flags : new int[]{5, 7, 24, 65, 129, 192, 32}) {
            assertThrows(IOException.class, () -> HullMesh.read(tinyHull(flags, 1, 0, 255, 0, false, false)));
        }
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 0, 0, 255, 0, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 2, 0, 255, 0, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 1, 0, 255, 16384, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 1, 0, 255, 0, true, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 1, 4, 255, 0, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 1, 2, 255, 0, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(0, 1, 0, 255, 0, false, true)));
        assertThrows(IOException.class, () -> HullMesh.read(tinyHull(32, 1, 0, 0, 0, false, false)));
        assertThrows(IOException.class, () -> HullMesh.read(triangle(3, 0, 2, false)));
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
