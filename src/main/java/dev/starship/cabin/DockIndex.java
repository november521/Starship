package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import dev.starship.space.cabin.CellShape;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Per-level spatial index of hulls and open gangways. Only occupied world columns are queried during movement. */
public final class DockIndex {
    private record Range(int left, int right, int back, int front) {}
    private record Sample(UUID ship, int tick, Point at) {}
    private int openings;
    private final Map<CabinEntity, Range> ranges = new IdentityHashMap<>();
    private final Long2ObjectOpenHashMap<List<CabinEntity>> byChunk = new Long2ObjectOpenHashMap<>();
    private final WeakHashMap<Player, Sample> approaches = new WeakHashMap<>();

    void update(CabinEntity ship) {
        if (!ship.isAddedToLevel() || ship.isRemoved()) {
            remove(ship);
            return;
        }
        var box = ship.flight.bounds(ship.pose()).inflate(3);
        var next = new Range(Mth.floor(box.minX) >> 4, Mth.floor(box.maxX) >> 4,
                Mth.floor(box.minZ) >> 4, Mth.floor(box.maxZ) >> 4);
        if (next.equals(ranges.get(ship))) return;
        remove(ship);
        ranges.put(ship, next);
        if (ship.plan().opening != null) openings++;
        for (int x = next.left; x <= next.right; x++) for (int z = next.back; z <= next.front; z++) {
            long key = ChunkPos.asLong(x, z);
            var list = byChunk.get(key);
            if (list == null) byChunk.put(key, list = new ArrayList<>());
            list.add(ship);
        }
    }

    void remove(CabinEntity ship) {
        var old = ranges.remove(ship);
        if (old == null) return;
        if (ship.plan().opening != null) openings--;
        for (int x = old.left; x <= old.right; x++) for (int z = old.back; z <= old.front; z++) {
            long key = ChunkPos.asLong(x, z);
            var list = byChunk.get(key);
            list.remove(ship);
            if (list.isEmpty()) byChunk.remove(key);
        }
        if (byChunk.isEmpty()) approaches.clear();
    }

    public static void sample(ServerPlayer p) {
        var docks = CabinColumns.of(p.level()).docks;
        if (docks.byChunk.isEmpty()) return;
        var nearby = docks.byChunk.get(p.chunkPosition().toLong());
        var previous = docks.approaches.remove(p);
        if (nearby == null || p.isPassenger() || p.isSpectator() || p.getAbilities().flying
                || !ShipAccess.aboard(p)) return;
        Sample candidate = null;
        double closest = Double.POSITIVE_INFINITY;
        var feet = new Point(p.getX(), p.getY(), p.getZ());
        for (var ship : nearby) {
            var ramp = ship.plan().opening;
            if (ramp == null || ship.isRemoved() || ship.travelling()) continue;
            Point at = ship.pose().local(feet);
            double distance = Math.abs(at.z() - ramp.edge());
            if (distance > 3.1 || at.y() < -.75 || at.y() > 2.5 || Math.abs(at.x()) > ramp.halfWidth() + 1) continue;
            if (previous != null && previous.tick + 1 == p.tickCount && previous.ship.equals(ship.getUUID())
                    && p.onGround() && ship.cross(p, previous.at, at)) return;
            if (distance < closest) {
                closest = distance;
                candidate = new Sample(ship.getUUID(), p.tickCount, at);
            }
        }
        if (candidate != null) docks.approaches.put(p, candidate);
    }

    /** New world-space bodies (including offspring and thrown objects) need no fleet scan. */
    void spawn(Entity entity) {
        var nearby = byChunk.get(entity.chunkPosition().toLong());
        if (nearby == null || !DeckResidents.eligible(entity) && !LooseCargo.supported(entity)) return;
        var world = new Point(entity.getX(), entity.getY(), entity.getZ());
        for (var ship : nearby) {
            if (ship.isRemoved() || ship.travelling()) continue;
            var at = ship.pose().local(world);
            var size = ship.plan().size;
            if (Math.abs(at.x()) >= size.halfWidth() || Math.abs(at.z()) >= size.halfLength()
                    || at.y() < -1e-6 || at.y() >= size.height()) continue;
            if (LooseCargo.supported(entity)) {
                if (!LooseCargo.aboard(entity)) ship.drops.accept(entity, at, false);
                return;
            }
            if (ship.residents.join(entity, at, false)) return;
        }
    }

    static void enterBody(Entity entity) {
        var docks = CabinColumns.of(entity.level()).docks;
        if (docks.openings == 0) return;
        var nearby = docks.byChunk.get(entity.chunkPosition().toLong());
        if (nearby == null || !DeckResidents.eligible(entity)) return;
        for (var ship : nearby) {
            var ramp = ship.plan().opening;
            if (ramp == null || ship.isRemoved() || ship.travelling()) continue;
            var pose = ship.pose();
            var at = pose.local(new Point(entity.getX(), entity.getY(), entity.getZ()));
            if (ramp.enters(pose.local(new Point(entity.xo, entity.yo, entity.zo)), at,
                    entity.getBbWidth() * .5, entity.getBbHeight()) && ship.residents.join(entity, at, false)) return;
        }
    }

