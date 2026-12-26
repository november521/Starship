package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CabinFog {
    // The screens on the two side stations extend above the normal 1.62 m eye line.
    // Move only the camera, not the pilot's feet, hit box or saved local coordinates.
    @ModifyArg(method = "setup", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V"), index = 1)
    private double starship$bridgeHeight(double y) {
        var camera = (Camera) (Object) this;
        var mc = Minecraft.getInstance();
        if (camera.getEntity() != mc.player) return y;
        var ship = CabinClient.active();
        if (ship == null || !ship.driving(mc.player)) return y;
        return camera.isDetached() ? y - 4 : y + .38;
    }

    @Inject(method = "getFluidInCamera", at = @At("HEAD"), cancellable = true)
    private void starship$fluid(CallbackInfoReturnable<FogType> result) {
        var camera = (Camera) (Object) this;
        if (!camera.isInitialized()) return;
        var type = CabinClient.liquid(camera);
        if (type != null) result.setReturnValue(type);
    }
}
