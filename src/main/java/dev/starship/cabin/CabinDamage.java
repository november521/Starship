package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.world.level.block.state.BlockState;

/** Bounded client state. Multiple players may mine the same cell without clearing each other's cracks. */
public final class CabinDamage {
    private final Map<Integer, BreakDelta> active = new HashMap<>();
    private final Map<Cell, BreakDelta> visible = new HashMap<>();
    private final ArrayDeque<BreakDelta> effects = new ArrayDeque<>();

    public void predict(CabinEntity ship, int breaker, Cell cell, BlockState state, int stage) {
        if (stage < 0 || stage >= 10) stage = BreakDelta.CLEAR;
        accept(new BreakDelta(ship.getId(), ship.getUUID(), ship.epoch(), breaker, cell, state, stage));
    }

    void accept(BreakDelta event) {
        if (event.stage() < 0) {
            var previous = active.get(event.breaker());
            if (previous != null && previous.cell().equals(event.cell())) active.remove(event.breaker());
        } else if (active.size() < CrewDelta.LIMIT || active.containsKey(event.breaker()))
            active.put(event.breaker(), event);
        if (event.stage() == BreakDelta.BROKEN) {
            active.values().removeIf(other -> other.cell().equals(event.cell()));
            if (effects.size() == 64) effects.removeFirst();
            effects.addLast(event);
        }
        refresh();
    }

    private void refresh() {
        visible.clear();
        for (var entry : active.values())
            visible.merge(entry.cell(), entry, (a, b) -> a.stage() >= b.stage() ? a : b);
    }

    void clear() { active.clear(); visible.clear(); effects.clear(); }

    void changed(Map<Cell, BlockState> states) {
        if (active.values().removeIf(m -> states.get(m.cell()) != m.state())) refresh();
    }

    public Collection<BreakDelta> cracks() { return visible.values(); }

    public int miners(Cell cell) {
        int count = 0;
        for (var mark : active.values()) if (mark.cell().equals(cell)) count++;
        return count;
    }

    public int stageAt(Cell cell) {
        var crack = visible.get(cell);
        return crack == null ? -1 : crack.stage();
    }

    public void drain(Consumer<BreakDelta> consume) {
        while (!effects.isEmpty()) consume.accept(effects.removeFirst());
    }
}
