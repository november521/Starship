package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import java.util.List;

/** The same geometry supplies seat picking, the outline and the server-side seat pose. */
public interface BridgeChair {
    Point feet();
    Point aisle();
    List<Box> parts();

    default boolean touches(Point p) {
        double eps = 1e-6;
        for (var b : parts()) {
            if (p.x() >= b.minX() - eps && p.x() <= b.maxX() + eps
                    && p.y() >= b.minY() - eps && p.y() <= b.maxY() + eps
                    && p.z() >= b.minZ() - eps && p.z() <= b.maxZ() + eps) return true;
        }
        return false;
    }
}
