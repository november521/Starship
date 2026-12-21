package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep native fluid heights, buoyancy, extinguishing, air supply and lava effects. */
@Mixin(Entity.class)
abstract class FluidContacts {
    @ModifyExpressionValue(method = "updateFluidHeightAndDoFluidPushing()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB starship$body(AABB box) {
        return CabinFluids.body((Entity) (Object) this, box);
    }

    @WrapOperation(method = "updateFluidHeightAndDoFluidPushing()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FluidState;getFlow(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 starship$current(FluidState state, BlockGetter level, BlockPos pos, Operation<Vec3> original) {
        // Walkers already integrate the local flow during prediction and replay.
        if ((Object) this instanceof net.minecraft.world.entity.player.Player
                && dev.starship.space.cabin.CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return Vec3.ZERO;
        return CabinFluids.current(level, pos, original.call(state, level, pos));
    }

    @ModifyExpressionValue(method = "updateFluidOnEyes", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getEyeY()D"))
    private double starship$eyeHeight(double vanilla) {
        var local = CabinFluids.eye((Entity) (Object) this);
        return local == null ? vanilla : local.y;
    }

    @ModifyExpressionValue(method = "updateFluidOnEyes", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private BlockPos starship$eyeCell(BlockPos vanilla) {
        var local = CabinFluids.eye((Entity) (Object) this);
        return local == null ? vanilla : BlockPos.containing(local);
    }
}
