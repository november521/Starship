package dev.starship.cabin;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.JumpSequence;
import dev.starship.cruise.TransferRoster;
import dev.starship.cruise.Voyage;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.CruiseWindow;
import dev.starship.platform.ShipSpace;
import dev.starship.platform.ShipSpace.Clearance;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

/** The only G1 long range controller. Every change of position goes through the
 * existing moving-space tick, including the single discontinuity during a jump. */
final class CabinNavigation {
    private final CabinEntity ship;
    private final CabinTravel physical;
    private UUID captain;
    private CruiseCourse course;
    private CruiseWindow window;
    private HighFlight high;
    private JumpSequence jump;
    private ArrivalTickets tickets;
    private TransferRoster roster;
    private record Sight(int tick, int limit) {}
    private final Map<UUID, Sight> views = new HashMap<>();
    private int held, checkAt;
    // A resumed host can run several catch-up ticks before the next player sample.
    private static final long MAX_TICK_GAP_MS = 5_000;
    private long lastTick;
    private boolean stopping;
    private double clearance;
    private Clearance obstacle;

    CabinNavigation(CabinEntity ship, CabinTravel physical) {
        this.ship = ship;
        this.physical = physical;
    }

    boolean active() { return course != null || jump != null; }
    boolean jumping() { return jump != null; }
    boolean autopilot(UUID id) { return course != null && course.automatic() && id.equals(captain); }
    boolean canReclaim(UUID id) { return !active() || autopilot(id); }

    void disembarking(UUID id) {
        if (high != null && high.moved() && (id.equals(captain) || high.stopping()))
            high.holdOrigin();
    }

    void left(UUID id) {
        views.remove(id);
        if (high != null) high.left(id);
        if (roster != null) {
            if (!roster.disconnected(id)) abort("crew_changed");
        } else if (id.equals(captain)) abort("pilot_lost");
    }

    void report(ServerPlayer player, NavIntent m) {
        if (m.action() == NavIntent.Action.VIEW && course != null && m.value() >= 0 && m.value() <= (course.high() ? CruiseCourse.HIGH : CruiseCourse.FAST)) {
            var previous = views.get(player.getUUID());
            if (previous == null || previous.tick != ship.tickCount)
                views.put(player.getUUID(), new Sight(ship.tickCount, m.value()));
        }
        if (m.action() == NavIntent.Action.READY && high != null) high.acknowledge(player.getUUID(), m.epoch());
        if (m.action() == NavIntent.Action.READY && jump != null && jump.committed())
            roster.acknowledge(player.getUUID(), m.epoch());
    }

    boolean start(ServerPlayer p, NavIntent request, Set<UUID> crew) {
        if (active()) return reject(p, "busy");
        if (ship.wellRider() != -1 || ship.thresholdOccupied() || !ship.readyToMove()) return reject(p, "not_ready");
        var from = ship.pose();
        if (physical.inspect(physical.bounds(from)) != Clearance.CLEAR) return reject(p, "blocked");
        boolean warp = request.action() == NavIntent.Action.JUMP;
        boolean skip = !warp && request.value() == CruiseCourse.HIGH;
        if (!Double.isFinite(request.x()) || !Double.isFinite(request.z())) return reject(p, "invalid");
        Pose target;
        switch (request.target()) {
            case OPEN -> {
                if (warp) return reject(p, "invalid");
                target = null;
            }
            case AHEAD -> {
                double d = request.x();
                if (d < 0 || d > CruiseCourse.MAX_DISTANCE) return reject(p, "invalid");
                double angle = Math.toRadians(ship.bow());
                target = new Pose(from.x() - d * Math.sin(angle), from.y(), from.z() + d * Math.cos(angle), from.yaw());
            }
            case POSITION -> target = new Pose(request.x(), from.y(), request.z(), from.yaw());
            case MARK -> {
                var point = Waypoint.read(p).stream().filter(w -> w.id().equals(request.mark())).findFirst().orElse(null);
                if (point == null) return reject(p, "no_point");
                if (!point.local(p)) return reject(p, "dimension");
                target = new Pose(point.x(), from.y(), point.z(), from.yaw());
            }
            default -> { return false; }
        }
        if (target != null) {
            double distance = Voyage.distance(from, target);
            if (distance < (warp ? JumpSequence.MIN_DISTANCE : 8) - 1e-7 || distance > CruiseCourse.MAX_DISTANCE + 1e-7)
                return reject(p, warp ? "jump_range" : "cruise_range");
            if (!skip && !ShipSpace.withinWorld(ship, physical.bounds(target), true)) return reject(p, "border");
        }
        var level = p.serverLevel();
        if (warp) {
            var lease = ArrivalTickets.reserve(level, ship.plan().hull.transformed(target), 64);
            if (lease == null) return reject(p, "capacity");
            tickets = lease;
            jump = new JumpSequence(from, target);
            roster = new TransferRoster(crew, ship.epoch());
            ship.prepareJump();
        } else {
            if (!skip && request.value() != CruiseCourse.FAST && request.value() != CruiseCourse.SLOW) return reject(p, "invalid");
            if (skip) {
                if (!dev.starship.platform.FlightSurvey.supported(level)) return reject(p, "high_unavailable");
                double height = Math.max(from.y(), ship.cruiseAltitude());
                from = new Pose(from.x(), height, from.z(), from.yaw());
                if (target != null) target = new Pose(target.x(), height, target.z(), target.yaw());
            }
            boolean large = ship.plan() == CabinPlan.GUNGNIR;
            var planned = new CruiseCourse(from, large ? GungnirHelm.BOW : 0,
                    (large ? GungnirSpec.INSTANCE : DaylightSpec.INSTANCE).limits().turn(),
                    request.value(), target, request.automatic());
            if (skip && planned.target() != null && !ShipSpace.withinWorld(ship, physical.bounds(planned.target()), true))
                return reject(p, "border");
            course = planned;
            if (skip) high = new HighFlight(ship, physical, this, course);
            else window = new CruiseWindow(level);
            held = 0;
            checkAt = ship.tickCount;
            clearance = 0;
            obstacle = Clearance.LOADING;
        }
        captain = p.getUUID();
        lastTick = Util.getMillis();
        physical.hover();
        ship.newLeg();
        publish(warp ? NavMode.CHARGE : high != null ? NavMode.CLIMB : NavMode.CRUISE);
        return true;
    }

