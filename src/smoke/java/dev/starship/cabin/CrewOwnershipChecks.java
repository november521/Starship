package dev.starship.cabin;

import com.mojang.authlib.GameProfile;
import dev.starship.Starship;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Exercise the real occupant index, including cleanup arriving after a new login. */
final class CrewOwnershipChecks {
    private CrewOwnershipChecks() {}

    static void verify(ServerLevel level) {
        var players = new ArrayList<FakePlayer>();
        var ships = new ArrayList<CabinEntity>();
        var id = UUID.randomUUID();
        var owners = CabinColumns.of(level).occupants;
        try {
            var old = spawn(level, -24.5);
            ships.add(old);
            var live = spawn(level, -44.5);
            ships.add(live);
            var previous = board(level, old, id);
            players.add(previous);
            level.removePlayerImmediately(previous, Entity.RemovalReason.DISCARDED);
            var active = board(level, live, id);
            players.add(active);
            int session = live.session(active);
            check(session != 0 && live.session(previous) == 0 && live.motion(previous) == null
                    && !live.isPilot(previous) && CabinEntity.current(previous) == null, "old login");
            live.leave(previous, false);
            old.discard();
            check(!old.contains(previous) && owners.get(id) == live && CabinEntity.current(active) == live
                    && live.session(active) == session && live.isPilot(active), "late leave or destroyed old ship");

            active.setHealth(0);
            live.tick();
            check(!live.contains(active) && !owners.containsKey(id), "dead pilot");
            level.removePlayerImmediately(active, Entity.RemovalReason.KILLED);

            var finalPilot = board(level, live, id);
            players.add(finalPilot);
            live.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            check(!owners.containsKey(id) && CabinEntity.current(finalPilot) == null, "unload");
        } finally {
            for (var ship : ships) if (!ship.isRemoved()) ship.discard();
            for (var p : players) if (!p.isRemoved())
                p.serverLevel().removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
        }
        System.out.println("Crew ownership verified: relog, stale leave, old ship destroyed, death, unload");
    }

    private static CabinEntity spawn(ServerLevel level, double z) {
        var ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, z, 0, 0);
        check(ship.prepare(false) && level.addFreshEntity(ship), "spawn");
        return ship;
    }

    private static FakePlayer board(ServerLevel level, CabinEntity ship, UUID id) {
        var p = new FakePlayer(level, new GameProfile(id, "CrewReturn")) {
            @Override public boolean hasPermissions(int required) { return required <= 2; }
            @Override public boolean isCreative() { return true; }
        };
        p.setPos(ship.position());
        level.addNewPlayer(p);
        check(ship.board(p) && ship.isPilot(p) && CabinEntity.current(p) == ship, "fresh pilot");
        return p;
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new IllegalStateException("Crew ownership: " + detail);
    }
}
