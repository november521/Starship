package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import dev.starship.space.cabin.SpaceSize;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Track vanilla entities by UUID. Do not create another item stack on pickup, reload or transfer. */
final class LooseCargo {
    private final Map<UUID, Walker> items = new HashMap<>();

    void toss(ItemEntity item, Walker body, float yaw, Deck deck) {
        var feet = body.feet();
        var angle = Math.toRadians(yaw);
        Point p = feet;
        for (int i = 1; i <= 9; i++) {
            var next = new Point(feet.x() - Math.sin(angle) * i * .2, feet.y(), feet.z() + Math.cos(angle) * i * .2);
            if (!deck.fits(next)) break;
            p = next;
        }
        item.setDeltaMovement(Vec3.ZERO);
        items.put(item.getUUID(), Walker.item(new Point(p.x(), p.y() + .5, p.z())));
    }

    /** Items ejected by an actual machine are moved as the same entity; never copy its stack. */
    void accept(CabinEntity cabin, Entity item, Point position, Deck deck) {
        double x = deck.size().halfWidth() - .125, z = deck.size().halfLength() - .125;
        var body = Walker.item(new Point(Math.clamp(position.x(), -x, x),
                Math.clamp(position.y(), 0, deck.size().height() - .25), Math.clamp(position.z(), -z, z)));
        if (!body.fits(deck)) body = nearestFree(position, deck);
        var at = cabin.pose().world(body.feet());
        item.setPos(at.x(), at.y(), at.z());
        item.setDeltaMovement(Vec3.ZERO);
        items.put(item.getUUID(), body);
    }

    private static Walker nearestFree(Point origin, Deck deck) {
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
                        double dx = x - origin.x(), dy = y + .375 - origin.y(), dz = z + .5 - origin.z();
                        double d = dx * dx + dy * dy + dz * dz;
                        if (d >= distance) continue;
                        var candidate = Walker.item(new Point(x, y + .375, z + .5));
                        if (candidate.fits(deck)) {
                            distance = d;
                            best = candidate;
                        }
                    }
        }
        return best == null ? Walker.item(new Point(0, size.height() - .25, 0)) : best;
    }

    List<ItemEntity> within(ServerLevel level, AABB area) {
        if (items.isEmpty()) return List.of();
        var result = new ArrayList<ItemEntity>();
        items.forEach((id, body) -> {
            var b = body.bounds();
            if (area.intersects(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())
                    && level.getEntity(id) instanceof ItemEntity item && item.isAlive()) result.add(item);
        });
        return result;
    }

    boolean ready(ServerLevel level) {
        return items.keySet().stream().allMatch(id -> supported(level.getEntity(id)));
    }

    private static boolean supported(Entity e) {
        return (e instanceof ItemEntity || e instanceof ExperienceOrb) && e.isAlive();
    }

    void tick(CabinEntity cabin, Deck deck) {
        if (items.isEmpty()) return;
        var level = (ServerLevel) cabin.level();
        var pose = cabin.pose();
        items.entrySet().removeIf(entry -> {
            var item = level.getEntity(entry.getKey());
            if (!supported(item)) return cabin.tickCount > 20;
            var body = entry.getValue();
            if (!body.fits(deck)) {
                body = nearestFree(body.feet(), deck);
                entry.setValue(body);
            }
            body.step(deck, 0, 0);
            var at = pose.world(body.feet());
            item.setDeltaMovement(Vec3.ZERO);
            item.setPos(at.x(), at.y(), at.z());
            item.setOnGround(body.supported());
            item.resetFallDistance();
            return false;
        });
    }

    CompoundTag save() {
        var data = new CompoundTag();
        items.forEach((id, body) -> data.put(id.toString(), CabinEntity.encode(body.feet())));
        return data;
    }

    void load(CompoundTag tag, SpaceSize size) {
        items.clear();
        for (String key : tag.getAllKeys()) {
            Point point = CabinEntity.decode(tag.getCompound(key));
            if (Math.abs(point.x()) <= size.halfWidth() && point.y() >= 0 && point.y() <= size.height() - .25
                    && Math.abs(point.z()) <= size.halfLength())
                items.put(UUID.fromString(key), Walker.item(point));
        }
    }
}
