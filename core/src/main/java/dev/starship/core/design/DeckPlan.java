package dev.starship.core.design;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.List;
import java.util.Objects;

/** Shared geometry for navigation, ray picking, storage validation and rendering. */
public record DeckPlan(Box floorSlab, Box walkingArea, Box buildArea, Box aisle,
                       List<Box> furniture, Point entry, Point helm, Point exit) {
    public static final double HALF_WIDTH = 0.30;
    public static final double HEIGHT = 1.80;

    public DeckPlan {
        furniture = List.copyOf(furniture);
        Objects.requireNonNull(exit);
        Objects.requireNonNull(helm);
        if (floorSlab.maxY() != walkingArea.minY() || buildArea.minY() != floorSlab.maxY()
                || !walkingArea.contains(buildArea) || !walkingArea.contains(playerBox(entry))
                || floorSlab.minX() > buildArea.minX() || floorSlab.maxX() < buildArea.maxX()
                || floorSlab.minZ() > buildArea.minZ() || floorSlab.maxZ() < buildArea.maxZ()
                || entry.y() != floorSlab.maxY() || aisle.minY() > buildArea.minY()
                || aisle.maxY() < buildArea.maxY() || aisle.minZ() > buildArea.minZ()
                || aisle.maxZ() < buildArea.maxZ() || aisle.minX() > -HALF_WIDTH || aisle.maxX() < HALF_WIDTH) {
            throw new IllegalArgumentException("Inconsistent deck, entry or aisle");
        }
        for (Box fixture : furniture) {
            if (fixture.intersects(playerBox(entry)) || fixture.intersects(playerBox(helm)) || fixture.intersects(aisle)) {
                throw new IllegalArgumentException("Furniture obstructs entry, helm or aisle");
            }
        }
    }

    public double floor() {
        return floorSlab.maxY();
    }

    public static Box playerBox(Point feet) {
        return new Box(feet.x() - HALF_WIDTH, feet.y(), feet.z() - HALF_WIDTH,
                feet.x() + HALF_WIDTH, feet.y() + HEIGHT, feet.z() + HALF_WIDTH);
    }

    public boolean accepts(Cell cell) {
        return accepts(cell.bounds(floor()));
    }

    boolean accepts(Box block) {
        if (!buildArea.contains(block) || aisle.intersects(block)
                || playerBox(entry).intersects(block) || playerBox(helm).intersects(block)) return false;
        for (Box fixture : furniture) {
            if (fixture.intersects(block)) return false;
        }
        return true;
    }
}
