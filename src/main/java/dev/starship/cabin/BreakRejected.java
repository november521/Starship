package dev.starship.cabin;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Only a veto needs an extra reply. Successful edits already carry the authoritative state. */
record BreakRejected(int ship, int epoch, int session, int request) implements CustomPacketPayload {
    private static final Type<BreakRejected> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "break_rejected"));
    private static final StreamCodec<FriendlyByteBuf, BreakRejected> CODEC = StreamCodec.of(
            (buf, msg) -> buf.writeVarInt(msg.ship).writeVarInt(msg.epoch).writeInt(msg.session).writeVarInt(msg.request),
            buf -> new BreakRejected(buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readVarInt()));

    @Override public Type<BreakRejected> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            var player = ctx.player();
            if (player.level().getEntity(msg.ship) instanceof CabinEntity cabin && cabin.epoch() == msg.epoch
                    && cabin.session(player) == msg.session) cabin.rejectRemoval(msg.request);
        });
    }

    static void send(ServerPlayer player, CabinInput input) {
        PacketDistributor.sendToPlayer(player, new BreakRejected(input.entity(), input.epoch(), input.session(), input.prediction()));
    }
}
