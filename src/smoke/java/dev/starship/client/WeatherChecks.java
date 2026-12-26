package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.DockIndex;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;

/** Count calls from the real rain/snow passes, independent from the gameplay wetness tests. */
public final class WeatherChecks implements HullWeather.Observer {
    private int strips, blocked, open, hits, splashes, outsideSounds, muffled, cameraSamples;
    private int changes, adjustments;
    private boolean lastCovered, flying;
    private int flightFrames;
    public static void flight(boolean active) { INSTANCE.flying = active; }
    private double lastY;
    private int previous;
    private static final WeatherChecks INSTANCE = new WeatherChecks();

    public static void start() { HullWeather.observer = INSTANCE; }

    @Override public void strip(int x, int z, int terrain, double roof, float partial) {
        strips++;
        if (roof > terrain) blocked++;
        else open++;
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (Mth.floor(eye.x) == x && Mth.floor(eye.z) == z) {
            cameraSamples++;
            lastCovered = roof > eye.y;
            if (flying) {
                check(lastCovered, "camera leak during turn at " + eye + " roof=" + roof);
                flightFrames++;
            }
            if (Double.isFinite(roof) && lastY != roof && partial > 0 && partial < 1) changes++;
            lastY = roof;
        }
    }

    @Override public void lowered() { adjustments++; }

    @Override public void impact(double x, double y, double z, boolean hull) {
        var level = Minecraft.getInstance().level;
        double height = DockIndex.rainHeight(level, x, z);
        if (hull) {
            check(height == y && y > -60, "impact missed hull");
            hits++;
        } else {
            check(height <= y, "splash below ship");
            splashes++;
        }
    }

    @Override public void sound(boolean covered) {
        if (covered) muffled++;
        else outsideSounds++;
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("G1 weather " + why);
    }

    public static void camera(boolean covered, String name) {
        var probe = INSTANCE;
        check(probe.cameraSamples > probe.previous && probe.lastCovered == covered,
                "camera " + name + " covered=" + probe.lastCovered + " samples=" + probe.cameraSamples);
        probe.previous = probe.cameraSamples;
    }

    public static String result() {
        var w = INSTANCE;
        String s = "weather columns=" + w.strips + " clipped=" + w.blocked + " open=" + w.open
                + " fractionalVertices=" + w.adjustments + " cameraFrames=" + w.cameraSamples
                + " flightFrames=" + w.flightFrames + " interpolatedChanges=" + w.changes + " hullImpacts=" + w.hits + " groundImpacts=" + w.splashes
                + " coveredSounds=" + w.muffled + " openSounds=" + w.outsideSounds;
        System.out.println("G1 " + s);
        boolean minimal = Minecraft.getInstance().options.particles().get() == ParticleStatus.MINIMAL;
        check(minimal ? w.hits == 0 && w.splashes == 0 : w.hits > 50 && w.splashes > 50, "particle setting " + s);
        check(w.blocked > 1000 && w.open > 1000 && w.cameraSamples > 200 && w.flightFrames > 20 && w.changes > 25
                && w.adjustments > 100
                && w.muffled > 0 && w.outsideSounds > 0, "unexercised pass " + s);
        return s;
    }

    /** Full vanilla weather window (11x11 or 21x21), timed on the game thread with a loaded real vessel.
     * This measures only our spatial index + transforms + roof lookup, not vanilla or GPU time. */
    public static String benchmark(ClientLevel level, CabinEntity ship, boolean empty) {
        int radius = Minecraft.useFancyGraphics() ? 10 : 5;
        int side = radius * 2 + 1, n = side * side;
        double[] ax = new double[n], az = new double[n];
        for (int i = 0; i < n; i++) {
            int dx = i % side - radius, dz = i / side - radius;
            double length = Math.hypot(dx, dz);
            ax[i] = length == 0 ? 0 : -.5 * dz / length;
            az[i] = length == 0 ? 0 : .5 * dx / length;
        }
        int x = Mth.floor(ship.getX()) + (empty ? 144 : 0);
        int z = Mth.floor(ship.getZ());
        long[] times = new long[400];
        long id = Thread.currentThread().threadId();
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = 0;
        int count = 0;
        for (int pass = -250; pass < times.length; pass++) {
            if (pass == 0) before = bean.getThreadAllocatedBytes(id);
            float partial = (pass & 15) / 16f;
            long t = System.nanoTime();
            int hits = 0;
            for (int i = 0; i < n; i++) {
                double h = DockIndex.rainHeight(level, x + (i % side) - radius + .5, z + (i / side) - radius + .5,
                        ax[i], az[i], partial);
                if (Double.isFinite(h)) hits++;
            }
            if (pass >= 0) {
                times[pass] = System.nanoTime() - t;
                count += hits;
            }
        }
        long bytes = bean.getThreadAllocatedBytes(id) - before;
        check(empty ? count == 0 : count > times.length * n / 3, "benchmark not representative " + count);
        Arrays.sort(times);
        String s = String.format(Locale.ROOT, "%s 400 x %d queries, median=%.3f us p95=%.3f us allocated=%d B hits=%d",
                empty ? "away" : "hull", n, times[199] * .001, times[379] * .001, bytes, count);
        System.out.println("G1 " + s);
        return s;
    }
}
