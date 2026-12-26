package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.MotionInbox;
import dev.starship.space.cabin.Route;
import dev.starship.space.cabin.Walker;
import java.io.DataInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GungnirDeckTest {
    private final CabinPlan plan = CabinPlan.GUNGNIR;
    private final Deck deck = new Deck(plan.size, plan.opening);

    GungnirDeckTest() { GungnirDeck.install(deck); }

    @Test void meshAndSkinArePaired() throws Exception {
        try (var mesh = getClass().getResourceAsStream("/assets/starship/models/gungnir.bin.gz");
             var skin = new DataInputStream(new GZIPInputStream(getClass().getResourceAsStream("gungnir.skin.gz")))) {
            assertEquals(0x47315331, skin.readInt());
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(mesh.readAllBytes()), skin.readNBytes(32));
            var boxes = new ArrayList<Box>();
            GungnirSkin.query(plan.hull, boxes::add);
            assertEquals(skin.readInt(), boxes.size());
            assertTrue(boxes.stream().allMatch(plan.hull::contains));
            assertTrue(boxes.stream().anyMatch(b -> b.minX() < -61));
            assertTrue(boxes.stream().anyMatch(b -> b.maxX() > 55));
            assertTrue(boxes.stream().anyMatch(b -> b.maxY() > 16));
            assertTrue(boxes.stream().anyMatch(b -> b.minY() < -1 && b.minZ() > -15));
            for (var part : boxes) {
                var near = new ArrayList<Box>();
                GungnirSkin.query(part, near::add);
                assertTrue(near.contains(part));
            }
        }
    }

    @Test void fourDeckWalkAndProtectedCargoAisle() {
        int[] editable = new int[4];
        for (int n = 0; n < plan.size.volume(); n++) {
            var c = plan.size.cell(n);
            if (!plan.editable(c.x(), c.y(), c.z())) continue;
            assertTrue(deck.shape(c).solid().isEmpty());
            deck.set(c, 1);
            int room = GungnirDeck.room(new Point(c.x(), c.y(), c.z() + .5));
            assertTrue(room >= 0);
            editable[room]++;
        }
        assertArrayEquals(new int[]{20, 488, 369, 18}, editable);
        assertFalse(GungnirDeck.buildable(100, 7, 0));
        for (int y = 7; y < 10; y++) for (int x = 1; x <= 9; x++) for (int z = -4; z <= 2; z++)
            if (z != -1 && (x > 1 || z >= 0)) assertTrue(plan.editable(x, y, z), "old bay " + new Cell(x,y,z));
        for (int i = 0; i < 4; i++) {
            var pad = GungnirDeck.pad(i);
            assertTrue(deck.fits(pad), "D" + (i + 1));
            assertEquals(i, GungnirDeck.lift(pad));
            assertEquals(-1, GungnirDeck.lift(new Point(pad.x() - .78, pad.y(), pad.z())));
            assertEquals(-1, GungnirDeck.lift(new Point(pad.x(), pad.y() + .1, pad.z())));
        }
        for (double x = -4; x <= 22; x += .05) assertTrue(deck.fits(new Point(x, 7, -.5)));
        for (var chair : GungnirDeck.Chair.values()) {
            assertTrue(deck.fits(chair.aisle()), "exit " + chair);
            for (double z = -.5; Math.abs(z + .5) <= 2.43; z += Math.copySign(.1, chair.feet().z() + .5))
                assertTrue(deck.fits(new Point(10.18, 19, z)));
        }
        var exits = new java.util.HashSet<Point>();
        var preferred = GungnirDeck.Chair.PORT.aisle();
        for (int occupant = 0; occupant < 9; occupant++) {
            var at = GungnirDeck.bridgeExit(preferred, p -> deck.fits(p) && !exits.contains(p));
            assertTrue(exits.add(at), "crowded exit " + at);
        }
        for (double x = 10.18; x < 13.53; x += .05) assertTrue(deck.fits(new Point(x, 19, -.5)));
        for (double x = 13.8; x <= 19.5; x += .05) assertTrue(deck.fits(new Point(x, 0, -.5)));
    }

    @Test void chairRaysRespectModelOcclusionReachAndConsoleSeparation() {
        var eye = new Point(11.8, 20.62, -.5);
        for (var chair : GungnirDeck.Chair.values()) {
            var seat = chair.feet();
            var yaw = Math.toDegrees(Math.atan2(eye.x() - seat.x(), seat.z() - eye.z()));
            var hit = deck.ray(eye, yaw, 10, 4.5);
            assertEquals(chair, GungnirDeck.chair(hit), "hit " + hit);
            assertNull(GungnirDeck.chair(deck.ray(eye, yaw, 10, 2)));
            var wall = new Cell(11, 20, seat.z() < -.5 ? -2 : 0);
            assertTrue(plan.editable(wall.x(), wall.y(), wall.z()));
            deck.set(wall, 1);
            assertNull(GungnirDeck.chair(deck.ray(eye, yaw, 10, 4.5)));
            deck.set(wall, 0);
        }
        assertNull(GungnirDeck.chair(deck.ray(eye, 90, 8, 5)));
        assertNull(GungnirDeck.chair(deck.ray(new Point(0, 8.62, -.5), 0, 0, 5)));
    }

    @Test void unmodifiedFixturesMatchWalkways() {
        assertFalse(deck.fits(new Point(2, 7, -4.86)));
        assertFalse(GungnirDeck.inside(new Point(0, 5, -.5)));
        assertFalse(deck.fits(GungnirDeck.local(new Point(0, -3.5, 6))));
        for (int side : new int[]{-1, 1}) {
            for (double z = -.15; z <= 12.69; z += .05)
                assertTrue(deck.fits(GungnirDeck.local(new Point(side * 3.61, -3.5, z))));
            assertFalse(deck.fits(GungnirDeck.local(new Point(side * 3.075, -3.5, 6))));
        }
    }

    @Test void fractionalCeilingsAndWallsBackPlacementsWithoutConsumingBuildSpace() {
        var anchors = new java.util.HashSet<Cell>();
        GungnirDeck.forEachBarrier(anchors::add);
        for (var c : anchors) assertFalse(plan.editable(c.x(), c.y(), c.z()));
        for (var eye : java.util.List.of(new Point(12, 20.62, 1.5), new Point(20, 13.62, .5),
                new Point(19, 8.62, .5), new Point(23, 1.62, .5))) {
            var hit = deck.ray(eye, 0, -90, 4.5);
            assertNotNull(hit);
            var c = hit.adjacent();
            assertTrue(plan.editable(c.x(), c.y(), c.z()), "ceiling slot " + c);
            assertTrue(anchors.contains(hit.block()), "thin ceiling " + hit.block());
        }
        var wall = deck.ray(new Point(20, 13.62, .5), 0, 0, 4.5);
        assertNotNull(wall);
        assertTrue(anchors.contains(wall.block()), "thin wall " + wall.block());
        assertTrue(plan.editable(wall.adjacent().x(), wall.adjacent().y(), wall.adjacent().z()));
    }

    @Test void wellHasGlassUnderfootAndAnUnobstructedApproachSeparateFromTheLift() {
        var well = GungnirDeck.WELL;
        assertEquals(new Point(19.5, 0, -.5), well);
        assertTrue(GungnirDeck.exit(well));
        assertFalse(GungnirDeck.exit(GungnirDeck.pad(3)));
        assertEquals(-1, GungnirDeck.lift(well));
        assertEquals(5.7, well.x() - GungnirDeck.pad(3).x(), 1e-7);
        var boxes = new ArrayList<Box>();
        GungnirSkin.query(new Box(18.6, -3.9, -1.4, 20.4, 1.8, .4), boxes::add);
        assertFalse(boxes.isEmpty());
        assertTrue(boxes.stream().allMatch(b -> b.minY() >= -.25 && b.maxY() <= 0));
        for (double x = GungnirDeck.pad(3).x(); x <= well.x(); x += .02)
            assertTrue(deck.fits(new Point(x, well.y(), well.z())));
    }

    @Test void smallFloorErrorsDoNotCapturePlayersInTheArmourOrBetweenDecks() {
        for (int i = 0; i < 4; i++) {
            var pad = GungnirDeck.pad(i);
            assertEquals(pad, GungnirDeck.contact(new Point(pad.x(), pad.y() - .1, pad.z())));
            assertNull(GungnirDeck.contact(new Point(pad.x(), pad.y() - .6, pad.z())));
            assertNull(GungnirDeck.contact(new Point(pad.x(), pad.y(), pad.z() + 5)));
        }
        assertNull(GungnirDeck.contact(new Point(0, 5, 0)));
        assertNull(GungnirDeck.contact(new Point(0, 23, 0)));
    }

    private boolean supported(Point feet) {
        return deck.fits(feet) && new Walker(feet).onSupport(deck);
    }

    private static Point bay(double station, double beam) {
        return GungnirDeck.local(new Point(-beam, -3.5, 60 - station));
    }

    @Test void bayACatwalksConnectAroundTheParkedTender() {
        // The G1 player uses clipped cell shapes in deck space. Walk both cross aisles
        // and both side passages at floor level with the actual player bounds.
        for (int i = -72; i <= 72; i++) {
            assertTrue(supported(bay(60.15, i * .05)));
            assertTrue(supported(bay(47.23, i * .05)));
        }
        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i <= 258; i++) {
                double station = 47.23 + i * .05;
                assertTrue(supported(bay(station, 3.60 * side)));
                if (station >= 48.5 && station < 59)
                    assertFalse(deck.fits(bay(station, 3.075 * side)), "platform rail");
            }
            assertFalse(deck.fits(bay(55.5, 2.41 * side)), "engine pod");
        }
        assertFalse(deck.fits(bay(53.75, 0)), "tender fuselage");
        assertTrue(supported(bay(58.44, 0)), "platform entrance");
    }

    @Test void liftPreservesOffsetAcrossAllSixEdgesAndRoundTrips() {
        var base = GungnirDeck.pad(3);
        var start = new Point(base.x() - .314159, base.y(), base.z() + .247);
        var at = start;
        int current = 3;
        for (int run = 0; run < 20; run++) {
            for (int next : new int[]{2, 1, 0, 1, 2, 3}) {
                var source = at;
                at = GungnirDeck.landing(source, current, next, this::supported);
                assertNotNull(at);
                assertEquals(next, GungnirDeck.lift(at));
                assertEquals(at.y(), GungnirDeck.pad(next).y());
                assertEquals(-.314159, at.x() - GungnirDeck.pad(next).x(), 1e-12);
                assertEquals(start.z(), at.z());
                if (current == 1 && next == 0) assertEquals(-.27, at.x() - source.x(), 1e-12);
                current = next;
            }
        }
        assertEquals(start, at);
    }

    @Test void bridgeClampsOnlyTheWallAxisAndOccupiedPadNeverLeaksToAisle() {
        var pad = GungnirDeck.pad(1);
        var edge = new Point(pad.x() + .7, pad.y(), pad.z() - .18);
        var safe = GungnirDeck.landing(edge, 1, 0, this::supported);
        assertNotNull(safe);
        assertEquals(0, GungnirDeck.lift(safe));
        assertEquals(edge.z(), safe.z());
        assertTrue(safe.x() > GungnirDeck.pad(0).x());
        assertFalse(deck.fits(new Point(safe.x() + .001, safe.y(), safe.z())));
        var reserved = new Walker(GungnirDeck.pad(2)).bounds();
        var other = GungnirDeck.landing(pad, 1, 2,
                p -> supported(p) && !new Walker(p).bounds().intersects(reserved));
        assertNotNull(other);
        assertEquals(2, GungnirDeck.lift(other));
        assertFalse(new Walker(other).bounds().intersects(reserved));
        assertNull(GungnirDeck.landing(pad, 1, 2, p -> {
            assertEquals(2, GungnirDeck.lift(p));
            return false;
        }));
    }

    @Test void padKeysReachTheServerWithoutBobbingButNormalMovementStillWorks() {
        var inputs = new MotionInbox();
        var pad = GungnirDeck.pad(2);
        var body = new Walker(pad);
        int seq = 0;
        for (int key : new int[]{Walker.JUMP, Walker.SNEAK, Walker.JUMP | Walker.SNEAK}) {
            assertTrue(inputs.offer(++seq, key, -179));
            assertTrue(inputs.advance(body, deck));
            assertEquals(key, inputs.appliedKeys());
            assertEquals(pad, body.feet());
            assertFalse(body.crouching());
            assertTrue(body.supported());
        }
        var outside = new Walker(new Point(pad.x() + .736, pad.y(), pad.z()));
        outside.step(deck, Walker.SNEAK, 0);
        assertTrue(outside.crouching());
        outside.step(deck, Walker.JUMP, 0);
        assertTrue(outside.feet().y() > pad.y());
    }

    @Test void wellBrakesWithoutOvershootAndRetainsSmallOffsets() {
        assertEquals(0, GungnirDeck.wellPull(0));
        assertEquals(0, GungnirDeck.wellPull(.44));
        for (double height : new double[]{2, 4, 7.9321, 8, 12.08}) {
            double gap = height, radius = GungnirDeck.CAPTURE_RADIUS, vy = 0, last = .18;
            int ticks = 0;
            while (gap > 0) {
                double rise = GungnirDeck.wellRise(gap, vy);
                assertTrue(rise > 0 && rise <= Math.min(gap, .18));
                if (gap < .94) assertTrue(rise <= last + 1e-10);
                gap -= rise;
                radius *= 1 - GungnirDeck.wellPull(radius);
                vy = (rise + (.2 - rise) * .2) * .98;
                last = rise;
                assertTrue(++ticks < 95);
            }
            assertTrue(last <= .018);
            assertTrue(radius >= .45 && radius < .5, "offset " + radius);
        }
    }

    @Test void hullAndFloorUseTheSamePose() {
        for (double yaw : new double[]{0, 45, 90, 179.8, -179.8}) {
            var start = new Pose(-45, 82, 138, yaw);
            var hull = new Point(0, -3.5, -16.3);
            for (int tick = 0; tick <= 600; tick++) {
                var pose = Route.TURN.at(start, tick);
                var origin = pose.world(GungnirDeck.ORIGIN);
                var expected = new Pose(origin.x(), origin.y(), origin.z(), pose.yaw() + 90).world(hull);
                var actual = pose.world(GungnirDeck.local(hull));
                assertEquals(expected.x(), actual.x(), 1e-8);
                assertEquals(expected.y(), actual.y(), 1e-8);
                assertEquals(expected.z(), actual.z(), 1e-8);
            }
        }
    }
}
