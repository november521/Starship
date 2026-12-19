package dev.starship.navigation;

import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseDrive;
import dev.starship.cruise.Voyage;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.ShipSpace;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** One server-side controller per vessel. No static routes, global player edits or world saves. */
public final class CruiseController {
    private final Entity ship;
    private final ShipSpace space;
    private final CruiseDrive drive;
    private final Consumer<CruiseReadout> publish;
    private final Set<UUID> waitingFor = new HashSet<>();
    private ArrivalTickets tickets;
    private Voyage trip;

    public CruiseController(Entity ship, ShipSpace space, CruiseDrive drive, Consumer<CruiseReadout> publish) {
        this.ship = ship;
        this.space = space;
        this.drive = drive;
        this.publish = publish;
    }

    public boolean active() { return trip != null; }

    private static boolean reject(ServerPlayer player, String reason, Object... args) {
        player.displayClientMessage(Component.translatable("starship.cruise." + reason, args), true);
        return false;
    }

    public boolean start(ServerPlayer pilot, Pose origin, Pose target, int neighbourMargin) {
        if (active()) return reject(pilot, "busy");
        if (drive == null) return reject(pilot, "disabled");
        if (target.y() != origin.y() || target.yaw() != origin.yaw()
                || !drive.accepts(Voyage.distance(origin, target))) {
            return reject(pilot, "range", drive.minDistance(), drive.maxDistance());
        }
        var bounds = space.arrivalBounds(target);
        if (!space.withinWorld(ship, bounds)) return reject(pilot, "border");
        if (!space.clearArrival(ship, origin)) return reject(pilot, "departure");
        var planned = new Voyage(drive, origin, target);
        tickets = ArrivalTickets.reserve(pilot.serverLevel(), bounds, neighbourMargin);
        if (tickets == null) return reject(pilot, "capacity");
        trip = planned;
        publish.accept(CruiseReadout.from(tickets.id(), trip, tickets.footprint()));
        return true;
    }

    public boolean cancel() {
        if (!active() || trip.cancel() != Voyage.Action.CANCELLED) return false;
        finish("cancelled");
        return true;
    }

    public void acknowledge(ServerPlayer rider, UUID id) {
        if (active() && trip.phase() == Voyage.Phase.SYNCING && tickets.id().equals(id)
                && rider.getVehicle() == ship) waitingFor.remove(rider.getUUID());
    }

    public void tick(Pose current, Predicate<Pose> unoccupied) {
        var phase = trip.phase();
        if (phase != Voyage.Phase.SYNCING && !current.equals(trip.origin())) {
            cancel();
            return;
        }
        if (trip.preparing() || phase == Voyage.Phase.SYNCING) tickets.prepare();
        var action = trip.tick(() -> inspect(unoccupied), waitingFor.isEmpty());
        switch (action) {
            case TRANSFER -> transfer(trip.destination());
            case ARRIVED -> finish("arrived");
            case BLOCKED -> finish("blocked");
            case TIMED_OUT -> finish("timeout");
            case SYNC_TIMEOUT -> finish("slow_client");
            case NONE -> { }
            case CANCELLED -> throw new IllegalStateException("Unexpected automatic cancellation");
        }
        if (active() && (phase != trip.phase() || (trip.remainingTicks() > 0 && ship.tickCount % 5 == 0))) {
            publish.accept(CruiseReadout.from(tickets.id(), trip, tickets.footprint()));
        }
    }

    private Voyage.Clearance inspect(Predicate<Pose> unoccupied) {
        if (!tickets.ready()) return Voyage.Clearance.PENDING;
        Pose target = trip.destination();
        if (!space.clearArrival(ship, target) || !unoccupied.test(target)) return Voyage.Clearance.BLOCKED;
        for (var rider : ship.getPassengers()) {
            if (!(rider instanceof ServerPlayer p) || !p.isAlive() || p.hasDisconnected()
                    || p.getVehicle() != ship || p.level() != ship.level()) return Voyage.Clearance.BLOCKED;
        }
        return Voyage.Clearance.CLEAR;
    }

    private void transfer(Pose target) {
        ServerLevel level = (ServerLevel) ship.level();
        // Same dimension. Entity.teleportTo repositions the existing passenger tree through positionRider.
        ship.teleportTo(target.x(), target.y(), target.z());
        for (var rider : ship.getPassengers()) {
            var player = (ServerPlayer) rider;
            waitingFor.add(player.getUUID());
            player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                    player.getYRot(), player.getXRot());
            level.getChunkSource().move(player);
        }
    }

    public void rosterChanged(UUID rider) {
        // After commit keep the lease for the other riders, even if the pilot leaves.
        if (active() && !cancel()) waitingFor.remove(rider);
    }

    private void finish(String reason) {
        release();
        var message = Component.translatable("starship.cruise." + reason);
        for (var rider : ship.getPassengers()) {
            if (rider instanceof ServerPlayer player) player.displayClientMessage(message, true);
        }
    }

    public void release() {
        if (!active()) return;
        tickets.close();
        tickets = null;
        trip = null;
        waitingFor.clear();
        publish.accept(null);
    }
}
