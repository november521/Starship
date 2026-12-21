package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinColumn;
import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The original Level methods keep their source exclusions, predicates and result limits.
 * Only replace the spatial lookup when its centre belongs to a live server-side grid.
 */
@Mixin(Level.class)
abstract class CabinQueries {
    @Unique private CabinColumn starship$storage(AABB area) {
        int x = Mth.floor((area.minX + area.maxX) * .5);
        int z = Mth.floor((area.minZ + area.maxZ) * .5);
        if (!CabinAddress.reserved(x >> 4, z >> 4) || !((Object) this instanceof ServerLevel level)) return null;
        return CabinColumns.of(level).at(new BlockPos(x, CabinAddress.FLOOR, z));
    }

    @WrapOperation(method = "getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/entity/LevelEntityGetter;get(Lnet/minecraft/world/phys/AABB;Ljava/util/function/Consumer;)V"))
    private void starship$all(LevelEntityGetter<Entity> lookup, AABB area, Consumer<Entity> accept, Operation<Void> original) {
        var room = starship$storage(area);
        if (room == null) original.call(lookup, area, accept);
        else room.query(area, Entity.class, entity -> {
            accept.accept(entity);
            return false;
        });
    }

    @WrapOperation(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;Ljava/util/List;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/entity/LevelEntityGetter;get(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)V"))
    private <T extends Entity> void starship$typed(LevelEntityGetter<Entity> lookup, EntityTypeTest<Entity, T> type,
                                                  AABB area, AbortableIterationConsumer<T> accept, Operation<Void> original) {
        var room = starship$storage(area);
        if (room == null) original.call(lookup, type, area, accept);
        else room.query(area, type.getBaseClass(), entity -> {
            T match = type.tryCast(entity);
            return match != null && accept.accept(match).shouldAbort();
        });
    }
}
