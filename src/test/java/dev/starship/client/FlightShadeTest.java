package dev.starship.client;

import dev.starship.core.geometry.Box;
import dev.starship.space.cabin.RoofProfile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightShadeTest {
    private static final Box HULL = new Box(-60, -3, -12, 60, 21, 12);
    private static final RoofProfile ROOF = new RoofProfile(HULL, Stream.of(HULL));

    private static FlightShade sun(double angle) {
        return new FlightShade(ROOF, 0, angle, 1, 0, true);
    }

    @Test void afternoonShadowMovesByTheActualVerticalGap() {
        var after = sun(Math.PI / 4);
        assertEquals(1, after.light(0, 0, 260));
        assertEquals(1, after.light(98, 0, 260));
        assertTrue(after.light(260, 0, 260) < .92);
        assertEquals(1, after.light(260, 0, 100));
        assertTrue(sun(-Math.PI / 4).light(-260, 0, 260) < .92);
    }

    @Test void hullFootprintRotatesAndDoesNotGrowWithAltitude() {
        var noon = sun(0);
        var across = new FlightShade(ROOF, 90, 0, 1, 0, false);
        assertTrue(noon.light(40, 0, 240) < 1);
        assertEquals(1, noon.light(0, 40, 240));
        assertEquals(1, across.light(40, 0, 240));
        assertEquals(noon.light(40, 0, 240), across.light(0, 40, 240), 1e-6);
        for (double gap : new double[]{40, 200, 270, 1100}) {
            assertEquals(1, noon.light(80, 0, gap));
            assertEquals(1, noon.light(0, 35, gap));
        }
        assertTrue(noon.light(0, 0, 240) > noon.light(0, 0, 50));
        assertTrue(noon.light(0, 0, 240) < noon.light(0, 12, 240));
        assertTrue(noon.light(0, 12, 240) < 1);
    }

    @Test void noSpuriousShadowsAtDuskInRainOrAboveTheHull() {
        for (double a : new double[]{Math.PI / 2, Math.PI, -Math.PI / 2}) {
            assertEquals(1, sun(a).light(0, 0, 256));
            assertEquals(1, sun(a).light(640, 0, 256));
        }
        assertEquals(1, new FlightShade(ROOF, 0, 0, 1, 1, false).light(0, 0, 256));
        assertEquals(1, sun(0).light(0, 0, -10));
    }

    @Test void nearTheGroundTheHandoffFitsInsideTheFirstLoadedChunks() {
        assertEquals(0, FlightShade.coverage(.5f, 0, 30));
        assertEquals(.5f, FlightShade.coverage(.5f, 6.75, 30));
        assertEquals(1, FlightShade.coverage(.5f, 16, 30));
        assertEquals(.5f, FlightShade.coverage(.25f, 16, 30));
        assertEquals(0, FlightShade.coverage(0, 16, -1));
        assertEquals(1, FlightShade.coverage(1, 0, -1));
    }

    @Test void fallingRevealsTheLandingSiteBeforeTheHorizon() {
        for (int radius : new int[]{0, 18, 55, 80, 260, 1650}) {
            assertEquals(1, FlightShade.coverage(1, radius));
            assertEquals(0, FlightShade.coverage(0, radius));
            for (int i = 1; i <= 20; i++) {
                float blend = i * .05f;
                float alpha = FlightShade.coverage(blend, radius);
                assertTrue(alpha >= FlightShade.coverage(blend - .05f, radius));
                assertTrue(alpha <= FlightShade.coverage(blend, radius + 1));
            }
        }
        assertEquals(0, FlightShade.coverage(.5f, 0));
        assertEquals(.5f, FlightShade.coverage(.5f, 40));
        assertEquals(1, FlightShade.coverage(.5f, 80));
    }

    @Test void distantGroundTracksDaylightAndFadesToSky() {
        for (boolean shader : new boolean[]{true, false}) {
            var noon = new FlightShade(ROOF, 0, 0, 1, 0, shader);
            var moon = new FlightShade(ROOF, 0, Math.PI, .2f, 0, shader);
            int brightest = noon.colour(0xffffff, 1.12f, 0, 0);
            assertEquals(0, brightest >>> 24);
            assertTrue(moon.colour(0xffffff, 1.12f, 0, 0) < brightest / 2);
            assertEquals(noon.colour(0, .2f, 0x91baca, 1), noon.colour(0xffffff, 1, 0x91baca, 1));
        }
    }
}
