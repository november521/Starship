package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.starship.cabin.DockIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Ground snow and block precipitation (including cauldrons) bypass Level.isRainingAt.
 * Keep the initial water-freezing check, biome rules and the terrain height untouched. */
@Mixin(ServerLevel.class)
abstract class HullPrecipitation {
    @ModifyExpressionValue(method = "tickPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z"))
    private boolean starship$reachesGround(boolean raining, @Local(ordinal = 1) BlockPos surface) {
        return raining && DockIndex.exposed((ServerLevel) (Object) this, surface);
    }
}
