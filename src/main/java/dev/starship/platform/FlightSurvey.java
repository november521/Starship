package dev.starship.platform;

import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.SurfaceTile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** A bounded, advisory ground survey. No level/chunk access on workers, no futures
 * joined on the game thread, no seed sent over the network. Only real endpoint
 * tickets can authorize a transfer. */
public final class FlightSurvey implements AutoCloseable {
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(48), Thread.ofPlatform().daemon().name("Starship survey-", 0).factory(),
            new ThreadPoolExecutor.AbortPolicy());
    static { POOL.allowCoreThreadTimeOut(true); }
    private final Sampler sampler;
    private final Set<Long> known = new HashSet<>(), distant = new HashSet<>();
    private final ArrayList<Request> queue = new ArrayList<>();
    private final ConcurrentLinkedQueue<SurfaceTile> completed = new ConcurrentLinkedQueue<>();
    private volatile boolean closed, failed;
    private int cx = Integer.MIN_VALUE, cz, running;
    private record Request(int x, int z, boolean far, double rank) {}

    public static boolean supported(Level world) {
        if (world.dimension() != Level.OVERWORLD || !world.dimensionType().hasSkyLight()
                || world.dimensionType().hasCeiling()) return false;
        if (!(world instanceof ServerLevel server)) return true;
        var g = server.getChunkSource().getGenerator();
        return g.getClass() == FlatLevelSource.class || g.getClass() == NoiseBasedChunkGenerator.class
                && g instanceof NoiseBasedChunkGenerator n && (n.stable(NoiseGeneratorSettings.OVERWORLD)
                || n.stable(NoiseGeneratorSettings.LARGE_BIOMES) || n.stable(NoiseGeneratorSettings.AMPLIFIED));
    }

    public FlightSurvey(ServerLevel level) {
        var chunks = level.getChunkSource();
        sampler = new Sampler(chunks.getGenerator(), chunks.randomState(),
                LevelHeightAccessor.create(level.getMinBuildHeight(), level.getHeight()), chunks.getGenerator().getSeaLevel());
    }

    // Rebuild the small priority list only when crossing a tile boundary. Include two
    // seconds ahead of the visible disk but never extend the path beyond a finite stop.
    private void plan(CruiseCourse course, Pose at, int x, int z) {
        cx = x;
        cz = z;
        queue.clear();
        addRing(course, at, 1, known);
        addRing(course, at, SurfaceTile.FAR, distant);
        queue.sort(Comparator.comparingDouble(Request::rank).reversed());
    }

    private void addRing(CruiseCourse course, Pose at, int factor, Set<Long> seen) {
        int x = Math.floorDiv(cx, factor), z = Math.floorDiv(cz, factor);
        int edge = SurfaceTile.RETAIN;
        seen.removeIf(k -> Math.abs((int)(k >> 32) - x) > edge || Math.abs(k.intValue() - z) > edge);
        var ahead = course.ahead(at, Math.min(2 * CruiseCourse.HIGH, course.remaining(at)));
        double ox = (ahead.x() - at.x()) / (SurfaceTile.SIZE * factor);
        double oz = (ahead.z() - at.z()) / (SurfaceTile.SIZE * factor);
        for (int i = -11; i <= 11; i++) for (int j = -11; j <= 11; j++) {
            int tx = x + i, tz = z + j;
            if (seen.contains(SurfaceTile.key(tx, tz))) continue;
            double along = Math.clamp((i * ox + j * oz) / Math.max(1, ox * ox + oz * oz), 0, 1);
            double near = Math.hypot(i - along * ox, j - along * oz);
            if (near <= SurfaceTile.RADIUS + 1)
                queue.add(new Request(tx, tz, factor > 1, near + along * 2.5));
        }
    }

    public boolean tick(CruiseCourse course, Pose at, Consumer<SurfaceTile> sink) {
        if (failed) return false;
        int x = SurfaceTile.index(at.x()), z = SurfaceTile.index(at.z());
        if (cx != x || cz != z) plan(course, at, x, z);
        for (int i = 0; i < 10; i++) {
            var tile = completed.poll();
            if (tile == null) break;
            running--;
            sink.accept(tile);
        }
        while (!queue.isEmpty() && running < 10) {
            var q = queue.getLast();
            try {
                POOL.execute(() -> {
                    if (closed || failed) return;
                    try {
                        completed.add(sampler.read(q));
                    } catch (RuntimeException e) {
                        failed = true;
                        com.mojang.logging.LogUtils.getLogger().warn("High-altitude survey stopped", e);
                    }
                });
            } catch (RejectedExecutionException busy) {
                break;
            }
            (q.far ? distant : known).add(SurfaceTile.key(q.x, q.z));
            running++;
            queue.removeLast();
        }
        return true;
    }

    @Override public void close() { closed = true; }

    // Only immutable generator inputs from vanilla presets are accepted. An unloaded
    // column uses the world's terrain spline. Buildings, trees and edits require local data or DH.
    private record Sampler(ChunkGenerator generator, RandomState random, LevelHeightAccessor height, int sea) {
        SurfaceTile read(Request tile) {
            int[] data = new int[SurfaceTile.AREA];
            for (int i = 0; i < data.length; i++) {
                int factor = tile.far ? SurfaceTile.FAR : 1;
                int x = (tile.x * SurfaceTile.SIZE + i % SurfaceTile.N * SurfaceTile.STEP) * factor;
                int z = (tile.z * SurfaceTile.SIZE + i / SurfaceTile.N * SurfaceTile.STEP) * factor;
                // Vanilla's Overworld depth is offset(x,z) + (128 - y) / 128.
                // Its zero crossing is a cheap, stable approximation of the relief,
                // without constructing a NoiseChunk and aquifer for every sample.
                int y = generator instanceof FlatLevelSource
                        ? generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, height, random)
                        : Math.clamp((int)Math.round(128 * (1 + random.router().depth().compute(
                                new DensityFunction.SinglePointContext(x, 128, z)))), height.getMinBuildHeight() + 1,
                                height.getMaxBuildHeight() - 1);
                if (y <= height.getMinBuildHeight()) continue;
                boolean wet = y < sea && !(generator instanceof FlatLevelSource);
                var biome = generator.getBiomeSource().getNoiseBiome(x >> 2, Math.max(y, sea) >> 2, z >> 2, random.sampler());
                String id = biome.unwrapKey().map(k -> k.location().getPath()).orElse("");
                int rgb = tint(biome.value(), id, wet, y);
                data[i] = SurfaceTile.pack(wet ? sea : y, rgb);
            }
            return new SurfaceTile(tile.x, tile.z, tile.far, data);
        }

        private static int tint(Biome biome, String id, boolean wet, int y) {
            if (wet) {
                if (id.contains("frozen")) return 0x9ec9e0;
                int water = biome.getWaterColor();
                float deep = Math.clamp((63 - y) * .023f, 0, .5f);
                return (int)((water >> 16 & 255) * (.83f - deep)) << 16
                        | (int)((water >> 8 & 255) * (1.23f - deep)) << 8
                        | (int)((water & 255) * (.87f - deep * .7f));
            }
            if (id.contains("snow") || id.contains("frozen") || id.contains("ice_spikes")
                    || id.contains("grove") || y > 145 && biome.getBaseTemperature() < .35) return 0xe0e9e8;
            if (id.contains("badlands")) return 0xc88152;
            if (id.contains("desert") || id.contains("beach")) return 0xe3d393;
            if (id.contains("stony") || id.contains("peak") || id.contains("windswept") && y > 100) return 0x888c83;
            if (id.contains("savanna")) return 0xafaa58;
            if (id.contains("taiga")) return 0x477454;
            if (id.contains("swamp")) return 0x506343;
            if (id.contains("jungle")) return 0x438125;
            if (id.contains("forest") || id.contains("wooded")) return 0x46742e;
            return 0x87ad52;
        }
    }
}
