package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static dev.starship.space.cabin.Walker.*;
import static org.junit.jupiter.api.Assertions.*;

class FootingTest {
    private static final Footing ICE = new Footing(.98, 1, 1, 0, false, Footing.Climb.NONE);
    private static final Footing SLOW = new Footing(.6, .4, .5, 0, false, Footing.Climb.NONE);
    private static final Footing SLIME = new Footing(.8, 1, 1, 1, true, Footing.Climb.NONE);
    private static final Footing LADDER = new Footing(.6, 1, 1, 0, false, Footing.Climb.LADDER);
    private final Deck deck = new Deck(SpaceSize.HANGAR);

    private Walker walker(Footing material, double y) {
        var body = new Walker(new Point(0, y, -.5));
        body.surfaces((d, a, b, c, s) -> material);
        return body;
    }

    @Test void supportFollowsTheContactEvenWhenTheCentreHangsOverEmptySpace() {
        var left = new Cell(0, 0, -1);
        var right = new Cell(1, 0, -1);
        deck.set(left, 1);
        assertEquals(left, deck.support(.79, 1, -.5, RADIUS));
        assertNull(deck.support(.80, 1, -.5, RADIUS));
        assertNull(deck.support(.7, 1.1, -.5, RADIUS));
        deck.set(right, 1);
        assertEquals(right, deck.support(.5, 1, -.5, RADIUS));
        assertEquals(left, deck.support(.49, 1, -.5, RADIUS));
        deck.set(right, .5);
        assertEquals(right, deck.support(1, .5, -.5, RADIUS));
        assertNull(deck.support(0, 0, 1, RADIUS));
    }

    @Test void fenceAndNeighbouringPagesCanSupplyTheSupportingFace() {
        var edge = new Cell(0, 0, 15);
        var post = new Box(.25, 0, .5, .75, 1.5, 1.125);
        deck.set(edge, new CellShape(List.of(post), List.of(post)));
        assertEquals(edge, deck.support(.1, 1.5, 16.35, RADIUS));
        assertNull(deck.support(.1, 1.5, 16.43, RADIUS));
        deck.set(edge, 0);
        assertNull(deck.support(.1, 1.5, 16.35, RADIUS));
    }

    @Test void accelerationAndMomentumBelongToTheSurfaceAtTakeoff() {
        var stone = walker(Footing.PLAIN, 0);
        var ice = walker(ICE, 0);
        stone.step(deck, FORWARD, 0);
        ice.step(deck, FORWARD, 0);
        assertTrue(ice.state().vz() < stone.state().vz());
        double speed = ice.state().vz();
        ice.step(deck, JUMP, 0);
        assertEquals(speed * .98 * .91, ice.state().vz(), 1e-8);
        ice.step(deck, 0, 0);
        assertEquals(speed * .98 * .91 * .91, ice.state().vz(), 1e-8);
        for (int i = 0; i < 10; i++) stone.step(deck, 0, 0);
        assertEquals(0, stone.state().vz());
        assertTrue(ice.state().vz() > 0);
    }

    @Test void slowBlockActsOnArrivalAndAffectsTheNextJump() {
        var body = walker(Footing.PLAIN, 0);
        body.surfaces((d,x,y,z,s) -> z > -.45 ? SLOW : Footing.PLAIN);
        body.step(deck, FORWARD, 0);
        assertEquals(.098 * .6 * .91 * .4, body.state().vz(), 1e-8);
        body.step(deck, JUMP, 0);
        assertEquals(.21, body.feet().y(), 1e-8);
    }

    @Test void crouchingSuppressesBounceAndAnUpwardHeadHitNeverRebounds() {
        var normal = walker(SLIME, 2);
        var soft = walker(SLIME, 2);
        boolean bounced = false;
        for (int i = 0; i < 40; i++) {
            normal.step(deck, 0, 0);
            soft.step(deck, SNEAK, 0);
            bounced |= normal.state().vy() > .1;
            assertTrue(soft.state().vy() <= 0);
        }
        assertTrue(bounced);
        assertTrue(soft.supported());
        deck.set(new Cell(0, 2, -1), 1);
        var ceiling = walker(SLIME, 0);
        ceiling.step(deck, JUMP, 0);
        assertTrue(ceiling.state().vy() < 0);
    }

