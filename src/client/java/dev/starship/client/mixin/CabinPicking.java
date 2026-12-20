package dev.starship.client.mixin;

import dev.starship.client.CabinClient;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class CabinPicking {
    @Inject(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
            at = @At("HEAD"), cancellable = true)
    private void starship$pick(Entity camera, double blocks, double entities, float partial,
                               CallbackInfoReturnable<HitResult> info) {
        if (camera instanceof Player p) {
            var hit = CabinClient.pick(p);
            if (hit != null) info.setReturnValue(hit);
        }
    }
}
