package dev.starship.smoke;

import dev.starship.Starship;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Smoke source set only. Wall time between frames includes the configured FPS cap. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class Samples {
    private static final long[] ticks = new long[10000], frames = new long[120000];
    private static int nt, nf;
    private static long start, last;
    private static volatile boolean recording;

    @SubscribeEvent public static void beginTick(ServerTickEvent.Pre event) {
        start = recording ? System.nanoTime() : 0;
    }

    @SubscribeEvent public static void endTick(ServerTickEvent.Post event) {
        if (recording && start != 0 && nt < ticks.length) ticks[nt++] = System.nanoTime() - start;
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event) {
        if (!recording) return;
        long now = System.nanoTime();
        if (last != 0 && nf < frames.length) frames[nf++] = now - last;
        last = now;
    }

    static void begin() {
        nt = nf = 0;
        last = 0;
        recording = true;
    }

    private static double percentile(long[] sorted, int count, int percent) {
        return sorted[(int) Math.ceil(percent * count / 100.0) - 1] / 1e6;
    }

    static void finish(Minecraft mc, String stage) throws IOException {
        recording = false;
        mc.getSingleplayerServer().submit(() -> {}).join();
        var net = mc.getConnection().getConnection();
        if (nt == 0 || nf == 0) throw new IllegalStateException("empty measurement");
        Arrays.sort(ticks, 0, nt);
        Arrays.sort(frames, 0, nf);
        String line = String.format(Locale.ROOT,
                "%s ticks=%d tickP95ms=%.4f frames=%d frameP95ms=%.4f tickP50ms=%.4f tickP99ms=%.4f "
                + "frameP50ms=%.4f frameP99ms=%.4f lastRxAvg=%.1f lastTxAvg=%.1f%n",
                stage, nt, percentile(ticks, nt, 95), nf, percentile(frames, nf, 95),
                percentile(ticks, nt, 50), percentile(ticks, nt, 99), percentile(frames, nf, 50), percentile(frames, nf, 99),
                net.getAverageReceivedPackets(), net.getAverageSentPackets());
        Files.writeString(Path.of("timings.txt"), line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.print(line);
    }
}
