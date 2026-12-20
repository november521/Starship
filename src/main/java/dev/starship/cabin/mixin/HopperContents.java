package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class HopperContents {
    @Inject(method = "getItemsAtAndAbove", at = @At("HEAD"), cancellable = true)
    private static void starship$intake(Level level, Hopper hopper, CallbackInfoReturnable<List<ItemEntity>> result) {
        if (!CabinAddress.reserved((int) hopper.getLevelX() >> 4, (int) hopper.getLevelZ() >> 4)) return;
        var pos = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY(), hopper.getLevelZ());
        var column = CabinColumns.of(level).at(pos);
        result.setReturnValue(level.isClientSide || column == null ? List.of() :
                column.items(hopper.getSuckAabb().move(hopper.getLevelX() - .5, hopper.getLevelY() - .5, hopper.getLevelZ() - .5)));
    }
}
