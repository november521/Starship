package dev.starship.core;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.FlightLimits;
import dev.starship.core.flight.Flight;
import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightTest {
    private static final FlightLimits LIMITS = DaylightSpec.INSTANCE.limits();

    @Test void headingWrapAndMinecraftAxes() {
        Flight turn = new Flight(0, 0, 16);
        assertEquals(-179.3, turn.advance(new Pose(0, 0, 0, 179.9)).yaw(), 1e-8);
        assertEquals(-0.5, new Flight(10, 0, 0).advance(new Pose(0, 0, 0, 90)).x(), 1e-8);
    }

    @Test void ratesClampAndCoastDown() {
        Flight flight = Flight.STOP;
        for (int i = 0; i < 100; i++) {
            flight = flight.step(Keys.FORWARD | Keys.UP | Keys.RIGHT, LIMITS);
        }
        assertEquals(new Flight(14, 6, 16), flight);
        assertEquals(Flight.STOP, flight.step(Keys.BRAKE | Keys.UP, LIMITS));
        for (int i = 0; i < 100; i++) flight = flight.step(0, LIMITS);
        assertEquals(Flight.STOP, flight);
        for (int i = 0; i < 100; i++) flight = flight.step(Keys.BACK | Keys.DOWN | Keys.LEFT, LIMITS);
        assertEquals(new Flight(-5, -6, -16), flight);
    }

    @Test void oppositeKeysCancelAndUnknownBitsDoNothing() {
        assertEquals(Flight.STOP, Flight.STOP.step(255 ^ Keys.BRAKE, LIMITS));
    }
}
