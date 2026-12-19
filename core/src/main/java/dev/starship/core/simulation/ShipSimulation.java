package dev.starship.core.simulation;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DeckPlan;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.flight.Flight;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.core.interior.Interior;
import dev.starship.core.interior.Walker;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntToDoubleFunction;
import java.util.function.Predicate;

/**
 * One instance per server-side ship, confined to the server tick thread.
 * The platform owns world pose. Crew IDs are local to a running session and are never persisted.
 */
public final class ShipSimulation {
    public enum Role { PILOT, PASSENGER }
    public record Step(Pose pose, boolean blocked) {}

    public static final int VACANT = -1;
    private static final int EDIT_INTERVAL = 3;

    private static final class Rider {
        Walker walker;
        int keys;
        long lastInput;
        long nextEdit;
        boolean transferHeld;

        Rider(Point feet) {
            walker = new Walker(feet);
        }

        int activeKeys(long now) {
            return now - lastInput > Keys.TIMEOUT_TICKS ? 0 : keys;
        }
    }

    private final ShipSpec spec;
    private final Interior interior;
    private final Map<Integer, Rider> crew = new LinkedHashMap<>();
    private Flight flight = Flight.STOP;
    private int pilot = VACANT;
    private long clock;
    private long crewRevision;

    public ShipSimulation(ShipSpec spec) {
        this.spec = spec;
        interior = new Interior(spec);
    }

    public int pilot() { return pilot; }
    public long crewRevision() { return crewRevision; }
    public Map<Cell, String> blocks() { return interior.snapshot(); }

    public void visitCrew(BiConsumer<Integer, Point> visitor) {
        crew.forEach((id, rider) -> visitor.accept(id, rider.walker.feet()));
    }

    public void restore(Map<Cell, String> saved) {
        interior.restore(saved);
        crew.clear();
        stopPilot();
        crewRevision++;
    }

    public boolean canBoard(int id, Role role) {
        Objects.requireNonNull(role);
        return id != VACANT && (crew.containsKey(id) || crew.size() < spec.capacity())
                && (role != Role.PILOT || pilot == VACANT || pilot == id);
    }

    public boolean board(int id, Role role) {
        if (!canBoard(id, role)) return false;
        if (pilot == id) stopPilot();
        if (role == Role.PILOT) pilot = id;
        var position = role == Role.PILOT ? spec.deck().helm() : spec.deck().entry();
        var rider = crew.computeIfAbsent(id, ignored -> new Rider(position));
        rider.keys = 0;
        rider.walker = new Walker(position);
        rider.transferHeld = false;
        crewRevision++;
        return true;
    }

    public void leave(int id) {
        if (crew.remove(id) == null) return;
        if (pilot == id) stopPilot();
        crewRevision++;
    }

    private void stopPilot() {
        pilot = VACANT;
        flight = Flight.STOP;
    }

    public void input(int id, int keys) {
        Rider rider = crew.get(id);
        if (rider == null) return;
        rider.keys = keys & Keys.MASK;
        rider.lastInput = clock;
    }

    public Interior.Result place(int id, String material, Function<Point, Optional<Cell>> pick) {
        Objects.requireNonNull(material);
        return edit(id, pick, cell -> interior.place(cell, material, this::occupied));
    }

    public Interior.Result remove(int id, Function<Point, Optional<Cell>> pick) {
        return edit(id, pick, interior::remove);
    }

    /** Targeting runs only for eligible riders, with the authoritative local position. */
    private Interior.Result edit(int id, Function<Point, Optional<Cell>> pick, Function<Cell, Interior.Result> apply) {
        Rider rider = crew.get(id);
        if (rider == null || id == pilot || clock < rider.nextEdit) return Interior.Result.UNCHANGED;
        rider.nextEdit = clock + EDIT_INTERVAL;
        Point feet = rider.walker.feet();
        return pick.apply(feet).filter(cell -> spec.levelAt(spec.deck().floor() + cell.y()) == spec.levelAt(feet.y()))
                .map(apply).orElse(Interior.Result.UNCHANGED);
    }

    private boolean occupied(Box box) {
        for (Rider rider : crew.values()) {
            Box body = DeckPlan.playerBox(rider.walker.feet());
            double floor = spec.decks().get(spec.levelAt(body.minY())).floor();
            if (box.intersects(new Box(body.minX(), floor, body.minZ(),
                    body.maxX(), body.maxY(), body.maxZ()))) return true;
        }
        return false;
    }

    /** Suspend propulsion without releasing the helm or stopping the cabin simulation. */
    public void halt() {
        flight = Flight.STOP;
        if (pilot != VACANT) crew.get(pilot).keys = 0;
    }

    /** Resolve all local movement against the same starting heading, independent of passenger order. */
    public void tickCabin(Pose current, IntToDoubleFunction heading) {
        clock++;
        for (var entry : crew.entrySet()) {
            int id = entry.getKey();
            if (id == pilot) continue;
            Rider rider = entry.getValue();
            int keys = rider.activeKeys(clock);
            double yaw = keys == 0 ? 0 : heading.applyAsDouble(id) - current.yaw();
            int level = spec.levelAt(rider.walker.feet().y());
            int direction = Keys.axis(keys, Keys.DOWN, Keys.UP);
            int target = level + direction;
            boolean vertical = (keys & (Keys.DOWN | Keys.UP)) != 0;
            Walker next;
            if (direction != 0 && !rider.transferHeld && target >= 0 && target < spec.decks().size()
                    && spec.onLift(rider.walker.feet())) {
                next = new Walker(spec.decks().get(target).entry(), 0, direction < 0);
            } else {
                next = rider.walker.step(keys, yaw, spec.decks().get(level).floor(), interior);
            }
            rider.transferHeld = vertical;
            if (!next.feet().equals(rider.walker.feet())) crewRevision++;
            rider.walker = next;
        }
    }

    public Step tick(Pose current, IntToDoubleFunction heading, Predicate<Pose> clear) {
        tickCabin(current, heading);
        if (pilot == VACANT) return new Step(current, false);
        flight = flight.step(crew.get(pilot).activeKeys(clock), spec.limits());
        if (flight.equals(Flight.STOP)) return new Step(current, false);
        Pose next = flight.advance(current);
        if (clear.test(next)) return new Step(next, false);
        flight = Flight.STOP;
        return new Step(current, true);
    }
}
