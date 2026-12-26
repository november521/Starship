package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CabinWireTest {
    @Test void protocol22IsXThenZThenYForAll97152Cells() {
        int index = 0;
        for (int y = 0; y < 22; y++) {
            for (int z = -32; z <= 31; z++) {
                for (int x = -34; x <= 34; x++) {
                    var cell = new Cell(x, y, z);
                    assertEquals(index, CabinWire.seatIndex(cell));
                    assertEquals(cell, CabinWire.seatCell(index));
                    assertEquals(index + 1, CabinInput.code(cell));
                    assertEquals(cell, CabinWire.fromHint(index + 1));
                    index++;
                }
            }
        }
        assertEquals(97152, index);
    }

    @Test void missingAndInvalidAddressesNeverWrapOntoTheDeck() {
        assertEquals(0, CabinWire.hint(null));
        for (var cell : new Cell[]{new Cell(-35, 0, 0), new Cell(35, 0, 0), new Cell(0, 22, 0),
                new Cell(0, -1, 0), new Cell(0, 0, -33), new Cell(0, 0, 32)}) {
            assertEquals(0, CabinWire.hint(cell));
            assertThrows(IllegalArgumentException.class, () -> CabinWire.seatIndex(cell));
        }
        assertNull(CabinWire.fromHint(0));
        assertNull(CabinWire.seatCell(97152));
        for (int bad : new int[]{Integer.MIN_VALUE, -1, 97153, Integer.MAX_VALUE}) {
            assertNull(CabinWire.seatCell(bad));
            assertNull(CabinWire.fromHint(bad));
        }
    }

    @Test void cargoAndFeetHaveDifferentHeightAllowancesAndBothIncludeTheGangway() {
        assertTrue(CabinWire.validFeet(new Point(-34.5, -1e-6, -33.3)));
        assertTrue(CabinWire.validFeet(new Point(34.5, 22 - 1.49, 32)));
        assertFalse(CabinWire.validFeet(new Point(0, 20.52, 0)));
        assertFalse(CabinWire.validFeet(new Point(0, -.0005, 0)));
        assertTrue(CabinWire.validCargo(34.5f, 22, 32));
        assertTrue(CabinWire.validCargo(-34.5f, -.0005f, -33.29f));
        assertFalse(CabinWire.validCargo(0, -.002f, 0));
        assertFalse(CabinWire.validCargo(0, 22.01f, 0));
        for (float bad : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, 35, -35}) {
            if (Float.isFinite(bad)) {
                assertFalse(CabinWire.validFeet(new Point(bad, 0, 0)));
                assertFalse(CabinWire.validFeet(new Point(0, bad, 0)));
                assertFalse(CabinWire.validFeet(new Point(0, 0, bad)));
            } else {
                assertThrows(IllegalArgumentException.class, () -> new Point(bad, 0, 0));
            }
            assertFalse(CabinWire.validCargo(bad, 0, 0));
            assertFalse(CabinWire.validCargo(0, bad, 0));
            assertFalse(CabinWire.validCargo(0, 0, bad));
        }
    }
}
