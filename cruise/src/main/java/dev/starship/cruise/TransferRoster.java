package dev.starship.cruise;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Snapshot membership, regardless of whether a player is standing or jumping. One instance per leg. */
public final class TransferRoster {
    private final Set<UUID> pending;
    private final int arrivalEpoch;
    private boolean committed;

    public TransferRoster(Set<UUID> occupants, int departureEpoch) {
        if (occupants.isEmpty() || occupants.stream().anyMatch(java.util.Objects::isNull)) throw new IllegalArgumentException("Missing crew");
        pending = new HashSet<>(occupants);
        arrivalEpoch = departureEpoch + 1;
    }

    public boolean unchanged(Set<UUID> current) { return !committed && pending.equals(current); }

    public void commit() {
        if (committed) throw new IllegalStateException("Already transferred");
        committed = true;
    }

    public void acknowledge(UUID occupant, int epoch) {
        if (committed && epoch == arrivalEpoch) pending.remove(occupant);
    }

    /** False means the trip must be abandoned before any physical motion. */
    public boolean disconnected(UUID occupant) {
        if (!committed) return false;
        pending.remove(occupant);
        return true;
    }

    public boolean complete() { return committed && pending.isEmpty(); }
}
