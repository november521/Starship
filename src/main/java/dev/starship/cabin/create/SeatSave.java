package dev.starship.cabin.create;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.cabin.CabinSeat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The ship owns the block and the crew session owns the safe login point.
 * Saving a second copy of the temporary vehicle would recreate it in empty world space.
 */
@Mixin(ServerPlayer.class)
abstract class SeatSave {
    @ModifyExpressionValue(method = "addAdditionalSaveData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;getVehicle()Lnet/minecraft/world/entity/Entity;"))
    private Entity starship$permanentVehicle(Entity vehicle) {
        return vehicle instanceof CabinSeat.Vehicle seat && seat.starship$seat() != null ? null : vehicle;
    }
}
