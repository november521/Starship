package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla considers the first air cell a valid destination without a border test.
 * At an open hatch this could remove a source before the rejected destination write.
 */
@Mixin(PistonStructureResolver.class)
abstract class PistonPlan {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private boolean extending;
    @Shadow @Final private BlockPos startPos;
    @Shadow @Final private Direction pushDirection;
    @Shadow @Final private List<BlockPos> toPush;
    @Shadow @Final private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void starship$preflight(CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() || !CabinAddress.reserved(pistonPos.getX() >> 4, pistonPos.getZ() >> 4)) return;
        var room = CabinColumns.of(level).at(pistonPos);
        if (room == null || !room.ticking(pistonPos) || extending && !room.stroke(startPos, pushDirection)) {
            result.setReturnValue(false);
            return;
        }
        for (var source : toPush) {
            if (!room.ticking(source) || !room.stroke(source.relative(pushDirection), pushDirection)) {
                result.setReturnValue(false);
                return;
            }
        }
        for (var source : toDestroy) {
            if (!room.ticking(source)) {
                result.setReturnValue(false);
                return;
            }
        }
    }
}
