package dev.starship.platform;

import dev.starship.core.geometry.Box;
import dev.starship.cruise.ChunkArea;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Server-thread-only, temporary leases. Each voyage releases only its own tickets. */
public final class ArrivalTickets implements AutoCloseable {
    private static final TicketType<UUID> TYPE = TicketType.create("starship:arrival", UUID::compareTo, 100);
    private static final int RADIUS = 2; // Entity ticking at the centre and FULL two columns out.
    private static final Map<MinecraftServer, Budget> BUDGETS = new WeakHashMap<>();

    private static final class Budget {
        int reserved;
        int tick;
        int issued;

        boolean acquire(int currentTick) {
            if (tick != currentTick) {
                tick = currentTick;
                issued = 0;
            }
            if (issued >= 8) return false;
            issued++;
            return true;
        }
    }

    private final UUID id = UUID.randomUUID();
    private final ServerLevel level;
    private final Budget budget;
    private final ChunkArea footprint;
    private final ChunkArea neighbours;
    private int count;
    private int lastRenewal;
    private boolean closed;

    private ArrivalTickets(ServerLevel level, Budget budget, ChunkArea area, ChunkArea neighbours) {
        this.level = level;
        this.budget = budget;
        this.footprint = area;
        this.neighbours = neighbours;
        budget.reserved += area.size();
    }

    public static ArrivalTickets reserve(ServerLevel level, Box bounds, int neighbourMargin) {
        var budget = BUDGETS.computeIfAbsent(level.getServer(), ignored -> new Budget());
        var area = ChunkArea.around(bounds, 1);
        if (neighbourMargin > 16 * RADIUS || budget.reserved + area.size() > 128) return null;
        return new ArrivalTickets(level, budget, area, ChunkArea.around(bounds, neighbourMargin));
    }

    public UUID id() { return id; }
    public ChunkArea footprint() { return footprint; }

    /** Server-thread diagnostics. Includes reservations waiting for their preload window. */
    public static int reservedColumns(MinecraftServer server) {
        var budget = BUDGETS.get(server);
        return budget == null ? 0 : budget.reserved;
    }

    private ChunkPos position(int index) {
        return new ChunkPos(footprint.x(index), footprint.z(index));
    }

    public void prepare() {
        if (closed) throw new IllegalStateException("Closed arrival lease");
        int now = level.getServer().getTickCount();
        var source = level.getChunkSource();
        if (count == 0 || now - lastRenewal >= 40) {
            for (int i = 0; i < count; i++) source.addRegionTicket(TYPE, position(i), RADIUS, id);
            lastRenewal = now;
        }
        for (int i = 0; i < 2 && count < footprint.size() && budget.acquire(now); i++) {
            source.addRegionTicket(TYPE, position(count), RADIUS, id);
            count++;
        }
    }

    public boolean ready() {
        if (closed || count != footprint.size()) return false;
        var source = level.getChunkSource();
        for (int i = 0; i < count; i++) {
            int x = footprint.x(i);
            int z = footprint.z(i);
            if (source.getChunkNow(x, z) == null
                    || !level.isPositionEntityTicking(new BlockPos(x << 4, 0, z << 4))) return false;
        }
        // A neighbouring ship's anchor may be outside the landing footprint.
        for (int i = 0; i < neighbours.size(); i++) {
            if (!level.areEntitiesLoaded(ChunkPos.asLong(neighbours.x(i), neighbours.z(i)))) return false;
        }
        return true;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        budget.reserved -= footprint.size();
        for (int i = 0; i < count; i++) {
            level.getChunkSource().removeRegionTicket(TYPE, position(i), RADIUS, id);
        }
    }
}
