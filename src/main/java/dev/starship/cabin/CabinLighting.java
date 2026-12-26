package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.LocalLight;
import dev.starship.space.cabin.SpaceSize;
import java.util.ArrayList;
import java.util.List;

/** Fixed lamp positions are shared. An edited cabin gets its own propagation field. */
final class CabinLighting {
    private static final CabinLighting CABIN = new CabinLighting(SpaceSize.CABIN, 13, List.of());
    private static final CabinLighting HANGAR = new CabinLighting(SpaceSize.HANGAR, 8, List.of());

    private static final class Ships {
        static final CabinLighting GUNGNIR = layout(CabinPlan.GUNGNIR);
        static final CabinLighting DAYLIGHT = layout(CabinPlan.DAYLIGHT);

        private static CabinLighting layout(CabinPlan plan) {
            var lamps = new ArrayList<Cell>();
            plan.ceilingLights(lamps::add);
            return new CabinLighting(plan.size, 13, lamps);
        }
    }

    static CabinLighting of(CabinPlan plan) {
        return switch (plan) {
            case TRIAL, DOCK -> CABIN;
            case HANGAR, OPEN_HANGAR -> HANGAR;
            case GUNGNIR -> Ships.GUNGNIR;
            case DAYLIGHT -> Ships.DAYLIGHT;
        };
    }

    final SpaceSize size;
    final int ambient;
    private final List<Cell> lamps;
    private final LocalLight empty;

    CabinLighting(SpaceSize size, int ambient, List<Cell> lamps) {
        this.size = size;
        this.ambient = ambient;
        this.lamps = List.copyOf(lamps);
        empty = lamps.isEmpty() ? null : newField();
        if (empty != null) empty.settle(ignored -> {});
    }

    LocalLight newField() {
        var field = new LocalLight(size);
        for (var cell : lamps) field.set(cell, false, 15);
        return field;
    }

    int emptyLight(int x, int y, int z) {
        return empty == null ? ambient : Math.max(ambient, empty.get(x, y, z));
    }

    boolean fixture(Cell cell) {
        return empty != null && empty.get(cell.x(), cell.y(), cell.z()) == 15;
    }
}
