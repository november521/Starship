package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.ArrayList;
import java.util.List;

/** The rear opening is in deck coordinates. Positive Z is into the ship. */
public final class Gangway {
    public static final double LIP = .5;
    public static final double EXTRA = 1.3;
    private static final double HYSTERESIS = .06;
    private final double halfWidth, height, edge;
    private final List<Box> panels;
    private final Box gate;

    public Gangway(SpaceSize size) {
        halfWidth = size.halfWidth() >= 8 ? 3.5 : 1.5;
        height = Math.min(size.height(), 5);
        double w = size.halfWidth(), l = size.halfLength(), h = size.height();
        if (w <= halfWidth || h < 2) throw new IllegalArgumentException("No room for a hatch");
        edge = -l - LIP;
        var walls = new ArrayList<Box>();
        walls.add(new Box(-w - .5, -.5, edge, w + .5, 0, l + .5));
        walls.add(new Box(-w - .5, h, edge, w + .5, h + .5, l + .5));
        walls.add(new Box(-w - .5, 0, edge, -w, h, l + .5));
        walls.add(new Box(w, 0, edge, w + .5, h, l + .5));
        walls.add(new Box(-w, 0, l, w, h, l + .5));
        walls.add(new Box(-w, 0, edge, -halfWidth, h, -l));
        walls.add(new Box(halfWidth, 0, edge, w, h, -l));
        if (h > height) walls.add(new Box(-halfWidth, height, edge, halfWidth, h, -l));
        panels = List.copyOf(walls);
        gate = new Box(-halfWidth, 0, edge, halfWidth, height, -l);
    }

    public double halfWidth() { return halfWidth; }
    public double height() { return height; }
    public double edge() { return edge; }
    public List<Box> panels() { return panels; }
    public Box gate() { return gate; }

    public boolean inside(double x, double top, double radius) {
        return Math.abs(x) + radius <= halfWidth + 1e-7 && top <= height + 1e-7;
    }

    /** Two samples taken in their respective frames. Never snap a near miss to the cabin centre. */
    public Walker enter(Deck deck, Point previous, Point feet, boolean crouched, boolean sprinting) {
        double dx = feet.x() - previous.x(), dz = feet.z() - previous.z();
        double threshold = edge + HYSTERESIS;
        double tall = crouched ? Walker.CROUCH_HEIGHT : Walker.HEIGHT;
        if (Math.abs(feet.y()) > .012 || dx * dx + dz * dz > 1.44
                || !inside(feet.x(), tall, Walker.RADIUS) || feet.z() < threshold) return null;
        boolean crossed = previous.z() < threshold && dz > 0 && previous.y() >= -.61 && previous.y() <= .65;
        boolean landed = previous.y() > .012 && previous.y() <= .95 && feet.z() <= edge + 3;
        if (!crossed && !landed) return null;
        if (crossed) {
            double t = (threshold - previous.z()) / dz;
            if (!inside(previous.x() + t * dx, tall, Walker.RADIUS)) return null;
        }
        if (!deck.fits(feet.x(), 0, feet.z(), Walker.RADIUS, tall)) return null;
        return groundedEntry(feet, dx, dz, crouched, sprinting);
    }

    /** Convert the last world step to residual motion for the next local tick. */
    public static Walker groundedEntry(Point feet, double dx, double dz, boolean crouched, boolean sprinting) {
        double factor = .546 * Math.min(1, .32 / Math.max(.001, Math.hypot(dx, dz)));
        var at = new Point(feet.x(), 0, feet.z());
        var body = new Walker(at);
        body.restore(new Walker.State(at, dx * factor, 0, dz * factor, true, crouched, sprinting && !crouched, 0));
        return body;
    }

    /** A thrown entity must cross the aperture from outside. Mere proximity must not transfer it. */
    public boolean enters(Point previous, Point next, double radius, double tall) {
        if (!(radius > 0 && tall > 0) || previous.z() >= edge || next.z() < edge) return false;
        double t = (edge - previous.z()) / (next.z() - previous.z());
        double y = previous.y() + (next.y() - previous.y()) * t;
        double x = previous.x() + (next.x() - previous.x()) * t;
        return y >= -1e-6 && next.y() >= -1e-6 && inside(x, y + tall, radius)
                && inside(next.x(), next.y() + tall, radius);
    }

    public boolean outside(Point feet) { return feet.z() < edge - HYSTERESIS; }

    /** Tangential motion depends on the exit's location, not just the centre velocity. */
    public static Point departure(Pose before, Pose after, Walker.State body) {
        Point f = body.feet();
        var p = before.world(f);
        var q = after.world(new Point(f.x() + body.vx(), f.y() + body.vy(), f.z() + body.vz()));
        return new Point(q.x() - p.x(), q.y() - p.y(), q.z() - p.z());
    }
}
