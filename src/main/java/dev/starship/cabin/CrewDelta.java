package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Walker;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Relative positions only. A full roster is required on first tracking and membership changes. */
record CrewDelta(int entity, UUID ship, int epoch, boolean full, List<Entry> members) implements CustomPacketPayload {
    // Protocol 22 decoder bound. Keep independent of gameplay capacity changes.
    static final int LIMIT = 8;
    private static final Type<CrewDelta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "crew"));
    private static final StreamCodec<FriendlyByteBuf, CrewDelta> CODEC = StreamCodec.of(CrewDelta::write, CrewDelta::read);

    record Entry(UUID player, int session, int ack, boolean pilot, float yaw, float pitch, Walker.State state, CabinSeat.Link seat) {}

    @Override public Type<CrewDelta> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            if (ctx.player().level().getEntity(msg.entity) instanceof CabinEntity ship && ship.getUUID().equals(msg.ship))
                ship.accept(msg);
        });
    }

    private static void write(FriendlyByteBuf buf, CrewDelta packet) {
        buf.writeVarInt(packet.entity).writeUUID(packet.ship).writeVarInt(packet.epoch)
                .writeBoolean(packet.full).writeByte(packet.members.size());
        for (var entry : packet.members) {
            var s = entry.state;
            int flags = (s.supported() ? 1 : 0) | (s.crouching() ? 2 : 0) | (s.sprinting() ? 4 : 0);
            if (entry.pilot) flags |= 16;
            if (entry.seat != null) flags |= 32;
            if (s.vx() != 0 || s.vy() != 0 || s.vz() != 0) flags |= 8;
            buf.writeUUID(entry.player).writeInt(entry.session).writeVarInt(entry.ack).writeFloat(entry.yaw).writeFloat(entry.pitch);
            buf.writeDouble(s.feet().x()).writeDouble(s.feet().y()).writeDouble(s.feet().z());
            buf.writeByte(flags).writeByte(s.jumpDelay());
            if ((flags & 8) != 0) buf.writeDouble(s.vx()).writeDouble(s.vy()).writeDouble(s.vz());
            if (entry.seat != null)
                buf.writeVarInt(entry.seat.id()).writeVarInt(CabinPlan.WIRE.index(entry.seat.cell()));
        }
    }

    private static CrewDelta read(FriendlyByteBuf buf) {
        int entity = buf.readVarInt();
        var ship = buf.readUUID();
        int epoch = buf.readVarInt();
        boolean full = buf.readBoolean();
        int size = buf.readUnsignedByte();
        if (size > LIMIT) throw new DecoderException("Crew capacity exceeded");
        var members = new ArrayList<Entry>(size);
        for (int i = 0; i < size; i++) {
            var player = buf.readUUID();
            int session = buf.readInt(), ack = buf.readVarInt();
            float yaw = buf.readFloat(), pitch = buf.readFloat();
            var feet = new Point(buf.readDouble(), buf.readDouble(), buf.readDouble());
            int flags = buf.readUnsignedByte(), delay = buf.readUnsignedByte();
            boolean moving = (flags & 8) != 0;
            double x = moving ? buf.readDouble() : 0, y = moving ? buf.readDouble() : 0, z = moving ? buf.readDouble() : 0;
            CabinSeat.Link seat = null;
            if ((flags & 32) != 0) {
                int vehicle = buf.readVarInt(), cell = buf.readVarInt();
                if (cell < 0 || cell >= CabinPlan.WIRE.volume()) throw new DecoderException("Invalid seat address");
                seat = new CabinSeat.Link(vehicle, CabinPlan.WIRE.cell(cell));
            }
            if (session == 0 || ack < 0 || !Float.isFinite(yaw) || !(Math.abs(pitch) <= 90)
                    || delay > 10 || (flags & ~63) != 0
                    || !(Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1
                    && Math.abs(feet.x()) <= CabinPlan.WIRE.halfWidth() && feet.y() >= -1e-6
                    && feet.y() <= CabinPlan.WIRE.height() - 1.49 && feet.z() >= CabinPlan.WIRE.minZ() - dev.starship.space.cabin.Gangway.EXTRA && feet.z() <= CabinPlan.WIRE.halfLength()))
                throw new DecoderException("Invalid crew pose");
            members.add(new Entry(player, session, ack, (flags & 16) != 0, yaw, pitch, new Walker.State(feet, x, y, z,
                    (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, delay), seat));
        }
        return new CrewDelta(entity, ship, epoch, full, List.copyOf(members));
    }
}
