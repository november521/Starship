package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.RemoteMotion.Sample;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static dev.starship.space.cabin.Walker.*;
import static org.junit.jupiter.api.Assertions.*;

class RemoteMotionTest {
    private final Deck deck = new Deck();
    private final Walker body = new Walker(new Point(0, 0, -3));

    private Sample step(int keys) {
        body.step(deck, keys, 0);
        return new Sample(body.state(), 0, 0);
    }

    @Test void coalescedPacketsPlayTheExactTrajectoryAndStopWithoutFurtherTraffic() {
        var shown = new RemoteMotion(step(0));
        var trace = new ArrayList<Sample>();
        for (int i = 0; i < 24; i++) {
            int keys = i < 12 ? FORWARD | SPRINT : 0;
            var next = step(keys | (i == 4 ? JUMP : 0));
            if (trace.isEmpty() || !trace.getLast().equals(next)) trace.add(next);
        }
        int seen = 0;
        for (int i = 0; i <= trace.size(); i++) {
            if (i == 0 || i % 2 == 1) {
                for (int j = i; j < Math.min(i + (i == 0 ? 1 : 2), trace.size()); j++) {
                    assertTrue(shown.offer(trace.get(j)));
                    assertTrue(shown.offer(trace.get(j))); // ack-only update
                }
            }
            shown.advance();
            if (i > 0) assertEquals(trace.get(seen++), shown.shown());
        }
        shown.advance();
        assertEquals(trace.getLast(), shown.shown());
        assertEquals(0, shown.shown().state().vz());
        assertTrue(shown.shown().state().supported());
    }

    @Test void fivePosesArrivingTogetherAtTakeoffPreserveEveryJumpStep() {
        var shown = new RemoteMotion(step(FORWARD));
        var burst = new ArrayList<Sample>();
        for (int i = 0; i < 5; i++) burst.add(step(FORWARD | (i == 0 ? JUMP : 0)));
        for (var sample : burst) assertTrue(shown.offer(sample));
        for (var sample : burst) {
            double y = shown.shown().state().feet().y();
            shown.advance();
            assertEquals(sample, shown.shown());
            assertTrue(shown.shown().state().feet().y() - y <= .420001);
        }
        shown.advance();
        assertEquals(burst.getLast(), shown.shown());
    }

    @Test void aSingleStepShouldNeverBeStrandedOrInventExtraTravel() {
        var rest = step(0);
        var shown = new RemoteMotion(rest);
        var first = step(FORWARD);
        assertTrue(shown.offer(first));
        shown.advance();
        assertEquals(rest, shown.shown());
        shown.advance();
        assertEquals(first, shown.shown());
        for (int i = 0; i < 20; i++) shown.advance();
        assertEquals(first, shown.shown());
    }

    @Test void stanceAndLookChangesAtRestAreImmediate() {
        var shown = new RemoteMotion(step(0));
        var turn = new Sample(step(SNEAK).state(), 178, -13);
        assertTrue(shown.offer(turn));
        shown.advance();
        assertEquals(turn, shown.shown());
        var stand = step(0);
        assertTrue(shown.offer(stand));
        shown.advance();
        assertEquals(stand, shown.shown());
    }

    @Test void pendingPosesRespectEditsAndCrouchingHeightAndHaveAFixedBacklog() {
        var low = step(SNEAK);
        var shown = new RemoteMotion(low);
        var lintel = new Cell(0, 1, -3);
        deck.set(lintel, CellShape.prism(.5, 1));
        assertTrue(shown.fits(deck));
        deck.set(lintel, 0);
        assertTrue(shown.offer(step(0)));
        assertTrue(shown.offer(low));
        deck.set(lintel, CellShape.prism(.5, 1));
        assertFalse(shown.fits(deck)); // the middle standing pose is now obstructed
        deck.set(lintel, 0);
        assertTrue(shown.fits(deck));
        for (int i = 0; i < 4; i++) assertTrue(shown.offer(step(FORWARD)));
        assertFalse(shown.offer(step(FORWARD)));
    }
}
