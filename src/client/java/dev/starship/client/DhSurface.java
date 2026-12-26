package dev.starship.client;

import com.mojang.logging.LogUtils;
import dev.starship.cruise.SurfaceTile;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** Optional, read-only DH public API. DH's column method can synchronously wait for
 * its database, so never invoke it in a frame, network handler or game tick. */
final class DhSurface implements AutoCloseable {
    private static final String API = "com.seibel.distanthorizons.api.";
    private final Object repo, level;
    private final Method cache, column, unwrap;
    private final Field payload, top, state, biome;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), Thread.ofPlatform().daemon().name("Starship DH reader").factory(),
            new ThreadPoolExecutor.DiscardPolicy());
    private final ConcurrentLinkedQueue<SurfaceTile> ready = new ConcurrentLinkedQueue<>();
    private volatile boolean closed;
    private int found, read;

    static DhSurface open(ClientLevel client) {
        if (!ModList.get().isLoaded("distanthorizons")) return null;
        try {
            return new DhSurface(client);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LogUtils.getLogger().warn("DH terrain API unavailable, continuing with the server survey: {}", error.toString());
            return null;
        }
    }

    private static Class<?> api(String name) throws ClassNotFoundException { return Class.forName(API + name); }

    private DhSurface(ClientLevel client) throws ReflectiveOperationException {
        var delayed = api("DhApi$Delayed");
        repo = delayed.getField("terrainRepo").get(null);
        Object world = delayed.getField("worldProxy").get(null);
        level = api("interfaces.world.IDhApiWorldProxy").getMethod("getSinglePlayerLevel").invoke(world);
        unwrap = api("interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject");
        if (repo == null || level == null || unwrap.invoke(level) != client) throw new IllegalStateException("No matching DH level");
        var type = api("interfaces.data.IDhApiTerrainDataRepo");
        cache = type.getMethod("createSoftCache");
        column = type.getMethod("getColumnDataAtBlockPos", api("interfaces.world.IDhApiLevelWrapper"),
                int.class, int.class, api("interfaces.data.IDhApiTerrainDataCache"));
        payload = api("objects.DhApiResult").getField("payload");
        var point = api("objects.data.DhApiTerrainDataPoint");
        top = point.getField("topYBlockPos");
        state = point.getField("blockStateWrapper");
        biome = point.getField("biomeWrapper");
        worker.allowCoreThreadTimeOut(true);
    }

    void request(int x, int z) {
        if (!closed) worker.execute(() -> load(x, z));
    }

    SurfaceTile poll() { return ready.poll(); }

    private void load(int tx, int tz) {
        if (closed) return;
        try (var local = (AutoCloseable)cache.invoke(repo)) {
            int[] data = new int[SurfaceTile.AREA];
            int hits = 0;
            // Four 64 x 64 DH sections per tile. Test their centres before reading
            // individual columns. A miss leaves the authoritative base survey intact.
            int span = 64 / SurfaceTile.STEP;
            for (int i = 0; i < SurfaceTile.N; i += span) for (int j = 0; j < SurfaceTile.N; j += span) {
                if (closed) return;
                int x = tx * SurfaceTile.SIZE + i * SurfaceTile.STEP;
                int z = tz * SurfaceTile.SIZE + j * SurfaceTile.STEP;
                if (read(local, x + 32, z + 32) == 0 && read(local, x, z) == 0) continue;
                for (int b = 0; b < span; b++) for (int a = 0; a < span; a++) {
                    int sample = read(local, x + a * SurfaceTile.STEP, z + b * SurfaceTile.STEP);
                    if (sample == 0) continue;
                    data[(j + b) * SurfaceTile.N + i + a] = sample;
                    hits++;
                }
            }
            if (hits != 0 && !closed) ready.add(new SurfaceTile(tx, tz, data));
            found += hits;
            read++;
        } catch (Exception | LinkageError error) {
            if (!closed) LogUtils.getLogger().warn("DH surface reader stopped, using base survey", error);
            close();
        }
    }

    private int read(Object local, int x, int z) throws ReflectiveOperationException {
        var points = (Object[])payload.get(column.invoke(repo, level, x, z, local));
        if (points == null) return 0;
        for (Object p : points) {
            if (p == null || state.get(p) == null) continue;
            if (!(unwrap.invoke(state.get(p)) instanceof BlockState block) || block.isAir()) continue;
            int y = top.getInt(p);
            Object region = biome.get(p);
            Object unwrapped = region == null ? null : unwrap.invoke(region);
            if (unwrapped instanceof Holder<?> h) unwrapped = h.value();
            return material(block, unwrapped instanceof Biome b ? b : null, x, y, z);
        }
        return 0;
    }

    static int material(BlockState block, Biome region, int x, int y, int z) {
        int rgb = block.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
        if (region != null) {
            if (block.is(Blocks.WATER)) rgb = region.getWaterColor();
            else if (block.is(Blocks.GRASS_BLOCK) || block.is(Blocks.SHORT_GRASS) || block.is(Blocks.TALL_GRASS))
                rgb = region.getGrassColor(x, z);
            else if (block.getBlock() instanceof LeavesBlock) rgb = region.getFoliageColor();
        }
        return rgb == 0 ? 0 : SurfaceTile.pack(y, rgb);
    }

    @Override public void close() {
        closed = true;
        worker.getQueue().clear();
        worker.shutdown();
        ready.clear();
        LogUtils.getLogger().debug("DH high cruise read {} tiles, {} mapped columns", read, found);
    }
}
