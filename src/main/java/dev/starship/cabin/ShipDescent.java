package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Only the short crossing of the departure hull needs special handling.
 * Gravity, steering, equipment, real terrain and impact are vanilla from the first step. */
public final class ShipDescent {
    private final UUID ship;
    private final int began;
    private final Vec3 start, hover;
    private final boolean throughHull;
    private double low;

    private ShipDescent(Player p, Release release) {
        ship = release.ship;
        began = p.tickCount;
        start = release.start;
        hover = release.hover;
        throughHull = release.throughHull;
        low = start.y;
    }

    /** Arm the local glass crossing before the roster change. The authoritative
     * vanilla position may arrive one frame later on a different network flush. */
    private record Release(UUID ship, Vec3 start, boolean throughHull, Vec3 hover) implements CustomPacketPayload {
        private static final Type<Release> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "release"));
        private static final StreamCodec<FriendlyByteBuf, Release> CODEC = StreamCodec.of(
                (b, m) -> {
                    b.writeUUID(m.ship);
                    b.writeVec3(m.start);
                    b.writeBoolean(m.throughHull);
                    b.writeNullable(m.hover, FriendlyByteBuf::writeVec3);
                },
                b -> new Release(b.readUUID(), b.readVec3(), b.readBoolean(), b.readNullable(FriendlyByteBuf::readVec3)));
        @Override public Type<Release> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN)
                .playToClient(Release.TYPE, Release.CODEC, (m, ctx) -> arm(ctx.player(), m));
    }

    private static void arm(Player p, Release release) {
        CabinColumns.of(p.level()).descents.put(p, new ShipDescent(p, release));
    }

    static void begin(CabinEntity ship, ServerPlayer p, Point out, boolean throughHull) {
        // Only a frozen high route has a known stationary hull at the exit.
        // Never leave an image behind for a passenger whose pilot flies on.
        Vec3 hover = null;
        if (ship.navigation() == NavMode.ARRIVAL) {
            var at = ship.navigationPose();
            if (ship.distanceToSqr(at.x(), at.y(), at.z()) > 192 * 192)
                hover = new Vec3(at.x(), at.y(), at.z());
        }
        var release = new Release(ship.getUUID(), new Vec3(out.x(), out.y(), out.z()), throughHull, hover);
        arm(p, release);
        PacketDistributor.sendToPlayer(p, release);
    }

    static void drop(CabinEntity ship, ServerPlayer p, Point at) {
        var out = ship.navigationPose().world(at);
        if (ship.navigation().overflight()) {
            // NeoForge's Entity.setPosRaw must resolve this exact column for
            // the teleport. Resolve it before releasing the roster, so a cold
            // chunk cannot leave the player falling at the old physical anchor.
            p.serverLevel().getChunk((int)Math.floor(out.x()) >> 4, (int)Math.floor(out.z()) >> 4);
        }
        ship.flight.navigation.disembarking(p.getUUID());
        begin(ship, p, out, true);
        ship.leave(p, false);
        if (p.getAbilities().flying) {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        // No inherited cruise velocity or downward kick. Start at the hatch,
        // preserve the player's current look, and let vanilla start the fall.
        p.setDeltaMovement(Vec3.ZERO);
        CabinEntity.teleportKeepingLook(p, out.x(), out.y(), out.z());
        p.serverLevel().getChunkSource().move(p);
        p.serverLevel().sendParticles(ParticleTypes.END_ROD, out.x(), out.y() + .35, out.z(),
                7, .32, .15, .32, .012);
    }

    public static Vec3 hovering(Player p, UUID id) {
        var d = CabinColumns.of(p.level()).descents.get(p);
        return d != null && id.equals(d.ship) && p.tickCount - d.began < 120 ? d.hover : null;
    }

    public static boolean recent(Player p, UUID id, int ticks) {
        var descent = CabinColumns.of(p.level()).descents.get(p);
        return descent != null && id.equals(descent.ship) && p.tickCount - descent.began < ticks;
    }

    /** 1.21.1 can count a long, unobstructed fall as floating even when
     * positions accepted by the server are falling by metres each tick. Only
     * count fresh downward progress, never a stationary or rising passenger. */
    public static boolean descending(ServerPlayer p) {
        var d = CabinColumns.of(p.level()).descents.get(p);
        if (d == null || p.onGround() || p.isInWaterOrBubble() || p.fallDistance < 1
                || p.getY() >= d.low - .25 || p.tickCount - d.began >= 240) return false;
        d.low = p.getY();
        return true;
    }

    static void tick(ServerPlayer p, CabinColumns columns) {
        if (columns.descents.isEmpty()) return;
        var d = columns.descents.get(p);
        if (d == null) return;
        int age = p.tickCount - d.began;
        if (age >= 240 || age > 2 && (p.onGround() || p.isInWaterOrBubble() || p.isPassenger()
                || p.getAbilities().flying || p.isFallFlying())) columns.descents.remove(p);
    }

    /** Never phase world blocks or unrelated hulls. End on clearing the belly. */
    static boolean clearing(CabinEntity ship, Player p) {
        var d = CabinColumns.of(p.level()).descents.get(p);
        return d != null && d.throughHull && ship.getUUID().equals(d.ship) && p.tickCount - d.began < 24
                && p.getY() <= d.start.y + .1 && p.getY() >= d.start.y - 6.5
                && Math.abs(p.getX() - d.start.x) < 2 && Math.abs(p.getZ() - d.start.z) < 2;
    }
}
