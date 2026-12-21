package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cabin decks have known floor bounds, including at an open door. Never spill into an empty storage column. */
@Mixin(FlowingFluid.class)
abstract class FluidBoundary {
    @Inject(method = "canSpreadTo", at = @At("HEAD"), cancellable = true)
    private void starship$inside(BlockGetter access, BlockPos from, BlockState block, Direction direction,
                                 BlockPos to, BlockState target, FluidState fluid, Fluid incoming,
                                 CallbackInfoReturnable<Boolean> result) {
        if (!CabinAddress.reserved(from.getX() >> 4, from.getZ() >> 4) || !(access instanceof Level level)) return;
        var room = CabinColumns.of(level).at(from);
        if (room == null || !room.ticking(from) || !room.ticking(to)) result.setReturnValue(false);
    }
}
