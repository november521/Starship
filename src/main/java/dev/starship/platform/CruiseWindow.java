package dev.starship.platform;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/** A moving, bounded strip of ordinary FULL chunk tickets. No synchronous generation.
 * A fixed 5x5 lattice avoids reissuing the whole strip at every chunk crossing. */
public final class CruiseWindow implements AutoCloseable {
    private static final TicketType<UUID> TYPE = TicketType.create("starship:cruise_window", UUID::compareTo, 100);
    private static final int RADIUS = 2, STRIDE = RADIUS * 2 + 1;
    private static final int PER_SHIP = 25, PER_SERVER = 80;
    private static final Map<MinecraftServer, Budget> BUDGETS = new WeakHashMap<>();

    private static final class Budget {
        int active;
        int tick;
        int added;
        boolean acquire(int now) {
            if (tick != now) {
                tick = now;
                added = 0;
            }
            if (active >= PER_SERVER || added >= 8) return false;
            active++;
            added++;
            return true;
        }
    }

    private final ServerLevel level;
    private final UUID id = UUID.randomUUID();
    private final Budget budget;
    private final Set<ChunkPos> active = new HashSet<>();
    private int x0, x1, z0, z1, lastRenewal;
    private boolean covered;

    public CruiseWindow(ServerLevel level) {
        this.level = level;
        budget = BUDGETS.computeIfAbsent(level.getServer(), k -> new Budget());
    }

    public static int activeTickets(MinecraftServer server) {
        var b = BUDGETS.get(server);
        return b == null ? 0 : b.active;
    }

    private static int centre(double coordinate) {
        return Math.floorDiv(Mth.floor(coordinate) >> 4, STRIDE) * STRIDE + RADIUS;
    }

    public void update(AABB corridor) {
        int now = level.getServer().getTickCount();
        var chunks = level.getChunkSource();
        int left = centre(corridor.minX - 2), right = centre(corridor.maxX + 2);
        int back = centre(corridor.minZ - 2), front = centre(corridor.maxZ + 2);
        if (now - lastRenewal >= 40) {
            for (var c : active) chunks.addRegionTicket(TYPE, c, RADIUS, id);
            lastRenewal = now;
        }
        if (covered && left == x0 && right == x1 && back == z0 && front == z1) return;
        x0 = left;
        x1 = right;
        z0 = back;
        z1 = front;
        covered = false;
        var it = active.iterator();
        while (it.hasNext()) {
            var c = it.next();
            if (c.x >= left && c.x <= right && c.z >= back && c.z <= front) continue;
            chunks.removeRegionTicket(TYPE, c, RADIUS, id);
            it.remove();
            budget.active--;
        }
        int added = 0;
        for (int x = left; x <= right; x += STRIDE) for (int z = back; z <= front; z += STRIDE) {
            var c = new ChunkPos(x, z);
            if (active.contains(c)) continue;
            if (added == 2 || active.size() >= PER_SHIP || !budget.acquire(now)) return;
            chunks.addRegionTicket(TYPE, c, RADIUS, id);
            active.add(c);
            added++;
        }
        covered = true;
    }

    @Override public void close() {
        for (var c : active) level.getChunkSource().removeRegionTicket(TYPE, c, RADIUS, id);
        budget.active -= active.size();
        active.clear();
        covered = false;
    }
}
