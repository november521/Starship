package dev.starship.cabin;

import dev.starship.core.geometry.Pose;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** A private, dimension-qualified pilot log. Ownership is the persisted player, never a client-supplied UUID. */
public record Waypoint(UUID id, String name, ResourceLocation dimension, double x, double y, double z) {
    public static final int CAPACITY = 32, LENGTH = 24;
    private static final String KEY = "starship:waypoints";

    public Waypoint {
        if (name.isBlank() || name.length() > LENGTH || name.indexOf('§') >= 0
                || name.codePoints().anyMatch(Character::isISOControl) || !Double.isFinite(y)
                || !(Math.abs(x) <= 30_000_000 && Math.abs(z) <= 30_000_000))
            throw new IllegalArgumentException("Invalid waypoint");
    }

    static Waypoint here(ServerPlayer p, String name, Pose at) {
        return new Waypoint(UUID.randomUUID(), name.strip(), p.level().dimension().location(), at.x(), at.y(), at.z());
    }

    Waypoint rename(String next) { return new Waypoint(id, next.strip(), dimension, x, y, z); }

    public boolean local(Player player) { return dimension.equals(player.level().dimension().location()); }

    static List<Waypoint> read(ServerPlayer p) {
        var persisted = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var data = persisted.getList(KEY, Tag.TAG_COMPOUND);
        var points = new ArrayList<Waypoint>();
        for (int i = 0; i < Math.min(CAPACITY, data.size()); i++) {
            var t = data.getCompound(i);
            if (!t.hasUUID("id") || !t.contains("x", Tag.TAG_ANY_NUMERIC)
                    || !t.contains("y", Tag.TAG_ANY_NUMERIC) || !t.contains("z", Tag.TAG_ANY_NUMERIC)) continue;
            var dimension = ResourceLocation.tryParse(t.getString("dimension"));
            if (dimension == null) continue;
            try {
                points.add(new Waypoint(t.getUUID("id"), t.getString("name"), dimension,
                        t.getDouble("x"), t.getDouble("y"), t.getDouble("z")));
            } catch (IllegalArgumentException ignored) {
                // One invalid entry must not prevent the rest of a pilot's log from loading.
            }
        }
        return points;
    }

    static void save(ServerPlayer p, List<Waypoint> points) {
        if (points.size() > CAPACITY) throw new IllegalArgumentException("Waypoint limit");
        var list = new ListTag();
        for (var point : points) {
            var t = new CompoundTag();
            t.putUUID("id", point.id);
            t.putString("name", point.name);
            t.putString("dimension", point.dimension.toString());
            t.putDouble("x", point.x);
            t.putDouble("y", point.y);
            t.putDouble("z", point.z);
            list.add(t);
        }
        var data = p.getPersistentData();
        var persisted = data.getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put(KEY, list);
        data.put(Player.PERSISTED_NBT_TAG, persisted);
    }
}
