package dev.starship.core.interior;

import dev.starship.core.design.DeckPlan;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Copy on successful edit only. Readers cannot mutate or observe a partially loaded deck. */
public final class Interior {
    public enum Result { APPLIED, UNSUPPORTED, BLOCKED, UNCHANGED }

    private final ShipSpec spec;
    private Map<Cell, String> blocks = Map.of();

    public Interior(ShipSpec spec) {
        this.spec = spec;
    }

    public Map<Cell, String> snapshot() {
        return blocks;
    }

    public void restore(Map<Cell, String> saved) {
        for (var entry : saved.entrySet()) {
            if (!spec.deck().accepts(entry.getKey()) || !spec.palette().contains(entry.getValue())) {
                throw new IllegalArgumentException("Invalid decoration at " + entry.getKey());
            }
        }
        blocks = Map.copyOf(saved);
    }

    public Result place(Cell cell, String id, Predicate<Box> occupied) {
        if (!spec.palette().contains(id)) return Result.UNSUPPORTED;
        if (!spec.deck().accepts(cell) || blocks.containsKey(cell) || occupied.test(cell.bounds(spec.deck().floor()))) {
            return Result.BLOCKED;
        }
        var next = new LinkedHashMap<>(blocks);
        next.put(cell, id);
        blocks = Map.copyOf(next);
        return Result.APPLIED;
    }

    public Result remove(Cell cell) {
        if (!blocks.containsKey(cell)) return Result.UNCHANGED;
        var next = new LinkedHashMap<>(blocks);
        next.remove(cell);
        blocks = Map.copyOf(next);
        return Result.APPLIED;
    }

    public boolean clear(Point feet) {
        Box body = DeckPlan.playerBox(feet);
        if (!spec.deck().walkingArea().contains(body)) return false;
        for (Box fixture : spec.deck().furniture()) {
            if (body.intersects(fixture)) return false;
        }
        if (blocks.isEmpty()) return true;

        // Query only cells touching the player's footprint. X is centred, Z is edge-aligned.
        double floor = spec.deck().floor();
        int x0 = (int) Math.floor(body.minX() + 0.5);
        int z0 = (int) Math.floor(body.minZ());
        for (int x = x0; x < body.maxX() + 0.5; x++) {
            // This prototype has one walkable floor. Do not strand a jumping rider over a block.
            for (int y = 0; y < body.maxY() - floor; y++) {
                for (int z = z0; z < body.maxZ(); z++) {
                    if (blocks.containsKey(new Cell(x, y, z))) return false;
                }
            }
        }
        return true;
    }
}
