package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static dev.starship.space.cabin.Walker.*;
import static org.junit.jupiter.api.Assertions.*;

class MotionTest {
    private static final double EPS = 1e-7;
    private final Deck deck = new Deck();

    private Walker grounded(Point feet) {
        var walker = new Walker(feet);
        walker.step(deck, 0, 0);
        assertTrue(walker.supported());
        return walker;
    }

    @Test void hostFlightHoversClipsAndLosesLiftWhenRevoked() {
        class Host implements Footing.Sampler {
            boolean allowed = true;
            public Footing sample(Deck d, double x, double y, double z, boolean supported) { return Footing.PLAIN; }
            public double flyingSpeed() { return allowed ? .05 : 0; }
        }
        var host = new Host();
        var flight = grounded(new Point(0, 0, 0));
        flight.surfaces(host);
        for (int i = 0; i < 32; i++) {
            flight.step(deck, JUMP | FORWARD | SPRINT, 0);
            assertTrue(flight.fits(deck));
        }
        assertEquals(3 - HEIGHT, flight.feet().y(), EPS);
        assertEquals(4 - RADIUS, flight.feet().z(), EPS);
        for (int i = 0; i < 12; i++) flight.step(deck, 0, 0);
        assertEquals(3 - HEIGHT, flight.feet().y(), EPS);
        flight.step(deck, SNEAK, 0);
        assertTrue(flight.feet().y() < 3 - HEIGHT);
        assertFalse(flight.crouching());
        host.allowed = false;
        for (int i = 0; i < 14; i++) flight.step(deck, 0, 0);
        assertTrue(flight.supported());
        assertEquals(0, flight.feet().y(), EPS);
    }

    @Test void walkingDiagonallyDoesNotBeatSprintingOrWalkThroughACorner() {
        var straight = grounded(new Point(0, 0, -2));
        var diagonal = grounded(straight.feet());
        var running = grounded(straight.feet());
        for (int i = 0; i < 12; i++) {
            straight.step(deck, FORWARD, 0);
            diagonal.step(deck, FORWARD | RIGHT, 0);
            running.step(deck, FORWARD | SPRINT, 0);
        }
        // Minecraft damps straight input to .98; two full axes are normalized to unit length.
        double diagonalDistance = Math.hypot(diagonal.feet().x(), diagonal.feet().z() + 2);
        assertEquals((straight.feet().z() + 2) / .98, diagonalDistance, EPS);
        assertTrue(diagonalDistance < running.feet().z() + 2);
        assertEquals((straight.feet().z() + 2) * 1.3, running.feet().z() + 2, EPS);
        for (int i = 0; i < 80; i++) diagonal.step(deck, FORWARD | RIGHT, 0);
        assertEquals(-3.2, diagonal.feet().x(), EPS);
        assertEquals(3.7, diagonal.feet().z(), EPS);
    }

    @Test void momentumMatchesDryStoneWhenReleasingForwardOnTakeoff() {
        var body = grounded(new Point(0, 0, 0));
        for (int i = 0; i < 5; i++) body.step(deck, FORWARD, 0);
        var before = body.feet();
        body.step(deck, JUMP, 0);
        assertEquals(.42, body.feet().y(), EPS);
        assertEquals(.1121, body.feet().z() - before.z(), .0001);
        for (int i = 0; i < 30; i++) body.step(deck, 0, 0);
        assertTrue(body.supported());
        assertEquals(1.407672, body.feet().z(), .00001);
        assertEquals(0, body.state().vz());
    }

    @Test void slideAlongWallWithPartialLastStepAndNoGhostVelocity() {
        for (int z = -4; z < 4; z++) deck.set(new Cell(1, 0, z), 1);
        var body = grounded(new Point(0, 0, -1.5));
        for (int i = 0; i < 16; i++) body.step(deck, LEFT | FORWARD, 0);
        assertEquals(.2, body.feet().x(), EPS);
        assertTrue(body.feet().z() > .6);
        assertEquals(0, body.state().vx());
        for (int i = 0; i < 10; i++) body.step(deck, 0, 0);
        assertEquals(0, body.state().vz());
        body.step(deck, RIGHT, 0);
        assertEquals(.102, body.feet().x(), EPS);
    }

