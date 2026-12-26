package dev.starship.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.starship.cabin.CabinEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Use the vanilla seated pose for a bridge pilot without inventing a second vehicle.
 * LivingEntityRenderer resets riding for every entity before preparing its model. */
@Mixin(LivingEntityRenderer.class)
abstract class BridgePilot {
    @Shadow public abstract EntityModel<?> getModel();

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;prepareMobModel(Lnet/minecraft/world/entity/Entity;FFF)V"))
    private void starship$sit(LivingEntity entity, float yaw, float tick, PoseStack stack, MultiBufferSource buffers,
                             int light, CallbackInfo callback) {
        if (entity instanceof Player p) {
            var ship = CabinEntity.current(p);
            if (ship != null && ship.driving(p)) getModel().riding = true;
        }
    }
}
