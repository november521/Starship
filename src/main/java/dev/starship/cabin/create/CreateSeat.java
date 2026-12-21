package dev.starship.cabin.create;

import dev.starship.cabin.CabinSeat;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Create still owns removal, occupancy, passenger offsets and dismounting. */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.actors.seat.SeatEntity", remap = false)
abstract class CreateSeat implements CabinSeat.Vehicle {
    @Unique private CabinSeat starship$anchor;

    @Override public CabinSeat starship$seat() { return starship$anchor; }
    @Override public void starship$seat(CabinSeat seat) { starship$anchor = seat; }

    @ModifyArg(method = "tick", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockPos starship$backingBlock(BlockPos world) {
        return starship$anchor == null ? world : starship$anchor.block();
    }
}
