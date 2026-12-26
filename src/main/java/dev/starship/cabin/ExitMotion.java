package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.Walker;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** One velocity hand-off, after the authoritative world position and before vanilla resumes walking. */
record ExitMotion(int ship, UUID id, int epoch, Vec3 feet, Vec3 velocity, Vec3 carried) implements CustomPacketPayload {
    private static final Type<ExitMotion> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "step_off"));
    private static final StreamCodec<FriendlyByteBuf, ExitMotion> CODEC = StreamCodec.of(
            (buf, m) -> {
                buf.writeVarInt(m.ship).writeUUID(m.id).writeVarInt(m.epoch);
                buf.writeVec3(m.feet);
                buf.writeVec3(m.velocity);
                buf.writeVec3(m.carried);
            },
            buf -> new ExitMotion(buf.readVarInt(), buf.readUUID(), buf.readVarInt(), buf.readVec3(),
                    buf.readVec3(), buf.readVec3()));

    @Override public Type<ExitMotion> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            var p = ctx.player();
            if (!(msg.velocity.lengthSqr() <= 16 && msg.carried.lengthSqr() <= 9 && msg.feet.lengthSqr() <= 2000)) return;
            if (p.level().getEntity(msg.ship) instanceof CabinEntity cabin && cabin.getUUID().equals(msg.id)
                    && cabin.epoch() == msg.epoch && !cabin.contains(p)
                    && (cabin.plan().opening != null || cabin.plan() == CabinPlan.DAYLIGHT)) {
                var local = new Point(msg.feet.x, msg.feet.y, msg.feet.z);
                var shown = asVec(cabin.pose().world(local));
                // A new position packet can be a transform ahead of the displayed ship. The displacement
                // to that position already includes part of the first step's carry. Count it only once.
                var correction = p.position().subtract(shown);
                double length = msg.carried.lengthSqr();
                double consumed = length < 1e-8 ? 0 : Math.clamp(correction.dot(msg.carried) / length, 0, 1);
                var remainder = msg.carried.scale(consumed);
                p.setDeltaMovement(msg.velocity.subtract(remainder));
                cabin.pendingCarry = remainder;
            }
        });
    }

    private static Vec3 asVec(Point p) { return new Vec3(p.x(), p.y(), p.z()); }

    static void send(CabinEntity ship, ServerPlayer player, Pose before, Walker.State state) {
        var after = ship.pose();
        var v = asVec(Gangway.departure(before, after, state));
        var carried = asVec(after.world(state.feet())).subtract(asVec(before.world(state.feet())));
        player.setDeltaMovement(v);
        PacketDistributor.sendToPlayer(player, new ExitMotion(ship.getId(), ship.getUUID(), ship.epoch(),
                asVec(state.feet()), v, carried));
    }
}
