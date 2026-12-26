package dev.starship.cabin;

import dev.starship.core.design.GungnirSpec;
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
import java.util.function.Predicate;

/** The D4 floor is the grid origin. X increases toward the stern. Z is the hull's transverse axis. */
public final class GungnirDeck {
    public static final SpaceSize SIZE = new SpaceSize(69, 10, 22);
    public static final Point ORIGIN = new Point(-2.5, 10.5, -.5);
    public static final int D3 = 7;
    public static final int BRIDGE = 19;
    public static final double RISE = 8;
    static final Box ENVELOPE = new Box(-63, -4, -16, 58, 27, 15);
    private static final List<Box> ROOMS = GungnirSpec.INSTANCE.decks().stream()
            .map(d -> local(d.walkingArea())).toList();
    // interiors.py / lookout(): centre of the 16-sided glass well at station 82.
    // It is 5.7 m aft of the lift pads in deckhouse.py.
    public static final Point WELL = local(new Point(0, -10.5, -22));
    public static final double CAPTURE_RADIUS = 1.65;
    static final double WELL_OFFSET = .45;
    private static final double LIFT_RADIUS = .735;
    private static final Map<Cell, CellShape> STRUCTURE = structure();
    private static final boolean[] EDITABLE = buildMask();

    /** The two command() stations share a console with the model, but only the chairs take control.
     * Keep the collision, client highlight and server hit test on the same pieces. */
    public enum Chair implements BridgeChair {
        PORT(1), STARBOARD(-1);
        private final double z;
        private final List<Box> parts;

        Chair(int side) {
            z = -.5 + side * 2.43;
            parts = List.of(
                    part(8.75, 0, -.44, 9.62, .43, .44),       // pivot
                    part(8.75, .36, -.57, 9.61, .665, .57),   // cushion
                    part(9.30, .60, -.515, 9.68, 1.06, .515),
                    part(9.39, 1.06, -.515, 9.80, 1.50, .515),
                    part(9.42, 1.38, -.35, 9.855, 1.664, .35),
                    part(8.88, .60, -.615, 9.50, .985, -.45),
                    part(8.88, .60, .45, 9.50, .985, .615));
        }

        private Box part(double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(x0, BRIDGE + y0, z + z0, x1, BRIDGE + y1, z + z1);
        }

        public Point feet() { return new Point(9.10, BRIDGE, z); }
        public Point aisle() { return new Point(10.18, BRIDGE, z); }
        public List<Box> parts() { return parts; }
    }

    /** Candidate spacing exceeds two player diameters. Even a crew gathered at
     * the console cannot occupy all of the protected aisle at the same time. */
    static Point bridgeExit(Point preferred, java.util.function.Predicate<Point> free) {
        if (free.test(preferred)) return preferred;
        for (double offset : new double[]{0, -1.215, 1.215, -2.43, 2.43}) {
            var at = new Point(10.18, BRIDGE, -.5 + offset);
            if (free.test(at)) return at;
        }
        for (double x : new double[]{8.85, 11.41, 12.64, 13.87}) {
            var at = new Point(x, BRIDGE, -.5);
            if (free.test(at)) return at;
        }
        return preferred;
    }

    public static Chair chair(Deck.Hit hit) {
        if (hit == null || hit.block().y() < BRIDGE || !STRUCTURE.containsKey(hit.block())) return null;
        var p = hit.contact();
        if (p.x() < 8.74999 || p.x() > 9.85501) return null;
        for (var chair : Chair.values()) if (chair.touches(p)) return chair;
        return null;
    }

    static double radius(Point at) {
        return Math.hypot(at.x() - WELL.x(), at.z() - WELL.z());
    }

    /** Offset from the centre in either horizontal frame. Preserve a safe off-axis approach. */
    static double wellPull(double radius) {
        if (radius <= WELL_OFFSET) return 0;
        return Math.min(.15, (radius - WELL_OFFSET) * .2) / radius;
    }

    /** Discrete braking distance at 0.018 blocks/tick². Cap a vanilla levitation step,
     * never add a second vertical velocity or step beyond the glass. */
    static double wellRise(double gap, double velocity) {
        if (gap <= .018) return Math.max(0, gap);
        double limit = Math.sqrt(2 * .018 * gap) - .009;
        return Math.min(limit, Math.clamp(velocity, .04, .18));
    }

    public static boolean exit(Point at) {
        return Math.abs(at.y() - WELL.y()) <= .01 && radius(at) <= CAPTURE_RADIUS;
    }

