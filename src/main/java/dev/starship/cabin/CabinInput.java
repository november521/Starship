package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.SpaceSize;
import dev.starship.space.cabin.Walker;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Aiming and key intent, never an accepted position. The cell hint can veto a stale click only. */
public record CabinInput(int entity, int epoch, int session, int sequence, int keys, float yaw, float pitch,
                         int action, int block, int adjacent, int revision) implements CustomPacketPayload {
    static final String VERSION = "8";
    public static final int MOVE = 0, USE = 1, BREAK = 2, SECONDARY = Walker.SNEAK;
    private static final Type<CabinInput> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "cabin"));
    private static final StreamCodec<FriendlyByteBuf, CabinInput> CODEC = StreamCodec.of(
            (buf, msg) -> buf.writeVarInt(msg.entity).writeVarInt(msg.epoch).writeInt(msg.session)
                    .writeVarInt(msg.sequence).writeByte(msg.keys)
                    .writeFloat(msg.yaw).writeFloat(msg.pitch).writeByte(msg.action)
                    .writeVarInt(msg.block).writeVarInt(msg.adjacent).writeInt(msg.revision),
            buf -> new CabinInput(buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readVarInt(),
                    buf.readUnsignedByte(), buf.readFloat(),
                    buf.readFloat(), buf.readUnsignedByte(), buf.readVarInt(), buf.readVarInt(), buf.readInt()));

    public static int code(Cell c) { return c == null || !SpaceSize.HANGAR.contains(c) ? 0 : SpaceSize.HANGAR.index(c) + 1; }

    @Override public Type<CabinInput> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        CabinDelta.register(event);
        CrewDelta.register(event);
        ExitMotion.register(event);
        event.registrar(VERSION).executesOn(HandlerThread.MAIN).playToServer(TYPE, CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && p.serverLevel().getEntity(msg.entity) instanceof CabinEntity ship)
                ship.input(p, msg);
        });
    }
}
