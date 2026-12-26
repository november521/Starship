package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinInteraction;
import dev.starship.cabin.CabinMenus;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class MenuReach {
    // doTick also calls Player.tick. Vanilla validates the menu on both paths.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;stillValid(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean starship$playerTick(AbstractContainerMenu menu, Player player, Operation<Boolean> original) {
        if (!(player instanceof CabinMenus.Owner owner) || owner.starship$binding() == null)
            return original.call(menu, player);
        return CabinMenus.valid(menu, player, () -> original.call(menu, player));
    }

    @Inject(method = "canInteractWithBlock", at = @At("HEAD"), cancellable = true)
    private void starship$reach(BlockPos pos, double padding, CallbackInfoReturnable<Boolean> result) {
        if (CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4))
            result.setReturnValue(CabinInteraction.reachable((Player) (Object) this, pos, padding));
    }
}
