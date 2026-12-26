package dev.starship.space.cabin;

import java.util.ArrayDeque;

/**
 * Play confirmed deck-relative poses in order, one per client tick. No inference from world
 * velocity (the ship can move while its crew stand still) and no extrapolation through walls.
 */
public final class RemoteMotion {
    // Two three-pose deliveries can arrive in the same client tick. Reserve both without
    // waiting for a full buffer. Larger stalls still rebase instead of accumulating more delay.
    private static final int LIMIT = 6;
    private final ArrayDeque<Sample> pending = new ArrayDeque<>(LIMIT);
    private Sample shown;
    private boolean prime;

    public record Sample(Walker.State state, float yaw, float pitch) {
        private boolean moving() {
            return !state.supported() || state.vx() != 0 || state.vy() != 0 || state.vz() != 0;
        }

        private boolean fits(Deck deck) {
            var at = state.feet();
            return deck.fits(at.x(), at.y(), at.z(), Walker.RADIUS,
                    state.crouching() ? Walker.CROUCH_HEIGHT : Walker.HEIGHT);
        }
    }

    public RemoteMotion(Sample initial) { shown = initial; }

    public Sample shown() { return shown; }

    /** False means the consumer fell too far behind. Rebase at the newest pose on its next tick. */
    public boolean offer(Sample next) {
        if (next.equals(pending.isEmpty() ? shown : pending.getLast())) return true;
        if (pending.size() == LIMIT) return false;
        if (pending.isEmpty()) prime = !shown.moving() && next.moving();
        pending.addLast(next);
        return true;
    }

    public void advance() {
        if (pending.isEmpty()) return;
        // Reserve one step at takeoff. Never leave a lone step, last turn or brake waiting for a packet.
        if (prime) {
            prime = false;
            if (pending.size() == 1) return;
        }
        shown = pending.removeFirst();
    }

    /** A newly placed block can invalidate old poses, even if the latest server pose is clear. */
    public boolean fits(Deck deck) {
        if (!shown.fits(deck)) return false;
        for (var sample : pending) if (!sample.fits(deck)) return false;
        return true;
    }
}
