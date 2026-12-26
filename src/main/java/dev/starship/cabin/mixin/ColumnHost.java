package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.DockIndex;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class ColumnHost implements CabinColumns.Host {
    @Unique private final CabinColumns starship$rooms = new CabinColumns();
    @Override public CabinColumns starship$columns() { return starship$rooms; }

    // Both sides use the same world-space column. A vanilla dry answer always wins.
    @ModifyReturnValue(method = "isRainingAt", at = @At("RETURN"))
    private boolean starship$sheltered(boolean raining, BlockPos pos) {
        return raining && DockIndex.exposed((Level) (Object) this, pos);
    }

    /** Only actual, loaded interior cells count for machine existence checks. Spawn bounds are unchanged. */
    @Inject(method = "isInWorldBounds", at = @At("HEAD"), cancellable = true)
    private void starship$bounds(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return;
        var column = starship$rooms.at(pos);
        result.setReturnValue(column != null && column.ticking(pos));
    }
}
