package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Only local movement is synchronized. Vanilla owns the entity, inventory, pickup and lifespan. */
record CargoDelta(int ship, UUID owner, int epoch, List<Mark> changes) implements CustomPacketPayload {
    private static final Type<CargoDelta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "cargo"));
    private static final StreamCodec<FriendlyByteBuf, CargoDelta> CODEC = StreamCodec.of(CargoDelta::write, CargoDelta::read);
    private static final int LIMIT = 96;

    record Mark(int entity, UUID uuid, boolean orb, boolean resident, Point at) {
        Mark(int entity, UUID uuid, boolean orb, Point at) { this(entity, uuid, orb, false, at); }
    }

    @Override public Type<CargoDelta> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            // The commit tick publishes cargo before EntityData delivers the ship's new epoch.
            // Store it now, but do not project it onto the previous pose (see CargoView).
            if (ctx.player().level().getEntity(msg.ship) instanceof CabinEntity cabin
                    && cabin.getUUID().equals(msg.owner))
                cabin.cargo.accept(msg);
        });
    }

    private static void write(FriendlyByteBuf buf, CargoDelta msg) {
        buf.writeVarInt(msg.ship).writeUUID(msg.owner).writeVarInt(msg.epoch).writeByte(msg.changes.size());
        for (var change : msg.changes) {
            var at = change.at;
            buf.writeVarInt(change.entity).writeUUID(change.uuid).writeByte((change.resident ? 4 : 0) | (change.orb ? 2 : 0) | (at == null ? 0 : 1));
            if (at != null) buf.writeFloat((float) at.x()).writeFloat((float) at.y()).writeFloat((float) at.z());
        }
    }

    private static CargoDelta read(FriendlyByteBuf buf) {
        int ship = buf.readVarInt();
        var id = buf.readUUID();
        int epoch = buf.readVarInt(), count = buf.readUnsignedByte();
        if (count < 1 || count > LIMIT) throw new DecoderException("Invalid cargo change count");
        var list = new ArrayList<Mark>(count);
        var size = SpaceSize.HANGAR;
        for (int i = 0; i < count; i++) {
            int entity = buf.readVarInt();
            UUID uuid = buf.readUUID();
            Point at = null;
            int flags = buf.readUnsignedByte();
            if (flags > 5) throw new DecoderException("Invalid cargo type");
            if ((flags & 1) != 0) {
                float x = buf.readFloat(), y = buf.readFloat(), z = buf.readFloat();
                if (!(Math.abs(x) <= size.halfWidth() && y >= -.001 && y <= size.height()
                        && z >= size.minZ() - Gangway.EXTRA && z <= size.halfLength()))
                    throw new DecoderException("Cargo outside ship");
                at = new Point(x, y, z);
            }
            list.add(new Mark(entity, uuid, (flags & 2) != 0, (flags & 4) != 0, at));
        }
        return new CargoDelta(ship, id, epoch, List.copyOf(list));
    }

    static void publish(CabinEntity cabin, List<Mark> changes, Consumer<CustomPacketPayload> out) {
        for (int i = 0; i < changes.size(); i += LIMIT) {
            var slice = List.copyOf(changes.subList(i, Math.min(i + LIMIT, changes.size())));
            out.accept(new CargoDelta(cabin.getId(), cabin.getUUID(), cabin.epoch(), slice));
        }
    }
}
