package dev.starship.cabin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** A request never supplies a ship transform, role, accepted speed, Y or dimension. */
public record NavIntent(int entity, UUID ship, int session, int epoch, int leg, Action action,
                        Target target, double x, double z, int value, boolean automatic, UUID mark, String name)
        implements CustomPacketPayload {
    public enum Action { CRUISE, JUMP, STOP, VIEW, READY, BOOK, SAVE, RENAME, DELETE, HOLD, DISEMBARK }
    public enum Target { OPEN, AHEAD, POSITION, MARK }
    private static final Type<NavIntent> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "navigation"));
    private static final UUID NONE = new UUID(0, 0);
    private static final StreamCodec<FriendlyByteBuf, NavIntent> CODEC = StreamCodec.of(
            NavIntent::write, NavIntent::read);

    public static NavIntent of(CabinEntity ship, Player player, Action action, int value) {
        return of(ship, player, action, Target.OPEN, 0, 0, value, false, null, "");
    }

    public static NavIntent of(CabinEntity ship, Player player, Action action, Target target,
                               double x, double z, int value, boolean automatic, UUID mark, String name) {
        return new NavIntent(ship.getId(), ship.getUUID(), ship.session(player), ship.epoch(), ship.leg(),
                action, target, x, z, value, automatic, mark == null ? NONE : mark, name);
    }

    private static void write(FriendlyByteBuf b, NavIntent m) {
        b.writeVarInt(m.entity).writeUUID(m.ship).writeInt(m.session).writeVarInt(m.epoch)
                .writeVarInt(m.leg).writeEnum(m.action).writeVarInt(m.value);
        if (m.action == Action.CRUISE || m.action == Action.JUMP) {
            b.writeEnum(m.target).writeDouble(m.x).writeDouble(m.z).writeBoolean(m.automatic);
            if (m.target == Target.MARK) b.writeUUID(m.mark);
        } else if (m.action == Action.RENAME || m.action == Action.SAVE || m.action == Action.DELETE) {
            b.writeUUID(m.mark).writeUtf(m.name, Waypoint.LENGTH);
        }
    }

    private static NavIntent read(FriendlyByteBuf b) {
        int entity = b.readVarInt();
        var id = b.readUUID();
        int session = b.readInt(), epoch = b.readVarInt(), leg = b.readVarInt();
        var action = b.readEnum(Action.class);
        int value = b.readVarInt();
        Target target = Target.OPEN;
        double x = 0, z = 0;
        boolean automatic = false;
        UUID mark = NONE;
        String name = "";
        if (action == Action.CRUISE || action == Action.JUMP) {
            target = b.readEnum(Target.class);
            x = b.readDouble();
            z = b.readDouble();
            automatic = b.readBoolean();
            if (target == Target.MARK) mark = b.readUUID();
        } else if (action == Action.RENAME || action == Action.SAVE || action == Action.DELETE) {
            mark = b.readUUID();
            name = b.readUtf(Waypoint.LENGTH);
        }
        return new NavIntent(entity, id, session, epoch, leg, action, target, x, z, value, automatic, mark, name);
    }

    @Override public Type<NavIntent> type() { return TYPE; }

    private record Book(int entity, UUID ship, int session, List<Waypoint> entries) implements CustomPacketPayload {
        private static final Type<Book> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "pilot_log"));
        private static final StreamCodec<FriendlyByteBuf, Book> CODEC = StreamCodec.of(Book::write, Book::read);

        private static void write(FriendlyByteBuf b, Book m) {
            b.writeVarInt(m.entity).writeUUID(m.ship).writeInt(m.session).writeByte(m.entries.size());
            for (var p : m.entries) b.writeUUID(p.id()).writeUtf(p.name(), Waypoint.LENGTH)
                    .writeResourceLocation(p.dimension()).writeDouble(p.x()).writeDouble(p.y()).writeDouble(p.z());
        }

        private static Book read(FriendlyByteBuf b) {
            int entity = b.readVarInt();
            var ship = b.readUUID();
            int session = b.readInt(), n = b.readUnsignedByte();
            if (n > Waypoint.CAPACITY) throw new io.netty.handler.codec.DecoderException("Oversize pilot log");
            var entries = new ArrayList<Waypoint>(n);
            for (int i = 0; i < n; i++)
                entries.add(new Waypoint(b.readUUID(), b.readUtf(Waypoint.LENGTH), b.readResourceLocation(),
                        b.readDouble(), b.readDouble(), b.readDouble()));
            return new Book(entity, ship, session, List.copyOf(entries));
        }

        @Override public Type<Book> type() { return TYPE; }
    }

    static void book(ServerPlayer p, CabinEntity ship, int session, List<Waypoint> entries) {
        PacketDistributor.sendToPlayer(p, new Book(ship.getId(), ship.getUUID(), session, List.copyOf(entries)));
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var rules = event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN);
        GroundPacket.register(rules);
        rules.playToServer(TYPE, CODEC, (m, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer p)) return;
            var cabin = CabinEntity.current(p);
            if (cabin != null && cabin.getId() == m.entity && cabin.getUUID().equals(m.ship)) cabin.navigate(p, m);
        });
        rules.playToClient(Book.TYPE, Book.CODEC, (m, ctx) -> {
            var p = ctx.player();
            if (p.level().getEntity(m.entity) instanceof CabinEntity ship && ship.getUUID().equals(m.ship)
                    && ship.session(p) == m.session) ship.pilotBook(m.entries);
        });
    }
}
