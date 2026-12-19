package dev.starship.network;

import dev.starship.Starship;
import dev.starship.core.controls.Keys;
import dev.starship.ship.ShipEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Client intentions only. Authority and targeting are resolved on the server thread. */
public final class ShipProtocol {
    public static final String VERSION = "1";

    public record Controls(int keys) implements CustomPacketPayload {
        static final Type<Controls> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Starship.ID, "input"));
        static final StreamCodec<FriendlyByteBuf, Controls> CODEC = StreamCodec.of(
                (buf, msg) -> buf.writeByte(msg.keys), buf -> new Controls(buf.readUnsignedByte()));

        public Controls { keys &= Keys.MASK; }
        @Override public Type<Controls> type() { return TYPE; }
    }

    public record Edit(boolean place) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Starship.ID, "edit"));
        static final StreamCodec<FriendlyByteBuf, Edit> CODEC = StreamCodec.of(
                (buf, msg) -> buf.writeBoolean(msg.place), buf -> new Edit(buf.readBoolean()));

        @Override public Type<Edit> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(VERSION).executesOn(HandlerThread.MAIN);
        registrar.playToServer(Controls.TYPE, Controls.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && p.getVehicle() instanceof ShipEntity ship) {
                ship.input(p, msg.keys());
            }
        });
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && p.getVehicle() instanceof ShipEntity ship) {
                ship.edit(p, msg.place());
            }
        });
    }

    private ShipProtocol() {}
}
