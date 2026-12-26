package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.ship.ShipEntity;
import dev.starship.space.cabin.BodyIndex;
import dev.starship.space.cabin.CabinAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Non-passenger bodies stay in the vanilla entity manager. No duplicate tick list, AI or inventory.
 * Outside callers use world space. Only block queries and local movement deltas use the cabin axes.
 */
public final class DeckResidents {
    public interface Host {
        Body starship$body();
        void starship$body(Body body);
    }

    public static Body of(Entity entity) {
        return entity instanceof Host host ? host.starship$body() : null;
    }

    public static boolean aboard(Entity entity) { return of(entity) != null; }

    static boolean eligible(Entity entity) {
        // Block anchors and riders derive position from their parent. Never move them independently.
        return !entity.isRemoved() && !entity.isPassenger() && !(entity instanceof Player)
                && !(entity instanceof CabinEntity || entity instanceof ShipEntity || entity instanceof CabinSeat.Vehicle)
                && !(entity instanceof BlockAttachedEntity) && !LooseCargo.supported(entity)
                && entity.getBbWidth() > 0 && entity.getBbHeight() > 0;
    }

    private final CabinEntity ship;
    private final BodyIndex<Entity> index = new BodyIndex<>();
    private final Map<Entity, Body> active = new IdentityHashMap<>();
    private final List<Body> dirty = new ArrayList<>();
    private final List<CargoDelta.Mark> changes = new ArrayList<>();
    private final Map<UUID, Point> pending = new HashMap<>();
    private Body[] moving;
    private long boundsUpdates, updatesSent;
    private int waiting;
    private Pose start, end;

    DeckResidents(CabinEntity ship) { this.ship = ship; }

    public record Metrics(int active, long boundsUpdates, long anchorUpdates) {}

    Metrics metrics() { return new Metrics(active.size(), boundsUpdates, updatesSent); }

    boolean occupied() { return !active.isEmpty() || !pending.isEmpty(); }
    boolean ready() { return pending.isEmpty(); }

    public final class Body {
        private final Entity entity;
        private final BodyIndex<Entity>.Entry entry;
        private Point feet, sent;
        private Vec3 projected;
        private float width, height;
        private boolean queued;
        public boolean hitX, hitZ;
        private boolean pushing;

        void push(Vec3 motion) {
            pushing = true;
            try {
                entity.move(net.minecraft.world.entity.MoverType.PISTON, motion);
            } finally {
                pushing = false;
            }
            if (of(entity) == this) refresh(null);
        }

        public Vec3 piston(Vec3 limited) {
            return pushing ? LooseCargo.rotate(limited, ship.heading()) : limited;
        }

        private Body(Entity entity, Point at) {
            this.entity = entity;
            this.feet = at;
            this.projected = entity.position();
            entry = index.track(entity, bounds());
        }

        public CabinEntity ship() { return ship; }

        private Box bounds() {
            width = entity.getBbWidth();
            height = entity.getBbHeight();
            double r = width * .5;
            return new Box(feet.x() - r, feet.y(), feet.z() - r, feet.x() + r, feet.y() + height, feet.z() + r);
        }

        /** Re-read coordinates during Entity.move, before its inside-block callbacks finish. */
        public Vec3 absolute(Vec3 world) {
            var grid = ship.grid();
            return grid.absolute(world == projected ? feet : ship.pose().local(new Point(world.x, world.y, world.z)));
        }

        public AABB box(AABB world) {
            return world.move(absolute(entity.position()).subtract(entity.position()));
        }

        public Vec3 world(Vec3 storage) {
            var p = ship.grid().world(storage.x, storage.y, storage.z);
            return new Vec3(p.x(), p.y(), p.z());
        }

        public boolean owns(BlockPos pos) {
            var column = CabinColumns.of(ship.level()).at(pos);
            return column != null && column.cabin == ship;
        }

        public BlockPos address(BlockPos world) {
            return CabinAddress.reserved(world.getX() >> 4, world.getZ() >> 4)
                    ? world : BlockPos.containing(absolute(Vec3.atCenterOf(world)));
        }

        private void changed() {
            if (queued) return;
            queued = true;
            dirty.add(this);
        }

