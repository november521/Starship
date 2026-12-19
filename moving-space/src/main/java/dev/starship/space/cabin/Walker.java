package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;

/** One independent body in a rigid cabin. Movement is bounded per tick, not supplied by the client. */
public final class Walker {
    public static final double RADIUS = .3, HEIGHT = 1.8;
    public static final int FORWARD = 1, BACK = 2, LEFT = 4, RIGHT = 8, JUMP = 16;
    private final double radius, size;
    private double x, y, z, velocity;
    private boolean supported;

    public Walker(Point p) { this(p, RADIUS, HEIGHT); }

    public static Walker item(Point p) { return new Walker(p, .125, .25); }

    private Walker(Point p, double radius, double size) {
        this.radius = radius;
        this.size = size;
        x = p.x();
        y = p.y();
        z = p.z();
    }

    public Point feet() { return new Point(x, y, z); }
    public boolean supported() { return supported; }

    public Box bounds() {
        return new Box(x - radius, y, z - radius, x + radius, y + size, z + radius);
    }

    private boolean standing(Deck deck) {
        return y <= 0 || deck.obstruction(x, y - 1e-5, z, radius, size) != 0;
    }

    public void step(Deck deck, int keys, double yaw) {
        supported = standing(deck) && velocity <= 0;
        if (supported && (keys & JUMP) != 0) {
            velocity = .42;
            supported = false;
        }
        int side = bit(keys, LEFT) - bit(keys, RIGHT);
        int forward = bit(keys, FORWARD) - bit(keys, BACK);
        if (side != 0 || forward != 0) {
            double r = Math.toRadians(yaw);
            double speed = .215 / Math.hypot(side, forward);
            double dx = (side * Math.cos(r) - forward * Math.sin(r)) * speed;
            double dz = (side * Math.sin(r) + forward * Math.cos(r)) * speed;
            horizontal(deck, Math.clamp(x + dx, -3.5 + radius, 3.5 - radius), z);
            horizontal(deck, x, Math.clamp(z + dz, -4 + radius, 4 - radius));
        }
        if (!standing(deck) || velocity > 0) {
            // Small substeps also keep the shorter dropped-item body from skipping a thin block.
            int count = Math.max(1, (int) Math.ceil(Math.abs(velocity) / .125));
            double delta = velocity / count;
            for (int i = 0; i < count; i++) {
                double ny = Math.clamp(y + delta, 0, Deck.HEIGHT - size);
                double top = deck.obstruction(x, ny, z, radius, size);
                if (top != 0) {
                    y = delta < 0 ? top : Math.rint(y + size) - size;
                    velocity = 0;
                    break;
                }
                y = ny;
            }
        }
        supported = standing(deck) && velocity <= 0;
        velocity = supported ? 0 : (y >= Deck.HEIGHT - size ? -.08 : (velocity - .08) * .98);
    }

    private void horizontal(Deck deck, double nx, double nz) {
        double top = deck.obstruction(nx, y, nz, radius, size);
        if (top != 0) {
            if (!supported || top - y > .500001 || top + size > Deck.HEIGHT
                    || deck.obstruction(nx, top, nz, radius, size) != 0
                    || deck.obstruction(x, top, z, radius, size) != 0) return;
            y = top;
        }
        x = nx;
        z = nz;
    }

    private static int bit(int keys, int mask) { return (keys & mask) == 0 ? 0 : 1; }
}
