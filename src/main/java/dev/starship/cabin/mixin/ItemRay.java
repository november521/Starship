package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinInteraction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Item.class)
abstract class ItemRay {
    @Inject(method = "getPlayerPOVHitResult", at = @At("HEAD"), cancellable = true)
    private static void starship$ray(Level level, Player player, ClipContext.Fluid fluid,
                                     CallbackInfoReturnable<BlockHitResult> result) {
        var hit = CabinInteraction.itemRay(level, player, fluid);
        if (hit != null) result.setReturnValue(hit);
    }
}
