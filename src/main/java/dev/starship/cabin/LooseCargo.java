package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.CargoIndex;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;
import dev.starship.space.cabin.Walker;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Vanilla owns every entity. The ship only supplies a moving frame and collisions for it. */
public final class LooseCargo {
    private final CabinEntity ship;
    CabinEntity ship() { return ship; }
    private final Map<UUID, Slot> items = new HashMap<>();
    private final CargoIndex<UUID> contacts = new CargoIndex<>();
    private final List<CargoDelta.Mark> changes = new ArrayList<>();
    private Pose start, end;

    private static final class Slot {
        Walker body;
        CargoIndex<UUID>.Entry contact;
        Point sent;
        int id;
        float velocityYaw;
        boolean bound, orb;
        int checked = -1;
        Slot(Walker body, float velocityYaw) {
            this.body = body;
            this.velocityYaw = velocityYaw;
        }
    }

    LooseCargo(CabinEntity ship) { this.ship = ship; }

    boolean empty() { return items.isEmpty() && changes.isEmpty(); }

    public static boolean supported(Entity e) {
        return (e instanceof ItemEntity || e instanceof ExperienceOrb) && e.isAlive()
                && e.getBbWidth() > 0 && e.getBbWidth() <= 2 && e.getBbHeight() > 0 && e.getBbHeight() <= 2;
    }

    private static Map<UUID, LooseCargo> index(Entity entity) { return CabinColumns.of(entity.level()).cargo; }

    public static boolean aboard(Entity entity) {
        return !entity.level().isClientSide && index(entity).containsKey(entity.getUUID());
    }

    /** Vanilla skips most resting item sweeps. Force one if the contact may have changed. */
    public static boolean checkFloor(ItemEntity item) {
        if (item.level().isClientSide) return false;
        var cargo = index(item).get(item.getUUID());
        if (cargo == null) return false;
        var slot = cargo.items.get(item.getUUID());
        return slot != null && slot.id == item.getId()
                && (!slot.body.supported() || slot.checked != cargo.ship.revision());
    }

    /** Read friction from the block under the dropped item, in the live storage grid. */
    public static BlockPos support(Entity entity, BlockPos fallback) {
        if (entity.level().isClientSide) return fallback;
        var cargo = index(entity).get(entity.getUUID());
        if (cargo == null || !cargo.ship.activeRoom()) return fallback;
        var slot = cargo.items.get(entity.getUUID());
        if (slot == null || slot.id != entity.getId()) return fallback;
        var feet = slot.body.feet();
        var cell = new Cell((int) Math.floor(feet.x() + .5), (int) Math.floor(feet.y() - 1e-6),
                (int) Math.floor(feet.z()));
        return cargo.ship.workshop().pos(cell);
    }

    void toss(ItemEntity item, Point feet, double eyeHeight) {
        accept(item, new Point(feet.x(), feet.y() + eyeHeight - .3, feet.z()), false);
    }

    // Workshop velocities are expressed in storage axes. A player toss already has world velocity.
    boolean accept(Entity item, Point position, boolean fromStorage) {
        if (!supported(item) || item.level() != ship.level() || index(item).containsKey(item.getUUID())) return false;
        var deck = ship.deck();
        var body = place(item, position, deck);
        var slot = new Slot(body, ship.heading());
        if (fromStorage) item.setDeltaMovement(rotate(item.getDeltaMovement(), slot.velocityYaw));
        items.put(item.getUUID(), slot);
        bind(slot, item);
        // Containers spill inside onRemove, before the old collision shape leaves the deck.
        // Preserve every native spawn offset. The first cargo tick checks the published shape.
        if (!fromStorage) recheck(slot, item, deck);
        project(item, slot.body.feet());
        return true;
    }

    private static Walker place(Entity item, Point at, Deck deck) {
        var size = deck.size();
        double radius = item.getBbWidth() * .5, h = item.getBbHeight();
        double side = size.halfWidth() - radius;
        double back = deck.opening() == null ? size.minZ() + radius : deck.opening().edge();
        var inside = new Point(Math.clamp(at.x(), -side, side), Math.clamp(at.y(), 0, size.height() - h),
                Math.clamp(at.z(), back, size.halfLength() - radius));
        return Walker.cargo(inside, item.getBbWidth(), h);
    }

    private void bind(Slot slot, Entity item) {
        slot.bound = true;
        slot.orb = item instanceof ExperienceOrb;
        slot.contact = contacts.track(item.getUUID(), slot.body.bounds());
        slot.id = item.getId();
        index(item).put(item.getUUID(), this);
    }

