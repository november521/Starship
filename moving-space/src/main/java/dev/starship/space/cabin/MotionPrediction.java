package dev.starship.space.cabin;

import dev.starship.space.cabin.MotionInbox.Intent;
import java.util.ArrayDeque;

/**
 * Local responsiveness without trusting a client position. Rebase on the last server step,
 * then simulate only newer input. Discard the preview across teleports, reboarding and long stalls.
 */
public final class MotionPrediction {
    public static final int CAPACITY = 32;
    private final ArrayDeque<Intent> pending = new ArrayDeque<>(CAPACITY);
    private final Walker body;
    private int sent, confirmed;
    private Walker.State authoritative;
    private boolean waiting;

    public MotionPrediction(int acknowledged, Walker.State state) {
        authoritative = state;
        confirmed = sent = acknowledged;
        body = new Walker(state.feet());
        body.restore(state);
    }

    public void surfaces(Footing.Sampler sampler) { body.surfaces(sampler); }

    public Walker.State state() { return body.state(); }
    public int pending() { return pending.size(); }
    public int latest() { return sent; }

    public int predict(Deck deck, int keys, float yaw) {
        var intent = new Intent(++sent, keys, yaw);
        if (!waiting && pending.size() == CAPACITY) {
            pending.clear();
            body.restore(authoritative);
            waiting = true;
        }
        if (!waiting) {
            pending.addLast(intent);
            body.step(deck, keys, yaw);
        }
        return sent;
    }

    public void reconcile(Deck deck, int acknowledged, Walker.State state) {
        if (acknowledged < confirmed) return;
        authoritative = state;
        confirmed = acknowledged;
        sent = Math.max(sent, confirmed);
        while (!pending.isEmpty() && pending.getFirst().sequence() <= confirmed) pending.removeFirst();
        if (waiting && sent - confirmed < CAPACITY / 2) waiting = false;
        replay(deck);
    }

    public void replay(Deck deck) {
        body.restore(authoritative);
        for (var intent : pending) body.step(deck, intent.keys(), intent.yaw());
    }
}
