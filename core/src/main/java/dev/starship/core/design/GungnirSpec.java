package dev.starship.core.design;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Properties;

/** The generated drawing uses longitudinal stations 0..120 and a transverse beam. */
public final class GungnirSpec {
    public static final ShipSpec INSTANCE = load();

    private static ShipSpec load() {
        var properties = new Properties();
        try (var source = GungnirSpec.class.getResourceAsStream("gungnir.properties")) {
            properties.load(Objects.requireNonNull(source, "Missing Gungnir deck drawing"));
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
        int count = Integer.parseInt(properties.getProperty("decks"));
        if (count != 4) throw new IllegalArgumentException("Expected four Gungnir decks");
        var lift = numbers(properties.getProperty("lift"), 2);
        var plans = new ArrayList<DeckPlan>(count);
        for (int i = 1; i <= count; i++) {
            String prefix = "deck." + i + ".";
            var bounds = numbers(properties.getProperty(prefix + "bounds"), 5);
            var walk = numbers(properties.getProperty(prefix + "walk"), 4);
            var build = numbers(properties.getProperty(prefix + "build"), 4);
            double floor = bounds[3];
            var fixtures = new ArrayList<Box>();
            for (var line : properties.getProperty(prefix + "fixtures").split("[|]")) {
                var f = numbers(line, 6);
                fixtures.add(new Box(-f[3], floor + f[4], 60 - f[1], -f[2], floor + f[5], 60 - f[0]));
            }
            // Match the millimetre coordinates of the synced seat, including positive zero.
            var entry = new Point(mm(-lift[1]), floor, mm(60 - lift[0]));
            plans.add(new DeckPlan(
                    region(bounds[0], bounds[1], bounds[2], floor - .18, floor),
                    region(walk[0], walk[1], walk[2], floor, floor + walk[3]),
                    region(build[0], build[1], build[2], floor, floor + build[3]),
                    region(build[0], build[1], .5, floor, floor + walk[3]),
                    fixtures, entry, i == 1 ? new Point(0, floor, -11.5) : entry,
                    new Point(15.5, floor, -16)));
        }
        return new ShipSpec(new Box(-14.5, -14, -60, 14.5, 15.5, 60),
                new FlightLimits(14, 5, 6, 12, 7.6, 7.2, 18),
                plans, 8, DaylightSpec.INSTANCE.palette());
    }

    private static double mm(double coordinate) {
        return Math.round(coordinate * 1000) * .001;
    }

    private static Box region(double start, double end, double half, double floor, double ceiling) {
        return new Box(-half, floor, 60 - end, half, ceiling, 60 - start);
    }

    private static double[] numbers(String line, int size) {
        String[] parts = line.split(",", -1);
        if (parts.length != size) throw new IllegalArgumentException("Invalid dimensions " + line);
        double[] values = new double[size];
        for (int i = 0; i < size; i++) {
            values[i] = Double.parseDouble(parts[i]);
            if (!Double.isFinite(values[i])) throw new IllegalArgumentException("Invalid station");
        }
        return values;
    }

    private GungnirSpec() {}
}
