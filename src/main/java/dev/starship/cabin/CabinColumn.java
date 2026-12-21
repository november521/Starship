package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

    public boolean withinBorder(BlockPos pos) {
        if (!ticking(pos)) return false;
        var at = world(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        return getLevel().getWorldBorder().isWithinBounds(at.x(), at.z());
    }

    public boolean stroke(BlockPos pos, Direction direction) {
        return withinBorder(pos) && (getLevel().isClientSide || cabin.roomForStroke(grid.cell(pos), direction));
    }

    public AABB localBounds(Entity entity) {
        var body = cabin.body(entity);
        if (body == null) {
            var resident = DeckResidents.of(entity);
            return resident == null ? entity.getBoundingBox() : resident.box(entity.getBoundingBox());
        }
        var bounds = body.bounds();
        return new AABB(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ())
                .move(address.x() + .5, CabinAddress.FLOOR, address.z());
    }

    public void displace(Entity entity, Direction direction, double distance) {
        var resident = DeckResidents.of(entity);
        if (resident == null) {
            cabin.displace(entity, direction, distance);
            return;
        }
        var motion = net.minecraft.world.phys.Vec3.atLowerCornerOf(direction.getNormal()).scale(distance);
        resident.push(motion);
    }

    /** Only overwrite velocity parallel to the moving face, in the ship's axes. */
    public void launch(Entity entity, Direction axis) {
        var body = cabin.body(entity);
        if (body == null && !DeckResidents.aboard(entity)) return;
        if (entity instanceof Player) {
            body.launch(axis.getStepX(), axis.getStepY(), axis.getStepZ());
        } else {
            var local = LooseCargo.rotate(entity.getDeltaMovement(), -cabin.heading());
            var impulse = local.with(axis.getAxis(), axis.getAxisDirection().getStep());
            entity.setDeltaMovement(LooseCargo.rotate(impulse, cabin.heading()));
        }
    }

    public CabinEntity cabin() { return cabin; }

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

    @Override public BlockState getBlockState(BlockPos p) {
        if (grid.prediction != null) {
            var state = grid.prediction.get(p);
            if (state != null) return state.state();
        }
        return super.getBlockState(p);
    }

    @Override public BlockEntity getBlockEntity(BlockPos pos, EntityCreationType creation) {
        var predicted = grid.prediction == null ? null : grid.prediction.get(pos);
        if (predicted != null && (predicted.machine() != null || !predicted.state().hasBlockEntity()))
            return predicted.machine();
        return super.getBlockEntity(pos, creation);
    }

    /** Vanilla may request a block entity immediately to apply the placed stack's components.
     * Keep it in the same temporary view as its block. Only a server update may install a ticker.
     */
    @Override public void addAndRegisterBlockEntity(BlockEntity machine) {
        var pos = machine.getBlockPos();
        var predicted = grid.prediction == null ? null : grid.prediction.get(pos);
        if (predicted == null) {
            super.addAndRegisterBlockEntity(machine);
            return;
        }
        machine.setLevel(getLevel());
        grid.prediction.put(pos, new CabinGrid.Predicted(predicted.state(), machine));
    }

    @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos p) {
        return grid.prediction == null ? super.getFluidState(p) : getBlockState(p).getFluidState();
    }

    @Override public BlockState setBlockState(BlockPos p, BlockState state, boolean moving) {
        if (!ticking(p)) return null;
        if (grid.prediction != null) {
            var old = getBlockState(p);
            if (old == state) return null;
            var previous = grid.prediction.get(p);
            var machine = previous != null && old.is(state.getBlock()) ? previous.machine() : null;
            grid.prediction.put(p.immutable(), new CabinGrid.Predicted(state, machine));
            return old;
        }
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
