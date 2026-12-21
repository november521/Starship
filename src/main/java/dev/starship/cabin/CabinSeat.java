package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

/** A fixed block mount stays in the playable world. Only its backing block lives in a cabin column. */
public record CabinSeat(CabinEntity ship, BlockPos block, Link link, Point standing) {
    /** Implemented by the optional Create adapter. No dependency on the mod's classes. */
    public interface Vehicle {
        CabinSeat starship$seat();
        void starship$seat(CabinSeat seat);
    }

    record Link(int id, Cell cell) {
        Point origin() { return new Point(cell.x(), cell.y(), cell.z() + .5); }

        void carry(CabinEntity ship, Player rider) {
            var vehicle = rider.getVehicle();
            if (!(vehicle instanceof Vehicle) || vehicle.getId() != id) return;
            var local = origin();
            var world = ship.pose().world(local);
            vehicle.setPos(world.x(), world.y(), world.z());
            // Let the vehicle choose its own passenger offset, including player scale.
            vehicle.positionRider(rider);
            rider.resetFallDistance();
            if (ship.level().isClientSide) {
                var previous = new Pose(ship.xOld, ship.yOld, ship.zOld, ship.yRotO).world(local);
                vehicle.xOld = vehicle.xo = previous.x();
                vehicle.yOld = vehicle.yo = previous.y();
                vehicle.zOld = vehicle.zo = previous.z();
                rider.xOld = rider.xo = previous.x() + rider.getX() - world.x();
                rider.yOld = rider.yo = previous.y() + rider.getY() - world.y();
                rider.zOld = rider.zo = previous.z() + rider.getZ() - world.z();
            }
        }
    }

    static CabinSeat of(Entity vehicle) {
        return vehicle instanceof Vehicle mount ? mount.starship$seat() : null;
    }

    static boolean attach(CabinColumn column, Entity entity, Vehicle mount) {
        var ship = column.cabin();
        var block = entity.blockPosition();
        var cell = ship.cellAt(block);
        if (cell == null || ship.travelling() || ship.isRemoved()) return false;
        var link = new Link(entity.getId(), cell);
        var local = link.origin();
        double top = 0;
        for (var part : ship.deck().shape(cell).solid()) top = Math.max(top, part.maxY());
        var exit = new Point(local.x(), local.y() + top, local.z());
        if (!ship.deck().fits(exit)) return false;
        var world = ship.pose().world(local);
        mount.starship$seat(new CabinSeat(ship, block.immutable(), link, exit));
        entity.setPos(world.x(), world.y(), world.z());
        entity.setOldPosAndRot();
        return true;
    }

    /** Some blocks call startRiding even if addFreshEntity failed. Never let that teleport a rider. */
    public static void onMount(EntityMountEvent event) {
        if (!event.isMounting() || event.getLevel().isClientSide) return;
        var vehicle = event.getEntityBeingMounted();
        if (vehicle == null) return;
        if (CabinColumns.reserved(vehicle.chunkPosition().toLong())) {
            event.setCanceled(true);
            return;
        }
        var seat = of(vehicle);
        if (seat == null) return;
        if (!(event.getEntityMounting() instanceof ServerPlayer player) || !vehicle.isAddedToLevel()
                || !vehicle.isAlive() || vehicle.isVehicle() || player.isPassenger()
                || CabinEntity.current(player) != seat.ship || seat.ship.travelling()
                || !seat.ship.deck().fits(seat.standing)) {
            event.setCanceled(true);
            return;
        }
        CabinInteraction.worldFacing(player);
    }

    boolean intersects(Box area, Entity entity) {
        var p = link.origin();
        var b = entity.getBoundingBox().move(-entity.getX(), -entity.getY(), -entity.getZ());
        return area.intersects(new Box(p.x() + b.minX, p.y() + b.minY, p.z() + b.minZ,
                p.x() + b.maxX, p.y() + b.maxY, p.z() + b.maxZ));
    }
}
