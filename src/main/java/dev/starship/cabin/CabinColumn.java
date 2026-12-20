package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import dev.starship.space.cabin.Deck;
import java.util.BitSet;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;

/**
 * One column of real blocks, owned by a cabin instead of the terrain generator.
 * Server data lives either here or in the sleeping snapshot. Client instances hold display data only.
 */
public final class CabinColumn extends LevelChunk implements AutoCloseable {
    final CabinAddress address;
    final CabinEntity cabin;
    final BitSet dirty = new BitSet();
    private boolean active;

    private CabinColumn(CabinEntity cabin, CabinAddress address, ChunkPos key,
                        LevelChunkTicks<Block> blocks, LevelChunkTicks<Fluid> fluids) {
        super(cabin.level(), key, UpgradeData.EMPTY, blocks, fluids, 0, null, null, null);
        this.address = address;
        this.cabin = cabin;
        setFullStatus(() -> active ? FullChunkStatus.ENTITY_TICKING : FullChunkStatus.INACCESSIBLE);

        // Give wall- and floor-mounted components real, non-conducting support faces.
        for (int y = -1; y <= 3; y++) for (int z = -5; z <= 4; z++) for (int x = -4; x <= 4; x++) {
            var c = new Cell(x, y, z);
            if (!Deck.inside(c)) seed(c, Blocks.GLASS.defaultBlockState());
        }
    }

