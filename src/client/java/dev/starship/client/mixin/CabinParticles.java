package dev.starship.client.mixin;

import dev.starship.client.CabinDigging;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class CabinParticles {
    // NeoForge gives the block's own hit effect first refusal, then calls this fallback.
    @Inject(method = "crack", at = @At("HEAD"), cancellable = true)
    private void starship$hit(BlockPos pos, Direction side, CallbackInfo info) {
        if (!CabinDigging.reserved(pos)) return;
        CabinDigging.hit(pos);
        info.cancel();
    }
}
