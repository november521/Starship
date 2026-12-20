package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.ticks.LevelChunkTicks;

/**
 * One column of real blocks, owned by a cabin instead of the terrain generator.
 * Server data lives either here or in the sleeping snapshot. Client instances hold display data only.
 */
public final class CabinColumn extends LevelChunk implements AutoCloseable {
    final CabinAddress address;
    final CabinEntity cabin;
    private final CabinGrid grid;
    private boolean active;

    private CabinColumn(CabinGrid grid, ChunkPos key,
                        LevelChunkTicks<Block> blocks, LevelChunkTicks<Fluid> fluids) {
        super(grid.getLevel(), key, UpgradeData.EMPTY, blocks, fluids, 0, null, null, null);
        this.grid = grid;
        this.address = grid.address;
        this.cabin = grid.cabin;
        setFullStatus(() -> active ? FullChunkStatus.ENTITY_TICKING : FullChunkStatus.INACCESSIBLE);
    }

    static CabinColumn create(CabinGrid grid, ChunkPos pos, CompoundTag saved) {
        return new CabinColumn(grid, pos,
                LevelChunkTicks.load(saved.getList("BlockTicks", Tag.TAG_COMPOUND),
                        id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)), pos),
                LevelChunkTicks.load(saved.getList("FluidTicks", Tag.TAG_COMPOUND),
                        id -> BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse(id)), pos));
    }

    void start() {
        if (getLevel() instanceof ServerLevel server) {
            unpackTicks(server.getGameTime());
            registerTickContainerInLevel(server);
        }
        setLoaded(true);
        active = true;
    }

    void seed(BlockPos p, BlockState state) {
        getSection(getSectionIndex(p.getY())).setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15, state);
    }

    CompoundTag saveTicks() {
        var data = new CompoundTag();
        var ticks = getTicksForSerialization();
        long now = getLevel().getGameTime();
        data.put("BlockTicks", ticks.blocks().save(now, b -> BuiltInRegistries.BLOCK.getKey(b).toString()));
        data.put("FluidTicks", ticks.fluids().save(now, f -> BuiltInRegistries.FLUID.getKey(f).toString()));
        return data;
    }

    public Point world(double x, double y, double z) { return grid.world(x, y, z); }

    public List<Player> watching(Predicate<Player> open) { return cabin.watching(open); }

    /** Return the actual entities in this cabin exactly once, without moving them into storage. */
    public void query(AABB storageArea, Class<?> type, Predicate<Entity> stop) {
        if (!active || getLevel().isClientSide || cabin.isRemoved()) return;
        var a = storageArea.move(-address.x() - .5, -CabinAddress.FLOOR, -address.z());
        if (!(a.getXsize() > 0 && a.getYsize() > 0 && a.getZsize() > 0)
                || !Double.isFinite(a.getXsize() + a.getYsize() + a.getZsize())) return;
        cabin.query(new Box(a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ), type, stop);
    }

    public void broadcast(net.minecraft.network.protocol.Packet<?> packet) {
        if (getLevel() instanceof ServerLevel server) server.getChunkSource().broadcast(cabin, packet);
    }

    boolean clientReach(Player player, BlockPos pos, double range) {
        if (!getLevel().isClientSide || !ticking(pos) || player.level() != getLevel()) return false;
        var feet = cabin.feet(player);
        if (feet == null) return false;
        var eye = grid.absolute(feet).add(0, player.getEyeHeight(), 0);
        return new AABB(pos).distanceToSqr(eye) < range * range;
    }

    public boolean ticking(BlockPos p) { return active && grid.ticking(p); }

    void mark(BlockPos p) {
        if (ticking(p)) grid.dirty.set(grid.size.index(grid.cell(p)));
    }

    /** Check both halves before the first write. Native setPlacedBy cannot undo a rejected second half. */
    private boolean obstructed(BlockPos p, BlockState state) {
        if (!ticking(p)) return true;
        var c = grid.cell(p);
        return cabin.occupied(c, CabinLayout.shape(state, grid, c));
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
        boolean wasActive = active;
        active = false;
        if (wasActive && getLevel() instanceof ServerLevel server) {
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