        private void refresh(Pose frame) {
            if (entity.isPassenger() || entity.isRemoved()) {
                release(this);
                return;
            }
            if (projected == entity.position() && width == entity.getBbWidth() && height == entity.getBbHeight()) return;
            var at = position(frame == null ? ship.pose() : frame, entity);
            var door = ship.plan().opening;
            if (!inside(at, entity, false) || door != null && door.outside(at)) {
                if (door != null && door.outside(at) && at.z() >= door.edge() - 8 && at.y() >= -.1
                        && door.inside(at.x(), at.y() + height, width * .5) && start != null && end != null) {
                    var p = start.world(at);
                    var q = end.world(at);
                    entity.setDeltaMovement(entity.getDeltaMovement().add(q.x() - p.x(), q.y() - p.y(), q.z() - p.z()));
                    entity.hasImpulse = true;
                }
                release(this);
                return;
            }
            projected = entity.position();
            feet = at;
            entry.move(bounds());
            ++boundsUpdates;
            changed();
        }

        private CargoDelta.Mark mark(Point pos) {
            return new CargoDelta.Mark(entity.getId(), entity.getUUID(), false, true, pos);
        }
    }

    private static Point position(Pose frame, Entity entity) {
        return frame.local(new Point(entity.getX(), entity.getY(), entity.getZ()));
    }

    private boolean inside(Point at, Entity e, boolean fresh) {
        var size = ship.plan().size;
        var door = ship.plan().opening;
        double r = e.getBbWidth() * .5, h = e.getBbHeight(), margin = fresh ? r : 0;
        double back = door == null ? size.minZ() + margin : door.edge() - .06;
        return r > 0 && r <= size.halfWidth() && h > 0 && h <= size.height()
                && Math.abs(at.x()) + margin <= size.halfWidth() + 1e-5
                && at.z() >= back - 1e-5 && at.z() + margin <= size.halfLength() + 1e-5
                && at.y() >= -1e-5 && at.y() + (fresh ? h : 0) <= size.height() + 1e-5;
    }

    boolean join(Entity e, Point at, boolean storage) {
        if (!eligible(e) || of(e) != null || !inside(at, e, true) || ship.isRemoved() || !ship.prepareUse()) return false;
        if (storage) {
            var world = ship.pose().world(at);
            e.setPos(world.x(), world.y(), world.z());
            turn(e, ship.heading());
            e.setOldPosAndRot();
            if (CabinColumns.reserved(e.chunkPosition().toLong())) return false;
        }
        bind(e, at);
        return true;
    }

    private void bind(Entity e, Point at) {
        var body = new Body(e, at);
        active.put(e, body);
        moving = null;
        if (e instanceof Mob mob && mob.getNavigation() != null) mob.getNavigation().stop();
        ((Host) e).starship$body(body);
        body.changed();
    }

    private static void turn(Entity entity, float yaw) {
        if (yaw == 0) return;
        entity.setDeltaMovement(LooseCargo.rotate(entity.getDeltaMovement(), yaw));
        entity.setYRot(entity.getYRot() + yaw);
        entity.yRotO += yaw;
        if (entity instanceof LivingEntity living) {
            living.yHeadRot += yaw;
            living.yHeadRotO += yaw;
            living.yBodyRot += yaw;
            living.yBodyRotO += yaw;
        }
    }

    public static void ticked(EntityTickEvent.Post event) {
        var e = event.getEntity();
        if (e.level().isClientSide) return;
        var body = of(e);
        if (body != null) body.refresh(null);
        else if (e.xo != e.getX() || e.zo != e.getZ()) DockIndex.enterBody(e);
    }

    public static void removed(Entity entity) {
        var body = of(entity);
        if (body == null) return;
        var residents = body.ship().residents;
        residents.suspend(body);
        residents.release(body);
    }

    // Tracking ends before chunk serialization. Either chunk can disappear first.
    private void suspend(Body body) {
        var reason = body.entity.getRemovalReason();
        if ((reason == null || reason.shouldSave()) && !body.entity.isPassenger()) {
            pending.put(body.entity.getUUID(), body.feet);
            waiting = 0;
        }
    }

    private void release(Body body) {
        if (!active.remove(body.entity, body)) return;
        moving = null;
        body.entry.remove();
        ((Host) body.entity).starship$body(null);
        if (body.sent != null) changes.add(body.mark(null));
        if (body.entity instanceof Mob mob && !mob.isRemoved() && mob.getNavigation() != null) mob.getNavigation().stop();
    }

    boolean query(Box area, Class<?> type, Predicate<Entity> stop) {
        return !active.isEmpty() && index.visitUntil(area, e -> type.isInstance(e) && e.isAddedToLevel()
                && !e.isRemoved() && stop.test(e)) < 0;
    }

