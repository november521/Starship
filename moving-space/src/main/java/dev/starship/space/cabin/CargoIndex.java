package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Local index for moving bodies. One bucket per centre, no duplicates at the edges.
 * Entries move only within the deck. Translation and rotation of the ship cost nothing here.
 */
public final class CargoIndex<T> {
    private final double maxSpan, maxHalf;
    private final int side;

    /** Default bounds for loose items. Other bodies use a separate index per size class. */
    public CargoIndex() { this(2); }

    CargoIndex(int span) {
        maxSpan = span + 1e-7;
        maxHalf = span * .5 + 1e-7;
        side = span * 2;
    }

    private record Bin(int x, int y, int z) {}

    private final Map<Bin, ArrayList<Entry>> occupied = new HashMap<>();

    public final class Entry {
        private final T value;
        private Bin bin;
        private int index;
        private Box box;

        private Entry(T value, Box box) {
            this.value = value;
            update(box);
        }

        public void move(Box next) {
            if (bin == null) throw new IllegalStateException("Untracked cargo");
            update(next);
        }

        private void update(Box next) {
            if (next.maxX() - next.minX() > maxSpan || next.maxY() - next.minY() > maxSpan
                    || next.maxZ() - next.minZ() > maxSpan)
                throw new IllegalArgumentException("Oversized cargo");
            int x = at((next.minX() + next.maxX()) * .5);
            int y = at((next.minY() + next.maxY()) * .5);
            int z = at((next.minZ() + next.maxZ()) * .5);
            box = next;
            if (bin != null && x == bin.x && y == bin.y && z == bin.z) return;
            remove();
            bin = new Bin(x, y, z);
            var list = occupied.computeIfAbsent(bin, key -> new ArrayList<>(2));
            index = list.size();
            list.add(this);
        }

        public void remove() {
            if (bin == null) return;
            var list = occupied.get(bin);
            var last = list.removeLast();
            if (last != this) {
                list.set(index, last);
                last.index = index;
            }
            if (list.isEmpty()) occupied.remove(bin);
            bin = null;
        }
    }

    public Entry track(T value, Box box) { return new Entry(value, box); }
    public int occupiedBins() { return occupied.size(); }
    private int at(double value) { return (int) Math.floor(value / side); }

    /** Run the visitor once per intersection. Return the number of candidate boxes examined. */
    public int visit(Box query, Consumer<T> consumer) {
        return visitUntil(query, value -> {
            consumer.accept(value);
            return false;
        });
    }

    /** Stop immediately when the visitor returns true. The count is -1 on early termination. */
    public int visitUntil(Box query, Predicate<T> stop) {
        if (occupied.isEmpty()) return 0;
        int x0 = at(query.minX() - maxHalf), x1 = at(query.maxX() + maxHalf);
        int y0 = at(query.minY() - maxHalf), y1 = at(query.maxY() + maxHalf);
        int z0 = at(query.minZ() - maxHalf), z1 = at(query.maxZ() + maxHalf);
        double count = (x1 - (double) x0 + 1) * (y1 - (double) y0 + 1) * (z1 - (double) z0 + 1);
        int examined = 0;
        if ((count > 64 && count > occupied.size()) || x1 == Integer.MAX_VALUE
                || y1 == Integer.MAX_VALUE || z1 == Integer.MAX_VALUE) {
            for (var list : occupied.values()) {
                if (test(list, query, stop)) return -1;
                examined += list.size();
            }
            return examined;
        }
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            var list = occupied.get(new Bin(x, y, z));
            if (list == null) continue;
            if (test(list, query, stop)) return -1;
            examined += list.size();
        }
        return examined;
    }

    private boolean test(ArrayList<Entry> list, Box query, Predicate<T> stop) {
        for (int i = 0; i < list.size(); i++) {
            var entry = list.get(i);
            if (entry.box.intersects(query) && stop.test(entry.value)) return true;
        }
        return false;
    }
}
