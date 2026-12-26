package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;

/** Local occupancy only. No block ids, inventories, player data or world coordinates. */
public final class Deck {
    public static final int WIDTH = 7, HEIGHT = 3, LENGTH = 8;
    private static final double EPS = 1e-8;
    enum Axis { X, Y, Z, OVERLAP }
    private final SpaceSize space;
    private final ShapePages shapes;
    private final Gangway opening;
    private FluidContact.Sampler fluids;
    private java.util.function.Predicate<Point> lift;

    public void lift(java.util.function.Predicate<Point> test) { lift = test; }
    boolean onLift(Point feet) { return lift != null && lift.test(feet); }

    public Deck() { this(SpaceSize.CABIN); }

    public Deck(SpaceSize size) { this(size, null); }

    public Deck(SpaceSize size, Gangway opening) {
        this.opening = opening;
        space = size;
        shapes = new ShapePages(size);
    }

    public Gangway opening() { return opening; }

    public void fluids(FluidContact.Sampler sampler) { fluids = sampler; }
    FluidContact fluid(double x, double y, double z, double radius, double height) {
        return fluids == null ? null : fluids.sample(x, y, z, radius, height);
    }

    public SpaceSize size() { return space; }
    public int activePages() { return shapes.active(); }
    public int allocatedPages() { return shapes.allocated(); }
    public int pageSlots() { return shapes.slots(); }

    /** The original save format and fixtures always use the small cabin. */
    public static boolean inside(Cell c) { return SpaceSize.CABIN.contains(c); }
    public static int index(Cell c) { return SpaceSize.CABIN.index(c); }
    public static Cell cell(int i) { return SpaceSize.CABIN.cell(i); }

    public void set(Cell c, double height) {
        if (!(height >= 0 && height <= 1)) throw new IllegalArgumentException("Bad height");
        set(c, height == 0 ? CellShape.EMPTY : height == 1 ? CellShape.FULL : CellShape.prism(0, height));
    }

    public void set(Cell c, CellShape shape) { shapes.set(c, shape); }

    public CellShape shape(Cell c) {
        if (!space.contains(c)) throw new IllegalArgumentException("Outside the space " + c);
        return shapes.get(c.x(), c.y(), c.z());
    }

    @FunctionalInterface
    public interface ContactShape {
        CellShape at(int x, int y, int z, CellShape cached);
    }

    public boolean fits(Point feet) {
        return fits(feet.x(), feet.y(), feet.z(), Walker.RADIUS, Walker.HEIGHT);
    }

    boolean fits(double x, double y, double z, double radius, double size) {
        boolean passage = opening != null && opening.inside(x, y + size, radius);
        return Math.abs(x) <= space.halfWidth() - radius + EPS && z <= space.halfLength() - radius + EPS
                && z >= space.minZ() + (passage ? -Gangway.EXTRA : radius) - EPS
                && y >= -EPS && y <= space.height() - size + EPS
                && clip(Axis.OVERLAP, x, y, z, radius, size, 0) == 0;
    }

    /**
     * Identify the supporting face under the foot print, even at the edge of a block.
     * The closest block centre wins. On an exact tie prefer greater Y, then Z, then X.
     * The cabin floor has no editable cell. Shapes may extend into an adjacent voxel.
     */
    public Cell support(double x, double y, double z, double radius) {
        if (y <= EPS) return null;
        double x0 = x + .5 - radius, x1 = x + .5 + radius, z0 = z - radius, z1 = z + radius;
        int left = floor(x0 + EPS), right = floor(x1 - EPS), row = floor(y - EPS);
        int back = floor(z0 + EPS), front = floor(z1 - EPS);
        int halo = shapes.nearby(false, left, row, back, right, row, front) ? 1 : 0;
        double nearest = Double.POSITIVE_INFINITY;
        int sx = 0, sy = 0, sz = 0;
        for (int j = Math.max(0, row - halo); j <= Math.min(space.height() - 1, row + halo); j++)
            for (int k = Math.max(space.minZ(), back - halo); k <= Math.min(space.maxZ(), front + halo); k++)
                for (int i = Math.max(space.minX(), left - halo); i <= Math.min(space.maxX(), right + halo); i++) {
                    var boxes = shapes.get(i, j, k).solid();
                    for (int index = 0; index < boxes.size(); index++) {
                        var b = boxes.get(index);
                        if (Math.abs(j + b.maxY() - y) > EPS || x1 <= i + b.minX() + EPS || x0 >= i + b.maxX() - EPS
                                || z1 <= k + b.minZ() + EPS || z0 >= k + b.maxZ() - EPS) continue;
                        double dx = i - x, dy = j + .5 - y, dz = k + .5 - z;
                        double distance = dx * dx + dy * dy + dz * dz;
                        if (distance <= nearest) {
                            nearest = distance;
                            sx = i;
                            sy = j;
                            sz = k;
                        }
                        break;
                    }
                }
        return nearest == Double.POSITIVE_INFINITY ? null : new Cell(sx, sy, sz);
    }

