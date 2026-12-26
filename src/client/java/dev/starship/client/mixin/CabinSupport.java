package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.client.CabinClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class CabinSupport {
    @ModifyExpressionValue(method = "startUseItem", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;"))
    private HitResult starship$support(HitResult hit) {
        return CabinClient.support(hit);
    }
}
