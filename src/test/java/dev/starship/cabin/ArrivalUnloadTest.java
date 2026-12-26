package dev.starship.cabin;

import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArrivalUnloadTest {
    @Test void onlyTheArrivalLevelGetsAFiniteShutdownPass() {
        var a = new CabinColumns();
        var b = new CabinColumns();
        BooleanSupplier time = () -> true;
        assertSame(time, a.closingBudget(0, time));
        a.arriving(100);
        assertSame(time, b.closingBudget(101, time));
        var pass = a.closingBudget(120, time);
        int work = 0;
        while (work < 8192 && pass.getAsBoolean()) work++;
        assertTrue(work > 0 && work < 8192);
        assertTrue(a.closingBudget(120, time).getAsBoolean());
        assertFalse(a.closingBudget(120, () -> false).getAsBoolean());
        assertSame(time, a.closingBudget(1301, time));
    }
}