    public static void enterCargo(Entity entity, Vec3 before) {
        var docks = CabinColumns.of(entity.level()).docks;
        if (docks.byChunk.isEmpty() || !LooseCargo.supported(entity)) return;
        var nearby = docks.byChunk.get(entity.chunkPosition().toLong());
        if (nearby == null) return;
        var previous = new Point(before.x, before.y, before.z);
        var now = new Point(entity.getX(), entity.getY(), entity.getZ());
        for (var ship : nearby) {
            var ramp = ship.plan().opening;
            if (ramp == null || ship.isRemoved() || ship.travelling()) continue;
            var pose = ship.pose();
            var at = pose.local(now);
            if (!ramp.enters(pose.local(previous), at, entity.getBbWidth() * .5, entity.getBbHeight())) continue;
            if (ship.drops.accept(entity, at, false)) return;
        }
    }

    /** Append hull surfaces to the vanilla step-up solver. Crew contacts are handled in local coordinates. */
    public static List<VoxelShape> collisions(Entity p, Vec3 motion, List<VoxelShape> vanilla) {
        if (p.isSpectator() || p.isPassenger() || p.noPhysics) return vanilla;
        var docks = CabinColumns.of(p.level()).docks;
        if (docks.openings == 0 || DeckResidents.aboard(p)) return vanilla;
        var nearby = docks.byChunk.get(p.chunkPosition().toLong());
        if (nearby == null) return vanilla;
        var player = p instanceof Player user ? user : null;
        if (player == null && LooseCargo.aboard(p)) return vanilla;
        var area = p.getBoundingBox().expandTowards(motion).expandTowards(0, .61, 0).inflate(1e-5);
        List<VoxelShape> out = null;
        for (var ship : nearby) {
            if (player != null && ship.contains(player)) return vanilla;
            if (ship.plan().opening == null || ship.isRemoved() || !ship.flight.bounds(ship.pose()).intersects(area)) continue;
            if (out == null) out = new ArrayList<>(vanilla);
            var query = new Contact(ship.pose(), area, out);
            var opening = ship.plan().opening;
            for (var panel : opening.panels()) query.add(panel);
            if (ship.travelling() || player != null && player.getAbilities().flying
                    || p instanceof ServerPlayer server && !ShipAccess.aboard(server)) {
                query.add(opening.gate());
            } else if (query.local.minZ() <= opening.edge() + 3.5 && query.local.maxZ() >= opening.edge()) {
                // A player can obstruct the entrance with ordinary blocks, including a fence or door.
                query.contents(ship);
            }
        }
        return out == null ? vanilla : out;
    }

    private static final class Contact {
        private final Pose pose;
        private final AABB world;
        private final Box local;
        private final boolean aligned;
        private final List<VoxelShape> output;

        Contact(Pose pose, AABB world, List<VoxelShape> output) {
            this.pose = pose;
            this.world = world;
            this.output = output;
            var center = world.getCenter();
            var at = pose.local(new Point(center.x, center.y, center.z));
            var yaw = Math.toRadians(pose.yaw());
            double c = Math.abs(Math.cos(yaw)), s = Math.abs(Math.sin(yaw));
            double rx = (c * world.getXsize() + s * world.getZsize()) * .5;
            double rz = (s * world.getXsize() + c * world.getZsize()) * .5;
            local = new Box(at.x() - rx, world.minY - pose.y(), at.z() - rz,
                    at.x() + rx, world.maxY - pose.y(), at.z() + rz);
            aligned = Math.min(c, s) < 1e-7;
        }

        void contents(CabinEntity ship) {
            var size = ship.plan().size;
            var deck = ship.deck();
            int x0 = Math.max(size.minX(), Mth.floor(local.minX() + .5) - 1);
            int x1 = Math.min(size.maxX(), Mth.floor(local.maxX() + .5) + 1);
            int y0 = Math.max(0, Mth.floor(local.minY()) - 1);
            int y1 = Math.min(size.height() - 1, Mth.floor(local.maxY()) + 1);
            int z1 = Math.min(size.minZ() + 4, Mth.floor(local.maxZ()) + 1);
            for (int z = size.minZ(); z <= z1; z++) for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                var cell = new Cell(x, y, z);
                for (var part : deck.shape(cell).solid()) add(CellShape.translate(cell, part));
            }
        }

        void add(Box part) {
            if (!local.intersects(part)) return;
            if (aligned) {
                emit(part);
                return;
            }
            // Clipping local panels first bounds the work and avoids a diagonal wall sealing its own door.
            double x0 = Math.max(part.minX(), local.minX() - .02), x1 = Math.min(part.maxX(), local.maxX() + .02);
            double z0 = Math.max(part.minZ(), local.minZ() - .02), z1 = Math.min(part.maxZ(), local.maxZ() + .02);
            int nx = Math.clamp((int) Math.ceil((x1 - x0) * 6), 1, 12);
            int nz = Math.clamp((int) Math.ceil((z1 - z0) * 6), 1, 12);
            double dx = (x1 - x0) / nx, dz = (z1 - z0) / nz;
            for (int i = 0; i < nx; i++) for (int j = 0; j < nz; j++)
                emit(new Box(x0 + i * dx, part.minY(), z0 + j * dz,
                        x0 + (i + 1) * dx, part.maxY(), z0 + (j + 1) * dz));
        }

        private void emit(Box localBox) {
            var b = localBox.transformed(pose);
            var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
            if (box.intersects(world)) output.add(Shapes.create(box));
        }
    }
}
