package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.ArrayList;
import java.util.function.Predicate;

/**
 * Each body lives in one bin. Large hitboxes cannot inflate the search radius for normal mobs.
 * All bounds are ship-relative, so a whole-ship transform requires zero bin edits.
 */
public final class BodyIndex<T> {
    private final ArrayList<CargoIndex<T>> layers = new ArrayList<>();

    public final class Entry {
        private final T value;
        private CargoIndex<T>.Entry contact;
        private int layer = -1;
        private Entry(T value, Box area) {
            this.value = value;
            update(area);
        }

        private void update(Box area) {
            double extent = Math.max(area.maxY() - area.minY(),
                    Math.max(area.maxX() - area.minX(), area.maxZ() - area.minZ()));
            if (extent > 4096) throw new IllegalArgumentException("Body larger than maximum hull");
            int n = 0;
            while (extent > (2 << n) + 1e-7) n++;
            if (layer == n) {
                contact.move(area);
                return;
            }
            while (layers.size() <= n) layers.add(new CargoIndex<>(2 << layers.size()));
            if (contact != null) contact.remove();
            layer = n;
            contact = layers.get(n).track(value, area);
        }

        public void move(Box area) {
            if (contact == null) throw new IllegalStateException("Untracked body");
            update(area);
        }

        public void remove() {
            if (contact != null) contact.remove();
            contact = null;
        }
    }

    public Entry track(T value, Box area) { return new Entry(value, area); }

    /** Same early-out and candidate count semantics as CargoIndex. */
    public int visitUntil(Box area, Predicate<T> stop) {
        int examined = 0;
        for (int i = 0; i < layers.size(); ++i) {
            int count = layers.get(i).visitUntil(area, stop);
            if (count < 0) return -1;
            examined += count;
        }
        return examined;
    }
}