    static CabinColumn open(CabinEntity cabin, int slot, CompoundTag saved) {
        var address = new CabinAddress(slot);
        var pos = new ChunkPos(address.chunkX(), address.chunkZ());
        var column = new CabinColumn(cabin, address, pos,
                LevelChunkTicks.load(saved.getList("BlockTicks", Tag.TAG_COMPOUND),
                        id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)), pos),
                LevelChunkTicks.load(saved.getList("FluidTicks", Tag.TAG_COMPOUND),
                        id -> BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse(id)), pos));
        if (column.getLevel() instanceof ServerLevel) cabin.blocks().forEach(column::seed);
        var columns = CabinColumns.of(cabin.level());
        columns.attach(column);
        try {
            if (column.getLevel() instanceof ServerLevel server) {
                column.restore(saved.getCompound("Machines"));
                column.unpackTicks(server.getGameTime());
                column.registerTickContainerInLevel(server);
                column.setLoaded(true);
                column.active = true;
                column.registerAllBlockEntitiesAfterLevelLoad();
            } else {
                column.active = true;
                column.setLoaded(true);
            }
            return column;
        } catch (RuntimeException failure) {
            if (column.active) column.close();
            else {
                try {
                    column.clearAllBlockEntities();
                } finally {
                    columns.detach(column);
                }
            }
            throw failure;
        }
    }

    /** Restore states before creating any machine. No placement, drops or artificial redstone pulses. */
    private void seed(Cell cell, BlockState state) {
        BlockPos p = pos(cell);
        getSection(getSectionIndex(p.getY())).setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15, state);
    }

    private void restore(CompoundTag machines) {
        for (var entry : cabin.blocks().entrySet()) {
            var cell = entry.getKey();
            var state = entry.getValue();
            if (!state.hasBlockEntity()) continue;
            var p = pos(cell);
            var key = Integer.toString(Deck.index(cell));
            if (!machines.contains(key, Tag.TAG_COMPOUND))
                throw new IllegalStateException("Missing saved machine at " + cell);
            var data = machines.getCompound(key).copy();
            data.putInt("x", p.getX());
            data.putInt("y", p.getY());
            data.putInt("z", p.getZ());
            var machine = BlockEntity.loadStatic(p, state, data, getLevel().registryAccess());
            if (machine == null || !machine.isValidBlockState(state))
                throw new IllegalStateException("Unreadable saved machine at " + cell);
            setBlockEntity(machine);
        }
        if (machines.size() != getBlockEntities().size())
            throw new IllegalStateException("Unmatched machine data");
    }

    CompoundTag snapshot() {
        var data = new CompoundTag();
        data.putInt("Format", 1);
        data.putInt("Slot", address.slot());
        data.putUUID("Owner", cabin.getUUID());
        var machines = new CompoundTag();
        getBlockEntities().forEach((pos, machine) -> {
            if (!machine.isRemoved()) machines.put(Integer.toString(Deck.index(cell(pos))),
                    machine.saveWithFullMetadata(getLevel().registryAccess()));
        });
        data.put("Machines", machines);
        var ticks = getTicksForSerialization();
        long now = getLevel().getGameTime();
        data.put("BlockTicks", ticks.blocks().save(now, b -> BuiltInRegistries.BLOCK.getKey(b).toString()));
        data.put("FluidTicks", ticks.fluids().save(now, f -> BuiltInRegistries.FLUID.getKey(f).toString()));
        return data;
    }

    BlockPos pos(Cell c) {
        return new BlockPos(address.x() + c.x(), CabinAddress.FLOOR + c.y(), address.z() + c.z());
    }

    Cell cell(BlockPos p) { return address.cell(p.getX(), p.getY(), p.getZ()); }

    Vec3 absolute(Point local) {
        return new Vec3(address.x() + .5 + local.x(), CabinAddress.FLOOR + local.y(), address.z() + local.z());
    }

    public Point world(double x, double y, double z) {
        return cabin.pose().world(address.local(x, y, z));
    }

    public List<Player> watching(Predicate<Player> open) { return cabin.watching(open); }

    public List<ItemEntity> items(AABB storageArea) {
        return cabin.looseItems(storageArea.move(-address.x() - .5, -CabinAddress.FLOOR, -address.z()));
    }

    public void broadcast(net.minecraft.network.protocol.Packet<?> packet) {
        if (getLevel() instanceof ServerLevel server) server.getChunkSource().broadcast(cabin, packet);
    }

    public boolean ticking(BlockPos p) { return active && Deck.inside(cell(p)); }

    void mark(BlockPos p) {
        var cell = cell(p);
        if (active && Deck.inside(cell)) dirty.set(Deck.index(cell));
    }

    /** Check both halves before the first write. Native setPlacedBy cannot undo a rejected second half. */
    private boolean obstructed(BlockPos p, BlockState state) {
        if (!ticking(p)) return true;
        var c = cell(p);
        return cabin.occupied(c, CabinLayout.shape(state, this, c));
    }

    private boolean secondHalfBlocked(BlockPos p, BlockState state) {
        if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.FOOT)
            return obstructed(p.relative(state.getValue(BedBlock.FACING)), state.setValue(BedBlock.PART, BedPart.HEAD));
        var half = BlockStateProperties.DOUBLE_BLOCK_HALF;
        return state.hasProperty(half) && state.getValue(half) == DoubleBlockHalf.LOWER
                && obstructed(p.above(), state.setValue(half, DoubleBlockHalf.UPPER));
    }

    @Override public BlockState setBlockState(BlockPos p, BlockState state, boolean moving) {
        if (!ticking(p)) return null;
        if (!getLevel().isClientSide && !state.isAir()) {
            if (!CabinLayout.allowed(state)) return null;
            var current = getBlockState(p);
            if (state != current && (obstructed(p, state)
                    || !current.is(state.getBlock()) && secondHalfBlocked(p, state))) return null;
        }
        var old = super.setBlockState(p, state, moving);
        if (old != null && !getLevel().isClientSide) mark(p);
        return old;
    }

    @Override public void close() {
        if (!active) return;
        active = false;
        if (getLevel() instanceof ServerLevel server) {
            unregisterTickContainerFromLevel(server);
            server.clearBlockEvents(new BoundingBox(getPos().getMinBlockX(), getMinBuildHeight(), getPos().getMinBlockZ(),
                    getPos().getMaxBlockX(), getMaxBuildHeight() - 1, getPos().getMaxBlockZ()));
        }
        setLoaded(false);
        try {
            clearAllBlockEntities();
        } finally {
            CabinColumns.of(getLevel()).detach(this);
        }
    }
}
