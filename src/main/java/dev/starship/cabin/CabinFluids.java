package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.space.cabin.CabinAddress;
import dev.starship.space.cabin.FluidContact;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Project the vanilla immersion test to the passenger's own grid, leaving world entities in place. */
public final class CabinFluids {
    private static CabinGrid grid(Entity entity) {
        if (entity instanceof Player) {
            var ship = CabinColumns.of(entity.level()).occupants.get(entity.getUUID());
            return ship == null || ship.isRemoved() ? null : ship.wetGrid();
        }
        if (!entity.level().isClientSide && LooseCargo.supported(entity)) {
            var cargo = CabinColumns.of(entity.level()).cargo.get(entity.getUUID());
            return cargo == null ? null : cargo.ship().wetGrid();
        }
        var resident = DeckResidents.of(entity);
        return resident == null ? null : resident.ship().wetGrid();
    }

    public static AABB body(Entity entity, AABB vanilla) {
        var grid = grid(entity);
        if (grid == null) return vanilla;
        var resident = DeckResidents.of(entity);
        if (resident != null) return resident.box(vanilla);
        Box box;
        if (entity instanceof Player player) {
            var motion = grid.cabin.motion(player);
            if (motion == null) return vanilla;
            box = motion.playerBounds();
        } else {
            var body = grid.cabin.body(entity);
            if (body == null) return vanilla;
            box = body.bounds();
        }
        return new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())
                .move(grid.address.x() + .5, CabinAddress.FLOOR, grid.address.z());
    }

    public static Vec3 eye(Entity entity) {
        var grid = grid(entity);
        if (grid == null) return null;
        var resident = DeckResidents.of(entity);
        if (resident != null) return resident.absolute(entity.position()).add(0, entity.getEyeHeight(), 0);
        var ship = grid.cabin;
        var feet = entity instanceof Player p ? ship.feet(p)
                : ship.body(entity) == null ? null : ship.body(entity).feet();
        return feet == null ? null : grid.absolute(feet).add(0, entity.getEyeHeight(), 0);
    }

    public static Vec3 current(BlockGetter access, BlockPos pos, Vec3 vector) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4) || !(access instanceof Level level))
            return vector;
        var column = CabinColumns.of(level).at(pos);
        return column == null ? vector : LooseCargo.rotate(vector, column.cabin.heading());
    }

    /** Upright motion uses the same surface heights and flow vectors as the native entity sampler. */
    static FluidContact sample(CabinGrid grid, double x, double y, double z, double radius, double height) {
        int x0 = (int) Math.floor(x + .5 - radius + .001), x1 = (int) Math.ceil(x + .5 + radius - .001);
        int z0 = (int) Math.floor(z - radius + .001), z1 = (int) Math.ceil(z + radius - .001);
        int y0 = (int) Math.floor(y + .001), y1 = (int) Math.ceil(y + height - .001);
        var p = new BlockPos.MutableBlockPos();
        var level = grid.getLevel();
        double depth = 0;
        boolean lava = false;
        int count = 0;
        Vec3 sum = Vec3.ZERO;
        for (int i = x0; i < x1; i++) for (int j = y0; j < y1; j++) for (int k = z0; k < z1; k++) {
            if (!grid.size.contains(i, j, k)) continue;
            p.set(grid.address.x() + i, CabinAddress.FLOOR + j, grid.address.z() + k);
            var fluid = grid.getBlockState(p).getFluidState();
            boolean hot = fluid.is(FluidTags.LAVA);
            if (!hot && !fluid.is(FluidTags.WATER)) continue;
            double immersion = j + fluid.getHeight(level, p) - y - .001;
            if (immersion <= 0) continue;
            if (hot && count != 0 && !lava) continue;
            if (!hot && lava) {
                count = 0;
                depth = 0;
                sum = Vec3.ZERO;
            }
            lava = hot;
            depth = Math.max(depth, immersion);
            var flow = fluid.getFlow(level, p);
            sum = sum.add(depth < .4 ? flow.scale(depth) : flow);
            count++;
        }
        if (count == 0) return null;
        double scale = lava ? level.dimensionType().ultraWarm() ? .007 : .0023333333333333335 : .014;
        var flow = sum.scale(scale / count);
        return new FluidContact(depth, lava, flow.x, flow.y, flow.z);
    }

    private CabinFluids() {}
}
