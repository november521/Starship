package dev.starship.client.mixin;

import dev.starship.client.CabinDigging;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class CabinCracks {
    @Inject(method = "destroyBlockProgress", at = @At("HEAD"), cancellable = true)
    private void starship$progress(int breaker, BlockPos pos, int stage, CallbackInfo info) {
        if (!CabinDigging.reserved(pos)) return;
        CabinDigging.progress(breaker, pos, stage);
        info.cancel();
    }
}
