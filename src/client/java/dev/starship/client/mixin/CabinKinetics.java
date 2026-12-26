package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.CabinColumns;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** A kinetic part drawn in the cabin's pose must use Create's own non-instanced renderer. */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer", remap = false)
abstract class CabinKinetics {
    @WrapOperation(method = "renderSafe", require = 0, at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/api/visualization/VisualizationManager;supportsVisualization(Lnet/minecraft/world/level/LevelAccessor;)Z"))
    private boolean starship$localKinetics(LevelAccessor access, Operation<Boolean> original, @Coerce BlockEntity machine) {
        var pos = machine.getBlockPos();
        if (CabinColumns.reserved(ChunkPos.asLong(pos)) && access instanceof Level level && machine.getLevel() == level) {
            var column = CabinColumns.of(level).at(pos);
            if (column != null && column.ticking(pos)) return false;
        }
        return original.call(access);
    }
}
