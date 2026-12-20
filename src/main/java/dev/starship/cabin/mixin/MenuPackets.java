package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinMenus;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class MenuPackets {
    @WrapOperation(method = {"handleContainerClick", "handlePlaceRecipe", "handleContainerButtonClick"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;stillValid(Lnet/minecraft/world/entity/player/Player;)Z"),
            require = 3)
    private boolean starship$validate(AbstractContainerMenu menu, Player player, Operation<Boolean> original) {
        return CabinMenus.valid(menu, player, () -> original.call(menu, player));
    }
}
