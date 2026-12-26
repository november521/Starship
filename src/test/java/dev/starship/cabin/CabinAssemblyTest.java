package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CabinAssemblyTest {
    private static final UUID SHIP = new UUID(12, 34);
    private static final CabinPlan PLAN = CabinPlan.DAYLIGHT;
    // Assembly only handles page headers. Leave the registry-dependent cell payload opaque here.
    private static final List<CabinDelta.Change> CELLS = List.of(
            new CabinDelta.Change(new Cell(2, 0, -9), null, null),
            new CabinDelta.Change(new Cell(2, 0, -8), null, null),
            new CabinDelta.Change(new Cell(2, 0, -7), null, null));
    private final CabinDelta.Assembly assembly = new CabinDelta.Assembly();

    private static CabinDelta page(int offset, int count, boolean reset) {
        return new CabinDelta(7, SHIP, 4, PLAN, 11, reset, offset, 3, CELLS.subList(offset, offset + count));
    }

    @Test void fullAndIncrementalViewsOnlyAppearAfterTheirLastPage() {
        for (boolean reset : new boolean[]{true, false}) {
            assertNull(assembly.append(page(0, 1, reset)));
            assertNull(assembly.append(page(1, 1, reset)));
            assertEquals(CELLS, assembly.append(page(2, 1, reset)));
            assertNull(assembly.append(page(2, 1, reset)));
            assertEquals(CELLS, assembly.append(page(0, 3, reset)));
        }
    }

    @Test void resetAbandonsPreviousPagesEvenWhenTheNewShipIsEmpty() {
        assertNull(assembly.append(page(0, 2, false)));
        var empty = new CabinDelta(8, new UUID(12, 35), -1, CabinPlan.GUNGNIR, 0, true, 0, 0, List.of());
        assertEquals(List.of(), assembly.append(empty));
        assertNull(assembly.append(page(2, 1, false)));
    }

    @Test void outOfOrderDuplicateAndMismatchedPagesDiscardThePartialView() {
        var tail = CELLS.subList(2, 3);
        for (var bad : List.of(
                page(1, 1, true),
                new CabinDelta(8, SHIP, 4, PLAN, 11, true, 2, 3, tail),
                new CabinDelta(7, new UUID(12, 35), 4, PLAN, 11, true, 2, 3, tail),
                new CabinDelta(7, SHIP, 5, PLAN, 11, true, 2, 3, tail),
                new CabinDelta(7, SHIP, 4, CabinPlan.GUNGNIR, 11, true, 2, 3, tail),
                new CabinDelta(7, SHIP, 4, PLAN, 12, true, 2, 3, tail),
                new CabinDelta(7, SHIP, 4, PLAN, 11, false, 2, 3, tail),
                new CabinDelta(7, SHIP, 4, PLAN, 11, true, 2, 4, tail))) {
            assertNull(assembly.append(page(0, 2, true)));
            assertNull(assembly.append(bad), bad::toString);
            assertNull(assembly.append(page(2, 1, true)), bad::toString);
        }
        assertNull(assembly.append(page(0, 1, true)));
        assertNull(assembly.append(page(2, 1, true)));
        assertNull(assembly.append(page(1, 2, true)));
        assertEquals(CELLS, assembly.append(page(0, 3, true)));
    }

    @Test void savedAndNetworkPlanIdsStayStable() {
        var plans = List.of(CabinPlan.TRIAL, CabinPlan.HANGAR, CabinPlan.DOCK,
                CabinPlan.OPEN_HANGAR, CabinPlan.GUNGNIR, CabinPlan.DAYLIGHT);
        for (int id = 0; id < plans.size(); id++) {
            assertEquals(id, plans.get(id).id);
            assertSame(plans.get(id), CabinPlan.byId(id));
        }
        assertNull(CabinPlan.byId(-1));
        assertNull(CabinPlan.byId(255));
    }
}
