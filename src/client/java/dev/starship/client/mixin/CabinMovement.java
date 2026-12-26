package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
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

    // During boarding vanilla still performs collision resolution and sends movement
    // packets. Limit only this rider's own step, never a piston or another entity.
    @ModifyArg(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"), index = 1)
    private Vec3 starship$well(MoverType type, Vec3 motion) {
        return type == MoverType.SELF ? CabinClient.wellMotion((LocalPlayer) (Object) this, motion) : motion;
    }

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void starship$localControls(CallbackInfo callback) {
        if (CabinClient.active() != null) callback.cancel();
    }
}
