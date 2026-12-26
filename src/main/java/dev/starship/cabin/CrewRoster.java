package dev.starship.cabin;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/** Server-side crew in boarding order. Only this roster changes its ship's occupant index. */
final class CrewRoster {
    private final CabinEntity ship;
    private final LinkedHashMap<UUID, CrewSession> sessions = new LinkedHashMap<>();
    private final Map<UUID, CrewSession> view = Collections.unmodifiableMap(sessions);
    private UUID pilot;

    CrewRoster(CabinEntity ship) {
        this.ship = ship;
    }

    int size() { return sessions.size(); }
    boolean isEmpty() { return sessions.isEmpty(); }

    // Live read-only views. A tick that can detach passengers takes its own snapshot.
    Collection<CrewSession> members() { return view.values(); }
    Set<UUID> ids() { return view.keySet(); }

    CrewSession get(UUID id) { return sessions.get(id); }

    /** A disconnect for a previous player object must not affect the new login. */
    CrewSession get(Player player) {
        var session = get(player.getUUID());
        return session != null && session.player == player ? session : null;
    }

    boolean hasPilot() { return pilot != null; }

    boolean isPilot(Player player) {
        return player.getUUID().equals(pilot) && get(player) != null;
    }

    boolean claim(CrewSession session) {
        if (hasPilot() || get(session.player) != session) return false;
        pilot = session.player.getUUID();
        return true;
    }

    void release(CrewSession session) {
        if (session.player.getUUID().equals(pilot) && get(session.player) == session) pilot = null;
    }

    void promoteFirst() {
        if (!hasPilot() && !isEmpty()) pilot = sessions.firstEntry().getKey();
    }

    /** Called only after the ship has reserved its room address. */
    void attach(CrewSession session, boolean requestHelm) {
        var id = session.player.getUUID();
        sessions.put(id, session);
        CabinColumns.of(ship.level()).occupants.put(id, ship);
        if (requestHelm) claim(session);
    }

    /** Returns whether the pilot left. Flight shutdown and succession are ordered by the ship. */
    boolean detach(CrewSession session) {
        var id = session.player.getUUID();
        if (!sessions.remove(id, session)) return false;
        CabinColumns.of(ship.level()).occupants.remove(id, ship);
        if (!id.equals(pilot)) return false;
        pilot = null;
        return true;
    }

    /** Unloading only drops this ship's lookup entries. Destruction still runs the normal leave path. */
    void untrack() {
        var occupants = CabinColumns.of(ship.level()).occupants;
        for (var id : sessions.keySet()) occupants.remove(id, ship);
    }
}
