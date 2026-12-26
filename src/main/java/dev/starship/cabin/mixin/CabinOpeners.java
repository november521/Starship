package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Recount actual open menus among the crew, including the other half of a double chest. */
@Mixin(ContainerOpenersCounter.class)
abstract class CabinOpeners {
    @Shadow protected abstract boolean isOwnContainer(Player player);

    @Inject(method = "getPlayersWithContainerOpen", at = @At("HEAD"), cancellable = true)
    private void starship$watchers(Level level, BlockPos pos, CallbackInfoReturnable<List<Player>> result) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return;
        var column = CabinColumns.of(level).at(pos);
        result.setReturnValue(column == null ? List.of() : column.watching(this::isOwnContainer));
    }
}
