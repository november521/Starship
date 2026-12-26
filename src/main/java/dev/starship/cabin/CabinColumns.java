package dev.starship.cabin;

import dev.starship.space.cabin.CabinAddress;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;

/** Per Level, not per process: client mirrors and server machines must never share an instance. */
public final class CabinColumns {
    public interface Host {
        CabinColumns starship$columns();
    }

    private final ConcurrentMap<Long, CabinColumn> active = new ConcurrentHashMap<>();
    final DockIndex docks = new DockIndex();
    final java.util.Map<net.minecraft.world.entity.player.Player, ShipDescent> descents = new java.util.WeakHashMap<>();
    final java.util.Map<java.util.UUID, LooseCargo> cargo = new java.util.HashMap<>();
    final java.util.Map<java.util.UUID, CabinEntity> occupants = new java.util.HashMap<>();
    final java.util.Map<ServerPlayer, CrewReturn> returning = new java.util.IdentityHashMap<>();
    private volatile EmptyLevelChunk missing;
    private int arrivalUntil = Integer.MIN_VALUE;

    void arriving(int tick) { arrivalUntil = tick + 1200; }

    public BooleanSupplier closingBudget(int tick, BooleanSupplier vanilla) {
        if (tick > arrivalUntil) return vanilla;
        int[] remaining = {2048};
        return () -> remaining[0]-- > 0 && vanilla.getAsBoolean();
    }

    public static CabinColumns of(Level level) { return ((Host) level).starship$columns(); }

    void attach(CabinColumn column) {
        if (active.putIfAbsent(column.getPos().toLong(), column) != null)
            throw new IllegalStateException("Occupied cabin address " + column.getPos());
    }

    void detach(CabinColumn column) {
        active.remove(column.getPos().toLong(), column);
    }

    public CabinColumn at(BlockPos pos) { return get(ChunkPos.asLong(pos)); }

    public static void onSpawn(EntityJoinLevelEvent event) {
        var entity = event.getEntity();
        if (event.getLevel().isClientSide) return;
        if (!reserved(entity.chunkPosition().toLong())) {
            if (!event.loadedFromDisk()) of(event.getLevel()).docks.spawn(entity);
            return;
        }
        var column = of(event.getLevel()).at(entity.blockPosition());
        if (column != null && (entity instanceof ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb)) {
            var local = column.address.local(entity.getX(), entity.getY(), entity.getZ());
            if (!column.cabin.drop(entity, local)) event.setCanceled(true);
        } else if (column != null && entity instanceof CabinSeat.Vehicle mount) {
            if (!CabinSeat.attach(column, entity, mount)) event.setCanceled(true);
        } else if (column != null && column.ticking(entity.blockPosition())) {
            var local = column.address.local(entity.getX(), entity.getY(), entity.getZ());
            if (!column.cabin.residents.join(entity, local, true)) event.setCanceled(true);
        } else {
            // Storage coordinates must never acquire their own population or terrain tickets.
            event.setCanceled(true);
        }
    }

    public int size() { return active.size(); }

    public static boolean reserved(long key) {
        return CabinAddress.reserved(ChunkPos.getX(key), ChunkPos.getZ(key));
    }

    public boolean live(long key) { return active.containsKey(key); }
    CabinColumn get(long key) { return active.get(key); }

    public void changed(BlockPos pos) {
        var column = get(ChunkPos.asLong(pos));
        if (column != null) column.mark(pos);
    }

    /** Never fall back to generating terrain in the reserved strip. */
    public LevelChunk resolve(Level level, int x, int z, boolean required) {
        var column = active.get(ChunkPos.asLong(x, z));
        if (column != null || !required) return column;
        var empty = missing;
        if (empty == null) {
            empty = new EmptyLevelChunk(level, new ChunkPos(x, z),
                    level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.THE_VOID));
            missing = empty;
        }
        return empty;
    }
}
