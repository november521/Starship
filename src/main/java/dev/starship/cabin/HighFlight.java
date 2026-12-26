package dev.starship.cabin;

import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.TransferRoster;
import dev.starship.cruise.Voyage;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.FlightSurvey;
import dev.starship.platform.ShipSpace;
import dev.starship.platform.ShipSpace.Clearance;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** One server-owned high-altitude leg. The cabin and its occupants keep a common
 * loaded frame throughout the skip. Stop freezes the actual integrated route, never
 * a client coordinate. Returning to vanilla tracking is a single roster commit. */
final class HighFlight implements AutoCloseable {
    private static final TicketType<UUID> DROP = TicketType.create("starship:drop_origin", UUID::compareTo, 80);
    private ChunkPos anchor;
    private final CabinEntity ship;
    private final CabinTravel physical;
    private final CabinNavigation nav;
    private final CruiseCourse course;
    private FlightSurvey survey;
    private Set<UUID> aboard;
    private final ServerLevel level;
    private Pose at;
    private ArrivalTickets tickets;
    private TransferRoster rejoining;
    private int wait, held;
    private boolean stopping;
    private String reason;

    HighFlight(CabinEntity ship, CabinTravel physical, CabinNavigation nav, CruiseCourse course) {
        this.ship = ship;
        this.physical = physical;
        this.nav = nav;
        this.course = course;
        level = (ServerLevel) ship.level();
        survey = new FlightSurvey(level);
    }

    Pose position() { return at == null ? ship.pose() : at; }
    boolean stopping() { return stopping; }
    boolean moved() { return at != null && Voyage.distance(at, ship.pose()) > 1e-5; }
    void acknowledge(UUID id, int epoch) { if (rejoining != null) rejoining.acknowledge(id, epoch); }
    void left(UUID id) { if (rejoining != null) rejoining.disconnected(id); }

    // An explicit exit moves the player straight to their route coordinates.
    // Keep the source ticking even if that was the last player. Login/logout
    // continues to use the original cancellation path without this ticket.
    void holdOrigin() {
        if (rejoining != null || anchor != null) return;
        anchor = ship.chunkPosition();
        level.getChunkSource().addRegionTicket(DROP, anchor, 2, ship.getUUID());
        stop(null);
    }

    void stop(String why) {
        if (stopping) return;
        stopping = true;
        reason = why;
        if (tickets != null && !course.arrived(at)) {
            tickets.close();
            tickets = null;
        }
        nav.publish(NavMode.ARRIVAL);
    }

    private boolean climb() {
        var here = ship.pose();
        double to = ship.cruiseAltitude() - here.y();
        if (to <= 1e-6) return true;
        var next = new Pose(here.x(), here.y() + Math.min(to, CruiseCourse.ASCENT / 20.0), here.z(), here.yaw());
        var box = physical.bounds(here).minmax(physical.bounds(next)).inflate(.005, 0, .005);
        if (physical.inspect(box) != Clearance.CLEAR) nav.finish("climb_blocked");
        else {
            ship.moveCabin(next);
            nav.publish(NavMode.CLIMB);
        }
        return false;
    }

    private boolean align() {
        var here = ship.pose();
        var aligned = course.align(here);
        if (aligned == here) return true;
        var turn = physical.bounds(here).minmax(physical.bounds(aligned)).inflate(.015, 0, .015);
        if (physical.inspect(turn) != Clearance.CLEAR) nav.finish("turn_blocked");
        else {
            ship.moveCabin(aligned);
            nav.publish(NavMode.TURN);
        }
        return false;
    }

