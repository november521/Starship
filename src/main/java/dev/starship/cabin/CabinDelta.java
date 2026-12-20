package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.CabinAddress;
import dev.starship.space.cabin.Deck;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** A full view on entity tracking or wake, otherwise only touched cells. No inventory save tags. */
record CabinDelta(int entity, UUID owner, int slot, int revision, boolean reset, List<Change> changes)
        implements CustomPacketPayload {
    private static final Type<CabinDelta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "room"));
    private static final StreamCodec<FriendlyByteBuf, CabinDelta> CODEC = StreamCodec.of(CabinDelta::write, CabinDelta::read);
    private static final int MAX_VISUAL_BYTES = 8192;
    // Leave headroom for block IDs, framing and modified UTF-8 in the one MiB payload.
    private static final int MAX_VISUAL_TOTAL = 512 * 1024;

    record Change(Cell cell, BlockState state, CompoundTag visual) {}

    @Override public Type<CabinDelta> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(CabinInput.VERSION).executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, (msg, ctx) -> {
            if (ctx.player().level().getEntity(msg.entity) instanceof CabinEntity ship && ship.getUUID().equals(msg.owner))
                ship.accept(msg);
        });
    }

    static CabinDelta capture(CabinEntity ship, CabinColumn column, boolean reset, int revision) {
        var changes = new ArrayList<Change>();
        var blocks = ship.blocks();
        int remaining = MAX_VISUAL_TOTAL;
        for (int i = reset ? 0 : column.dirty.nextSetBit(0); i >= 0 && i < CabinLayout.SIZE;
                i = reset ? i + 1 : column.dirty.nextSetBit(i + 1)) {
            var c = Deck.cell(i);
            var state = column == null ? blocks.getOrDefault(c, Blocks.AIR.defaultBlockState())
                    : column.getBlockState(column.pos(c));
            if (reset && state.isAir()) continue;
            CompoundTag visual = null;
            if (column != null && state.hasBlockEntity()) {
                var machine = column.getBlockEntity(column.pos(c));
                if (machine != null) {
                    var update = machine.getUpdateTag(ship.registryAccess());
                    int size = update.sizeInBytes();
                    if (!update.isEmpty() && size <= MAX_VISUAL_BYTES && size <= remaining) {
                        visual = update.copy();
                        remaining -= size;
                    }
                }
            }
            changes.add(new Change(c, state, visual));
        }
        return new CabinDelta(ship.getId(), ship.getUUID(), column == null ? -1 : column.address.slot(),
                revision, reset, List.copyOf(changes));
    }

    private static void write(FriendlyByteBuf buf, CabinDelta msg) {
        buf.writeVarInt(msg.entity).writeUUID(msg.owner).writeVarInt(msg.slot + 1).writeInt(msg.revision)
                .writeBoolean(msg.reset).writeVarInt(msg.changes.size());
        for (var edit : msg.changes)
            buf.writeByte(Deck.index(edit.cell)).writeVarInt(Block.getId(edit.state)).writeNbt(edit.visual);
    }

    private static CabinDelta read(FriendlyByteBuf buf) {
        int entity = buf.readVarInt();
        var owner = buf.readUUID();
        int slot = buf.readVarInt() - 1;
        int revision = buf.readInt();
        boolean reset = buf.readBoolean();
        int n = buf.readVarInt();
        if (n < 0 || n > CabinLayout.SIZE || slot < -1 || slot >= CabinAddress.CAPACITY || (slot < 0 && !reset))
            throw new DecoderException("Invalid cabin frame");
        var edits = new ArrayList<Change>(n);
        int remaining = MAX_VISUAL_TOTAL;
        for (int i = 0; i < n; i++) {
            int cell = buf.readUnsignedByte();
            var state = Block.BLOCK_STATE_REGISTRY.byId(buf.readVarInt());
            var visual = buf.readNbt();
            int size = visual == null ? 0 : visual.sizeInBytes();
            remaining -= size;
            if (cell >= CabinLayout.SIZE || state == null || size > MAX_VISUAL_BYTES || remaining < 0)
                throw new DecoderException("Invalid cabin cell");
            edits.add(new Change(Deck.cell(cell), state, visual));
        }
        return new CabinDelta(entity, owner, slot, revision, reset, List.copyOf(edits));
    }
}
