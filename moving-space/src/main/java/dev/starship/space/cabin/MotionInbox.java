package dev.starship.space.cabin;

import java.util.ArrayDeque;

/** Reliable ordered inputs. Drain at most one per simulation tick even if several arrive together. */
public final class MotionInbox {
    public static final int CAPACITY = 4;
    private final ArrayDeque<Intent> queue = new ArrayDeque<>(CAPACITY);
    private int received, consumed, missed = 2, keys;
    public int appliedKeys() { return keys; }

    public record Intent(int sequence, int keys, float yaw) {
        public Intent {
            if (sequence <= 0 || (keys & ~Walker.KEYS) != 0 || !Float.isFinite(yaw))
                throw new IllegalArgumentException("Invalid movement input");
        }
    }

    public boolean offer(int sequence, int keys, float yaw) {
        if (sequence <= received || (keys & ~Walker.KEYS) != 0 || !Float.isFinite(yaw)) return false;
        if (queue.size() == CAPACITY) queue.removeFirst();
        queue.addLast(new Intent(sequence, keys, yaw));
        received = sequence;
        return true;
    }

    public Intent next() {
        var intent = queue.pollFirst();
        if (intent != null) {
            consumed = intent.sequence;
            keys = intent.keys;
        }
        return intent;
    }

    /**
     * The client already simulated every transmitted step. When two ticks of a TCP stream coalesce,
     * wait briefly for the next step instead of spending the preceding one twice. Gravity and friction
     * resume with neutral controls on prolonged silence. The ship still carries the player every tick.
     */
    public boolean advance(Walker body, Deck deck) {
        var intent = next();
        if (intent != null) {
            missed = 0;
            body.step(deck, intent.keys(), intent.yaw());
        } else if (missed < 2) {
            missed++;
            return false;
        } else {
            body.step(deck, 0, 0);
        }
        return true;
    }

    public int acknowledged() { return consumed; }
    public int pending() { return queue.size(); }

    public boolean pending(int sequence) {
        if (sequence <= consumed || sequence > received) return false;
        for (var intent : queue) if (intent.sequence() == sequence) return true;
        return false;
    }

    public void reset() {
        received = 0;
        consumed = keys = 0;
        missed = 2;
        queue.clear();
    }
}
