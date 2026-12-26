package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A short-lived visibility mask. A click can predict one removal, never a write to the deck.
 * The server may still reject it, replace the block or acknowledge a different crew member first.
 */
public final class PendingBreaks {
    private static final int LIMIT = 16;
    private static final int TIMEOUT = 20;
    private record Attempt(int id, int epoch, int session, int tick) {}
    private final Map<Cell, Attempt> pending = new HashMap<>();

    public boolean any() { return !pending.isEmpty(); }
    public boolean hidden(Cell cell) { return any() && pending.containsKey(cell); }

    public boolean begin(Cell cell, int id, int epoch, int session, int tick) {
        return id > 0 && session != 0 && pending.size() < LIMIT
                && pending.putIfAbsent(cell, new Attempt(id, epoch, session, tick)) == null;
    }

    /** An edit of a different block at this cell supersedes the predicted removal. */
    public boolean changed(Cell cell) { return pending.remove(cell) != null; }

    public Cell reject(int id) {
        var it = pending.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (entry.getValue().id() != id) continue;
            var cell = entry.getKey();
            it.remove();
            return cell;
        }
        return null;
    }

    public void expire(int epoch, int session, int tick, Consumer<Cell> restore) {
        var it = pending.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var attempt = entry.getValue();
            if (attempt.epoch() == epoch && attempt.session() == session && tick - attempt.tick() < TIMEOUT) continue;
            var cell = entry.getKey();
            it.remove();
            restore.accept(cell);
        }
    }
}
