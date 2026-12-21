package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.Camera;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CabinFog {
    @Inject(method = "getFluidInCamera", at = @At("HEAD"), cancellable = true)
    private void starship$fluid(CallbackInfoReturnable<FogType> result) {
        var camera = (Camera) (Object) this;
        if (!camera.isInitialized()) return;
        var type = CabinClient.liquid(camera);
        if (type != null) result.setReturnValue(type);
    }
}
