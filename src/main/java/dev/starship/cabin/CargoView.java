package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.UUID;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/** Align interpolation with the carrier. Never spawn or copy an item from a motion update. */
public final class CargoView {
    private static final class Entry {
        final UUID uuid;
        final boolean orb, resident;
        Point feet, previous;
        Entry(CargoDelta.Mark mark) { uuid = mark.uuid(); orb = mark.orb(); resident = mark.resident(); }
    }

    private final Int2ObjectOpenHashMap<Entry> tracked = new Int2ObjectOpenHashMap<>();
    private int epoch;
    private boolean initialized;

    void accept(CargoDelta delta) {
        if (initialized && delta.epoch() - epoch < 0) return;
        if (!initialized || epoch != delta.epoch()) {
            initialized = true;
            tracked.clear();
            epoch = delta.epoch();
        }
        for (var mark : delta.changes()) {
            var e = tracked.get(mark.entity());
            if (mark.at() == null) {
                if (e != null && e.orb == mark.orb() && e.uuid.equals(mark.uuid())) tracked.remove(mark.entity());
            } else {
                if (e == null || e.orb != mark.orb() || e.resident != mark.resident() || !e.uuid.equals(mark.uuid())) {
                    e = new Entry(mark);
                    tracked.put(mark.entity(), e);
                }
                e.feet = mark.at();
            }
        }
    }

    public void project(CabinEntity ship) {
        if (tracked.isEmpty() || ship.epoch() != epoch) return;
        var pose = ship.pose();
        var before = new Pose(ship.xOld, ship.yOld, ship.zOld, ship.yRotO);
        for (var link : tracked.int2ObjectEntrySet()) {
            var entity = ship.level().getEntity(link.getIntKey());
            var e = link.getValue();
            // The ship and the original vanilla entity can start tracking in either order.
            // Experience orbs use a dedicated vanilla spawn packet which does not send their UUID.
            if (e.orb ? !(entity instanceof ExperienceOrb)
                    : entity == null || !entity.getUUID().equals(e.uuid) || entity.isPassenger()
                    || !(e.resident ? DeckResidents.eligible(entity) : entity instanceof ItemEntity)) {
                e.previous = null;
                continue;
            }
            var world = pose.world(e.feet);
            var old = e.previous == null ? world : before.world(e.previous);
            if (!e.resident) entity.setDeltaMovement(Vec3.ZERO);
            entity.setPos(world.x(), world.y(), world.z());
            entity.xOld = entity.xo = old.x();
            entity.yOld = entity.yo = old.y();
            entity.zOld = entity.zo = old.z();
            e.previous = e.feet;
        }
    }
}
