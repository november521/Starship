package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrewRulesTest {
    @Test void lastPlaceFitsAndTheWireLimitIsNotASeatUpgrade() {
        assertEquals(8, CrewRules.MAX_MEMBERS);
        assertFalse(CrewRules.full(7));
        assertTrue(CrewRules.full(8));
        assertTrue(CrewRules.full(9));
        assertEquals(8, CrewDelta.LIMIT);
        assertTrue(CrewRules.MAX_MEMBERS <= CrewDelta.LIMIT);
    }

    @Test void daylightSearchReachesTheLastAislePositionButDoesNotExtendIt() {
        var preferred = new Point(1, 0, 11.5);
        var last = new Point(0, 0, 4.25);
        assertSame(preferred, DaylightDeck.bridgeExit(preferred, at -> true));
        assertEquals(last, DaylightDeck.bridgeExit(preferred, last::equals));
        assertSame(preferred, DaylightDeck.bridgeExit(preferred, at -> at.z() < last.z()));
        assertSame(preferred, DaylightDeck.bridgeExit(preferred, at -> false));
    }

    @Test void fullMiningDisplayStillUpdatesAndReusesAnExistingSlot() {
        var damage = new CabinDamage();
        for (int id = 1; id <= 9; ++id) damage.accept(crack(id, 1));
        assertEquals(8, damage.cracks().size());
        assertEquals(-1, damage.stageAt(cell(9)));
        damage.accept(crack(8, 7));
        assertEquals(7, damage.stageAt(cell(8)));
        damage.accept(crack(2, BreakDelta.CLEAR));
        damage.accept(crack(9, 3));
        assertEquals(-1, damage.stageAt(cell(2)));
        assertEquals(3, damage.stageAt(cell(9)));
        assertEquals(8, damage.cracks().size());
    }

    private static BreakDelta crack(int id, int stage) {
        return new BreakDelta(1, new UUID(1, 2), 0, id, cell(id), null, stage);
    }

    private static Cell cell(int id) { return new Cell(id, 0, 1); }
}