    public static Vec3 rotate(Vec3 motion, double yaw) {
        if (yaw == 0 || (motion.x == 0 && motion.z == 0)) return motion;
        double c = Math.cos(Math.toRadians(yaw)), s = Math.sin(Math.toRadians(yaw));
        return new Vec3(motion.x * c - motion.z * s, motion.y, motion.z * c + motion.x * s);
    }

    private void project(Entity e, Point feet) {
        var world = ship.pose().world(feet);
        if (e.distanceToSqr(world.x(), world.y(), world.z()) > 1e-16) e.setPos(world.x(), world.y(), world.z());
    }

    /** Called only at the original self-move in the vanilla item or experience orb tick. */
    public static boolean move(Entity entity, Vec3 velocity) {
        if (entity.level().isClientSide) return false;
        var cargo = index(entity).get(entity.getUUID());
        if (cargo == null || cargo.ship.isRemoved()) return false;
        var slot = cargo.items.get(entity.getUUID());
        if (slot == null || slot.id != entity.getId()) return false;
        cargo.sweep(entity, slot, velocity);
        return true;
    }

    private void recheck(Slot slot, Entity item, Deck deck) {
        int revision = ship.revision();
        if (slot.checked == revision) return;
        slot.checked = revision;
        if (!slot.body.fits(deck)) {
            slot.body = nearestFree(item, slot.body.feet(), deck);
            if (slot.contact != null) slot.contact.move(slot.body.bounds());
        }
        // Clearing grounded here invalidates the resting skip even if the ship ticks first.
        if (item.onGround() && !slot.body.onSupport(deck)) item.setOnGround(false);
    }

    private void sweep(Entity entity, Slot slot, Vec3 velocity) {
        var deck = ship.deck();
        recheck(slot, entity, deck);
        var body = slot.body;
        double yaw = ship.heading();
        var v = rotate(velocity, -yaw);
        var moved = body.moveCargo(deck, new Point(v.x, v.y, v.z));
        if (slot.contact != null && (v.x != 0 || v.z != 0 || !body.supported() || v.y != 0 && !entity.onGround()))
            slot.contact.move(body.bounds());
        project(entity, body.feet());
        entity.horizontalCollision = Math.abs(moved.x() - v.x) > 1e-7 || Math.abs(moved.z() - v.z) > 1e-7;
        entity.verticalCollision = Math.abs(moved.y() - v.y) > 1e-7;
        entity.verticalCollisionBelow = entity.verticalCollision && v.y < 0;
        if (body.supported() != entity.onGround()) entity.setOnGround(body.supported());
        entity.resetFallDistance();
        if (entity.horizontalCollision || entity.verticalCollision) {
            entity.setDeltaMovement(rotate(new Vec3(moved.x(), moved.y(), moved.z()), yaw));
        }
        if (deck.opening() != null && deck.opening().outside(body.feet())) {
            // The ship may have advanced earlier or later than this entity in the server tick.
            // Never treat a transfer to another region as physical launch velocity.
            var carry = start != null && end != null && end.equals(ship.pose())
                    ? Gangway.departure(start, end, body.state())
                    : Gangway.departure(ship.pose(), ship.pose(), body.state());
            entity.setDeltaMovement(carry.x(), carry.y(), carry.z());
            entity.hasImpulse = true;
            entity.setOnGround(false);
            entity.verticalCollisionBelow = false;
            release(entity.getUUID(), slot);
            items.remove(entity.getUUID());
        } else if (ship.activeRoom() && !ship.travelling()) {
            ship.workshop().grid.touch(body.bounds(), entity);
        }
    }

    private static Walker nearestFree(Entity item, Point origin, Deck deck) {
        Walker best = null;
        var size = deck.size();
        int cx = Math.clamp((int) Math.floor(origin.x() + .5), size.minX(), size.maxX());
        int cz = Math.clamp((int) Math.floor(origin.z()), size.minZ(), size.maxZ());
        int cy = Math.clamp((int) Math.floor(origin.y()), 0, size.height() - 1);
        int limit = Math.max(size.height(), Math.max(size.width(), size.length()));
        double distance = Double.MAX_VALUE;
        for (int r = 0; r < limit && distance > (r - 1.) * (r - 1.); r++) {
            for (int y = Math.max(0, cy - r); y <= Math.min(size.height() - 1, cy + r); y++)
                for (int z = Math.max(size.minZ(), cz - r); z <= Math.min(size.maxZ(), cz + r); z++)
                    for (int x = Math.max(size.minX(), cx - r); x <= Math.min(size.maxX(), cx + r); x++) {
                        if (Math.max(Math.abs(y - cy), Math.max(Math.abs(x - cx), Math.abs(z - cz))) != r) continue;
                        double mid = y + Math.max(0, (1 - item.getBbHeight()) * .5);
                        double dx = x - origin.x(), dy = mid - origin.y(), dz = z + .5 - origin.z();
                        double d = dx * dx + dy * dy + dz * dz;
                        if (d >= distance) continue;
                        var candidate = Walker.cargo(new Point(x, mid, z + .5), item.getBbWidth(), item.getBbHeight());
                        if (candidate.fits(deck)) {
                            distance = d;
                            best = candidate;
                        }
                    }
        }
        return best == null ? place(item, origin, deck) : best;
    }