    @Test void crouchPreventsFallingAndRemovingSupportStillDropsYou() {
        var stone = new Cell(0, 0, 0);
        deck.set(stone, 1);
        var body = grounded(new Point(0, 1, .5));
        for (int i = 0; i < 60; i++) body.step(deck, FORWARD | SNEAK, 0);
        assertTrue(body.supported());
        assertTrue(body.feet().z() > 1.25 && body.feet().z() < 1.3);
        deck.set(stone, 0);
        for (int i = 0; i < 12; i++) body.step(deck, SNEAK, 0);
        assertEquals(0, body.feet().y(), EPS);
        assertTrue(body.supported());
    }

    @Test void fitUnderUpperSlabAndStandOnlyWhenClear() {
        var overhead = new Cell(0, 1, 0);
        deck.set(overhead, CellShape.prism(.5, 1));
        var body = grounded(new Point(0, 0, -.4));
        for (int i = 0; i < 10; i++) body.step(deck, FORWARD, 0);
        assertEquals(-.3, body.feet().z(), EPS);
        for (int i = 0; i < 10; i++) body.step(deck, FORWARD | SNEAK, 0);
        assertTrue(body.feet().z() > 0);
        body.step(deck, 0, 0);
        assertTrue(body.crouching() && body.fits(deck));
        for (int i = 0; i < 25; i++) body.step(deck, FORWARD, 0);
        assertFalse(body.crouching());
        assertTrue(body.fits(deck));
    }

    @Test void aCableMayBeTargetedWithoutProvidingSupport() {
        var wire = new Cell(0, 0, 0);
        deck.set(wire, new CellShape(List.of(), List.of(new Box(0, 0, .25, 1, .063, .75))));
        var feet = new Point(0, 0, .5);
        var walker = grounded(feet);
        assertTrue(walker.fits(deck));
        assertEquals(wire, deck.ray(new Point(0, 1.62, .5), 0, 90, 5).block());
        assertEquals(-1, deck.ray(new Point(0, 1.62, .85), 0, 90, 5).block().y());
    }

    @Test void upperSlabRayFindsItsRealUndersideAndPassesBelowIt() {
        deck.set(new Cell(0, 1, 0), CellShape.prism(.5, 1));
        var under = deck.ray(new Point(0, .75, .5), 0, -90, 5);
        assertEquals(1.5, under.contact().y(), EPS);
        assertEquals(new Cell(0, 0, 0), under.adjacent());
        assertNull(deck.ray(new Point(0, 1.42, -.2), 0, 0, 2));
    }

    @Test void cameraSweepStopsAtHullAndExactMachineOutlineFromBothSides() {
        var eye = new Point(0, 1.62, -1.5);
        assertEquals(2.36, deck.cameraDistance(eye, 0, 0, 4), EPS);
        assertEquals(4, deck.cameraDistance(eye, 180, 0, 4), EPS);
        assertEquals(1.24, deck.cameraDistance(eye, 90, 90, 4), EPS);
        deck.set(new Cell(0, 1, 0), CellShape.prism(.5, 1));
        assertEquals(1.36, deck.cameraDistance(eye, 180, 0, 4), EPS);
        assertEquals(4, deck.cameraDistance(new Point(0, 1.2, -1.5), 180, 0, 4), EPS);
        assertEquals(0, deck.cameraDistance(new Point(0, 1.62, .5), 90, 0, 4), EPS);
    }

    @Test void itemCannotTunnelThroughSubPixelShelf() {
        deck.set(new Cell(0, 0, 0), CellShape.prism(.49, .491));
        var item = Walker.item(new Point(0, 2.7, .5));
        for (int i = 0; i < 40; i++) item.step(deck, JUMP | FORWARD, 0);
        assertEquals(.491, item.feet().y(), EPS);
        assertTrue(item.supported() && item.fits(deck));
    }

