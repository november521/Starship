package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.starship.cabin.CabinColumn;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class MachineTicks {
    @Inject(method = "isTicking", at = @At("HEAD"), cancellable = true)
    private void starship$inside(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof CabinColumn column) result.setReturnValue(column.ticking(pos));
    }
    // Cabin lighting comes from the hull renderer. Do not allocate terrain light sections for it.
    @WrapWithCondition(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;updateSectionStatus(Lnet/minecraft/core/BlockPos;Z)V"))
    private boolean starship$terrainSection(LevelLightEngine engine, BlockPos pos, boolean empty) {
        return !((Object) this instanceof CabinColumn);
    }

    @WrapWithCondition(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;checkBlock(Lnet/minecraft/core/BlockPos;)V"))
    private boolean starship$terrainLight(LevelLightEngine engine, BlockPos pos) {
        return !((Object) this instanceof CabinColumn);
    }
}
