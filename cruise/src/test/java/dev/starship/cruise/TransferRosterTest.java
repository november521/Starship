package dev.starship.cruise;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TransferRosterTest {
    private final UUID pilot = new UUID(0, 1), jumper = new UUID(0, 2);
    private final Set<UUID> crew = new HashSet<>(Set.of(pilot, jumper));
    private final TransferRoster roster = new TransferRoster(crew, 7);

    @Test void changesBeforeDepartureInvalidateTheFrozenRoster() {
        assertTrue(roster.unchanged(crew));
        assertFalse(roster.disconnected(pilot));
        crew.remove(pilot);
        assertFalse(roster.unchanged(crew));
        crew.add(new UUID(0, 3));
        assertFalse(roster.unchanged(crew));
        assertThrows(IllegalArgumentException.class, () -> new TransferRoster(Set.of(), 7));
    }

    @Test void prematureStaleDuplicateAndForeignAcknowledgementsCannotFinishArrival() {
        roster.acknowledge(pilot, 8);
        roster.commit();
        roster.acknowledge(jumper, 8);
        roster.acknowledge(jumper, 8);
        roster.acknowledge(pilot, 7);
        roster.acknowledge(new UUID(0, 3), 8);
        assertFalse(roster.complete());
        roster.acknowledge(pilot, 8);
        assertTrue(roster.complete());
        assertThrows(IllegalStateException.class, roster::commit);
    }

    @Test void disconnectAfterCommitOnlyReleasesThatPlayer() {
        roster.commit();
        assertTrue(roster.disconnected(pilot));
        assertFalse(roster.complete());
        roster.acknowledge(jumper, 8);
        assertTrue(roster.complete());
    }
}