    @Test void overlappingInputsDoNotGiveExtraSpeed() {
        var input = new MotionInbox();
        assertFalse(input.offer(0, 0, 0));
        assertFalse(input.offer(1, KEYS + 1, 0));
        assertFalse(input.offer(1, FORWARD, Float.NaN));
        for (int seq = 1; seq <= 1000; seq++) assertTrue(input.offer(seq, FORWARD, 45));
        assertEquals(MotionInbox.CAPACITY, input.pending());
        assertFalse(input.offer(999, FORWARD, 0));
        assertFalse(input.pending(996));
        assertFalse(input.pending(1001));
        assertTrue(input.pending(997));
        assertEquals(997, input.next().sequence());
        assertFalse(input.pending(997));
        assertEquals(997, input.acknowledged());
        input.reset();
        assertNull(input.next());
        assertTrue(input.offer(1, 0, 0));
    }

    @Test void clumpedFramesNeverSpendTheSameInputTwiceAndSilenceStillLands() {
        var server = grounded(new Point(0, 0, -1.5));
        var inbox = new MotionInbox();
        var client = new MotionPrediction(0, server.state());
        var reference = grounded(server.feet());
        for (int i = 1; i <= 24; i++) {
            int keys = i <= 12 ? FORWARD : BACK;
            int n = client.predict(deck, keys, 0);
            reference.step(deck, keys, 0);
            if (i == 8 || i == 16) {
                var before = server.state();
                inbox.advance(server, deck);
                assertEquals(before, server.state());
            }
            inbox.offer(n, keys, 0);
            inbox.advance(server, deck);
            client.reconcile(deck, inbox.acknowledged(), server.state());
            assertEquals(reference.state(), server.state());
            assertEquals(reference.state(), client.state());
        }
        inbox.offer(25, JUMP, 0);
        inbox.advance(server, deck);
        assertFalse(server.supported());
        for (int j = 0; j < 30; j++) inbox.advance(server, deck);
        assertTrue(server.supported());
        assertEquals(0, server.feet().y());
    }

    @Test void replayTwentyTicksOfDelayAroundCornersAndAJump() {
        deck.set(new Cell(1, 0, 1), .5);
        var server = grounded(new Point(0, 0, -1.5));
        var client = new MotionPrediction(0, server.state());
        var responses = new ArrayDeque<State>();
        var controls = new Random(7);
        for (int tick = 1; tick <= 500; tick++) {
            int keys = controls.nextInt(128);
            float yaw = controls.nextFloat() * 360 - 180;
            server.step(deck, keys, yaw);
            assertEquals(tick, client.predict(deck, keys, yaw));
            responses.add(server.state());
            if (tick > 20) client.reconcile(deck, tick - 20, responses.removeFirst());
            assertEquals(server.state(), client.state(), "tick " + tick);
            assertTrue(client.pending() <= 20);
        }
        client.reconcile(deck, 500, server.state());
        assertEquals(0, client.pending());
    }

    @Test void editsReconcileStalePredictionAndAStallHasABoundedCost() {
        var server = grounded(new Point(0, 0, -.4));
        var client = new MotionPrediction(0, server.state());
        for (int i = 1; i <= 5; i++) client.predict(deck, FORWARD, 0);
        deck.set(new Cell(0, 0, 0), 1);
        for (int i = 1; i <= 5; i++) server.step(deck, FORWARD, 0);
        client.replay(deck);
        assertEquals(server.state(), client.state());
        client.reconcile(deck, 5, server.state());
        for (int i = 6; i <= 300; i++) client.predict(deck, BACK, 0);
        assertTrue(client.pending() <= MotionPrediction.CAPACITY);
        client.reconcile(deck, 300, server.state());
        client.reconcile(deck, 299, new Walker(new Point(3, 0, 1)).state());
        assertEquals(server.state(), client.state());
        client.predict(deck, BACK, 0);
        assertTrue(client.state().feet().z() < server.feet().z());
    }
}
