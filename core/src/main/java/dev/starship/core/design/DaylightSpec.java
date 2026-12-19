package dev.starship.core.design;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/** Same grid as Daylight/build.py. The shell is centred, so the middle column has X = 0. */
public final class DaylightSpec {
    private static final Properties DIMENSIONS = readDimensions();
    public static final Point HATCH_TRAVEL = new Point(decimal("hatch.out"), 0, decimal("hatch.slide"));
    public static final List<Box> WINDOWS = windows();

    public static final ShipSpec INSTANCE = new ShipSpec(
            new Box(-4.375, -1.125, -19, 5.25, 4.25, 19),
            new FlightLimits(14, 5, 6, 16, 7.6, 7.2, 24),
            deck(),
            8,
            Set.of("minecraft:stone", "minecraft:iron_block", "minecraft:gold_block", "minecraft:diamond_block",
                    "minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks",
                    "minecraft:white_concrete", "minecraft:black_concrete", "minecraft:gray_concrete",
                    "minecraft:smooth_quartz", "minecraft:bookshelf", "minecraft:sea_lantern",
                    "minecraft:cobblestone", "minecraft:stone_bricks"));

    private static Properties readDimensions() {
        var values = new Properties();
        try (var source = DaylightSpec.class.getResourceAsStream("daylight.properties")) {
            if (source == null) throw new IllegalStateException("Missing Daylight deck dimensions");
            values.load(source);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load Daylight deck dimensions", error);
        }
        return values;
    }

    private static int integer(String name) { return Integer.parseInt(DIMENSIONS.getProperty(name)); }
    private static double decimal(String name) { return Double.parseDouble(DIMENSIONS.getProperty(name)); }

    private static int[] rows(String name) {
        return Arrays.stream(DIMENSIONS.getProperty(name).split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static List<Box> windows() {
        double half = integer("cabin.width") / 2.0;
        int sill = integer("window.sill");
        int height = integer("cabin.height");
        int[] ends = rows("window.rows");
        if (ends.length == 0 || ends.length % 2 != 0) throw new IllegalArgumentException("Unpaired window edges");
        var result = new ArrayList<Box>();
        int previous = integer("hatch.fore");
        for (int i = 0; i < ends.length; i += 2) {
            if (ends[i] <= previous || ends[i + 1] > integer("cabin.fore")) {
                throw new IllegalArgumentException("Overlapping or out-of-bounds window");
            }
            result.add(new Box(-half - .5, sill, ends[i], -half, height, ends[i + 1]));
            result.add(new Box(half, sill, ends[i], half + .5, height, ends[i + 1]));
            previous = ends[i + 1];
        }
        return List.copyOf(result);
    }

    private static DeckPlan deck() {
        int width = integer("cabin.width");
        int height = integer("cabin.height");
        int aft = integer("cabin.aft");
        int fore = integer("cabin.fore");
        int doorStart = integer("hatch.aft");
        int doorEnd = integer("hatch.fore");
        if (width % 2 != 1 || width < 3 || doorStart < aft || doorEnd > integer("build.aft")
                || doorEnd <= doorStart || HATCH_TRAVEL.z() < doorEnd - doorStart) {
            throw new IllegalArgumentException("Invalid Daylight width or boarding clearance");
        }
        double half = width / 2.0;
        double doorCentre = (doorStart + doorEnd) / 2.0;
        // A facing pair and its table share a 1 x 3 footprint. Clear two blocks for seated riders.
        var booths = new ArrayList<Box>();
        for (int z : rows("table.rows")) {
            booths.add(new Box(-half, 0, z - 1, -half + 1, 2, z + 2));
            booths.add(new Box(half - 1, 0, z - 1, half, 2, z + 2));
        }
        return new DeckPlan(
                new Box(-half, -.125, aft, half, 0, fore),
                new Box(-half, 0, aft, half, height, fore),
                new Box(-half, 0, integer("build.aft"), half, height, integer("build.fore")),
                new Box(-.5, 0, aft, .5, height, fore), booths,
                new Point(0, 0, doorCentre),
                new Point(integer("helm.column"), decimal("helm.seat"), integer("helm.row") + .5),
                new Point(half + 2, 0, doorCentre));
    }

    private DaylightSpec() {}
}
