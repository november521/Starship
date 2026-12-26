package dev.starship.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConsoleLayoutTest {
    private static void contains(Rect parent, Rect child) {
        assertTrue(child.w() > 0 && child.h() > 0 && child.x() >= parent.x() && child.y() >= parent.y()
                && child.right() <= parent.right() && child.bottom() <= parent.bottom(),
                () -> child + " outside " + parent);
    }

    private static void ordered(Rect parent, Rect... rows) {
        int bottom = parent.y();
        for (Rect row : rows) {
            contains(parent, row);
            assertTrue(row.y() >= bottom);
            bottom = row.bottom();
        }
    }

    @Test void controlsStayClickableAtEveryBreakpointAndOddWidth() {
        for (int w = 320; w <= 640; w++) for (int h : List.of(240, 241, 254, 277, 282, 360, 720)) {
            var window = new Rect(0, 0, w, h);
            var layout = ConsoleLayout.fit(w, h);
            contains(window, layout.frame());
            ordered(layout.frame(), layout.header(), layout.main(), layout.footnote(), layout.actions());
            ordered(layout.main(), layout.location(), layout.editor(), layout.preview(), layout.speeds());
            assertTrue(layout.preview().h() >= 36);
            assertTrue(layout.main().w() >= 227);
            assertTrue(layout.actions().column(0, 3, 4).w() >= 73);
            assertTrue(layout.actions().column(0, 2, 5).w() >= 111);
            contains(layout.header(), layout.close());
            contains(layout.frame(), layout.rail());
            int last = layout.rail().y();
            for (int i = 0; i < 4; i++) {
                Rect tab=layout.tab(i,4);
                contains(layout.rail(), tab);
                assertEquals(last, tab.y());
                assertTrue(tab.w() >= 36 && tab.h() >= 44);
                last=tab.bottom();
            }
            assertEquals(layout.rail().bottom(),last);
            assertEquals(layout.actions().bottom(),last);
            assertTrue(layout.rail().right() < layout.main().x());
            if (layout.wide()) {
                contains(layout.frame(), layout.plot());
                assertEquals(layout.main().x(), layout.plot().right() + 10);
                assertTrue(layout.plot().w() >= 93);
                assertTrue(layout.rail().right() < layout.plot().x());
            }
        }
    }

    @Test void compactDropsOnlyThePlot() {
        var compact = ConsoleLayout.fit(320, 240);
        assertFalse(compact.wide());
        assertEquals(compact.header().right(), compact.main().right());
        assertTrue(compact.tab(3,4).h() >= 44);
        assertTrue(ConsoleLayout.fit(427, 240).wide());
        assertEquals(ConsoleLayout.fit(640, 360).frame().w(), ConsoleLayout.fit(1920, 1080).frame().w());
    }

    @Test void trialCabinUsesTheWholeControlSurfaceWithoutFlightPages() {
        for (int w : List.of(320, 427, 561, 1920)) {
            var trial=ConsoleLayout.fit(w,240,false);
            assertFalse(trial.wide());
            assertEquals(0,trial.rail().w());
            assertEquals(trial.header().w(),trial.main().w());
        }
    }

    @Test void equalColumnsConsumeEveryPixelIncludingRemainders() {
        for (int w = 100; w <= 476; w++) for (int count = 1; count <= 7; count++) {
            var strip = new Rect(17, 11, w, 22);
            int left = strip.x();
            for (int i = 0; i < count; i++) {
                var item = strip.column(i, count, 4);
                contains(strip, item);
                assertEquals(left, item.x());
                left = item.right() + 4;
            }
            assertEquals(strip.right(), left - 4);
        }
    }

    @Test void instrumentsLeaveRoomForAStatusLineAndTheReticle() {
        for (int width : List.of(320, 427, 480, 640, 854, 1280, 3440)) {
            var bar = FlightStrip.top(width);
            assertEquals(width / 2, bar.cx());
            contains(new Rect(0, 0, width, 240), bar);
            assertTrue(bar.bottom() + 21 < 60);
            assertTrue(bar.bottom() + 2 + 34 < 240 / 2 - 32);
        }
    }

    @Test void longKeysWrapAsIntactPairsAndBalanceByWidth() {
        int[] keys = {30, 30, 30, 56, 31};
        assertEquals(5, KeyLegend.wrapAfter(keys, 207));
        assertEquals(3, KeyLegend.wrapAfter(keys, 206));
        assertEquals(2, KeyLegend.wrapAfter(new int[]{109, 103, 65, 68, 63}, 286));
        assertEquals(1, KeyLegend.wrapAfter(new int[]{366}, 286));
        assertEquals(1, KeyLegend.wrapAfter(new int[]{293, 30, 30, 56, 31}, 286));
    }
}
