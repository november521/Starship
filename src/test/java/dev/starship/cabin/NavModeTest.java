package dev.starship.cabin;

import java.util.Arrays;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NavModeTest {
    @Test void routeStateFitsBelowTheAutopilotBit() {
        assertEquals("MANUAL,TURN,CRUISE,TERRAIN,VIEW,BRAKING,STOPPING,CLIMB,HIGH,ARRIVAL,REJOIN,"
                        + "CHARGE,PREPARE,ENTRY,EXIT,SYNC",
                String.join(",", Arrays.stream(NavMode.values()).map(Enum::name).toList()));
        for (var mode : NavMode.values()) {
            int packed = (2560 << 5) | 16 | mode.ordinal();
            assertSame(mode, NavMode.of(packed & 15));
            assertEquals(2560, packed >>> 5);
            assertTrue((packed & 16) != 0);
        }
        assertEquals(NavMode.MANUAL, NavMode.of(-1));
        assertEquals(NavMode.MANUAL, NavMode.of(16));
    }

    @Test void overflightKeepsTheCabinLiveAndStopDoesNotCommitTwice() {
        var high = EnumSet.of(NavMode.HIGH, NavMode.ARRIVAL, NavMode.REJOIN);
        for (var mode : NavMode.values()) {
            assertEquals(high.contains(mode), mode.overflight());
            if (mode.overflight()) {
                assertTrue(mode.cruise());
                assertFalse(mode.jump());
                assertFalse(mode.stream());
                assertEquals(mode == NavMode.HIGH, mode.canStop());
            }
        }
        assertTrue(NavMode.CLIMB.canStop());
        assertTrue(NavMode.TURN.canStop());
        assertTrue(NavMode.CHARGE.jump());
        assertTrue(NavMode.SYNC.stream());
    }
}
