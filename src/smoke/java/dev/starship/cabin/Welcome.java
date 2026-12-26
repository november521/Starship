package dev.starship.cabin;

import dev.starship.Starship;
import dev.starship.core.geometry.Point;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Simulate the player record arriving before its chunk entity, without altering chunk IO. */
public final class Welcome {
    private static final double HEIGHT = -34;
    private final ServerPlayer player;
    private final CabinEntity cabin;
    private CabinEntity transfer;
    private final Point feet = new Point(1, 0, -1.5);
    private final long start;
    private int holds;
    private double drop;

    public Welcome(ServerPlayer player) {
        this.player = player;
        var level = player.serverLevel();
        start = level.getGameTime();
        cabin = Starship.CABIN.get().create(level);
        cabin.moveTo(.5, HEIGHT, .5, 0, 0);
        check(cabin.prepareDock(player, CabinPlan.DOCK), "dock setup");
        await(cabin.getUUID());
    }

    private void check(boolean pass, String reason) {
        if (!pass) throw new IllegalStateException("Late ship " + (player.level().getGameTime() - start) + " " + reason
                + " player=" + player.position());
    }

    private void await(UUID id) {
        var at = cabin.pose().world(feet);
        player.connection.teleport(at.x(), at.y(), at.z(), 32, -6);
        player.connection.resetPosition();
        var data = CabinEntity.encode(feet);
        data.putUUID("ship", id);
        data.putBoolean("Pilot", true);
        data.putFloat("Yaw", 32);
        data.putFloat("Pitch", -6);
        player.getPersistentData().put(CrewReturn.SESSION, data);
        CrewReturn.begin(player);
        check(waiting(), "rejoin not armed");
    }

    private boolean waiting() { return CabinColumns.of(player.level()).returning.containsKey(player); }

    private void released() {
        check(!waiting() && CabinEntity.current(player) == null
                && !player.getPersistentData().contains(CrewReturn.SESSION), "stale link");
    }

    public int step() {
        int time = Math.toIntExact(player.level().getGameTime() - start);
        if (time >= 1 && time <= 56) {
            holds++;
            drop = Math.max(drop, HEIGHT - player.getY());
            check(waiting() && drop < .5 && player.fallDistance == 0, "waiting drift " + drop);
            if (time == 56) check(holds == 56 && player.serverLevel().addFreshEntity(cabin), "publish ship");
        }
        if (time >= 60 && time <= 95) {
            check(!waiting() && CabinEntity.current(player) == cabin && cabin.isPilot(player), "role");
            var at = cabin.feet(player);
            check(at.equals(feet) && player.getY() == HEIGHT, "feet " + at);
        }
        if (time == 96) {
            cabin.leave(player, false);
            cabin.discard();
            await(UUID.randomUUID());
        }
        if (time == 114) {
            check(waiting(), "early cancellation");
            player.connection.teleport(13, -59, 10, 0, 0);
            player.connection.resetPosition();
        }
        if (time == 135) {
            released();
            check(Math.abs(player.getX() - 13) < .01 && Math.abs(player.getZ() - 10) < .01, "teleport overwritten");
            await(UUID.randomUUID());
        }
        if (time == 228) check(waiting() && HEIGHT - player.getY() < .5, "premature timeout");
        if (time == 283) {
            released();
            check(player.getY() < -59, "permanent hold");
            var data = CabinEntity.encode(feet);
            data.putUUID("ship", UUID.randomUUID());
            data.putString("Dimension", "minecraft:the_nether");
            player.getPersistentData().put(CrewReturn.SESSION, data);
            CrewReturn.begin(player);
            released();
            data.remove("Dimension");
            data.putDouble("z", Double.NaN);
            player.getPersistentData().put(CrewReturn.SESSION, data);
            CrewReturn.begin(player);
            released();
        }
        return time;
    }

    /** Use an actual connection. A FakePlayer cannot receive NeoForge's dimension setup. */
    public UUID boardForTransfer() {
        var level = player.serverLevel();
        transfer = Starship.CABIN.get().create(level);
        transfer.moveTo(.5, HEIGHT, .5, 0, 0);
        check(transfer.prepare(false) && level.addFreshEntity(transfer) && transfer.board(player)
                && transfer.isPilot(player), "board before dimension change");
        return transfer.getUUID();
    }

    public void changeDimension() {
        check(CabinEntity.current(player) == transfer, "lost ship before change");
        player.teleportTo(player.serverLevel().getServer().getLevel(Level.NETHER), .5, 80, .5, 0, 0);
    }

    public boolean detached() {
        return player.level().dimension() == Level.NETHER && CabinEntity.current(player) == null
                && !transfer.contains(player) && !transfer.isPilot(player)
                && !CabinColumns.of(transfer.level()).occupants.containsKey(player.getUUID())
                && !player.getPersistentData().contains(CrewReturn.SESSION);
    }

    public UUID id() { return cabin.getUUID(); }
    public double drop() { return drop; }
}
