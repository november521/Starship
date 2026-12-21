package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinInteraction;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Some placements (e.g. beds) check the far end against the world border. */
@Mixin(WorldBorder.class)
abstract class CabinBorder {
    @Inject(method = "isWithinBounds(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
    private void starship$project(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4))
            result.setReturnValue(CabinInteraction.withinBorder((WorldBorder) (Object) this, pos));
    }
}