    public static Point local(Point hull) {
        return new Point(ORIGIN.x() - hull.z(), ORIGIN.y() + hull.y(), ORIGIN.z() + hull.x());
    }

    private static Box local(Box f) {
        return new Box(ORIGIN.x() - f.maxZ(), ORIGIN.y() + f.minY(), ORIGIN.z() + f.minX(),
                ORIGIN.x() - f.minZ(), ORIGIN.y() + f.maxY(), ORIGIN.z() + f.maxX());
    }

    /** Zero-based deck. The bridge halo is offset in the Blender lift drawing. */
    public static Point pad(int deck) {
        var center = local(GungnirSpec.INSTANCE.decks().get(deck).entry());
        return deck == 0 ? new Point(76.03 - 62.5, center.y(), center.z()) : center;
    }

    public static int lift(Point at) {
        for (int i = 0; i < ROOMS.size(); i++) {
            if (Math.abs(at.y() - ROOMS.get(i).minY()) > .01) continue;
            var p = pad(i);
            if (Math.hypot(at.x() - p.x(), at.z() - p.z()) <= LIFT_RADIUS + 1e-9) return i;
        }
        return -1;
    }

    /** Follow the mark on the floor, including the bridge's 0.27-block offset.
     * All checks run synchronously on the server, before moving the walker. */
    static Point landing(Point feet, int source, int target, Predicate<Point> free) {
        var from = pad(source);
        var to = pad(target);
        var room = ROOMS.get(target);
        double x = feet.x() + (to.x() - from.x());
        double z = feet.z() + (to.z() - from.z());
        var desired = new Point(Math.clamp(x, room.minX() + Walker.RADIUS, room.maxX() - Walker.RADIUS),
                to.y(), Math.clamp(z, room.minZ() + Walker.RADIUS, room.maxZ() - Walker.RADIUS));
        if (lift(desired) == target && free.test(desired)) return desired;

        // An occupied spot is unusual. Search only this pad, never the aisle or a different deck.
        Point best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (int ring = 0; ring <= 3; ring++) {
            double radius = LIFT_RADIUS * ring / 3;
            int count = Math.max(1, ring * 8);
            for (int i = 0; i < count; i++) {
                double angle = 2 * Math.PI * i / count;
                double px = to.x() + radius * Math.cos(angle), pz = to.z() + radius * Math.sin(angle);
                double d = (px - x) * (px - x) + (pz - z) * (pz - z);
                if (d >= distance) continue;
                var candidate = new Point(px, to.y(), pz);
                if (free.test(candidate)) {
                    best = candidate;
                    distance = d;
                }
            }
        }
        return best;
    }

    public static int room(Point at) {
        for (int i = 0; i < ROOMS.size(); i++) {
            var b = ROOMS.get(i);
            if (at.x() >= b.minX() && at.x() <= b.maxX() && at.z() >= b.minZ() && at.z() <= b.maxZ()
                    && at.y() >= b.minY() - .001 && at.y() < b.maxY()) return i;
        }
        return -1;
    }

    static boolean inside(Point at) { return room(at) >= 0; }

    /** Absorb a small floor mismatch and keep the player's shoulders clear of fractional walls.
     * Never reach through a wall, across decks, or into the outer armour envelope. */
    static Point contact(Point at) {
        for (var b : ROOMS) {
            if (at.y() < b.minY() - .16 || at.y() >= b.maxY() || at.x() < b.minX()
                    || at.x() > b.maxX() || at.z() < b.minZ() || at.z() > b.maxZ()) continue;
            return new Point(Math.clamp(at.x(), b.minX() + Walker.RADIUS, b.maxX() - Walker.RADIUS),
                    Math.max(b.minY(), at.y()),
                    Math.clamp(at.z(), b.minZ() + Walker.RADIUS, b.maxZ() - Walker.RADIUS));
        }
        return null;
    }

    public static boolean buildable(int x, int y, int z) {
        return SIZE.contains(x, y, z) && EDITABLE[(y * SIZE.length() + z - SIZE.minZ()) * SIZE.width() + x - SIZE.minX()];
    }