    boolean prepareToPlan() {
        if (course == null) return false;
        if (high != null) return abort(null);
        stopping = true;
        return true;
    }

    private boolean reject(ServerPlayer p, String why) {
        ship.navigationHint(p, why);
        return false;
    }

    void publish(NavMode mode) {
        int value = jump != null ? jump.countdown() : high != null && high.stopping() ? 0 : (int) Math.round(course.speed() * 10);
        double left = jump != null ? Voyage.distance(jump.origin(), jump.destination()) : course.remaining(high == null ? ship.pose() : high.position());
        ship.navigationState(mode, course != null && course.automatic(), value,
                Double.isFinite(left) ? (int) Math.ceil(left - 1e-7) : -1);
    }

    boolean abort(String reason) {
        if (!active()) return true;
        if (high != null && (high.stopping() || high.moved())) {
            high.stop(reason);
            return true;
        }
        if (jump != null && jump.committed()) return false;
        if (jump != null) jump.cancel();
        finish(reason);
        return true;
    }

    void finish(String reason) {
        if (reason != null) ship.navigationHint(reason);
        close();
        ship.newLeg();
        ship.navigationState(NavMode.MANUAL, false, 0, 0);
        physical.hover();
    }

    void close() {
        if (high != null) high.close();
        high = null;
        if (window != null) window.close();
        if (tickets != null) tickets.close();
        course = null;
        stopping = false;
        window = null;
        jump = null;
        roster = null;
        tickets = null;
        captain = null;
        views.clear();
    }

    boolean tick(Set<UUID> crew) {
        if (jump != null && jump.committed()) return jumpTick(crew);
        if (high != null && high.stopping()) return high.tick(crew, 0);
        long now = Util.getMillis();
        if (now - lastTick > MAX_TICK_GAP_MS) {
            abort("interrupted");
            return false;
        }
        lastTick = now;
        if (!ship.authorizedCaptain(captain)) {
            abort("pilot_lost");
            return false;
        }
        if (jump != null) return jumpTick(crew);
        if (high != null) return high.tick(crew, viewLimit(crew));
        cruiseTick(crew);
        return false;
    }

    private boolean jumpTick(Set<UUID> crew) {
        if (!jump.committed() && (!roster.unchanged(crew) || !ship.pose().equals(jump.origin()))) {
            abort("crew_changed");
            return false;
        }
        tickets.prepare();
        var event = jump.tick(() -> {
            if (!tickets.ready()) return Voyage.Clearance.PENDING;
            if (!ship.readyToMove() || ship.thresholdOccupied() || ship.wellRider() != -1
                    || physical.inspect(physical.bounds(jump.destination()).inflate(.005, 0, .005)) != Clearance.CLEAR)
                return Voyage.Clearance.BLOCKED;
            return Voyage.Clearance.CLEAR;
        }, roster.complete());
        if (event == Voyage.Action.TRANSFER) {
            roster.commit();
            flash();
            ship.moveCabin(jump.destination());
            flash();
            publish(NavMode.EXIT);
            return true;
        }
        if (event != Voyage.Action.NONE) {
            finish(switch (event) {
                case ARRIVED -> "arrived";
                case TIMED_OUT -> "timeout";
                case SYNC_TIMEOUT -> "sync_slow";
                default -> "target_blocked";
            });
            return false;
        }
        publish(switch (jump.phase()) {
            case CHARGE -> NavMode.CHARGE;
            case WAIT -> NavMode.PREPARE;
            case ENTRY -> NavMode.ENTRY;
            case EXIT -> NavMode.EXIT;
            case SYNC -> NavMode.SYNC;
            case DONE -> throw new IllegalStateException("Finished leg not released");
        });
        return false;
    }

