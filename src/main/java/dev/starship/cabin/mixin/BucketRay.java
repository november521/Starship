package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinBuckets;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Retain vanilla bucket events, sounds, container exchange and fluid placement. */
@Mixin(BucketItem.class)
abstract class BucketRay {
    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/BucketItem;getPlayerPOVHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/ClipContext$Fluid;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult starship$project(Level level, Player player, ClipContext.Fluid fluid,
                                             Operation<BlockHitResult> original) {
        var hit = CabinBuckets.target(player, level);
        return hit != null ? hit : original.call(level, player, fluid);
    }
}
