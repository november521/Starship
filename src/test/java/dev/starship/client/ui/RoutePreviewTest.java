package dev.starship.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RoutePreviewTest {
    @Test void compassUsesNorthZeroAndWrapsAcrossTheSeam() {
        assertEquals(0, RoutePreview.to(10, 10, 10, -10).bearing());
        assertEquals(90, RoutePreview.to(10, 10, 20, 10).bearing());
        assertEquals(180, RoutePreview.to(10, 10, 10, 20).bearing());
        assertEquals(270, RoutePreview.to(10, 10, -10, 10).bearing());
        assertEquals(315, RoutePreview.to(10, 10, 0, 0).bearing());
        assertEquals(0, RoutePreview.heading(179.9f));
        assertEquals("007°", RoutePreview.degrees(7));
    }

    @Test void obliqueMillionMetreLegUsesTheEnteredRangeRatherThanInvertingTheProjection() {
        for (int angle = -180; angle <= 180; angle++) {
            var p = RoutePreview.ahead(-28_000_000.5, 28_000_000.5, angle, "1000000");
            assertEquals(1_000_000, p.distance());
            assertTrue(p.cruise() && p.jump());
            assertEquals(RoutePreview.to(-28_000_000.5, 28_000_000.5, p.x(), p.z()).bearing(), p.bearing());
        }
    }

    @Test void cruiseAndJumpHaveIndependentLowerBounds() {
        assertFalse(RoutePreview.ahead(0, 0, 0, "7.99").cruise());
        var shortLeg = RoutePreview.ahead(0, 0, 0, "8");
        assertTrue(shortLeg.cruise());
        assertFalse(shortLeg.jump());
        assertFalse(RoutePreview.coordinates(0, 0, "127.99", "0").jump());
        assertTrue(RoutePreview.coordinates(0, 0, "-128", "0").jump());
        assertFalse(RoutePreview.ahead(0, 0, -33, "1000000.1").cruise());
    }

    @Test void incompleteFieldsAndNonfiniteValuesAreNotRoutes() {
        for (var bad : new String[]{"", "-", ".", "-.", "NaN", "Infinity", "1e800"}) {
            assertNull(RoutePreview.ahead(2, 5, -12, bad));
            assertNull(RoutePreview.coordinates(2, 5, "1", bad));
        }
        assertNull(RoutePreview.ahead(0, 0, 0, "-32"));
    }

    @Test void roundedPreviewNeverMakesAnInvalidLegLookEligible() {
        assertEquals("< 8", RoutePreview.ahead(0, 0, 0, "7.99").rangeLabel());
        assertEquals("< 128", RoutePreview.ahead(0, 0, 0, "127.99").rangeLabel());
        assertEquals("> 1000000", RoutePreview.ahead(0, 0, 0, "1000000.01").rangeLabel());
        assertEquals("128", RoutePreview.ahead(0, 0, 0, "128").rangeLabel());
    }

    @Test void signedTenthsAgreeAcrossViewsAndNeverPrintNegativeZero() {
        assertEquals("-45.3", RoutePreview.decimal(-45.25));
        assertEquals("45.3", RoutePreview.decimal(45.25));
        assertEquals("0.0", RoutePreview.decimal(-.04));
        assertEquals("-29999900.5", RoutePreview.decimal(-29999900.5));
    }
}
