package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class CabinGait {
    @Inject(method = "calculateEntityAnimation", at = @At("HEAD"), cancellable = true)
    private void starship$localSteps(boolean flying, CallbackInfo info) {
        if ((Object) this instanceof Player p && p.level().isClientSide && CabinClient.projected(p)) info.cancel();
    }
}