    Walker body(Entity entity) {
        var slot = items.get(entity.getUUID());
        return slot != null && slot.bound && slot.id == entity.getId() ? slot.body : null;
    }

    void relocate(Entity entity) {
        var slot = items.get(entity.getUUID());
        if (slot == null || slot.id != entity.getId()) return;
        if (slot.contact != null) slot.contact.move(slot.body.bounds());
        project(entity, slot.body.feet());
        entity.setOnGround(slot.body.supported());
        entity.hasImpulse = true;
    }

    void query(ServerLevel level, Box area, Predicate<Entity> stop) {
        if (contacts.occupiedBins() == 0) return;
        contacts.visitUntil(area, id -> {
            Entity entity = level.getEntity(id);
            return supported(entity) && stop.test(entity);
        });
    }

    boolean ready(ServerLevel level) {
        return items.keySet().stream().allMatch(id -> supported(level.getEntity(id)));
    }

    void pair(Consumer<CustomPacketPayload> out) {
        if (items.isEmpty()) return;
        var marks = new ArrayList<CargoDelta.Mark>();
        items.forEach((key, slot) -> {
            if (slot.bound) marks.add(new CargoDelta.Mark(slot.id, key, slot.orb, slot.body.feet()));
        });
        CargoDelta.publish(ship, marks, out);
    }

    private void release(UUID key, Slot slot) {
        index(ship).remove(key, this);
        if (slot.contact != null) slot.contact.remove();
        slot.contact = null;
        if (slot.bound) changes.add(new CargoDelta.Mark(slot.id, key, slot.orb, null));
    }

    void tick(Pose before, boolean committed) {
        // A throw can be the very first cargo on a moving ship and leave later this tick.
        if (empty() && before == null) return;
        end = ship.pose();
        start = committed || before == null ? end : before;
        if (empty()) return;
        var level = (ServerLevel) ship.level();
        float yaw = ship.heading();
        var deck = ship.deck();
        items.entrySet().removeIf(entry -> {
            var key = entry.getKey();
            var slot = entry.getValue();
            var item = level.getEntity(key);
            if (!supported(item)) {
                if (!slot.bound && ship.tickCount <= 20) return false;
                release(key, slot);
                return true;
            }
            if (!slot.bound) {
                if (index(item).containsKey(key)) return true;
                slot.body = place(item, slot.body.feet(), deck);
                bind(slot, item);
            }
            recheck(slot, item, deck);
            var local = slot.body.feet();
            // A queued click or pressure plate can spawn items after the hull has turned.
            // Their initial velocity is already in this frame. Only carry older velocities.
            if (slot.velocityYaw != yaw) {
                item.setDeltaMovement(rotate(item.getDeltaMovement(), yaw - (double) slot.velocityYaw));
                slot.velocityYaw = yaw;
            }
            project(item, local);
            if (committed || !local.equals(slot.sent)) {
                changes.add(new CargoDelta.Mark(slot.id, key, slot.orb, local));
                slot.sent = local;
            }
            return false;
        });
        if (!changes.isEmpty()) {
            CargoDelta.publish(ship, changes, msg -> PacketDistributor.sendToPlayersTrackingEntity(ship, msg));
            changes.clear();
        }
    }

    void close() {
        if (!ship.level().isClientSide) items.forEach((id, slot) -> {
            index(ship).remove(id, this);
            if (slot.contact != null) slot.contact.remove();
            slot.contact = null;
            slot.bound = false;
            slot.sent = null;
            slot.checked = -1;
        });
        changes.clear();
    }

    CompoundTag save() {
        var data = new CompoundTag();
        items.forEach((id, slot) -> data.put(id.toString(), CabinEntity.encode(slot.body.feet())));
        return data;
    }

    void load(CompoundTag tag, SpaceSize size) {
        close();
        items.clear();
        for (String key : tag.getAllKeys()) {
            Point point = CabinEntity.decode(tag.getCompound(key));
            if (Math.abs(point.x()) <= size.halfWidth() && point.y() >= 0 && point.y() <= size.height()
                    && point.z() >= size.minZ() - Gangway.EXTRA && point.z() <= size.halfLength())
                items.put(UUID.fromString(key), new Slot(Walker.item(point), ship.heading()));
        }
    }
}
