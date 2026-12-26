package dev.starship.cabin;

import com.mojang.authlib.GameProfile;
import dev.starship.Starship;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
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
        bridgeLogin(level, false);
        bridgeLogin(level, true);
        System.out.println("Crew ownership verified: relog, stale leave, old ship destroyed, death, unload, "
                + "bridge rejoin both tick orders, stale dismount rejected");
    }

    // The player tick can run before or after the ship retires a disconnected pilot.
    private static void bridgeLogin(ServerLevel level, boolean immediate) {
        var ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -34, .5, 172, 0);
        check(ship.prepare(false, CabinPlan.GUNGNIR) && level.addFreshEntity(ship), "bridge spawn");
        var id = UUID.randomUUID();
        var old = player(level, id);
        var fresh = player(level, id);
        var chair = GungnirDeck.Chair.PORT;
        try {
            var at = ship.pose().world(chair.aisle());
            old.setPos(at.x(), at.y(), at.z());
            level.addNewPlayer(old);
            check(ship.joinAt(old, chair.aisle()), "bridge admission");
            claim(ship, old);
            var delayed = CabinInput.of(ship, old, ship.leg(), CabinInput.DISMOUNT, 90, 0, CabinInput.DRIVE, null);
            var saved = old.getPersistentData().getCompound(CrewReturn.SESSION).copy();
            check(saved.hasUUID("ship") && !saved.getBoolean("Pilot"), "seated save");
            // FakePlayer does not acknowledge the position packet sent when sitting down.
            var seated = ship.pose().world(chair.feet());
            fresh.setPos(seated.x(), seated.y(), seated.z());
            level.removePlayerImmediately(old, Entity.RemovalReason.DISCARDED);
            if (!immediate) ship.tick();
            fresh.getPersistentData().put(CrewReturn.SESSION, saved);
            level.addNewPlayer(fresh);
            CrewReturn.begin(fresh);
            if (immediate) {
                check(CrewReturn.tick(fresh) && CabinEntity.current(fresh) == null, "wait for old departure");
                check(!ship.joinAt(fresh, chair.aisle()), "contact overwrote a previous login");
                ship.tick();
            }
            check(!CrewReturn.tick(fresh) && CabinEntity.current(fresh) == ship && ship.session(fresh) != delayed.session(),
                    "restore on original ship");
            ship.leave(old, false);
            check(!ship.driving(fresh) && chair.aisle().equals(ship.feet(fresh)), "helm inherited in aisle");
            claim(ship, fresh);
            ship.input(old, delayed);
            ship.input(fresh, delayed);
            check(ship.driving(fresh) && !ship.driving(old), "old input released the new pilot");
        } finally {
            for (var p : List.of(old, fresh)) {
                ship.leave(p, false);
                if (!p.isRemoved()) level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            ship.discard();
        }
    }

    private static void claim(CabinEntity ship, FakePlayer p) {
        p.getInventory().setItem(8, new ItemStack(Starship.FLIGHT_KEY.get()));
        var hit = ship.look(p, 90, 10);
        check(GungnirDeck.chair(hit) == GungnirDeck.Chair.PORT, "chair in reach");
        ship.input(p, CabinInput.of(ship, p, 0, 0, 90, 10, CabinInput.USE, hit));
        check(ship.driving(p) && GungnirDeck.Chair.PORT.feet().equals(ship.feet(p)), "chair not available");
    }

    private static CabinEntity spawn(ServerLevel level, double z) {
        var ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, z, 0, 0);
        check(ship.prepare(false) && level.addFreshEntity(ship), "spawn");
        return ship;
    }

    private static FakePlayer player(ServerLevel level, UUID id) {
        return new FakePlayer(level, new GameProfile(id, "CrewReturn")) {
            @Override public boolean hasPermissions(int required) { return required <= 2; }
            @Override public boolean isCreative() { return true; }
        };
    }

    private static FakePlayer board(ServerLevel level, CabinEntity ship, UUID id) {
        var p = player(level, id);
        p.setPos(ship.position());
        level.addNewPlayer(p);
        check(ship.board(p) && ship.isPilot(p) && CabinEntity.current(p) == ship, "fresh pilot");
        return p;
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new IllegalStateException("Crew ownership: " + detail);
    }
}
