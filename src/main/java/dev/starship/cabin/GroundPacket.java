package dev.starship.cabin;

import dev.starship.cruise.SurfaceTile;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Fixed-size, server-to-crew only. A packet never installs a Minecraft chunk. */
public record GroundPacket(int entity, UUID ship, int leg, SurfaceTile tile) implements CustomPacketPayload {
    private static final Type<GroundPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "surface"));
    private static final StreamCodec<FriendlyByteBuf, GroundPacket> CODEC = StreamCodec.of(GroundPacket::write, GroundPacket::read);

    private static void write(FriendlyByteBuf b, GroundPacket p) {
        b.writeVarInt(p.entity).writeUUID(p.ship).writeVarInt(p.leg).writeInt(p.tile.x()).writeInt(p.tile.z()).writeBoolean(p.tile.distant());
        for (int n : p.tile.samples()) b.writeInt(n);
    }

    private static GroundPacket read(FriendlyByteBuf b) {
        int id = b.readVarInt();
        var uuid = b.readUUID();
        int leg = b.readVarInt(), x = b.readInt(), z = b.readInt();
        boolean distant = b.readBoolean();
        int[] samples = new int[SurfaceTile.AREA];
        for (int i = 0; i < samples.length; i++) samples[i] = b.readInt();
        return new GroundPacket(id, uuid, leg, new SurfaceTile(x, z, distant, samples));
    }

    @Override public Type<GroundPacket> type() { return TYPE; }

    static void register(PayloadRegistrar rules) {
        rules.playToClient(TYPE, CODEC, (p, ctx) -> {
            if (ctx.player().level().getEntity(p.entity) instanceof CabinEntity cabin && cabin.getUUID().equals(p.ship))
                cabin.receive(p);
        });
    }
}