    /** Resolve once from the actual clipped walls, ceilings and furniture. Leave two blocks
     * of headroom on the through aisle and keep the glass, lift rings and seat exits clear. */
    private static boolean[] buildMask() {
        var mask = new boolean[SIZE.volume()];
        for (int i = 0; i < mask.length; i++) {
            var c = SIZE.cell(i);
            if (STRUCTURE.containsKey(c)) continue;
            var b = c.bounds(0);
            for (int d = 0; d < ROOMS.size(); d++) {
                var room = ROOMS.get(d);
                if (!room.contains(b)) continue;
                if (intersectsPad(b, pad(d), LIFT_RADIUS) || d == 3 && intersectsPad(b, WELL, 2.36)) break;
                if (c.y() < room.minY() + 2 && (c.z() == -1 && (d != 3 || c.x() <= WELL.x())
                        || d == 0 && c.x() <= 10)) break;
                mask[i] = true;
                break;
            }
        }
        return mask;
    }

    private static boolean intersectsPad(Box b, Point center, double radius) {
        double dx = center.x() - Math.clamp(center.x(), b.minX(), b.maxX());
        double dz = center.z() - Math.clamp(center.z(), b.minZ(), b.maxZ());
        return dx * dx + dz * dz <= radius * radius;
    }

    static void ceilingLights(java.util.function.Consumer<Cell> place) {
        for (var room : ROOMS) {
            int y = (int) room.maxY();
            for (int x = (int) Math.ceil(room.minX()); x < room.maxX(); x += 2)
                for (int z : new int[]{-3, 1}) place.accept(new Cell(x, y, z));
        }
    }

    private static boolean fitsRoom(Cell c) {
        var bounds = c.bounds(0);
        for (var room : ROOMS) if (room.contains(bounds)) return true;
        return false;
    }

    static void forEachBarrier(java.util.function.Consumer<Cell> place) {
        STRUCTURE.forEach((cell, shape) -> {
            // A fractional wall or ceiling may be thinner than half a cell. The native
            // block-item query still needs an immutable backing state to anchor against.
            if (shape == CellShape.FULL || !fitsRoom(cell)) {
                place.accept(cell);
                return;
            }
            for (var b : shape.solid()) {
                if (b.minX() <= .5 && b.maxX() >= .5 && b.minY() <= .5 && b.maxY() >= .5
                        && b.minZ() <= .5 && b.maxZ() >= .5) {
                    place.accept(cell);
                    break;
                }
            }
        });
    }

    static void install(Deck deck) {
        STRUCTURE.forEach(deck::set);
        deck.lift(at -> lift(at) >= 0);
    }

    private static void add(List<Box> solids, double x0, double y0, double z0, double x1, double y1, double z1) {
        if (x0 < x1 && y0 < y1 && z0 < z1) solids.add(new Box(x0, y0, z0, x1, y1, z1));
    }

    private static Map<Cell, CellShape> structure() {
        var fixtures = new ArrayList<Box>();
        for (var d : GungnirSpec.INSTANCE.decks()) for (var f : d.furniture()) {
            var box = local(f);
            // Split the drawing's combined console + chair envelope at the keyboard.
            if (box.minY() == BRIDGE && box.maxX() > 9.8)
                box = new Box(box.minX(), box.minY(), box.minZ(), 8.62, box.maxY(), box.maxZ());
            fixtures.add(box);
        }
        for (var chair : Chair.values()) fixtures.addAll(chair.parts);
        var map = new HashMap<Cell, CellShape>();
        for (int i = 0; i < SIZE.volume(); i++) {
            var c = SIZE.cell(i);
            var cell = c.bounds(0);
            Box room = null;
            for (var b : ROOMS) if (b.intersects(cell)) { room = b; break; }
            if (room == null) {
                map.put(c, CellShape.FULL);
                continue;
            }
            var solids = new ArrayList<Box>();
            // Each floor is integral. Clip the walls and ceiling at the drawing's fractional edges.
            add(solids, 0, 0, 0, room.minX() - cell.minX(), 1, 1);
            add(solids, room.maxX() - cell.minX(), 0, 0, 1, 1, 1);
            add(solids, 0, 0, 0, 1, 1, room.minZ() - c.z());
            add(solids, 0, 0, room.maxZ() - c.z(), 1, 1, 1);
            add(solids, 0, room.maxY() - c.y(), 0, 1, 1, 1);
            for (var f : fixtures) {
                if (!cell.intersects(f)) continue;
                add(solids, Math.max(0, f.minX() - cell.minX()), Math.max(0, f.minY() - c.y()),
                        Math.max(0, f.minZ() - c.z()), Math.min(1, f.maxX() - cell.minX()),
                        Math.min(1, f.maxY() - c.y()), Math.min(1, f.maxZ() - c.z()));
            }
            if (solids.isEmpty()) continue;
            map.put(c, new CellShape(solids, solids));
        }
        return Map.copyOf(map);
    }

    private GungnirDeck() {}
}
