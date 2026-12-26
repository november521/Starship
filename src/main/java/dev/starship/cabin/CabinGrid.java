package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.FluidContact;
import dev.starship.space.cabin.SpaceSize;
import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A single owner and local origin, including when two neighbouring cells live in different chunks. */
final class CabinGrid implements AutoCloseable, Deck.ContactShape, FluidContact.Sampler {
    final CabinEntity cabin;
    final CabinAddress address;
    final SpaceSize size;
    final BitSet dirty = new BitSet();
    // One native client prediction, discarded before returning to the game. The mirror remains authoritative.
    record Predicted(BlockState state, BlockEntity machine) {}
    java.util.Map<BlockPos, Predicted> prediction;
    private final CabinColumn[] columns;
    private final int minX, minZ, width;
    private boolean live;

    private CabinGrid(CabinEntity cabin, int slot) {
        this.cabin = cabin;
        address = new CabinAddress(slot);
        size = cabin.plan().size;
        // Reserve one support face on all sides. Addresses have an eight-column stride.
        minX = (address.x() + size.minX() - 1) >> 4;
        minZ = (address.z() + size.minZ() - 1) >> 4;
        width = ((address.x() + size.maxX() + 1) >> 4) - minX + 1;
        int depth = ((address.z() + size.maxZ() + 1) >> 4) - minZ + 1;
        if (minX < address.chunkX() - 3 || minZ < address.chunkZ() - 3
                || minX + width > address.chunkX() + 4 || minZ + depth > address.chunkZ() + 4)
            throw new IllegalArgumentException("Space exceeds its reserved address");
        columns = new CabinColumn[width * depth];
    }

