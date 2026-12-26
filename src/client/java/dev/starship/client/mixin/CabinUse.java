package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.CabinInteraction;
import dev.starship.client.CabinClient;
import dev.starship.client.CabinDigging;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class CabinUse {
    @Shadow private InteractionResult performUseItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        throw new AssertionError();
    }

    // After vanilla syncs the selected slot, route only the verified cabin hit to its own acknowledgement stream.
    @Inject(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/border/WorldBorder;isWithinBounds(Lnet/minecraft/core/BlockPos;)Z"),
            cancellable = true)
    private void starship$block(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                CallbackInfoReturnable<InteractionResult> result) {
        var pos = hit.getBlockPos();
        if (!CabinDigging.reserved(pos)) return;
        var ship = CabinClient.active();
        int action = hand == InteractionHand.MAIN_HAND ? CabinInput.USE : CabinInput.USE_OFF;
        if (ship == null || ship.travelling() || !CabinClient.send(ship, action, pos, 0)) {
            result.setReturnValue(InteractionResult.FAIL);
            return;
        }
        if (ship.helm(CabinClient.hovered(ship)) && !player.isSecondaryUseActive()) {
            result.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        result.setReturnValue(CabinInteraction.predict(ship, player, pos, () ->
                player.level().getWorldBorder().isWithinBounds(pos)
                        ? performUseItemOn(player, hand, hit) : InteractionResult.FAIL));
    }

    @WrapMethod(method = "useItem")
    private InteractionResult starship$item(Player player, InteractionHand hand, Operation<InteractionResult> original) {
        return CabinInteraction.item(player, hand, () -> original.call(player, hand));
    }
}
