package dev.starship.network;

import dev.starship.ship.ShipEntity;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** A readiness acknowledgement never supplies coordinates, a passenger list or a ship ID. */
public final class CruiseProtocol {
    public record Ready(UUID voyage) implements CustomPacketPayload {
        static final Type<Ready> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "cruise_ready"));
        static final StreamCodec<FriendlyByteBuf, Ready> CODEC = StreamCodec.of(
                (buf, msg) -> buf.writeUUID(msg.voyage), buf -> new Ready(buf.readUUID()));

        @Override public Type<Ready> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").executesOn(HandlerThread.MAIN).playToServer(Ready.TYPE, Ready.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && player.getVehicle() instanceof ShipEntity ship) {
                ship.cruiseReady(player, msg.voyage());
            }
        });
    }

    private CruiseProtocol() {}
}
