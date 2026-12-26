package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Aiming and key intent, never an accepted position. The cell hint can veto a stale click only. */
public record CabinInput(int entity, int epoch, int session, int sequence, int keys, float yaw, float pitch,
                         int action, int block, int adjacent, int observed, int neighbour, int prediction) implements CustomPacketPayload {
    // DRIVE carries the observed navigation leg in sequence. A delayed helm sample
    // must never stop a newly confirmed jump or steer after automatic arrival.
    // The last click field carries either the placement neighbour or a local break prediction id.
    static final String VERSION = "22";
    public static final int MOVE = 0, USE = 1, BREAK = 2, FINISH = 3, ABORT = 4, USE_OFF = 5, DRIVE = 6;
    public static final int DISMOUNT = 128, SECONDARY = Walker.SNEAK;
    private static final Type<CabinInput> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "cabin"));
    private static final StreamCodec<FriendlyByteBuf, CabinInput> CODEC = StreamCodec.of(
            CabinInput::write, CabinInput::read);

    public static boolean use(int action) { return action == USE || action == USE_OFF; }

    private static void write(FriendlyByteBuf buf, CabinInput msg) {
        buf.writeVarInt(msg.entity).writeVarInt(msg.epoch).writeInt(msg.session)
                .writeVarInt(msg.sequence).writeByte(msg.keys)
                .writeFloat(msg.yaw).writeFloat(msg.pitch).writeByte(msg.action);
        if (msg.action != MOVE && msg.action != DRIVE && msg.action != ABORT)
            buf.writeVarInt(msg.block).writeVarInt(msg.adjacent).writeVarInt(msg.observed)
                    .writeVarInt(use(msg.action) ? msg.neighbour : msg.prediction);
    }

    private static CabinInput read(FriendlyByteBuf buf) {
        int id = buf.readVarInt(), epoch = buf.readVarInt(), session = buf.readInt(), sequence = buf.readVarInt();
        int keys = buf.readUnsignedByte();
        float yaw = buf.readFloat(), pitch = buf.readFloat();
        int action = buf.readUnsignedByte();
        if (action < MOVE || action > DRIVE) throw new io.netty.handler.codec.DecoderException("Unknown cabin input");
        boolean click = action != MOVE && action != DRIVE && action != ABORT;
        return new CabinInput(id, epoch, session, sequence, keys, yaw, pitch, action,
                click ? buf.readVarInt() : 0, click ? buf.readVarInt() : 0,
                click ? buf.readVarInt() : 0, use(action) ? buf.readVarInt() : 0,
                action == BREAK || action == FINISH ? buf.readVarInt() : 0);
    }

    public static CabinInput of(CabinEntity ship, Player player, int sequence, int keys,
                                float yaw, float pitch, int action, Deck.Hit hit) {
        return of(ship, player, sequence, keys, yaw, pitch, action, hit, 0);
    }

    public static CabinInput of(CabinEntity ship, Player player, int sequence, int keys, float yaw, float pitch,
                                int action, Deck.Hit hit, int prediction) {
        var cell = hit == null ? null : hit.block();
        var side = hit == null ? null : hit.adjacent();
        return new CabinInput(ship.getId(), ship.epoch(), ship.session(player), sequence, keys, yaw, pitch,
                action, code(cell), code(side), state(ship, cell), use(action) ? state(ship, side) : 0, prediction);
    }

    void reject(ServerPlayer player) {
        if (player.hasDisconnected()) return;
        if (use(action) && !player.isCreative()) {
            // A veto changes nothing on the server. Its normal dirty-slot scan cannot see the
            // client's speculative consumption. Correct only that hand through the vanilla packet.
            var inventory = player.getInventory();
            int slot = action == USE ? inventory.selected : Inventory.SLOT_OFFHAND;
            player.connection.send(new ClientboundContainerSetSlotPacket(
                    ClientboundContainerSetSlotPacket.PLAYER_INVENTORY, 0, slot, inventory.getItem(slot)));
        } else if (prediction > 0) BreakRejected.send(player, this);
    }

    // An unrelated machine anywhere in a large ship may tick between the click and its delivery.
    // Re-check exactly what the verified ray touches, including any occupied placement cell.
    boolean matches(CabinEntity ship, Deck.Hit hit) {
        return hit != null && code(hit.block()) == block && code(hit.adjacent()) == adjacent
                && (action == FINISH || state(ship, hit.block()) == observed)
                && (!use(action) || state(ship, hit.adjacent()) == neighbour);
    }

    private static int state(CabinEntity ship, Cell cell) {
        if (cell == null || !ship.plan().editable(cell.x(), cell.y(), cell.z()) || ship.hidden(cell)) return 0;
        var room = ship.workshop();
        var state = room == null ? ship.blocks().get(cell) : room.state(cell);
        return state == null ? 0 : Block.getId(state);
    }

    public static int code(Cell c) { return c == null || !CabinPlan.WIRE.contains(c) ? 0 : CabinPlan.WIRE.index(c) + 1; }

    @Override public Type<CabinInput> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        CabinDelta.register(event);
        NavIntent.register(event);
        CrewDelta.register(event);
        ExitMotion.register(event);
        ShipDescent.register(event);
        BreakDelta.register(event);
        BreakRejected.register(event);
        CargoDelta.register(event);
        event.registrar(VERSION).executesOn(HandlerThread.MAIN).playToServer(TYPE, CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && p.serverLevel().getEntity(msg.entity) instanceof CabinEntity ship)
                ship.input(p, msg);
        });
    }
}
