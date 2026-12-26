package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovementCourseTest {
    private static final CellShape HOLLOW = new CellShape(List.of(
            new Box(.25, 0, .25, .75, .625, .75),
            new Box(0, .625, 0, 1, .75, 1),
            new Box(0, .75, 0, 1, 1, .125),
            new Box(0, .75, .875, 1, 1, 1),
            new Box(0, .75, .125, .125, 1, .875),
            new Box(.875, .75, .125, 1, 1, .875)), CellShape.FULL.outline());
    private static final CellShape STRIP = new CellShape(List.of(new Box(0, 0, .49, 1, 1, .51)),
            CellShape.FULL.outline());

    @Test void reboardAfterFlooringTheWholeRoomAndAvoidOccupiedSquares() {
        for (double height : new double[] {.5, 1}) {
            var deck = new Deck();
            for (int z = -4; z < 4; z++) for (int x = -3; x <= 3; x++) deck.set(new Cell(x, 0, z), height);
            var captain = Boarding.find(deck, new Point(0, 0, -1.5), box -> false);
            assertEquals(new Point(0, height, -1.5), captain.feet());
            var guest = Boarding.find(deck, captain.feet(), captain.bounds()::intersects);
            assertTrue(guest.supported() && guest.fits(deck));
            assertFalse(guest.bounds().intersects(captain.bounds()));
            assertNull(Boarding.find(deck, null, box -> true));
        }
    }

    @Test void lowCeilingAndLastRowAreEligibleAndAnObstructedSavedSpotIsReplaced() {
        var deck = new Deck();
        for (int z = -4; z < 4; z++) for (int x = -3; x <= 3; x++) deck.set(new Cell(x, 1, z), 1);
        assertNull(Boarding.find(deck, null, box -> false));
        deck.set(new Cell(-3, 1, -4), CellShape.prism(.5, 1));
        var guest = Boarding.find(deck, new Point(0, 0, -1.5), box -> false);
        assertEquals(new Point(-3, 0, -3.5), guest.feet());
        assertTrue(guest.crouching() && guest.supported());
        deck.set(new Cell(0, 1, -2), 0);
        assertTrue(Boarding.find(deck, guest.feet(), box -> false).crouching());
        assertFalse(Boarding.find(deck, null, box -> false).crouching());
    }

    @Test void mixedCoursesNeverPenetrateThinPartsCeilingsOrTheHull() {
        // Independent full-box overlap oracle. The production sweep only examines nearby cells.
        var random = new Random(20261220);
        for (int run = 0; run < 25; run++) {
            var deck = new Deck();
            var obstacles = new java.util.ArrayList<Box>();
            for (int z = -4; z < 4; z++) for (int x = -3; x <= 3; x++) {
                if (x == 0 && z == -2) continue;
                var cell = new Cell(x, random.nextInt(3), z);
                var shape = switch (random.nextInt(9)) {
                    case 0 -> CellShape.FULL;
                    case 1 -> CellShape.prism(0, .5);
                    case 2 -> CellShape.prism(.5, 1);
                    case 3 -> STRIP;
                    case 4 -> HOLLOW;
                    case 5 -> CellShape.prism(0, .0625);
                    default -> CellShape.EMPTY;
                };
                deck.set(cell, shape);
                for (var part : shape.solid()) obstacles.add(CellShape.translate(cell, part));
            }
            var body = Boarding.find(deck, null, box -> false);
            float yaw = 0;
            int keys = 0;
            for (int t = 0; t < 4000; t++) {
                if (t % 9 == 0) {
                    keys = random.nextInt(Walker.KEYS + 1);
                    yaw = random.nextFloat() * 720 - 360;
                }
                var before = body.state();
                var last = before.feet();
                body.step(deck, keys, yaw);
                var now = body.feet();
                double input = before.supported() ? .13 : .026;
                // The final sprint flag can be cleared by impact, so bound the impulse from input.
                int launch = Walker.FORWARD | Walker.SPRINT | Walker.JUMP;
                double boost = before.supported() && (keys & (launch | Walker.BACK | Walker.SNEAK)) == launch
                        && body.state().jumpDelay() == 10 ? .2 : 0;
                double speed = Math.hypot(now.x() - last.x(), now.z() - last.z());
                assertTrue(speed <= Math.hypot(before.vx(), before.vz()) + input + boost + 1e-7);
                assertTrue(speed < .62);
                var b = body.bounds();
                assertTrue(b.minY() >= -1e-7 && b.maxY() <= 3.0000001);
                assertTrue(b.minX() >= -3.5000001 && b.maxX() <= 3.5000001);
                assertTrue(b.minZ() >= -4.0000001 && b.maxZ() <= 4.0000001);
                var inset = new Box(b.minX() + 1e-7, b.minY() + 1e-7, b.minZ() + 1e-7,
                        b.maxX() - 1e-7, b.maxY() - 1e-7, b.maxZ() - 1e-7);
                for (Box obstacle : obstacles) {
                    if (obstacle.intersects(inset))
                        fail("course " + run + " tick " + t + " from " + last + " to " + b + " in " + obstacle);
                }
            }
        }
    }
}
