package dev.starship.cabin;

import com.mojang.authlib.GameProfile;
import dev.starship.Starship;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Run on the isolated workshop server. Real admission and pairing, no extra network clients. */
final class CrewCapacityChecks {
    private CrewCapacityChecks() {}

    static void verify(ServerLevel level) {
        var ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, 24.5, 0, 0);
        check(ship.prepare(false) && level.addFreshEntity(ship), "spawn");
        var players = new ArrayList<FakePlayer>();
        try {
            for (int i = 0; i < 9; i++) {
                var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Capacity" + i)) {
                    @Override public boolean hasPermissions(int required) { return required <= 2; }
                    @Override public boolean isCreative() { return true; }
                };
                p.setPos(ship.position());
                level.addNewPlayer(p);
                players.add(p);
                boolean expected = i < 8;
                check(ship.board(p) == expected && ship.contains(p) == expected, "admission " + i);
                check(CabinEntity.current(p) == (expected ? ship : null), "index " + i);
                check((ship.session(p) != 0) == expected, "session " + i);
            }
            verifyPairing(ship, players.subList(0, 8));
            var first = players.getFirst();
            ship.leave(first, false);
            check(CabinEntity.current(first) == null && !ship.contains(first), "removed pilot");
            check(ship.board(players.getLast()), "vacancy");
            verifyPairing(ship, players.subList(1, 9));
        } finally {
            for (var p : players) {
                ship.leave(p, false);
                level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            ship.discard();
        }
        System.out.println("Crew capacity verified: 8 admitted, ninth refused, pilot and vacancy reassigned");
    }

    private static void verifyPairing(CabinEntity ship, List<FakePlayer> expected) {
        var snapshots = new ArrayList<CrewDelta>();
        ship.sendPairingData(expected.getFirst(), msg -> {
            if (msg instanceof CrewDelta crew) snapshots.add(crew);
        });
        check(snapshots.size() == 1 && snapshots.getFirst().full(), "initial snapshot");
        var entries = snapshots.getFirst().members();
        check(entries.size() == expected.size(), "wrong roster size");
        for (int i = 0; i < expected.size(); ++i) {
            var p = expected.get(i);
            var entry = entries.get(i);
            check(p.getUUID().equals(entry.player()) && ship.session(p) == entry.session(), "order or session");
            check(entry.pilot() == (i == 0) && ship.isPilot(p) == entry.pilot(), "pilot");
        }
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new IllegalStateException("Crew capacity: " + detail);
    }
}