    boolean tick(Set<UUID> crew, int view) {
        if (rejoining != null) {
            tickets.prepare();
            if (rejoining.complete() || ++wait >= 200) {
                // READY confirms the client has the endpoint, not that the server's
                // throttled PLAYER tickets are installed. Avoid a temporary HIDDEN
                // section (and despawn of the occupied hull) as the survey closes.
                // Vanilla expires POST_TELEPORT after five ticks. Radius 2 keeps
                // just the anchor entity-ticking and never follows the route.
                if (!crew.isEmpty()) level.getChunkSource().addRegionTicket(
                        TicketType.POST_TELEPORT, ship.chunkPosition(), 2, ship.getId());
                nav.finish(rejoining.complete() ? reason : "sync_slow");
            }
            return false;
        }
        if (anchor != null && ship.tickCount % 40 == 0)
            level.getChunkSource().addRegionTicket(DROP, anchor, 2, ship.getUUID());
        if (crew.isEmpty() && anchor == null) {
            nav.finish(null);
            return false;
        }
        // A returning saved member has no client tiles. Refill the local disk
        // through the same capped queue, without granting another ticket window.
        if (aboard == null || !aboard.equals(crew)) {
            if (!stopping && aboard != null && !aboard.containsAll(crew)) {
                survey.close();
                survey = new FlightSurvey(level);
            }
            aboard = Set.copyOf(crew);
        }
        if (!stopping && !survey.tick(course, position(), ship::sendSurface)) {
            nav.abort("survey_failed");
            return false;
        }
        if (stopping) return arrive(crew);
        if (at == null) {
            if (!climb() || !align()) return false;
            if (!ship.highReady()) {
                nav.finish("climb_blocked");
                return false;
            }
            at = ship.pose();
            ship.track(at);
        }
        // With the complete hull above the build ceiling a missing chunk cannot
        // contain a terrain obstacle. Keep checking the border and live traffic.
        Pose next = course.advance(at, Double.POSITIVE_INFINITY, view);
        var swept = physical.bounds(at).minmax(physical.bounds(next)).inflate(.005, 0, .005);
        if (swept.minY < level.getMaxBuildHeight() + 3 || !ShipSpace.withinWorld(ship, swept, true)
                || physical.traffic(swept) != Clearance.CLEAR) {
            nav.abort("blocked");
            return false;
        }
        at = next;
        ship.track(at);
        if (course.arrived(at)) stop("arrived");
        else if (course.speed() == 0 && view == 0 && ++held >= 400) nav.abort("slow_view");
        else {
            if (view != 0) held = 0;
            nav.publish(NavMode.HIGH);
            if (course.remaining(at) <= 6144) prepare(course.target());
        }
        return false;
    }

    private void prepare(Pose goal) {
        if (tickets == null) {
            // The live heading is quantized to float. Use this exact orientation
            // for both reservation and clearance at a chunk boundary.
            var landing = new Pose(goal.x(), at.y(), goal.z(), at.yaw());
            tickets = ArrivalTickets.reserve(level, ship.plan().hull.transformed(landing), 64);
        }
        if (tickets != null) tickets.prepare();
    }

    private boolean arrive(Set<UUID> crew) {
        CabinColumns.of(level).arriving(level.getServer().getTickCount());
        prepare(at);
        if (tickets == null || !tickets.ready()) {
            if (++wait > 600) nav.finish("timeout");
            return false;
        }
        if (!ship.readyToMove() || ship.wellRider() != -1 ||
                physical.inspect(physical.bounds(at).inflate(.005, 0, .005)) != Clearance.CLEAR) {
            nav.finish("target_blocked");
            return false;
        }
        if (crew.isEmpty()) {
            // The ship still stops where the player left it. No client is
            // waiting for a roster acknowledgement on an uncrewed transfer.
            ship.moveCabin(at);
            nav.finish(null);
            return true;
        }
        rejoining = new TransferRoster(crew, ship.epoch());
        rejoining.commit();
        ship.moveCabin(at);
        wait = 0;
        nav.publish(NavMode.REJOIN);
        return true;
    }

    @Override public void close() {
        survey.close();
        if (anchor != null) level.getChunkSource().removeRegionTicket(DROP, anchor, 2, ship.getUUID());
        if (tickets != null) tickets.close();
    }
}
