package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.MotionPrediction;
import dev.starship.space.cabin.RemoteMotion;
import dev.starship.space.cabin.Walker;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/** Client-only data with no references to Minecraft client classes. At most one predicted player per ship. */
final class CrewView {
    private Map<UUID, CrewDelta.Entry> roster = new HashMap<>();
    private final Map<UUID, RemoteMotion> remotes = new HashMap<>();
    private UUID local;
    private int session, epoch;
    private MotionPrediction prediction;

    void untrack(CabinEntity ship) {
        var owners = CabinColumns.of(ship.level()).occupants;
        for (var id : roster.keySet()) owners.remove(id, ship);
    }

    void accept(Deck deck, CrewDelta msg) {
        if (msg.epoch() != epoch) remotes.clear();
        // Another player joining must not interrupt a walk already in progress.
        var previous = roster;
        if (msg.full()) roster = new HashMap<>();
        for (var entry : msg.members()) {
            var id = entry.player();
            var remote = remotes.get(id);
            var prior = previous.get(id);
            if (remote != null && (prior == null || prior.session() != entry.session() || !remote.offer(sample(entry))))
                remotes.remove(id);
            roster.put(id, entry);
        }
        if (msg.full()) remotes.keySet().retainAll(roster.keySet());
        var self = roster.get(local);
        if (self == null || msg.epoch() != epoch || self.session() != session) {
            local = null;
            prediction = null;
        } else if (msg.members().contains(self)) {
            prediction.reconcile(deck, self.ack(), self.state());
        }
        epoch = msg.epoch();
    }

    void edited(Deck deck) {
        if (prediction != null) prediction.replay(deck);
        remotes.values().removeIf(remote -> !remote.fits(deck));
    }

    private static RemoteMotion.Sample sample(CrewDelta.Entry e) {
        return new RemoteMotion.Sample(e.state(), e.yaw(), e.pitch());
    }

    /** True resets both interpolation endpoints after re-tracking, an obstruction or a long stall. */
    boolean advanceRemote(Player p, boolean reset) {
        var id = p.getUUID();
        var remote = remotes.get(id);
        if (reset || remote == null) {
            remotes.put(id, new RemoteMotion(sample(roster.get(id))));
            return true;
        }
        remote.advance();
        return false;
    }

    boolean occupied(Cell cell, CellShape shape) {
        for (var entry : roster.values()) {
            var state = entry.player().equals(local) ? prediction.state() : entry.state();
            if (shape.intersects(cell, state.playerBounds())) return true;
            var remote = remotes.get(entry.player());
            if (remote != null && shape.intersects(cell, remote.shown().state().playerBounds())) return true;
        }
        return false;
    }

    float yaw(Player p) {
        var remote = remotes.get(p.getUUID());
        return remote == null ? roster.get(p.getUUID()).yaw() : remote.shown().yaw();
    }

    float pitch(Player p) {
        var remote = remotes.get(p.getUUID());
        return remote == null ? roster.get(p.getUUID()).pitch() : remote.shown().pitch();
    }

    boolean pilot(Player p) {
        var entry = roster.get(p.getUUID());
        return entry != null && entry.pilot();
    }

    int session(Player p) {
        var entry = roster.get(p.getUUID());
        return entry == null ? 0 : entry.session();
    }

    Walker.State state(Player p) {
        var entry = roster.get(p.getUUID());
        if (entry == null) return null;
        if (entry.player().equals(local)) return prediction.state();
        var remote = remotes.get(entry.player());
        return remote == null ? entry.state() : remote.shown().state();
    }

    int latest(Player p) {
        return p.getUUID().equals(local) ? prediction.latest() : 0;
    }

    int predict(CabinInterior interior, Player p, int keys, float yaw, int epoch) {
        var self = roster.get(p.getUUID());
        if (self == null || this.epoch != epoch) return 0;
        if (!self.player().equals(local)) {
            local = self.player();
            remotes.remove(local);
            session = self.session();
            prediction = new MotionPrediction(self.ack(), self.state());
            prediction.surfaces(new CabinFooting(interior, p));
        }
        return prediction.predict(interior.layout.deck, keys, yaw);
    }
}
