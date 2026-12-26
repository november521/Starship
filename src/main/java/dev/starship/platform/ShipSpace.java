package dev.starship.platform;

import dev.starship.core.design.DeckPlan;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** World queries are only made here, outside the pure fixed-step simulation. */
public final class ShipSpace {
    private record Floor(List<AABB> slab, List<AABB> fixtures) {
        Floor(DeckPlan deck) {
            this(List.of(toBox(deck.floorSlab())), deck.furniture().stream().map(ShipSpace::toBox).toList());
        }
    }

    private final ShipSpec spec;
    private final Box hull;
    private final List<Floor> floors;

    public ShipSpace(ShipSpec spec) {
        this.spec = spec;
        hull = spec.hull();
        floors = spec.decks().stream().map(Floor::new).toList();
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
        Box exit = DeckPlan.playerBox(pose.world(spec.deck().exit()));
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

    public static boolean withinWorld(Entity ship, AABB bounds) {
        return withinWorld(ship, bounds, false);
    }

    /** Only the G1 adapter opts in to flight above the last buildable section.
     * The world's actual height and the limits of all other craft stay unchanged. */
    public static boolean withinWorld(Entity ship, AABB bounds, boolean skyFlight) {
        var level = ship.level();
        var border = level.getWorldBorder();
        boolean sky = skyFlight && level.dimension() == net.minecraft.world.level.Level.OVERWORLD
                && level.dimensionType().hasSkyLight() && !level.dimensionType().hasCeiling();
        return bounds.minY >= level.getMinBuildHeight() && bounds.maxY < level.getMaxBuildHeight() + (sky ? 96 : 0)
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

    public static boolean clear(Entity ship, AABB bounds) {
        return terrain(ship, bounds) == Clearance.CLEAR;
    }

    public enum Clearance { CLEAR, LOADING, BLOCKED, BORDER }

    public static Clearance terrain(Entity ship, AABB bounds) {
        return terrain(ship, bounds, false);
    }

    public static Clearance terrain(Entity ship, AABB bounds, boolean skyFlight) {
        var level = ship.level();
        if (!withinWorld(ship, bounds, skyFlight)) return Clearance.BORDER;

        // Vanilla may consult adjacent blocks with overhanging collision shapes.
        boolean empty = true;
        int bottom = level.getSectionIndex(Mth.floor(bounds.minY - 1.000001));
        int top = level.getSectionIndex(Mth.floor(bounds.maxY + 1.000001));
        for (int x = Mth.floor(bounds.minX - 1.000001) >> 4; x <= Mth.floor(bounds.maxX + 1.000001) >> 4; x++) {
            for (int z = Mth.floor(bounds.minZ - 1.000001) >> 4; z <= Mth.floor(bounds.maxZ + 1.000001) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null || !level.hasChunk(x, z)) return Clearance.LOADING;
                // One air flag per 16³ section is sufficient high above the terrain.
                for (int i = Math.max(0, bottom); empty && i <= top && i < chunk.getSections().length; i++) {
                    empty = chunk.getSection(i).hasOnlyAir();
                }
            }
        }
        return empty || !level.getBlockCollisions(ship, bounds).iterator().hasNext() ? Clearance.CLEAR : Clearance.BLOCKED;
    }

    /** Resolve the decoration target on the server from the player's view and deck geometry. */
    public Optional<Cell> pick(Player player, float shipYaw, Point feet, Set<Cell> cells, boolean place) {
        Vec3 direction = Vec3.directionFromRotation(player.getXRot(), player.getYRot() - shipYaw);
        Vec3 start = new Vec3(feet.x(), feet.y() + player.getEyeHeight(), feet.z());
        Vec3 end = start.add(direction.scale(Math.min(5, player.blockInteractionRange())));
        return pick(spec.levelAt(feet.y()), start, end, cells, place);
    }

    private record Target(Cell cell, BlockHitResult hit) {}

    Optional<Cell> pick(int level, Vec3 start, Vec3 end, Set<Cell> cells, boolean place) {
        if (level < 0 || level >= floors.size()) return Optional.empty();
        var deck = spec.decks().get(level);
        var floor = floors.get(level);
        double origin = spec.deck().floor();
        int firstRow = (int) (deck.floor() - origin);
        BlockHitResult hit = AABB.clip(floor.slab(), start, end, BlockPos.ZERO);
        Cell target = null;
        if (!cells.isEmpty()) {
            // Traverse cells in ray order. Centre-aligned X and deck-relative Y
            // become integer grid boundaries. The fixture test below is unchanged.
            var found = BlockGetter.traverseBlocks(start.add(.5, -origin, 0), end.add(.5, -origin, 0), cells,
                    (occupied, pos) -> {
                        if (pos.getY() < firstRow || origin + pos.getY() >= deck.buildArea().maxY()) return null;
                        var cell = new Cell(pos.getX(), pos.getY(), pos.getZ());
                        if (!occupied.contains(cell)) return null;
                        var box = toBox(cell.bounds(origin));
                        var face = AABB.clip(List.of(box), start, end, BlockPos.ZERO);
                        return face == null ? null : new Target(cell, face);
                    }, ignored -> null);
            if (found != null && (hit == null || found.hit().getLocation().distanceToSqr(start)
                    < hit.getLocation().distanceToSqr(start))) {
                hit = found.hit();
                target = found.cell();
            }
        }
        if (hit == null || AABB.clip(floor.fixtures(), start, hit.getLocation(), BlockPos.ZERO) != null) return Optional.empty();
        if (!place) return Optional.ofNullable(target);
        if (target == null) {
            var point = hit.getLocation();
            return Optional.of(new Cell(Mth.floor(point.x() + 0.5), firstRow, Mth.floor(point.z())));
        }
        var face = hit.getDirection();
        return Optional.of(new Cell(target.x() + face.getStepX(), target.y() + face.getStepY(),
                target.z() + face.getStepZ()));
    }
}