    static CabinGrid open(CabinEntity cabin, int slot, CompoundTag saved) {
        var grid = new CabinGrid(cabin, slot);
        try {
            grid.activate(saved);
            return grid;
        } catch (RuntimeException | Error failure) {
            try { grid.close(); }
            catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private void activate(CompoundTag saved) {
        var host = CabinColumns.of(getLevel());
        boolean multiple = columns.length > 1;
        var ticks = saved.getCompound("Ticks");
        if (!saved.isEmpty() && (saved.getInt("Format") != (multiple ? 2 : 1)
                || saved.getInt("Plan") != cabin.plan().id || multiple && ticks.size() != columns.length))
            throw new IllegalStateException("Incompatible storage grid");
        for (int i = 0; i < columns.length; i++) {
            var key = Integer.toString(i);
            if (multiple && !saved.isEmpty() && !ticks.contains(key, net.minecraft.nbt.Tag.TAG_COMPOUND))
                throw new IllegalStateException("Missing tick page " + key);
            var pos = new ChunkPos(minX + i % width, minZ + i / width);
            var column = CabinColumn.create(this, pos, multiple ? ticks.getCompound(key) : saved);
            host.attach(column);
            columns[i] = column;
        }
        // Install every state before loading a single block entity or notifying neighbours.
        supportFaces();
        // Navigation in the backing columns must see the immutable bulkheads too.
        if (cabin.plan() == CabinPlan.GUNGNIR)
            GungnirDeck.forEachBarrier(c -> support(c.x(), c.y(), c.z()));
        if (cabin.plan() == CabinPlan.DAYLIGHT)
            DaylightDeck.barriers(c -> support(c.x(), c.y(), c.z()));
        if (getLevel() instanceof ServerLevel) {
            cabin.blocks().forEach((c, state) -> at(pos(c)).seed(pos(c), state));
            restore(saved.getCompound("Machines"));
        }
        for (var column : columns) column.start();
        live = true;
        if (getLevel() instanceof ServerLevel)
            for (var column : columns) column.registerAllBlockEntitiesAfterLevelLoad();
    }

    /** O(surface area), independent of the height of the empty volume between ceiling and floor. */
    private void supportFaces() {
        int x0 = size.minX() - 1, x1 = size.maxX() + 1, z0 = size.minZ() - 1, z1 = size.maxZ() + 1;
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            support(x, -1, z);
            support(x, size.height(), z);
        }
        for (int y = 0; y < size.height(); y++) {
            for (int z = z0; z <= z1; z++) {
                support(x0, y, z);
                support(x1, y, z);
            }
            for (int x = x0 + 1; x < x1; x++) {
                var entry = cabin.plan().opening;
                if (entry == null || Math.abs(x) >= entry.halfWidth() || y >= entry.height()) support(x, y, z0);
                support(x, y, z1);
            }
        }
    }

    private void support(int x, int y, int z) {
        var p = new BlockPos(address.x() + x, CabinAddress.FLOOR + y, address.z() + z);
        at(p).seed(p, Blocks.GLASS.defaultBlockState());
    }

    private void restore(CompoundTag machines) {
        int count = 0;
        for (var entry : cabin.blocks().entrySet()) {
            var cell = entry.getKey();
            var state = entry.getValue();
            if (!state.hasBlockEntity()) continue;
            var p = pos(cell);
            var key = Integer.toString(size.index(cell));
            if (!machines.contains(key, net.minecraft.nbt.Tag.TAG_COMPOUND))
                throw new IllegalStateException("Missing saved machine at " + cell);
            var data = machines.getCompound(key).copy();
            data.putInt("x", p.getX());
            data.putInt("y", p.getY());
            data.putInt("z", p.getZ());
            var machine = BlockEntity.loadStatic(p, state, data, getLevel().registryAccess());
            if (machine == null || !machine.isValidBlockState(state))
                throw new IllegalStateException("Unreadable saved machine at " + cell);
            at(p).setBlockEntity(machine);
            count++;
        }
        if (machines.size() != count) throw new IllegalStateException("Unmatched machine data");
    }

    CompoundTag snapshot() {
        var data = new CompoundTag();
        boolean multiple = columns.length > 1;
        data.putInt("Format", multiple ? 2 : 1);
        if (cabin.plan().id != 0) data.putInt("Plan", cabin.plan().id);
        data.putInt("Slot", address.slot());
        data.putUUID("Owner", cabin.getUUID());
        var machines = new CompoundTag();
        var ticks = new CompoundTag();
        for (int i = 0; i < columns.length; i++) {
            var column = columns[i];
            column.getBlockEntities().forEach((pos, machine) -> {
                if (machine.isRemoved()) return;
                var saved = machine.saveWithFullMetadata(getLevel().registryAccess());
                // A sleeping cabin resumes the completed half-step. Replaying progressO
                // would shift a passenger or a load a second time after wake.
                if (machine instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity piston)
                    saved.putFloat("progress", piston.getProgress(1));
                machines.put(Integer.toString(size.index(cell(pos))), saved);
            });
            if (multiple) ticks.put(Integer.toString(i), column.saveTicks());
            else data.merge(column.saveTicks());
        }
        if (multiple) data.put("Ticks", ticks);
        data.put("Machines", machines);
        return data;
    }

    private CabinColumn at(BlockPos p) {
        int x = (p.getX() >> 4) - minX, z = (p.getZ() >> 4) - minZ;
        if (x < 0 || x >= width || z < 0 || z >= columns.length / width)
            throw new IllegalArgumentException("Outside storage grid " + p);
        return columns[z * width + x];
    }

    Level getLevel() { return cabin.level(); }
    BlockPos pos(Cell c) { return new BlockPos(address.x() + c.x(), CabinAddress.FLOOR + c.y(), address.z() + c.z()); }
    Cell cell(BlockPos p) { return address.cell(p.getX(), p.getY(), p.getZ()); }
    BlockState getBlockState(BlockPos p) { return at(p).getBlockState(p); }
    BlockEntity getBlockEntity(BlockPos p) { return at(p).getBlockEntity(p); }

    @Override public FluidContact sample(double x, double y, double z, double radius, double height) {
        return live ? CabinFluids.sample(this, x, y, z, radius, height) : null;
    }

    /** During a push only moving faces have a direction-dependent shape. */
    @Override public CellShape at(int x, int y, int z, CellShape cached) {
        if (!cabin.plan().editable(x, y, z)) return cached;
        var c = new Cell(x, y, z);
        var state = getBlockState(pos(c));
        return state.is(Blocks.MOVING_PISTON) || state != cabin.blocks().getOrDefault(c, Blocks.AIR.defaultBlockState())
                ? CabinLayout.shape(state, this, c) : cached;
    }

    void mirror(BlockPos p, BlockState state) {
        if (!getLevel().isClientSide) throw new IllegalStateException("Server mirror write");
        var column = at(p);
        column.setBlockState(p, state, false);
        // MovingPistonBlock.newBlockEntity deliberately returns null. The ordinary client
        // creates it by replaying a block event. Our mirror receives authoritative steps.
        if (state.is(Blocks.MOVING_PISTON) && column.getBlockEntity(p) == null)
            column.setBlockEntity(new net.minecraft.world.level.block.piston.PistonMovingBlockEntity(p, state));
    }

    /** Deliver the local equivalent of the inside-block part of Entity.move to occupied cells only. */
    void touch(Box body, Entity entity) {
        if (!live || cabin.blocks().isEmpty()) return;
        final double eps = 1e-7;
        int x0 = Math.max(size.minX(), (int) Math.floor(body.minX() + .5 + eps));
        int x1 = Math.min(size.maxX(), (int) Math.floor(body.maxX() + .5 - eps));
        int y0 = Math.max(0, (int) Math.floor(body.minY() + eps));
        int y1 = Math.min(size.height() - 1, (int) Math.floor(body.maxY() - eps));
        int z0 = Math.max(size.minZ(), (int) Math.floor(body.minZ() + eps));
        int z1 = Math.min(size.maxZ(), (int) Math.floor(body.maxZ() - eps));
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
            if (!live || !entity.isAlive() || entity.level() != getLevel()) return;
            var cell = new Cell(x, y, z);
            if (!cabin.blocks().containsKey(cell)) continue;
            var at = pos(cell);
            var block = getBlockState(at);
            if (!block.isAir()) block.entityInside(getLevel(), at, entity);
        }
    }

    Vec3 absolute(Point local) {
        return new Vec3(address.x() + .5 + local.x(), CabinAddress.FLOOR + local.y(), address.z() + local.z());
    }

    Point world(double x, double y, double z) { return cabin.pose().world(address.local(x, y, z)); }
    boolean ticking(BlockPos p) {
        return live && cabin.plan().editable(p.getX() - address.x(), p.getY() - CabinAddress.FLOOR, p.getZ() - address.z());
    }

    @Override public void close() {
        if (live) cabin.deck().fluids(null);
        live = false;
        RuntimeException failure = null;
        for (int i = columns.length - 1; i >= 0; i--) {
            if (columns[i] == null) continue;
            try { columns[i].close(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            } finally {
                columns[i] = null;
            }
        }
        if (failure != null) throw failure;
    }
}
