import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.FlightLimits;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Pose;
import dev.starship.core.simulation.ShipSimulation;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Offline geometry experiment for docs/high-speed-flight.md. Uses the actual core tick.
 * No world, chunk generation, client or network. Does not enter either Gradle source set.
 */
public final class HighSpeedProbe {
    private static final ShipSpec SHIP = DaylightSpec.INSTANCE;
    private static final Pose START = new Pose(0, 100, 0, 0);
    private static final Box WALL = new Box(-10, 90, 25, 10, 110, 26);
    private static final int SPEED = 1024;
    private static final int DISTANCE = 16384;
    private record Chunk(int x, int z) {}

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    // Exact only for this experiment's fixed yaw, constant altitude and forward +Z translation.
    private static Box straightSweep(Pose start, Pose end) {
        var a = SHIP.hull().transformed(start);
        var b = SHIP.hull().transformed(end);
        return new Box(a.minX(), a.minY(), a.minZ(), a.maxX(), a.maxY(), b.maxZ());
    }

    // Mirror ShipSpace.clear's one-block margin, including floor rounding below zero.
    private static Set<Chunk> footprint(Box bounds) {
        Set<Chunk> result = new HashSet<>();
        int x0 = (int) Math.floor(bounds.minX() - 1) >> 4;
        int x1 = (int) Math.floor(bounds.maxX() + 1) >> 4;
        int z0 = (int) Math.floor(bounds.minZ() - 1) >> 4;
        int z1 = (int) Math.floor(bounds.maxZ() + 1) >> 4;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) result.add(new Chunk(x, z));
        }
        return result;
    }

    private static ShipSimulation withPilot(ShipSpec spec) {
        var simulation = new ShipSimulation(spec);
        check(simulation.board(1, ShipSimulation.Role.PILOT), "Boarding failed");
        return simulation;
    }

    public static void main(String[] args) {
        var normal = withPilot(SHIP);
        var pose = START;
        int tick = 0;
        while (++tick <= 100) {
            normal.input(1, Keys.FORWARD);
            var step = normal.tick(pose, id -> 0, p -> !SHIP.hull().transformed(p).intersects(WALL));
            if (step.blocked()) break;
            pose = step.pose();
        }
        check(tick <= 100 && SHIP.hull().transformed(pose).maxZ() <= WALL.minZ(), "Normal flight missed wall");
        System.out.printf(Locale.ROOT, "Normal: braked at tick %d, centre z=%.3f%n", tick, pose.z());

        // Force cruise speed in one tick without changing any shipped parameters.
        var l = SHIP.limits();
        var limits = new FlightLimits(SPEED, l.reverse(), l.vertical(), l.turn(),
                SPEED * 20.0, l.liftAcceleration(), l.turnAcceleration());
        var fast = new ShipSpec(SHIP.hull(), limits, SHIP.deck(), SHIP.capacity(), SHIP.palette());
        var direct = withPilot(fast);
        direct.input(1, Keys.FORWARD);
        var step = direct.tick(START, id -> 0, p -> !SHIP.hull().transformed(p).intersects(WALL));
        var end = SHIP.hull().transformed(step.pose());
        check(!step.blocked() && end.minZ() > WALL.maxZ(), "Recheck endpoint-only assumption");
        var swept = withPilot(fast);
        swept.input(1, Keys.FORWARD);
        var guarded = swept.tick(START, id -> 0, p -> !straightSweep(START, p).intersects(WALL));
        check(guarded.blocked() && guarded.pose().equals(START), "Sweep missed wall");
        System.out.printf(Locale.ROOT, "Fast: dz=%.1f, end z=[%.1f, %.1f], endpoint missed wall, sweep blocked%n",
                step.pose().z(), end.minZ(), end.maxZ());

        var target = new Pose(0, START.y(), DISTANCE, 0);
        var corridor = footprint(straightSweep(START, target));
        var origin = footprint(SHIP.hull().transformed(START));
        var arrival = footprint(SHIP.hull().transformed(target));
        var turned = footprint(SHIP.hull().transformed(new Pose(0, START.y(), DISTANCE, 45)));
        var endpoints = new HashSet<>(origin);
        endpoints.addAll(arrival);
        check(corridor.containsAll(endpoints) && corridor.size() == 2056, "Recheck corridor geometry");
        check(origin.size() == 8 && arrival.size() == 8 && turned.size() == 16, "Recheck hull footprint");
        System.out.printf(Locale.ROOT, "Distinct chunk columns: corridor=%d, both ends=%d, arrival 0 deg=%d, 45 deg=%d%n",
                corridor.size(), endpoints.size(), arrival.size(), turned.size());
    }
}
