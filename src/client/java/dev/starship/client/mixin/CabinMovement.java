package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the participating client changes input protocol. Server movement checks stay intact. */
@Mixin(LocalPlayer.class)
abstract class CabinMovement {
    // Vanilla still owns sprint, double-jump flight, item use and ability packets.
    // Defer only the physical displacement to the shared deck sweep, once per accepted step.
    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void starship$deck(MoverType type, Vec3 motion, CallbackInfo callback) {
        if (type != MoverType.SELF || CabinClient.active() == null) return;
        var player = (LocalPlayer) (Object) this;
        if (motion.y > 0) player.setOnGround(false);
        callback.cancel();
    }

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void starship$localControls(CallbackInfo callback) {
        if (CabinClient.active() != null) callback.cancel();
    }
}
