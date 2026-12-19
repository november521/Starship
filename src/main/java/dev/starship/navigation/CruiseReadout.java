package dev.starship.navigation;

import dev.starship.cruise.ChunkArea;
import dev.starship.cruise.Voyage;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Runtime-only, server-authored navigation instruments. No positions are accepted from the HUD. */
public record CruiseReadout(UUID id, Voyage.Phase phase, int speed, int ticks, double distance,
                            double remaining, double x, double z, ChunkArea footprint) {
    static CruiseReadout from(UUID id, Voyage trip, ChunkArea footprint) {
        return new CruiseReadout(id, trip.phase(), trip.speed(), trip.remainingTicks(), trip.distance(),
                trip.remaining(), trip.destination().x(), trip.destination().z(), footprint);
    }

    public CompoundTag encode() {
        var data = new CompoundTag();
        data.putUUID("Id", id);
        data.putString("Phase", phase.name());
        data.putInt("Speed", speed);
        data.putInt("Ticks", ticks);
        data.putDouble("Length", distance);
        data.putDouble("Left", remaining);
        data.putDouble("X", x);
        data.putDouble("Z", z);
        // Network yaw is quantized. Never round the footprint on the receiving side a second time.
        data.putIntArray("Area", new int[]{footprint.minX(), footprint.minZ(), footprint.maxX(), footprint.maxZ()});
        return data;
    }

    public static CruiseReadout decode(CompoundTag data) {
        if (!data.hasUUID("Id")) return null;
        int[] area = data.getIntArray("Area");
        if (area.length != 4) return null;
        return new CruiseReadout(data.getUUID("Id"), Voyage.Phase.valueOf(data.getString("Phase")),
                data.getInt("Speed"), data.getInt("Ticks"), data.getDouble("Length"),
                data.getDouble("Left"), data.getDouble("X"), data.getDouble("Z"),
                new ChunkArea(area[0], area[1], area[2], area[3]));
    }
}