    /**
     * Sweep the body's whole extent along one axis. Only visit the cells covered by the sweep.
     * An axis that hits a wall keeps the distance to contact, preserving motion along the other axis.
     * OVERLAP is the stationary query for headroom, boarding and collision checks.
     */
    double clip(Axis axis, double x, double y, double z, double radius, double size, double distance) {
        return clip(axis, x, y, z, radius, size, distance, null);
    }

    double clip(Axis axis, double x, double y, double z, double radius, double size, double distance,
                ContactShape contact) {
        boolean throat = opening != null && z - radius < space.minZ() - EPS;
        double width = throat ? opening.halfWidth() : space.halfWidth();
        double ceiling = throat ? opening.height() : space.height();
        double rear = space.minZ() + radius;
        if (opening != null && opening.inside(x, y + size, radius))
            rear = space.minZ() - Gangway.EXTRA;
        double d = switch (axis) {
            case X -> Math.clamp(distance, -width + radius - x, width - radius - x);
            case Y -> Math.clamp(distance, -y, ceiling - size - y);
            case Z -> Math.clamp(distance, rear - z, space.halfLength() - radius - z);
            case OVERLAP -> 0;
        };
        if (axis != Axis.OVERLAP && Math.abs(d) < EPS) return 0;
        double dx = axis == Axis.X ? d : 0, dy = axis == Axis.Y ? d : 0, dz = axis == Axis.Z ? d : 0;
        double x0 = x - radius + .5, x1 = x + radius + .5;
        double y1 = y + size, z0 = z - radius, z1 = z + radius;
        int left = floor(x0 + Math.min(0, dx) + EPS), right = floor(x1 + Math.max(0, dx) - EPS);
        int low = floor(y + Math.min(0, dy) + EPS), high = floor(y1 + Math.max(0, dy) - EPS);
        int back = floor(z0 + Math.min(0, dz) + EPS), front = floor(z1 + Math.max(0, dz) - EPS);
        int halo = contact != null || shapes.nearby(false, left, low, back, right, high, front) ? 1 : 0;
        left = Math.max(space.minX(), left - halo);
        right = Math.min(space.maxX(), right + halo);
        low = Math.max(0, low - halo);
        high = Math.min(space.height() - 1, high + halo);
        back = Math.max(space.minZ(), back - halo);
        front = Math.min(space.maxZ(), front + halo);
        for (int j = low; j <= high; j++) for (int k = back; k <= front; k++) for (int i = left; i <= right; i++) {
                var shape = shapes.get(i, j, k);
                var solid = (contact == null ? shape : contact.at(i, j, k, shape)).solid();
            for (int n = 0; n < solid.size(); n++) {
                var b = solid.get(n);
                if (axis != Axis.X && (x1 <= i + b.minX() + EPS || x0 >= i + b.maxX() - EPS)) continue;
                if (axis != Axis.Y && (y1 <= j + b.minY() + EPS || y >= j + b.maxY() - EPS)) continue;
                if (axis != Axis.Z && (z1 <= k + b.minZ() + EPS || z0 >= k + b.maxZ() - EPS)) continue;
                switch (axis) {
                    case OVERLAP -> { return 1; }
                    case X -> d = limit(d, i + b.minX() - x1, i + b.maxX() - x0);
                    case Y -> d = limit(d, j + b.minY() - y1, j + b.maxY() - y);
                    case Z -> d = limit(d, k + b.minZ() - z1, k + b.maxZ() - z0);
                }
                if (Math.abs(d) < EPS) return 0;
            }
        }
        return d;
    }

    private static double limit(double d, double positiveGap, double negativeGap) {
        if (d > 0 && positiveGap >= -EPS) return Math.min(d, Math.max(0, positiveGap));
        if (d < 0 && negativeGap <= EPS) return Math.max(d, Math.min(0, negativeGap));
        return d;
    }

