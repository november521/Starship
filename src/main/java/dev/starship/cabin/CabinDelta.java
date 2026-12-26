package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.CabinAddress;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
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
record CabinDelta(int entity, UUID owner, int slot, CabinPlan plan, int revision, boolean reset,
                  int offset, int total, List<Change> changes)
        implements CustomPacketPayload {
    private static final Type<CabinDelta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("starship", "room"));
    private static final StreamCodec<FriendlyByteBuf, CabinDelta> CODEC = StreamCodec.of(CabinDelta::write, CabinDelta::read);
    private static final int MAX_CHANGES = 1024;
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

    /** Split by both entry count and visual tag budget. No scan of the empty volume during pairing. */
    static void capture(CabinEntity ship, CabinGrid grid, boolean reset, int revision,
                        Consumer<CustomPacketPayload> send) {
        var blocks = ship.blocks();
        var size = ship.plan().size;
        int total = reset ? blocks.size() : grid.dirty.cardinality();
        var all = reset ? blocks.keySet().iterator() : null;
        var changes = new ArrayList<Change>(Math.min(total, MAX_CHANGES));
        int remaining = MAX_VISUAL_TOTAL, offset = 0, next = 0;
        int slot = grid == null ? -1 : grid.address.slot();
        for (int i = 0; i < total; i++) {
            Cell c;
            if (reset) c = all.next();
            else {
                int bit = grid.dirty.nextSetBit(next);
                c = size.cell(bit);
                next = bit + 1;
            }
            var state = blocks.getOrDefault(c, Blocks.AIR.defaultBlockState());
            CompoundTag visual = null;
            int bytes = 0;
            if (grid != null && state.hasBlockEntity()) {
                var machine = grid.getBlockEntity(grid.pos(c));
                if (machine != null) {
                    var update = machine.getUpdateTag(ship.registryAccess());
                    if (!update.isEmpty() && update.sizeInBytes() <= MAX_VISUAL_BYTES) {
                        visual = update.copy();
                        // Vanilla sends only the previous half-step for interpolation.
                        if (machine instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity piston)
                            visual.putFloat("starship:progress", piston.getProgress(1));
                        bytes = visual.sizeInBytes();
                        if (bytes > MAX_VISUAL_BYTES) {
                            visual = null;
                            bytes = 0;
                        }
                    }
                }
            }
            if (changes.size() >= MAX_CHANGES || bytes > remaining) {
                send.accept(new CabinDelta(ship.getId(), ship.getUUID(), slot, ship.plan(), revision, reset,
                        offset, total, List.copyOf(changes)));
                offset += changes.size();
                changes.clear();
                remaining = MAX_VISUAL_TOTAL;
            }
            remaining -= bytes;
            changes.add(new Change(c, state, visual));
        }
        send.accept(new CabinDelta(ship.getId(), ship.getUUID(), slot, ship.plan(), revision, reset,
                offset, total, List.copyOf(changes)));
    }

    /** Apply a multi-packet update atomically. A fresh first packet discards any abandoned batch. */
    static final class Assembly {
        private CabinDelta head;
        private ArrayList<Change> pending;

        List<Change> append(CabinDelta frame) {
            if (frame.offset == 0) {
                clear();
                if (frame.total == frame.changes.size()) return frame.changes;
                head = frame;
                pending = new ArrayList<>(frame.total);
            }
            if (head == null || head.total != frame.total || head.slot != frame.slot
                    || head.plan != frame.plan || head.revision != frame.revision || head.reset != frame.reset
                    || pending.size() != frame.offset || head.entity != frame.entity || !head.owner.equals(frame.owner)) {
                clear();
                return null;
            }
            pending.addAll(frame.changes);
            if (pending.size() != frame.total) return null;
            var complete = pending;
            clear();
            return complete;
        }

        void clear() { head = null; pending = null; }
    }

    private static void write(FriendlyByteBuf buf, CabinDelta msg) {
        buf.writeVarInt(msg.entity).writeUUID(msg.owner).writeVarInt(msg.slot + 1).writeByte(msg.plan.id).writeInt(msg.revision)
                .writeBoolean(msg.reset).writeVarInt(msg.offset).writeVarInt(msg.total).writeVarInt(msg.changes.size());
        for (var edit : msg.changes)
            buf.writeVarInt(msg.plan.size.index(edit.cell)).writeVarInt(Block.getId(edit.state)).writeNbt(edit.visual);
    }

    private static CabinDelta read(FriendlyByteBuf buf) {
        int entity = buf.readVarInt();
        var owner = buf.readUUID();
        int slot = buf.readVarInt() - 1;
        var plan = CabinPlan.byId(buf.readUnsignedByte());
        int revision = buf.readInt();
        boolean reset = buf.readBoolean();
        int offset = buf.readVarInt(), total = buf.readVarInt(), n = buf.readVarInt();
        if (plan == null || total < 0 || total > plan.size.volume() || offset < 0 || offset > total
                || n < 0 || n > MAX_CHANGES || n > total - offset || n == 0 && total != 0
                || slot < -1 || slot >= CabinAddress.CAPACITY || (slot < 0 && !reset))
            throw new DecoderException("Invalid cabin frame");
        var edits = new ArrayList<Change>(n);
        int remaining = MAX_VISUAL_TOTAL;
        for (int i = 0; i < n; i++) {
            int cell = buf.readVarInt();
            var state = Block.BLOCK_STATE_REGISTRY.byId(buf.readVarInt());
            var visual = buf.readNbt();
            int size = visual == null ? 0 : visual.sizeInBytes();
            remaining -= size;
            if (cell < 0 || cell >= plan.size.volume() || state == null || size > MAX_VISUAL_BYTES || remaining < 0)
                throw new DecoderException("Invalid cabin cell");
            var at = plan.size.cell(cell);
            if (!plan.editable(at.x(), at.y(), at.z())) throw new DecoderException("Protected cabin cell");
            edits.add(new Change(at, state, visual));
        }
        return new CabinDelta(entity, owner, slot, plan, revision, reset, offset, total, List.copyOf(edits));
    }
}
