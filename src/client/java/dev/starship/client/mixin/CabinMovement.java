package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the participating client changes input protocol. Server movement checks stay intact. */
@Mixin(LocalPlayer.class)
abstract class CabinMovement {
    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void starship$localControls(CallbackInfo callback) {
        if (CabinClient.active() != null) callback.cancel();
    }
}
