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
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Per-level spatial index of hulls and open gangways. Only occupied world columns are queried during movement. */
public final class DockIndex {
    private record Range(int left, int right, int back, int front) {}
    private record Sample(UUID ship, int tick, Point at) {}
    // Like the owning Level, the lists and rotation caches are confined to its game thread.
    private final Thread owner = Thread.currentThread();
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
        if (ship.plan().exterior()) openings++;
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
        if (ship.plan().exterior()) openings--;
        for (int x = old.left; x <= old.right; x++) for (int z = old.back; z <= old.front; z++) {
            long key = ChunkPos.asLong(x, z);
            var list = byChunk.get(key);
            list.remove(ship);
            if (list.isEmpty()) byChunk.remove(key);
        }
        if (byChunk.isEmpty()) approaches.clear();
    }

    /** Block-level weather, shared by isRainingAt and the separate ground precipitation tick. */
    public static boolean exposed(Level level, BlockPos pos) {
        return rainHeight(level, pos.getX() + .5, pos.getZ() + .5) <= pos.getY();
    }

    /** World rain queries only. Never change terrain height, skylight, pathfinding or generation. */
    public static double rainHeight(Level level, double x, double z) {
        return rainHeight(level, x, z, 0, 0, 1);
    }

    /** The three-block margin in update covers one interpolated tick and the rain strip's half width. */
    public static double rainHeight(Level level, double x, double z, double halfX, double halfZ, float partial) {
        var docks = CabinColumns.of(level).docks;
        if (Thread.currentThread() != docks.owner || docks.openings == 0) return Double.NEGATIVE_INFINITY;
        var ships = docks.byChunk.get(ChunkPos.asLong(Mth.floor(x) >> 4, Mth.floor(z) >> 4));
        double highest = Double.NEGATIVE_INFINITY;
        if (ships == null) return highest;
        for (int i = 0; i < ships.size(); i++) {
            var ship = ships.get(i);
            if (ship.isRemoved() || !ship.plan().starship()) continue;
            // Use the same position and shortest yaw arc as CabinRenderer, including the 180° seam.
            double px = ship.getX(), py = ship.getY(), pz = ship.getZ();
            float yaw = ship.heading();
            if (partial != 1) {
                px = Mth.lerp((double) partial, ship.xOld, px);
                py = Mth.lerp((double) partial, ship.yOld, py);
                pz = Mth.lerp((double) partial, ship.zOld, pz);
                yaw = Mth.rotLerp(partial, ship.yRotO, yaw);
            }
            if (py + ship.plan().hull.maxY() <= highest) continue;
            var roof = ship.plan().roof();
            double local = ship.rainRotation.sample(roof, yaw, x - px, z - pz, halfX, halfZ);
            highest = Math.max(highest, py + local);
        }
        return highest;
    }

    public static void sample(ServerPlayer p) {
        var columns = CabinColumns.of(p.level());
        ShipDescent.tick(p, columns);
        var docks = columns.docks;
        if (docks.byChunk.isEmpty()) return;
        var nearby = docks.byChunk.get(p.chunkPosition().toLong());
        var previous = docks.approaches.remove(p);
        if (nearby == null || p.isPassenger() || p.isSpectator() || !ShipAccess.passenger(p)) return;
        Sample candidate = null;
        double closest = Double.POSITIVE_INFINITY;
        var feet = new Point(p.getX(), p.getY(), p.getZ());
        for (var ship : nearby) {
            if (ship.isRemoved() || ship.travelling() || !ship.admits(p) || ShipDescent.clearing(ship, p)) continue;
            Point at = ship.pose().local(feet);
            if (ship.plan() == CabinPlan.GUNGNIR) {
                if (ship.well.sample(ship, p, at)) return;
                continue;
            }
            if (ship.plan() == CabinPlan.DAYLIGHT) {
                var contact = DaylightDeck.contact(at, ship.hatchOpen());
                if (contact != null) {
                    var from = previous != null && previous.tick + 1 == p.tickCount
                            && previous.ship.equals(ship.getUUID()) ? previous.at : null;
                    if (ship.joinAt(p, contact, from)) return;
                }
                double distance = Math.abs(at.x() - DaylightDeck.SILL);
                if (ship.hatchOpen() && distance < 1.6 && distance < closest && Math.abs(at.y()) < .8
                        && Math.abs(at.z() - DaylightDeck.HATCH_Z) < 1.4) {
                    closest = distance;
                    candidate = new Sample(ship.getUUID(), p.tickCount, at);
                }
                continue;
            }
            var ramp = ship.plan().opening;
            if (ramp == null || p.getAbilities().flying) continue;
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
            if (ship.plan() == CabinPlan.GUNGNIR && !GungnirDeck.inside(at)) continue;
            if (ship.plan() == CabinPlan.DAYLIGHT && DaylightDeck.contact(at, ship.hatchOpen()) == null) continue;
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
            if (player != null && ShipDescent.clearing(ship, player)) continue;
            if (!ship.plan().exterior() || ship.isRemoved() || !ship.flight.bounds(ship.pose()).intersects(area)) continue;
            if (out == null) out = new ArrayList<>(vanilla);
            var query = new Contact(ship.pose(), area, out);
            var opening = ship.plan().opening;
            if (ship.plan() == CabinPlan.GUNGNIR) {
                // Only the authorized rider phases through the thin glass, never the rim or hull.
                if (player != null && ship.wellRider() == player.getId()
                        && GungnirDeck.radius(query.pose.local(new Point(p.getX(), p.getY(), p.getZ()))) < 1.4) {
                    GungnirSkin.query(query.local, part -> {
                        if (part.minY() < -.25 || part.maxY() > 0) query.add(part);
                    });
                } else GungnirSkin.query(query.local, query::add);
                continue;
            }
            if (ship.plan() == CabinPlan.DAYLIGHT) {
                DaylightSkin.query(query.local, ship.hatchOpen(), query::add);
                if (ship.hatchOpen() && query.local.minZ() < DaylightDeck.HATCH_Z + 2
                        && query.local.maxZ() > DaylightDeck.HATCH_Z - 2) query.contents(ship);
                continue;
            }
            for (var panel : opening.panels()) query.add(panel);
            if (ship.travelling() || player != null && player.getAbilities().flying
                    || p instanceof ServerPlayer server && !ship.admits(server)) {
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
