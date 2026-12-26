package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseDrive;
import dev.starship.cruise.Voyage;
import dev.starship.cruise.TransferRoster;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.ShipSpace;
import dev.starship.ship.ShipEntity;
import dev.starship.space.cabin.Route;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

/** Normal motion and a single commit edge. A member leaving before commit aborts the whole leg. */
final class CabinTravel {
    private final CabinEntity ship;
    private final GungnirHelm helm = new GungnirHelm();
    private Pose start;
    private Route route;
    private int elapsed;
    private Voyage trip;
    private ArrivalTickets tickets;
    private TransferRoster roster;

    final CabinNavigation navigation;

    CabinTravel(CabinEntity ship) {
        this.ship = ship;
        navigation = new CabinNavigation(ship, this);
    }

    AABB bounds(Pose pose) {
        return asBounds(ship.plan().hull.transformed(pose));
    }

    private static AABB asBounds(Box b) {
        return new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    boolean clear(AABB area) {
        return ShipSpace.terrain(ship, area, ship.plan().starship()) == ShipSpace.Clearance.CLEAR && noShips(area);
    }

    ShipSpace.Clearance inspect(AABB area) {
        var result = ShipSpace.terrain(ship, area, ship.plan().starship());
        if (result != ShipSpace.Clearance.CLEAR) return result;
        return traffic(area);
    }

    ShipSpace.Clearance traffic(AABB area) {
        if (!noShips(area)) return ShipSpace.Clearance.BLOCKED;
        for (var p : ship.level().players())
            if (!p.isSpectator() && !ship.contains(p) && !ShipDescent.clearing(ship, p) && area.intersects(p.getBoundingBox()))
                return ShipSpace.Clearance.BLOCKED;
        return ShipSpace.Clearance.CLEAR;
    }

    private boolean noShips(AABB area) {
        var world = ship.level();
        return world.getEntitiesOfClass(CabinEntity.class, area.inflate(80),
                other -> other != ship && other.flight.bounds(other.pose()).intersects(area)).isEmpty()
                && world.getEntitiesOfClass(ShipEntity.class, area.inflate(80),
                other -> asBounds(other.spec().hull().transformed(other.pose())).intersects(area)).isEmpty();
    }

    boolean transferring() { return trip != null || navigation.jumping(); }
    boolean moving() { return route != null || helm.moving() || navigation.active(); }

    void steer(int keys) {
        if (!navigation.active()) helm.input(ship.tickCount, keys);
        else if ((keys & dev.starship.core.controls.Keys.BRAKE) != 0) navigation.abort("cancelled");
    }

    void hover() { helm.stop(); }

    private void manual() {
        var before = ship.pose();
        var next = helm.advance(ship.tickCount, before, ship.plan());
        if (next == before) return;
        var swept = bounds(before).minmax(bounds(next)).inflate(.005, 0, .005);
        // Check the complete hull, including the tail sweep, before moving any crew or blocks.
        if (ship.wellRider() == -1 && ship.level().players().stream()
                .noneMatch(p -> !p.isSpectator() && !ship.contains(p) && !ShipDescent.clearing(ship, p) && swept.intersects(p.getBoundingBox()))) {
            if (clear(swept)) {
                ship.moveCabin(next);
                return;
            }
            if (ship.plan() == CabinPlan.DAYLIGHT && next.y() < before.y()) clipDescent(before, next, swept);
        }
        helm.obstructed();
        ship.notice("blocked");
    }

    /** A rejected 0.3-block descent can leave the first tread above vanilla step height.
     * Consume only the unobstructed part of that tick. A brake never enters this path. */
    private void clipDescent(Pose before, Pose next, AABB swept) {
        double requested = next.y() - before.y();
        var above = swept.setMinY(before.y() + ship.plan().hull.minY());
        // Same horizontal footprint. Check loaded chunks and side clearance before reading the strip.
        if (!ShipSpace.withinWorld(ship, swept, true) || !clear(above)) return;
        var strip = swept.setMaxY(above.minY);
        double dy = Shapes.collide(Direction.Axis.Y, above, ship.level().getBlockCollisions(ship, strip), requested);
        if (dy >= -1e-7 || dy <= requested || !clear(swept.setMinY(above.minY + dy))) return;
        ship.moveCabin(new Pose(next.x(), before.y() + dy, next.z(), next.yaw()));
    }

    boolean run(Route flight) {
        if (ship.plan().starship() || trip != null) return false;
        start = ship.pose();
        elapsed = 0;
        route = flight;
        return true;
    }

    boolean depart(Set<UUID> crew) {
        if (route != null || trip != null || crew.isEmpty()) return false;
        start = ship.pose();
        var dest = start.world(new Point(0, 0, 4096));
        var target = new Pose(dest.x(), dest.y(), dest.z(), start.yaw());
        if (!ShipSpace.withinWorld(ship, bounds(target)) || !clear(bounds(start))) return false;
        var drive = new CruiseDrive(1024, 128, 1_000_000, 100, 600);
        var leg = new Voyage(drive, start, target);
        tickets = ArrivalTickets.reserve((ServerLevel) ship.level(), ship.plan().hull.transformed(target), 0);
        if (tickets == null) return false;
        roster = new TransferRoster(crew, ship.epoch());
        trip = leg;
        return true;
    }

    boolean stop() {
        if (!navigation.abort(null)) return false;
        if (navigation.active()) return true;
        if (trip != null && trip.cancel() != Voyage.Action.CANCELLED) return false;
        release();
        return true;
    }

    void left(UUID id) {
        navigation.left(id);
        if (roster != null && !roster.disconnected(id)) {
            stop();
            ship.notice("cancel");
        }
    }

    void acknowledge(UUID id, int epoch) {
        if (roster != null) roster.acknowledge(id, epoch);
    }

    void release() {
        navigation.close();
        helm.stop();
        if (tickets != null) tickets.close();
        tickets = null;
        trip = null;
        route = null;
        roster = null;
    }

    /** True only on the tick that commits a discrete whole-ship transfer. */
    boolean tick(Set<UUID> crew) {
        if (ship.plan().starship()) {
            if (navigation.active()) return navigation.tick(crew);
            manual();
            return false;
        }
        if (route != null) {
            Pose next = route.at(start, ++elapsed);
            var swept = bounds(ship.pose()).minmax(bounds(next)).inflate(.005, 0, .005);
            if (!clear(swept)) {
                route = null;
                ship.notice("blocked");
                return false;
            }
            ship.moveCabin(next);
            if (elapsed >= route.ticks) route = null;
        }
        if (trip == null) return false;
        if (trip.phase() != Voyage.Phase.SYNCING && (!roster.unchanged(crew) || !ship.pose().equals(start))) {
            stop();
            ship.notice("cancel");
            return false;
        }
        tickets.prepare();
        var action = trip.tick(() -> {
            if (!tickets.ready()) return Voyage.Clearance.PENDING;
            return clear(bounds(trip.destination())) && ship.readyToMove() ? Voyage.Clearance.CLEAR : Voyage.Clearance.BLOCKED;
        }, roster.complete());
        switch (action) {
            case TRANSFER -> {
                roster.commit();
                ship.moveCabin(trip.destination());
                return true;
            }
            case NONE -> { }
            default -> {
                ship.notice(action == Voyage.Action.ARRIVED ? "arrived"
                        : action == Voyage.Action.SYNC_TIMEOUT ? "slow" : "blocked");
                release();
            }
        }
        return false;
    }
}
