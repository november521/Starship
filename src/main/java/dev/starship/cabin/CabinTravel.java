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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** Normal motion and a single commit edge. A member leaving before commit aborts the whole leg. */
final class CabinTravel {
    private final CabinEntity ship;
    private Pose start;
    private Route route;
    private int elapsed;
    private Voyage trip;
    private ArrivalTickets tickets;
    private TransferRoster roster;

    CabinTravel(CabinEntity ship) { this.ship = ship; }

    AABB bounds(Pose pose) {
        return asBounds(ship.plan().hull.transformed(pose));
    }

    private static AABB asBounds(Box b) {
        return new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    boolean clear(AABB area) {
        if (!ShipSpace.clear(ship, area)) return false;
        var world = ship.level();
        return world.getEntitiesOfClass(CabinEntity.class, area.inflate(38),
                other -> other != ship && other.flight.bounds(other.pose()).intersects(area)).isEmpty()
                && world.getEntitiesOfClass(ShipEntity.class, area.inflate(80),
                other -> asBounds(other.spec().hull().transformed(other.pose())).intersects(area)).isEmpty();
    }

    boolean transferring() { return trip != null; }
    boolean moving() { return route != null; }

    boolean run(Route flight) {
        if (trip != null) return false;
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
        if (trip != null && trip.cancel() != Voyage.Action.CANCELLED) return false;
        release();
        return true;
    }

    void left(UUID id) {
        if (roster != null && !roster.disconnected(id)) {
            stop();
            ship.notice("cancel");
        }
    }

    void acknowledge(UUID id, int epoch) {
        if (roster != null) roster.acknowledge(id, epoch);
    }

    void release() {
        if (tickets != null) tickets.close();
        tickets = null;
        trip = null;
        route = null;
        roster = null;
    }

    /** True only on the tick that actually changes the physical location by 4096. */
    boolean tick(Set<UUID> crew) {
        if (route != null) {
            Pose next = route.at(start, ++elapsed);
            var swept = bounds(ship.pose()).minmax(bounds(next)).inflate(.005, 0, .005);
            // At a landing site the underside can touch the ground, never penetrate it.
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
