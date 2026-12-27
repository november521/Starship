package dev.starship.cabin;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.SpaceSize;
import dev.starship.space.cabin.Walker;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** DLT1 already uses the deck frame (+Z bow). The two extra columns hold the walls
 * and the hatch threshold. The forward two rows extend the 7 x 24 saloon to the helm. */
public final class DaylightDeck {
    public static final SpaceSize SIZE = new SpaceSize(9, 26, 3);
    static final Box ENVELOPE = new Box(-4.5, -1.25, -19, 5.25, 4.25, 19);
    private static final dev.starship.core.design.DeckPlan PLAN = DaylightSpec.INSTANCE.deck();
    public static final double HATCH_Z = PLAN.entry().z();
    public static final double RISE = -ENVELOPE.minY();
    static final double SILL = 4;
    private static final Map<Cell, CellShape> STRUCTURE = structure();
    private static final List<Cell> DOOR = door();
    private static final CellShape CLOSED = new CellShape(
            List.of(new Box(.375, 0, 0, .70, 1, 1)), List.of(new Box(.375, 0, 0, .70, 1, 1)));

    private enum Chair implements BridgeChair {
        PORT(1), STARBOARD(-1);
        final Point seat;
        final List<Box> parts;

        Chair(int side) {
            var p = DaylightSpec.INSTANCE.deck().helm();
            seat = new Point(p.x() * side, p.y(), p.z());
            // Dimensions from chair() in Daylight/build.py. The pilot faces +Z.
            parts = List.of(part(-.313, 0, -.313, .313, .35, .313),
                    part(-.4375, .28, -.40625, .4375, .50, .40625),
                    part(-.4375, .28, -.484375, .4375, 1.53125, -.296875),
                    part(-.375, .515625, -.33, .375, 1.297, -.171875),
                    part(-.484375, .36, -.40625, -.390625, .75, .28125),
                    part(.390625, .36, -.40625, .484375, .75, .28125));
        }

        private Box part(double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(seat.x() + x0, y0, seat.z() + z0, seat.x() + x1, y1, seat.z() + z1);
        }

        public Point feet() { return seat; }
        public Point aisle() { return new Point(seat.x(), 0, seat.z() - 1.05); }
        public List<Box> parts() { return parts; }
    }

    static BridgeChair chair(Deck.Hit hit) {
        if (hit == null || hit.block().z() != 11 || hit.block().y() > 1) return null;
        Chair chair = hit.contact().x() > 0 ? Chair.PORT : Chair.STARBOARD;
        return chair.touches(hit.contact()) ? chair : null;
    }

    static Point bridgeExit(Point preferred, Predicate<Point> free) {
        if (free.test(preferred)) return preferred;
        for (double x : new double[]{0, 1, -1, 2, -2, 3, -3}) {
            var at = new Point(x, 0, 10.45);
            if (free.test(at)) return at;
        }
        for (int i = 0; i < CrewRules.MAX_MEMBERS; i++) {
            var at = new Point(0, 0, 9.5 - i * .75);
            if (free.test(at)) return at;
        }
        return preferred;
    }

    private static Map<Cell, CellShape> structure() {
        var fixtures = new ArrayList<>(PLAN.furniture());
        for (var chair : Chair.values()) {
            fixtures.addAll(chair.parts());
            double x = chair.feet().x();
            fixtures.add(new Box(x - .875, .875, 12.12, x + .875, 1.43, 13));
            fixtures.add(new Box(x - .4375, 0, 12.375, x + .4375, .89, 13));
        }
        var map = new HashMap<Cell, CellShape>();
        for (int i = 0; i < SIZE.volume(); i++) {
            var c = SIZE.cell(i);
            if (Math.abs(c.x()) == 4) {
                if (c.x() < 0 || Math.abs(c.z() + .5 - HATCH_Z) >= 1) map.put(c, CellShape.FULL);
                continue;
            }
            var cell = c.bounds(0);
            var parts = new ArrayList<Box>();
            for (var f : fixtures) {
                if (!cell.intersects(f)) continue;
                parts.add(new Box(Math.max(0, f.minX() - cell.minX()), Math.max(0, f.minY() - c.y()),
                        Math.max(0, f.minZ() - c.z()), Math.min(1, f.maxX() - cell.minX()),
                        Math.min(1, f.maxY() - c.y()), Math.min(1, f.maxZ() - c.z())));
            }
            if (!parts.isEmpty()) map.put(c, new CellShape(parts, parts));
        }
        return Map.copyOf(map);
    }

    private static List<Cell> door() {
        var cells = new ArrayList<Cell>();
        for (int y = 0; y < SIZE.height(); y++) for (int z = (int) HATCH_Z - 1; z < HATCH_Z + 1; z++)
            cells.add(new Cell(4, y, z));
        return List.copyOf(cells);
    }

    static void install(Deck deck) { STRUCTURE.forEach(deck::set); }

    static void hatch(Deck deck, boolean open) {
        for (var cell : DOOR) deck.set(cell, open ? CellShape.EMPTY : CLOSED);
    }

    static void ceilingLights(Consumer<Cell> place) {
        for (int z = -12; z < 11; z += 2) {
            place.accept(new Cell(-2, 2, z));
            place.accept(new Cell(2, 2, z));
        }
    }

    static void barriers(Consumer<Cell> place) { STRUCTURE.keySet().forEach(place); }

    static boolean buildable(int x, int y, int z) {
        if (y < 0 || y >= SIZE.height() || x == 0 && y < 2) return false;
        var c = new Cell(x, y, z);
        return PLAN.buildArea().contains(c.bounds(0)) && !STRUCTURE.containsKey(c);
    }

    static boolean inDoor(Point at) {
        return Math.abs(at.z() - HATCH_Z) <= 1 - Walker.RADIUS + 1e-6;
    }

    static boolean approaching(Point at) {
        return at.x() > 2.55 && Math.abs(at.z() - HATCH_Z) < 1.25;
    }

    // Start inside the footprint already swept by flight. The outer tread
    // yields to the departing player only, so nearby walls are not a spawn site.
    static Point dropPoint() { return new Point(ENVELOPE.maxX() - Walker.RADIUS - .06, 0, HATCH_Z); }

    static boolean outside(Point at) { return at.x() >= SILL + .06 && inDoor(at); }

    /** Two distinct thresholds prevent immediate recapture while stepping down. */
    static Point contact(Point at, boolean open) {
        if (at.y() < -.12 || at.y() > SIZE.height() - Walker.CROUCH_HEIGHT || at.z() < -13 || at.z() >= 13
                || at.x() < -3.5 || at.x() > (open && inDoor(at) ? SILL - .06 : 3.5)) return null;
        return new Point(at.x(), Math.max(0, at.y()), at.z());
    }

    static boolean atThreshold(Point at) { return at.x() > 3.5 && inDoor(at); }

    private DaylightDeck() {}
}