    /** Two short, local endpoint flashes. No trail is emitted between worlds or chunks. */
    private void flash() {
        var level = (ServerLevel) ship.level();
        var box = physical.bounds(ship.pose());
        level.sendParticles(ParticleTypes.END_ROD, ship.getX(), box.getCenter().y, ship.getZ(),
                72, box.getXsize() * .3, box.getYsize() * .28, box.getZsize() * .3, .18);
    }

    private AABB sweep(Pose a, Pose b) {
        return physical.bounds(a).minmax(physical.bounds(b)).inflate(.005, 0, .005);
    }

    private int viewLimit(Set<UUID> crew) {
        int cap = course.limit();
        for (var id : crew) {
            var sight = views.get(id);
            if (sight == null || ship.tickCount - sight.tick > 25) return 0;
            cap = Math.min(cap, sight.limit);
        }
        return cap;
    }

    private void cruiseTick(Set<UUID> crew) {
        var here = ship.pose();
        if (stopping && course.speed() == 0) {
            finish(null);
            return;
        }
        var aligned = course.align(here);
        if (aligned != here) {
            // The sweep includes the corner arc between endpoints at the maximum yaw rate.
            var turn = sweep(here, aligned).inflate(.01, 0, .01);
            if (physical.inspect(turn) != Clearance.CLEAR) {
                finish("turn_blocked");
                return;
            }
            ship.moveCabin(aligned);
            publish(NavMode.TURN);
            return;
        }
        double remaining = course.remaining(here);
        double distance = Math.min(remaining, CruiseCourse.AHEAD);
        // The braking sweep protects this tick. Give new terrain a head start beyond
        // the visible edge before the pilot gets there, without extending short trips.
        double loadAhead = !stopping && (obstacle == Clearance.CLEAR || obstacle == Clearance.LOADING)
                ? Math.min(remaining, CruiseCourse.AHEAD + 80) : distance;
        window.update(sweep(here, course.ahead(here, loadAhead)));
        // Reuse only the forward braking horizon. The next physical step is independently
        // inspected every tick, including entities which may just have crossed the bow.
        if (ship.tickCount >= checkAt) {
            scan(here, distance);
            checkAt = ship.tickCount + 4;
        }
        int view = stopping ? 0 : viewLimit(crew);
        var next = course.advance(here, clearance, view);
        if (next != here) {
            var result = physical.inspect(sweep(here, next));
            if (result != Clearance.CLEAR) {
                finish(reason(result));
                return;
            }
            ship.moveCabin(next);
            clearance = Math.max(0, clearance - Voyage.distance(here, next));
            if (course.arrived(next)) {
                finish("arrived");
                return;
            }
        }
        if (stopping) {
            if (course.speed() == 0) finish(null);
            else publish(NavMode.STOPPING);
            return;
        }
        boolean noRoom = clearance <= 16.1;
        if (next == here && noRoom && obstacle != Clearance.LOADING) {
            finish(reason(obstacle));
            return;
        }
        if (next == here && (noRoom || view == 0)) {
            if (++held >= 120) {
                finish(noRoom ? "loading" : "slow_view");
                return;
            }
        } else held = 0;
        if (obstacle != Clearance.CLEAR && clearance < CruiseCourse.required(course.limit()))
            publish(obstacle == Clearance.LOADING ? NavMode.TERRAIN : NavMode.BRAKING);
        else if (view < course.limit()) publish(NavMode.VIEW);
        else publish(NavMode.CRUISE);
    }

    /** Use short probes on diagonals, so terrain off the sides of the course does not
     * stop a long ship. Refine only the first unsafe segment. */
    private void scan(Pose here, double distance) {
        obstacle = Clearance.CLEAR;
        double safe = 0;
        Pose from = here;
        while (safe < distance) {
            double end = Math.min(distance, safe + 32);
            var to = course.ahead(here, end);
            var state = physical.inspect(sweep(from, to));
            if (state != Clearance.CLEAR) {
                obstacle = state;
                double lo = safe, hi = end;
                while (hi - lo > 2) {
                    double mid = (lo + hi) * .5;
                    if (physical.inspect(sweep(from, course.ahead(here, mid))) == Clearance.CLEAR) lo = mid;
                    else hi = mid;
                }
                clearance = lo;
                return;
            }
            safe = end;
            from = to;
        }
        // A protected endpoint needs no clearance beyond the destination itself.
        clearance = course.remaining(here) <= distance ? Double.POSITIVE_INFINITY : distance;
    }

    private static String reason(Clearance state) {
        return switch (state) {
            case LOADING -> "loading";
            case BORDER -> "border";
            default -> "blocked";
        };
    }
}
