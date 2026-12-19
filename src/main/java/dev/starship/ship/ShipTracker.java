package dev.starship.ship;

import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.simulation.ShipSimulation;
import dev.starship.storage.DecorCodec;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/** Immutable read projections. Keep the v1 field order and millimetres relative to the deck. */
final class ShipTracker {
    // Define IDs on their owning entity to match NeoForge's caller validation.
    private final ShipSpec spec;
    private long sentRevision = -1;
    private Map<Integer, Point> positions = Map.of();
    private Map<Cell, BlockState> visible = Map.of();

    ShipTracker(ShipSpec spec) {
        this.spec = spec;
    }

    static void define(SynchedEntityData.Builder data) {
        data.define(ShipEntity.PILOT, ShipSimulation.VACANT);
        data.define(ShipEntity.DECK, new CompoundTag());
        data.define(ShipEntity.BLOCKS, new CompoundTag());
    }

    void publishCrew(SynchedEntityData data, ShipSimulation simulation) {
        if (simulation.crewRevision() == sentRevision) return;
        var tag = new CompoundTag();
        simulation.visitCrew((id, point) -> tag.putIntArray(Integer.toString(id), new int[]{
                mm(point.x()), mm(point.y() - spec.deck().floor()), mm(point.z())}));
        data.set(ShipEntity.PILOT, simulation.pilot());
        data.set(ShipEntity.DECK, tag);
        sentRevision = simulation.crewRevision();
    }

    private static int mm(double metres) {
        return Math.toIntExact(Math.round(metres * 1000));
    }

    void refresh(EntityDataAccessor<?> key, SynchedEntityData data) {
        if (key.equals(ShipEntity.BLOCKS)) {
            Map<Cell, BlockState> result = new HashMap<>();
            DecorCodec.decode(data.get(ShipEntity.BLOCKS), spec).forEach((cell, id) -> {
                var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                result.put(cell, block.defaultBlockState());
            });
            visible = Map.copyOf(result);
        } else if (key.equals(ShipEntity.DECK)) {
            var tag = data.get(ShipEntity.DECK);
            Map<Integer, Point> result = new HashMap<>();
            for (String name : tag.getAllKeys()) {
                int[] offset = tag.getIntArray(name);
                if (offset.length != 3) continue;
                try {
                    result.put(Integer.parseInt(name), new Point(offset[0] * 0.001,
                            spec.deck().floor() + offset[1] * 0.001, offset[2] * 0.001));
                } catch (NumberFormatException ignored) {
                    // Ignore one malformed seat without losing the remaining crew.
                }
            }
            positions = Map.copyOf(result);
        }
    }

    Point seat(int id) { return positions.getOrDefault(id, spec.deck().entry()); }
    Map<Cell, BlockState> visible() { return visible; }
}
