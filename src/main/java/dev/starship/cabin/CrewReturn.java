package dev.starship.cabin;

import dev.starship.platform.ShipAccess;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** The player file can be read several ticks before the saved deck entity becomes available.
 * Only a real login opens this short rendezvous. No chunk loads or global searches.
 */
public final class CrewReturn {
    private final UUID ship;
    private final Vec3 anchor;
    private final long until;

    private CrewReturn(UUID ship, Vec3 anchor, long until) {
        this.ship = ship;
        this.anchor = anchor;
        this.until = until;
    }

    private static final int TIMEOUT = 100;
    static final String SESSION = "StarshipCabin";

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) begin(player);
    }

    static void begin(ServerPlayer player) {
        var data = player.getPersistentData();
        if (!data.contains(SESSION)) return;
        var tag = data.getCompound(SESSION);
        var level = player.serverLevel();
        if (!tag.hasUUID("ship") || !finite(tag, "x") || !finite(tag, "y") || !finite(tag, "z")
                || tag.contains("Dimension") && !level.dimension().location().toString().equals(tag.getString("Dimension"))
                || !eligible(player, tag) || player.isPassenger()) {
            data.remove(SESSION);
            return;
        }
        CabinColumns.of(level).returning.put(player, new CrewReturn(tag.getUUID("ship"), player.position(),
                level.getGameTime() + TIMEOUT));
    }

    private static boolean eligible(ServerPlayer player, CompoundTag tag) {
        // The actual ship rechecks this after loading. Preserve G0's trusted-login policy.
        boolean starship = tag.getBoolean("Gungnir") || tag.getBoolean("Daylight");
        return starship ? ShipAccess.passenger(player) : ShipAccess.aboard(player);
    }

    private static boolean finite(CompoundTag tag, String key) {
        return tag.contains(key, net.minecraft.nbt.Tag.TAG_ANY_NUMERIC) && Double.isFinite(tag.getDouble(key));
    }

    public static void leave(ServerPlayer player, Level level) {
        var columns = CabinColumns.of(level);
        columns.returning.remove(player);
        // A connection can close after this tick's entity pass. Neutralize thrust
        // immediately without removing the saved standing point needed on login.
        var ship = columns.occupants.get(player.getUUID());
        if (ship != null && ship.driving(player)) ship.flight.stop();
    }

    public static boolean tick(ServerPlayer player) {
        var columns = CabinColumns.of(player.level());
        var pending = columns.returning;
        if (pending.isEmpty()) return false;
        var recovery = pending.get(player);
        if (recovery == null) return false;
        if (CabinEntity.current(player) != null) {
            pending.remove(player);
            return false;
        }
        var data = player.getPersistentData();
        var tag = data.getCompound(SESSION);
        var level = player.serverLevel();
        if (tag.hasUUID("ship") && recovery.ship.equals(tag.getUUID("ship")) && eligible(player, tag)
                && !player.isPassenger() && level.getGameTime() < recovery.until && recovery.close(player)) {
            var entity = level.getEntity(recovery.ship);
            // The previous connection can still own a seat until the ship's next tick.
            // Reuse the bounded login wait so normal departure releases its pilot and slot first.
            if (entity == null || columns.occupants.get(player.getUUID()) == entity) {
                // The client is still running vanilla gravity. Correct only a small vertical fall.
                // A walk, an external teleport or a dimension change must end the wait.
                recovery.hold(player);
                return true;
            }
            if (tag.getBoolean("Gungnir") && !tag.getBoolean("D4Origin")) {
                tag.putDouble("y", tag.getDouble("y") + GungnirDeck.D3);
                tag.putBoolean("D4Origin", true);
            }
            if (entity instanceof CabinEntity cabin && cabin.nearby(player, 2)
                    && cabin.board(player, CabinEntity.decode(tag))) {
                pending.remove(player);
                return false;
            }
        }
        pending.remove(player);
        data.remove(SESSION);
        return false;
    }

    private boolean close(ServerPlayer player) {
        double dy = player.getY() - anchor.y;
        return dy > -2 && dy <= .01 && anchor.distanceToSqr(player.getX(), anchor.y, player.getZ()) < .04;
    }

    private void hold(ServerPlayer player) {
        player.resetFallDistance();
        if (anchor.y - player.getY() < .25) return;
        player.setDeltaMovement(Vec3.ZERO);
        player.connection.teleport(anchor.x, anchor.y, anchor.z, player.getYRot(), player.getXRot());
        player.connection.resetPosition();
    }
}
