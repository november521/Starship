package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;

/** Local occupancy only. No block ids, inventories, player data or world coordinates. */
public final class Deck {
    public static final int WIDTH = 7, HEIGHT = 3, LENGTH = 8;
    private static final double EPS = 1e-8;
    private final double[] heights = new double[WIDTH * HEIGHT * LENGTH];

    public static boolean inside(Cell c) {
        return c.x() >= -3 && c.x() <= 3 && c.y() >= 0 && c.y() < HEIGHT && c.z() >= -4 && c.z() < 4;
    }

    public static int index(Cell c) {
        if (!inside(c)) throw new IllegalArgumentException("Outside the cabin");
        return (c.y() * LENGTH + c.z() + 4) * WIDTH + c.x() + 3;
    }

    public static Cell cell(int i) {
        if (i < 0 || i >= WIDTH * HEIGHT * LENGTH) throw new IllegalArgumentException("Bad deck index");
        return new Cell(i % WIDTH - 3, i / (WIDTH * LENGTH), i / WIDTH % LENGTH - 4);
    }

    public void set(Cell c, double height) {
        if (!(height >= 0 && height <= 1)) throw new IllegalArgumentException("Bad height");
        heights[index(c)] = height;
    }

    public double height(Cell c) {
        return heights[index(c)];
    }

    /** Max obstruction top, or zero for a clear body. Query at most 2 x 3 x 2 cells per player. */
    double obstruction(double x, double y, double z, double radius, double size) {
        double top = 0;
        for (int j = Math.max(0, floor(y + EPS)); j <= Math.min(2, floor(y + size - EPS)); j++) {
            for (int k = Math.max(-4, floor(z - radius + EPS)); k <= Math.min(3, floor(z + radius - EPS)); k++) {
                for (int i = Math.max(-3, floor(x + .5 - radius + EPS)); i <= Math.min(3, floor(x + .5 + radius - EPS)); i++) {
                    double h = heights[(j * LENGTH + k + 4) * WIDTH + i + 3];
                    if (h > 0 && j + h > y + EPS) top = Math.max(top, j + h);
                }
            }
        }
        return top;
    }

    public boolean fits(Point feet) {
        return Math.abs(feet.x()) <= 3.2 && Math.abs(feet.z()) <= 3.7
                && feet.y() >= 0 && feet.y() <= HEIGHT - Walker.HEIGHT
                && obstruction(feet.x(), feet.y(), feet.z(), Walker.RADIUS, Walker.HEIGHT) == 0;
    }

    public static Box bounds(Cell c, double height) {
        return new Box(c.x() - .5, c.y(), c.z(), c.x() + .5, c.y() + height, c.z() + 1);
    }

    private static int floor(double v) { return (int) Math.floor(v); }

    public record Hit(Cell block, Cell adjacent) {}

    /** Grid traversal. Stop at the first solid face, including the closed hull. X uses centre coordinates. */
    public Hit ray(Point eye, double yaw, double pitch, double reach) {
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
            if (!inside(c)) return prev == null ? null : new Hit(c, prev);
            double h = height(c);
            double next = Math.min(tx, Math.min(ty, tz));
            if (h > 0 && next > t + EPS) {
                if (y + dy * t < j + h + EPS) return new Hit(c, prev);
                if (dy < 0 && (j + h - y) / dy <= Math.min(next, reach) + EPS)
                    return new Hit(c, new Cell(i, j + 1, k));
            }
            prev = c;
            t = next;
            if (tx == next) { i += sx; tx += 1 / Math.abs(dx); }
            else if (ty == next) { j += sy; ty += 1 / Math.abs(dy); }
            else { k += sz; tz += 1 / Math.abs(dz); }
        }
        return null;
    }

    private static double crossing(double x, int cell, double v) {
        if (Math.abs(v) < 1e-12) return Double.POSITIVE_INFINITY;
        return ((v < 0 ? cell : cell + 1) - x) / v;
    }
}
