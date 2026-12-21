package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;

/**
 * Fixed work comparison. The server controls all phase transitions. The render thread observes
 * a published window number and excludes intervals that straddle a boundary. Output is written
 * after every window has ended. No render to server waits while measuring.
 */
final class ClockedComparison {
    private static final int WARM = SpaceBenchmark.WARM, COUNT = SpaceBenchmark.WINDOW;
    private static final int RUNS = SpaceBenchmark.RUNS, PHASE = WARM + RUNS * COUNT;
    private static final String[] STAGES = SpaceBenchmark.STAGES;
    private static final int WINDOWS = STAGES.length * RUNS;
    private static final long[][] ticks = new long[WINDOWS][COUNT];
    private static final long[][] frames = new long[WINDOWS][100000];
    private static final int[] samples = new int[WINDOWS];
    private static final long[] spans = new long[WINDOWS];

    // Server thread. 'armed' is published by the client after chamber assembly and the camera reset.
    private static volatile boolean armed, done;
    private static volatile int current = -1, shot = -1, observedPhase = -1;
    private static int time = -1;
    private static long before, began;
    // Render thread.
    private static int previous = -1, shots;
    private static long last;
    private static double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

    static void before(ServerLevel level, Chamber chamber) {
        if (!armed || done) return;
        int phase = ++time / PHASE;
        int step = time % PHASE;
        if (step == 0) {
            observedPhase = phase;
            System.out.println("Starting phase " + STAGES[phase]);
        }
        if (step == WARM / 2 - 13) shot = phase;
        int offset = step - WARM;
        if (offset >= 0) {
            if (shot != -1) throw new IllegalStateException("No warm-up frame " + phase);
            if (offset % COUNT == 0) {
                current = phase * RUNS + offset / COUNT;
                began = System.nanoTime();
            }
            before = System.nanoTime();
        }
        chamber.step(level, phase);
    }

    static void after(ServerLevel level, Chamber chamber) {
        if (time < 0 || done) return;
        int phase = time / PHASE;
        int step = time % PHASE;
        if (phase == 1) chamber.sampleShift();
        if (phase == 2) chamber.sampleAngle();
        if (current >= 0) {
            long now = System.nanoTime();
            int index = (step - WARM) % COUNT;
            ticks[current][index] = now - before;
            if (index == COUNT - 1) {
                spans[current] = now - began;
                current = -1;
            }
        }
        if (step + 1 == PHASE) {
            chamber.finishStage(level, phase);
            chamber.verify(level);
            if (phase + 1 == STAGES.length) done = true;
        }
    }

    static void frame() throws IOException {
        int window = current;
        long now = System.nanoTime();
        if (window >= 0) {
            if (previous == window) {
                int n = samples[window]++;
                if (n >= frames[window].length) throw new IllegalStateException("Frame sample overflow");
                frames[window][n] = now - last;
            }
        }
        // Include warm-up here. Quick checks sample less than one shuttle period.
        if (observedPhase == 1) {
            double z = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().z;
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        previous = window;
        last = now;
        int request = shot;
        if (request < 0) return;
        if (window >= 0 || shots++ != request) throw new IllegalStateException("Unexpected capture");
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            image.writeToFile(Path.of(STAGES[request] + ".png"));
        }
        shot = -1;
    }

    static void tick(Minecraft mc, int step) throws IOException {
        if (step == 0) armed = true;
        if (!done) return;
        if (shots != STAGES.length || !Chamber.ENGINE.equals("terrain") && maxZ - minZ < 30)
            throw new IllegalStateException("Incomplete motion or captures");
        if (!mc.player.isCreative() || mc.player.isSpectator() || !mc.options.hideGui || Math.abs(mc.player.getXRot()) > 1)
            throw new IllegalStateException("Player or camera changed");
        System.out.println("Camera travel " + minZ + " .. " + maxZ);
        var stats = new StringBuilder("phase,run,ticks,frame_intervals,span_ms,over_50ms\n");
        for (int i = 0; i < WINDOWS; i++) {
            int late = 0;
            for (var n : ticks[i]) {
                if (n <= 0) throw new IllegalStateException("Missing tick " + i);
                if (n > 50_000_000L) late++;
            }
            String phase = STAGES[i / RUNS];
            int run = i % RUNS + 1;
            stats.append(String.format(Locale.ROOT, "%s,%d,%d,%d,%.4f,%d%n",
                    phase, run, COUNT, samples[i], spans[i] / 1e6, late));
            SpaceBenchmark.save(phase, run, COUNT, samples[i], ticks[i], frames[i]);
        }
        Files.writeString(Path.of("windows.csv"), stats);
        Files.writeString(Path.of("result.txt"), "PASS " + Chamber.ENGINE
                + " 13712 verified blocks " + RUNS + " windows per stage, fixed server clock");
        mc.stop();
    }

    private ClockedComparison() {}
}