    /** Called immediately after the hull moves, before queued uses can create more bodies. */
    void carry(Pose previous, boolean committed) {
        if (active.isEmpty()) return;
        end = ship.pose();
        start = committed || previous == null ? end : previous;
        if (!committed && end.equals(start)) return;
        float yaw = Mth.wrapDegrees((float) (end.yaw() - start.yaw()));
        double a = Math.toRadians(end.yaw()), cos = Math.cos(a), sin = Math.sin(a);
        // Reuse the array while membership is stable. setPos can synchronously stop tracking.
        if (moving == null) moving = active.values().toArray(Body[]::new);
        for (var body : moving) {
            var e = body.entity;
            if (!e.isAddedToLevel() || of(e) != body) continue;
            // A piston, command or other mod can move a body between its own tick and this tick.
            body.refresh(start);
            if (of(e) != body) continue;
            var p = body.feet;
            e.setPos(end.x() + p.x() * cos - p.z() * sin, end.y() + p.y(), end.z() + p.z() * cos + p.x() * sin);
            body.projected = e.position();
            turn(e, yaw);
            if (committed) {
                e.setOldPosAndRot();
                body.changed();
            }
        }
    }

    void pair(Consumer<CustomPacketPayload> out) {
        if (active.isEmpty()) return;
        var initial = new ArrayList<CargoDelta.Mark>();
        for (var body : active.values()) if (body.entity.isAddedToLevel()) initial.add(body.mark(body.feet));
        CargoDelta.publish(ship, initial, out);
    }

    void flush(boolean committed) {
        if (dirty.isEmpty() && changes.isEmpty()) return;
        for (var body : dirty) {
            body.queued = false;
            var e = body.entity;
            if (of(e) != body) continue;
            if (e.isRemoved() || !e.isAddedToLevel() || e.isPassenger()) {
                release(body);
                continue;
            }
            var last = body.sent;
            var at = body.feet;
            // Do not re-send a local anchor for hull motion or sub-pixel floating point noise.
            if (committed || last == null || Math.abs(last.x() - at.x()) > 1./4096
                    || Math.abs(last.y() - at.y()) > 1./4096 || Math.abs(last.z() - at.z()) > 1./4096) {
                changes.add(body.mark(at));
                body.sent = at;
            }
        }
        dirty.clear();
        if (!changes.isEmpty()) {
            updatesSent += changes.size();
            CargoDelta.publish(ship, changes, msg -> PacketDistributor.sendToPlayersTrackingEntity(ship, msg));
            changes.clear();
        }
    }

    /** The real entity is saved once by its world. Persist only the binding in the hull. */
    CompoundTag save() {
        var tag = new CompoundTag();
        pending.forEach((id, at) -> tag.put(id.toString(), CabinEntity.encode(at)));
        for (var body : active.values()) {
            if (!body.entity.isRemoved() && body.entity.isAddedToLevel())
                tag.put(body.entity.getStringUUID(), CabinEntity.encode(body.feet));
        }
        return tag;
    }

    void load(CompoundTag tag) {
        close();
        pending.clear();
        for (String key : tag.getAllKeys()) {
            try {
                pending.put(UUID.fromString(key), CabinEntity.decode(tag.getCompound(key)));
            } catch (IllegalArgumentException ignored) {
                // A malformed optional binding must not invalidate the rest of the ship.
            }
        }
    }

    void restore() {
        if (pending.isEmpty() || !ship.prepareUse()) return;
        var level = (ServerLevel) ship.level();
        ++waiting;
        pending.entrySet().removeIf(entry -> {
            Entity e = level.getEntity(entry.getKey());
            if (e == null) return waiting > 100;
            var at = entry.getValue();
            if (eligible(e) && of(e) == null && inside(at, e, false)) {
                var p = ship.pose().world(at);
                if (e.distanceToSqr(p.x(), p.y(), p.z()) < 4) {
                    e.setPos(p.x(), p.y(), p.z());
                    bind(e, at);
                }
            }
            return true;
        });
    }

    void close() {
        for (var body : active.values()) {
            if (!ship.isRemoved() || ship.getRemovalReason().shouldSave()) suspend(body);
            ((Host) body.entity).starship$body(null);
            body.entry.remove();
        }
        moving = null;
        active.clear();
        dirty.clear();
        changes.clear();
    }
}
