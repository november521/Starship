package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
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

    boolean ready(ServerLevel level) {
        return items.keySet().stream().allMatch(id -> level.getEntity(id) instanceof ItemEntity item && item.isAlive());
    }

    void tick(CabinEntity cabin, Deck deck) {
        if (items.isEmpty()) return;
        var level = (ServerLevel) cabin.level();
        var pose = cabin.pose();
        items.entrySet().removeIf(entry -> {
            var entity = level.getEntity(entry.getKey());
            if (!(entity instanceof ItemEntity item) || !item.isAlive()) return cabin.tickCount > 20;
            var body = entry.getValue();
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

    void load(CompoundTag tag) {
        for (String key : tag.getAllKeys()) {
            Point point = CabinEntity.decode(tag.getCompound(key));
            if (Math.abs(point.x()) <= 3.5 && point.y() >= 0 && point.y() <= 2.75 && Math.abs(point.z()) <= 4)
                items.put(UUID.fromString(key), Walker.item(point));
        }
    }
}
