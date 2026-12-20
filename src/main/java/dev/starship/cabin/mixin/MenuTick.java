package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinMenus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class MenuTick implements CabinMenus.Owner {
    @Unique private CabinMenus.Binding starship$session;

    @Override public CabinMenus.Binding starship$binding() { return starship$session; }
    @Override public void starship$bind(CabinMenus.Binding binding) { starship$session = binding; }

    @Inject(method = "doCloseContainer", at = @At("HEAD"))
    private void starship$clear(CallbackInfo info) { starship$session = null; }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;stillValid(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean starship$tick(AbstractContainerMenu menu, Player player, Operation<Boolean> original) {
        if (starship$session == null) return original.call(menu, player);
        return CabinMenus.valid(menu, player, () -> original.call(menu, player));
    }
}
