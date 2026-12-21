package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Permit the ordinary pushability test even when redstone is clocked without a player. */
@Mixin(PistonBaseBlock.class)
abstract class PistonBorder {
    @WrapOperation(method = "isPushable", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/border/WorldBorder;isWithinBounds(Lnet/minecraft/core/BlockPos;)Z"))
    private static boolean starship$piston(WorldBorder border, BlockPos pos, Operation<Boolean> original,
                                            @Local(argsOnly = true) Level level) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return original.call(border, pos);
        var room = CabinColumns.of(level).at(pos);
        return room != null && room.withinBorder(pos);
    }
}