    @Test void ladderSupportsClimbingHoldingAndReleasing() {
        var ladder = walker(LADDER, 0);
        for (int i = 0; i < 20; i++) ladder.step(deck, JUMP, 0);
        assertTrue(ladder.feet().y() > 2);
        ladder.step(deck, 0, 0);
        ladder.step(deck, SNEAK, 0);
        double at = ladder.feet().y();
        for (int i = 0; i < 8; i++) ladder.step(deck, SNEAK, 0);
        assertEquals(at, ladder.feet().y(), 1e-8);
        for (int i = 0; i < 12; i++) {
            double before = ladder.feet().y();
            ladder.step(deck, 0, 0);
            assertTrue(before - ladder.feet().y() <= .150001);
        }
        assertTrue(ladder.feet().y() < at - 1);
    }

    @Test void missedLadderInputFallsBackToGravityThenReconcilesWithoutDuplicatingKeys() {
        for (int y = 0; y < 6; y++) deck.set(new Cell(0, y, 0), 1);
        var server = walker(LADDER, 0);
        var client = new MotionPrediction(0, server.state());
        client.surfaces((d, x, y, z, grounded) -> LADDER);
        var inbox = new MotionInbox();
        for (int i = 1; i <= 20; i++) {
            assertTrue(inbox.offer(client.predict(deck, FORWARD, 0), FORWARD, 0));
            assertTrue(inbox.advance(server, deck));
            client.reconcile(deck, inbox.acknowledged(), server.state());
        }
        assertEquals(.1176, server.state().vy(), 1e-8);
        var before = server.state();
        assertFalse(inbox.advance(server, deck));
        assertFalse(inbox.advance(server, deck));
        assertEquals(before, server.state());
        assertTrue(inbox.advance(server, deck));
        assertEquals(.036848, server.state().vy(), 1e-8);
        assertEquals(20, inbox.acknowledged());
        int next = client.predict(deck, FORWARD, 0);
        client.reconcile(deck, inbox.acknowledged(), server.state());
        assertEquals(1, client.pending());
        assertTrue(inbox.offer(next, FORWARD, 0));
        assertTrue(inbox.advance(server, deck));
        assertEquals(client.state(), server.state());
        assertEquals(before.feet().y() + .1176 + .036848, server.feet().y(), 1e-8);
        client.reconcile(deck, inbox.acknowledged(), server.state());
        assertEquals(0, client.pending());
        assertEquals(server.state(), client.state());
    }

    @Test void replacingTheIceReplaysOnlyUnacknowledgedKeys() {
        var server = walker(Footing.PLAIN, 0);
        var changed = new AtomicBoolean();
        Footing.Sampler sampler = (d,x,y,z,g) -> changed.get() ? ICE : Footing.PLAIN;
        server.surfaces(sampler);
        var client = new MotionPrediction(0, server.state());
        client.surfaces(sampler);
        for (int i = 1; i <= 6; i++) client.predict(deck, FORWARD, 0);
        server.step(deck, FORWARD, 0);
        client.reconcile(deck, 1, server.state());
        var before = client.state();
        changed.set(true);
        client.replay(deck);
        for (int i = 2; i <= 6; i++) server.step(deck, FORWARD, 0);
        assertNotEquals(before, client.state());
        assertEquals(server.state(), client.state());
        assertEquals(5, client.pending());
    }

    @Test void highModFactorsStayWithinTheCrewVelocityRange() {
        var body = walker(new Footing(.6, 1000, 1000, 0, false, Footing.Climb.NONE), 0);
        for (int i = 0; i < 12; i++) {
            body.step(deck, FORWARD | JUMP, 0);
            var s = body.state();
            assertTrue(Math.abs(s.vx()) <= 1 && Math.abs(s.vy()) <= 1 && Math.abs(s.vz()) <= 1);
            assertTrue(body.fits(deck));
        }
    }

    @Test void nonFiniteMaterialPropertiesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Footing(0,1,1,0,false,Footing.Climb.NONE));
        assertThrows(IllegalArgumentException.class, () -> new Footing(.6,1,Double.NaN,0,false,Footing.Climb.NONE));
        assertThrows(IllegalArgumentException.class, () -> new Footing(.6,1,1,1.1,false,Footing.Climb.NONE));
    }
}
