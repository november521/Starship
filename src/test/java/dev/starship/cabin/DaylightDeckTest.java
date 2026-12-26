package dev.starship.cabin;

import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import java.io.DataInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DaylightDeckTest {
    private final CabinPlan plan = CabinPlan.DAYLIGHT;
    private final Deck deck = new Deck(plan.size, plan.opening);

    DaylightDeckTest() { plan.install(deck); }

    private static ArrayList<Box> query(Box area, boolean open) {
        var boxes = new ArrayList<Box>();
        DaylightSkin.query(area, open, boxes::add);
        return boxes;
    }

    @Test void meshShellAndRainColumnsAgree() throws Exception {
        assertEquals(CabinPlan.GUNGNIR, CabinPlan.byId(4));
        assertEquals(plan, CabinPlan.byId(5));
        try (var mesh = getClass().getResourceAsStream("/assets/starship/models/daylight.bin.gz");
             var skin = new DataInputStream(new GZIPInputStream(getClass().getResourceAsStream("daylight.skin.gz")))) {
            assertEquals(0x47315331, skin.readInt());
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(mesh.readAllBytes()), skin.readNBytes(32));
            int fixed = skin.readInt();
            assertEquals(1257, fixed);
            for (boolean open : new boolean[]{false, true}) {
                var boxes = query(plan.hull, open);
                assertEquals(fixed + (open ? 4 : 1), boxes.size());
                assertTrue(boxes.stream().allMatch(plan.hull::contains));
                for (var b : boxes) assertTrue(query(b, open).contains(b));
            }
        }
        for (double z = -12.75; z < 12.75; z += .25)
            for (double x = -3.25; x <= 3.25; x += .25)
                assertTrue(DaylightSkin.ROOF.height(x, z) >= 3, "roof " + x + " " + z);
        assertEquals(Double.NEGATIVE_INFINITY, DaylightSkin.ROOF.height(7, 0));
    }

    @Test void openThresholdAndTreadsMatchDoorState() {
        var opening = new Box(3.4, .001, -11.65, 4.6, 1.8, -10.35);
        assertTrue(query(opening, true).isEmpty());
        assertEquals(1, query(opening, false).size());
        double y = -DaylightDeck.RISE;
        for (int i = 2; i >= 0; i--) {
            double x = 4.1875 + .375 * i;
            var tread = new Box(x - .01, -1, -11.1, x + .01, .01, -10.9);
            var hits = query(tread, true);
            assertFalse(hits.isEmpty());
            double next = hits.stream().mapToDouble(Box::maxY).max().orElseThrow();
            assertTrue(next > y && next - y <= .6, "step " + i + " " + hits);
            y = next;
        }
        assertEquals(0, y, 1e-8);
        var sill = new Point(3.9, 0, -11);
        DaylightDeck.hatch(deck, false);
        assertFalse(deck.fits(sill));
        assertNull(DaylightDeck.contact(sill, false));
        assertFalse(plan.admitsContact(sill, false));
        DaylightDeck.hatch(deck, true);
        assertTrue(deck.fits(sill));
        assertEquals(sill, DaylightDeck.contact(sill, true));
        assertTrue(plan.admitsContact(sill, true));
        assertFalse(DaylightDeck.outside(sill));
        var leaving = new Point(4.08, 0, -11);
        assertTrue(DaylightDeck.outside(leaving));
        assertNull(DaylightDeck.contact(leaving, true));
        assertNull(DaylightDeck.contact(new Point(3.88, 0, -9), true));
        assertNull(DaylightDeck.contact(new Point(0, 3.9, 0), true));
        assertNull(DaylightDeck.contact(new Point(0, -.6, 0), true));
    }

    private void walk(double x, double z) {
        var at = new Point(x, 0, z);
        assertTrue(deck.fits(at) && new Walker(at).onSupport(deck), "passage " + at);
    }

    @Test void fullCargoLeavesBothSeatsDoorAndAisleAccessible() {
        int cells = 0;
        for (int i = 0; i < plan.size.volume(); i++) {
            var c = plan.size.cell(i);
            if (!plan.editable(c.x(), c.y(), c.z())) continue;
            assertTrue(deck.shape(c).solid().isEmpty());
            deck.set(c, 1);
            cells++;
        }
        assertEquals(356, cells);
        for (double x = 0; x <= 4.11; x += .05) walk(x, -11);
        for (double z = -11; z <= 10.45; z += .05) walk(0, z);
        for (double x = -2; x <= 2; x += .05) walk(x, 10.45);
        var exits = new HashSet<Point>();
        for (int i = 0; i < CrewDelta.LIMIT; i++) {
            var p = DaylightDeck.bridgeExit(new Point(2, 0, 10.45), v -> deck.fits(v) && !exits.contains(v));
            assertTrue(exits.add(p), "exit " + i);
        }
        DaylightDeck.barriers(c -> assertFalse(plan.editable(c.x(), c.y(), c.z())));
    }

    @Test void onlyActualReachableChairSurfacesCountAsHelm() {
        for (int x : new int[]{2, -2}) {
            var eye = new Point(x, 1.62, 8.25);
            var hit = deck.ray(eye, 0, 12, 4.5);
            var chair = plan.chair(hit);
            assertNotNull(chair, "ray " + hit);
            assertEquals(new Point(x, .5, 11.5), chair.feet());
            assertTrue(deck.fits(chair.aisle()));
            assertNull(plan.chair(deck.ray(eye, 0, 12, 2)));
            var wall = new Cell(x, 1, 9);
            deck.set(wall, 1);
            assertNull(plan.chair(deck.ray(eye, 0, 12, 4.5)));
            deck.set(wall, 0);
        }
        assertNull(plan.chair(deck.ray(new Point(0, 1.62, 10), 0, 3, 4.5)));
        assertNull(plan.chair(null));
    }

    @Test void bowTracksPositiveZAndBrakeHoldsEvenAtAltitude() {
        for (int yaw : new int[]{0, 37, -90, 179}) {
            var helm = new GungnirHelm();
            var start = new Pose(100, 190, 200, yaw);
            var at = start;
            for (int t = 0; t < 50; t++) {
                helm.input(t, Keys.FORWARD | Keys.UP);
                at = helm.advance(t, at, plan);
            }
            var moved = start.local(new Point(at.x(), at.y(), at.z()));
            assertEquals(0, moved.x(), 1e-6);
            assertTrue(moved.z() > 10 && moved.y() > 5);
            helm.input(50, Keys.BRAKE);
            assertEquals(at, helm.advance(50, at, plan));
            assertFalse(helm.moving());
            assertEquals(at, helm.advance(51, at, plan));
        }
    }
}