    public static Box bounds(Cell c, double height) {
        return new Box(c.x() - .5, c.y(), c.z(), c.x() + .5, c.y() + height, c.z() + 1);
    }

    private static int floor(double v) { return (int) Math.floor(v); }

    /** Contact in local coordinates, also used for face-sensitive machine placement. */
    public record Hit(Cell block, Cell adjacent, Point contact) {}

    /** Grid traversal. Stop at the first solid face, including the closed hull. X uses centre coordinates. */
    public Hit ray(Point eye, double yaw, double pitch, double reach) {
        return ray(eye, yaw, pitch, reach, null);
    }

    /** Only client selection can ignore a predicted break. Collision always uses the real cells. */
    public Hit ray(Point eye, double yaw, double pitch, double reach, PendingBreaks pending) {
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch) || !(reach > 0 && reach <= 6)) return null;
        double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
        double dx = -Math.sin(a) * Math.cos(b), dy = -Math.sin(b), dz = Math.cos(a) * Math.cos(b);
        double x = eye.x() + .5, y = eye.y(), z = eye.z();
        int i = floor(x), j = floor(y), k = floor(z);
        int sx = dx < 0 ? -1 : 1, sy = dy < 0 ? -1 : 1, sz = dz < 0 ? -1 : 1;
        double tx = crossing(x, i, dx), ty = crossing(y, j, dy), tz = crossing(z, k, dz);
        double t = 0;
        Cell prev = null;
        for (int n = 0; n < 32 && t <= reach; n++) {
            Cell c = new Cell(i, j, k);
            if (!space.contains(c)) {
                boolean aperture = opening != null && k == space.minZ() - 1 && j >= 0 && j < opening.height()
                        && Math.abs(i) < opening.halfWidth();
                if (!aperture) return prev == null ? null : new Hit(c, prev,
                        new Point(eye.x() + dx * t, y + dy * t, z + dz * t));
                if (dz <= 0) return null;
            }
            double next = Math.min(tx, Math.min(ty, tz));
            if (next > t + EPS && space.contains(c)) {
                Hit hit = nearest(c, eye, dx, dy, dz, Math.min(next, reach), pending);
                if (hit != null) return hit;
            }
            prev = space.contains(c) ? c : null;
            t = next;
            if (tx == next) { i += sx; tx += 1 / Math.abs(dx); }
            else if (ty == next) { j += sy; ty += 1 / Math.abs(dy); }
            else { k += sz; tz += 1 / Math.abs(dz); }
        }
        return null;
    }

    /** Only shapes crossing a cell boundary can occlude a face from a neighbouring voxel. */
    private Hit nearest(Cell c, Point eye, double dx, double dy, double dz, double limit, PendingBreaks pending) {
        Hit best = pending != null && pending.hidden(c) ? null : intersect(c, eye, dx, dy, dz, limit);
        if (!shapes.nearby(true, c.x(), c.y(), c.z(), c.x(), c.y(), c.z())) return best;
        double distance = best == null ? limit + EPS : along(best, eye, dx, dy, dz);
        for (int j = c.y() - 1; j <= c.y() + 1; j++)
            for (int k = c.z() - 1; k <= c.z() + 1; k++)
                for (int i = c.x() - 1; i <= c.x() + 1; i++) {
                    var owner = new Cell(i, j, k);
                    if (!space.contains(owner) || owner.equals(c) || !CellShape.extendsCell(shape(owner).outline())) continue;
                    if (pending != null && pending.hidden(owner)) continue;
                    var hit = intersect(owner, eye, dx, dy, dz, limit);
                    if (hit == null) continue;
                    double at = along(hit, eye, dx, dy, dz);
                    if (at < distance) {
                        best = hit;
                        distance = at;
                    }
                }
        return best;
    }

    private static double along(Hit hit, Point eye, double dx, double dy, double dz) {
        var at = hit.contact();
        return (at.x() - eye.x()) * dx + (at.y() - eye.y()) * dy + (at.z() - eye.z()) * dz;
    }

    private Hit intersect(Cell c, Point eye, double dx, double dy, double dz, double limit) {
        double x = eye.x() + .5 - c.x(), y = eye.y() - c.y(), z = eye.z() - c.z();
        double closest = limit + EPS;
        Cell adjacent = null;
        for (var b : shape(c).outline()) {
            double tx = entry(x, dx, b.minX(), b.maxX());
            double ty = entry(y, dy, b.minY(), b.maxY());
            double tz = entry(z, dz, b.minZ(), b.maxZ());
            double start = Math.max(tx, Math.max(ty, tz));
            if (start >= closest) continue;
            double end = -Math.max(entry(x, -dx, b.minX(), b.maxX()),
                    Math.max(entry(y, -dy, b.minY(), b.maxY()), entry(z, -dz, b.minZ(), b.maxZ())));
            if (end <= Math.max(0, start) + EPS) continue;
            closest = Math.max(0, start);
            if (tx == start) adjacent = new Cell(c.x() + (dx < 0 ? 1 : -1), c.y(), c.z());
            else if (ty == start) adjacent = new Cell(c.x(), c.y() + (dy < 0 ? 1 : -1), c.z());
            else adjacent = new Cell(c.x(), c.y(), c.z() + (dz < 0 ? 1 : -1));
        }
        return adjacent == null ? null : new Hit(c, adjacent, new Point(
                eye.x() + dx * closest, eye.y() + dy * closest, eye.z() + dz * closest));
    }

    private static double entry(double origin, double d, double low, double high) {
        if (Math.abs(d) < 1e-12)
            return origin < low - EPS || origin > high + EPS ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
        return ((d < 0 ? high : low) - origin) / d;
    }

    /**
     * Sweep a small camera volume towards the desired third-person position. Use the interpolated pose
     * supplied by the client, including when looking back at the player's face.
     */
    public double cameraDistance(Point eye, double yaw, double pitch, double distance) {
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch) || !(distance > 0)) return 0;
        double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
        double dx = Math.sin(a) * Math.cos(b), dy = Math.sin(b), dz = -Math.cos(a) * Math.cos(b);
        double x = eye.x() + .5, y = eye.y(), z = eye.z(), margin = .14;
        double d = Math.min(distance, -Math.max(entry(x, -dx, space.minX() + margin, space.maxX() + 1 - margin),
                Math.max(entry(y, -dy, margin, space.height() - margin), entry(z, -dz, space.minZ() + margin, space.maxZ() + 1 - margin))));
        if (opening != null && dz < 0) {
            double rear = Math.max(0, (space.minZ() + margin - z) / dz);
            double outer = Math.max(0, (opening.edge() - margin - z) / dz);
            if (rear <= distance && opening.inside(eye.x() + dx * rear, y + dy * rear + margin, margin)
                    && opening.inside(eye.x() + dx * outer, y + dy * outer + margin, margin)
                    && Math.min(y + dy * rear, y + dy * outer) >= margin) d = distance;
        }
        if (d <= 0) return 0;
        int left = floor(x + Math.min(0, dx * d) - margin), right = floor(x + Math.max(0, dx * d) + margin);
        int low = floor(y + Math.min(0, dy * d) - margin), high = floor(y + Math.max(0, dy * d) + margin);
        int back = floor(z + Math.min(0, dz * d) - margin), front = floor(z + Math.max(0, dz * d) + margin);
        int halo = shapes.nearby(false, left, low, back, right, high, front) ? 1 : 0;
        left = Math.max(space.minX(), left - halo);
        right = Math.min(space.maxX(), right + halo);
        low = Math.max(0, low - halo);
        high = Math.min(space.height() - 1, high + halo);
        back = Math.max(space.minZ(), back - halo);
        front = Math.min(space.maxZ(), front + halo);
        for (int j = low; j <= high; j++) for (int k = back; k <= front; k++) for (int i = left; i <= right; i++) {
            var solid = shapes.get(i, j, k).solid();
            for (int n = 0; n < solid.size(); n++) {
                var box = solid.get(n);
                double x0 = i + box.minX() - margin, x1 = i + box.maxX() + margin;
                double y0 = j + box.minY() - margin, y1 = j + box.maxY() + margin;
                double z0 = k + box.minZ() - margin, z1 = k + box.maxZ() + margin;
                double start = Math.max(entry(x, dx, x0, x1), Math.max(entry(y, dy, y0, y1), entry(z, dz, z0, z1)));
                if (start > d) continue;
                double end = -Math.max(entry(x, -dx, x0, x1), Math.max(entry(y, -dy, y0, y1), entry(z, -dz, z0, z1)));
                if (end >= Math.max(0, start)) d = Math.max(0, start);
            }
        }
        return d;
    }

    private static double crossing(double x, int cell, double v) {
        if (Math.abs(v) < 1e-12) return Double.POSITIVE_INFINITY;
        return ((v < 0 ? cell : cell + 1) - x) / v;
    }
}
