package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Local effects only. Inventory and state changes always use the native server and normal cabin deltas. */
public record BreakDelta(int ship, UUID owner, int epoch, int breaker, Cell cell, BlockState state, int stage)
        implements CustomPacketPayload {
    public static final int BROKEN = -2, CLEAR = -1;
    private static final Type<BreakDelta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "cracks"));
    private static final StreamCodec<FriendlyByteBuf, BreakDelta> CODEC = StreamCodec.of(
            (buf, m) -> buf.writeVarInt(m.ship).writeUUID(m.owner).writeVarInt(m.epoch).writeVarInt(m.breaker)
                    .writeVarInt(CabinInput.code(m.cell)).writeVarInt(Block.getId(m.state)).writeByte(m.stage),
            BreakDelta::read);

    @Override public Type<BreakDelta> type() { return TYPE; }

    private static BreakDelta read(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        var uuid = buf.readUUID();
        int epoch = buf.readVarInt(), player = buf.readVarInt(), index = buf.readVarInt() - 1;
        var state = Block.BLOCK_STATE_REGISTRY.byId(buf.readVarInt());
        int stage = buf.readByte();
        var space = CabinPlan.HANGAR.size;
        if (index < 0 || index >= space.volume() || state == null || state.isAir() || stage < BROKEN || stage > 9)
            throw new DecoderException("Invalid mining effect");
        return new BreakDelta(id, uuid, epoch, player, space.cell(index), state, stage);
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            // Vanilla predicts this player's crack stage immediately. Server clears and successful
            // removals still win, including mod cancellation and another player mining the same block.
            if (msg.breaker == ctx.player().getId() && msg.stage >= 0) return;
            var observer = ctx.player();
            if (!(observer.level().getEntity(msg.ship) instanceof CabinEntity ship) || !ship.getUUID().equals(msg.owner)
                    || ship.epoch() != msg.epoch || !ship.plan().size.contains(msg.cell)) return;
            ship.damage.accept(msg);
            if (msg.stage == BROKEN && !ship.hidden(msg.cell)) play(ship, observer, msg.cell, msg.state);
        });
    }

    /** Play before the following room delta removes the block entity. The vanilla event asks
     * NeoForge for custom sound and destroy effects, then samples the actual shape and texture. */
    public static void play(CabinEntity ship, Player observer, Cell cell, BlockState state) {
        if (!ship.level().isClientSide || observer.level() != ship.level()) return;
        var pos = ship.storage(cell);
        if (pos == null) return;
        var at = ship.pose().world(new Point(cell.x(), cell.y() + .5, cell.z() + .5));
        if (observer.distanceToSqr(at.x(), at.y(), at.z()) <= 64 * 64)
            ship.level().levelEvent(null, LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
    }

    static void send(CabinEntity ship, ServerPlayer player, Cell cell, BlockState state, int stage) {
        PacketDistributor.sendToPlayersTrackingEntity(ship, new BreakDelta(ship.getId(), ship.getUUID(),
                ship.epoch(), player.getId(), cell, state, stage));
    }
}
