package dev.starship.platform;

import dev.starship.core.design.DeckPlan;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** World queries are only made here, outside the pure fixed-step simulation. */
public final class ShipSpace {
    private final DeckPlan plan;
    private final Box hull;
    private final List<AABB> deck;
    private final List<AABB> obstacles;

    public ShipSpace(DeckPlan plan, Box hull) {
        this.plan = plan;
        this.hull = hull;
        deck = List.of(toBox(plan.floorSlab()));
        obstacles = plan.furniture().stream().map(ShipSpace::toBox).toList();
    }

    private static AABB toBox(Box b) {
        return new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    public AABB worldBounds(Pose pose) {
        return toBox(hull.transformed(pose));
    }

    /** Include the dismount position and four blocks of air below the hull at both ends. */
    public Box arrivalBounds(Pose pose) {
        Box b = hull.transformed(pose);
        Box exit = DeckPlan.playerBox(pose.world(plan.exit()));
        return new Box(Math.min(b.minX(), exit.minX()), Math.min(b.minY() - 4, exit.minY()),
                Math.min(b.minZ(), exit.minZ()), Math.max(b.maxX(), exit.maxX()),
                Math.max(b.maxY(), exit.maxY()), Math.max(b.maxZ(), exit.maxZ()));
    }

    /** Local motion only. Enclose corner arcs as well as both endpoints of this tick. */
    public boolean clearMotion(Entity ship, Pose before, Pose after) {
        var swept = worldBounds(before).minmax(worldBounds(after));
        double angle = Math.toRadians(Math.abs(Math.IEEEremainder(after.yaw() - before.yaw(), 360)));
        if (angle != 0) {
            double radius = Math.hypot(Math.max(-hull.minX(), hull.maxX()), Math.max(-hull.minZ(), hull.maxZ()));
            double margin = radius * (1 - Math.cos(angle / 2));
            swept = swept.inflate(margin, 0, margin);
        }
        return clear(ship, swept);
    }

    public boolean withinWorld(Entity ship, Box bounds) {
        return withinWorld(ship, toBox(bounds));
    }

    private boolean withinWorld(Entity ship, AABB bounds) {
        var level = ship.level();
        var border = level.getWorldBorder();
        return bounds.minY >= level.getMinBuildHeight() && bounds.maxY < level.getMaxBuildHeight()
                && bounds.minX >= border.getMinX() && bounds.maxX <= border.getMaxX()
                && bounds.minZ >= border.getMinZ() && bounds.maxZ <= border.getMaxZ();
    }

    public boolean clearArrival(Entity ship, Pose pose) {
        return clear(ship, toBox(arrivalBounds(pose)));
    }

    /** Conservative broad phase. Check availability before accessing terrain. */
    public boolean clear(Entity ship, Pose pose) {
        return clear(ship, worldBounds(pose));
    }

    private boolean clear(Entity ship, AABB bounds) {
        var level = ship.level();
        if (!withinWorld(ship, bounds)) return false;

        // Vanilla may consult adjacent blocks with overhanging collision shapes.
        for (int x = Mth.floor(bounds.minX - 1) >> 4; x <= Mth.floor(bounds.maxX + 1) >> 4; x++) {
            for (int z = Mth.floor(bounds.minZ - 1) >> 4; z <= Mth.floor(bounds.maxZ + 1) >> 4; z++) {
                if (!level.hasChunk(x, z) || level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return !level.getBlockCollisions(ship, bounds).iterator().hasNext();
    }

    /** Server-side selection. The client sends neither the block ID nor a target coordinate. */
    public Optional<Cell> pick(ServerPlayer player, float shipYaw, Point feet, Iterable<Cell> cells, boolean place) {
        Vec3 direction = Vec3.directionFromRotation(player.getXRot(), player.getYRot() - shipYaw);
        Vec3 start = new Vec3(feet.x(), feet.y() + player.getEyeHeight(), feet.z());
        Vec3 end = start.add(direction.scale(Math.min(5, player.blockInteractionRange())));
        BlockHitResult hit = AABB.clip(deck, start, end, BlockPos.ZERO);
        Cell target = null;
        for (var cell : cells) {
            var cube = toBox(cell.bounds(plan.floor()));
            var candidate = AABB.clip(List.of(cube), start, end, BlockPos.ZERO);
            if (candidate != null && (hit == null
                    || candidate.getLocation().distanceToSqr(start) < hit.getLocation().distanceToSqr(start))) {
                hit = candidate;
                target = cell;
            }
        }
        if (hit == null || AABB.clip(obstacles, start, hit.getLocation(), BlockPos.ZERO) != null) return Optional.empty();
        if (!place) return Optional.ofNullable(target);
        if (target == null) {
            var point = hit.getLocation();
            return Optional.of(new Cell(Mth.floor(point.x() + 0.5), 0, Mth.floor(point.z())));
        }
        var face = hit.getDirection();
        return Optional.of(new Cell(target.x() + face.getStepX(), target.y() + face.getStepY(),
                target.z() + face.getStepZ()));
    }
}
