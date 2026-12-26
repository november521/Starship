package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A cold high-flight arrival can leave generation references during shutdown.
 * 1.21.1 retries an unload immediately when saveSync is already complete but a
 * generation reference is still held. stopServer supplies an unlimited budget,
 * so those retries can starve the server work that releases the reference.
 * Let vanilla's outer hasWork loop run another pass. No futures, save checks,
 * queued operations or chunk tickets are changed. */
@Mixin(ChunkMap.class)
abstract class ArrivalUnload {
    @Shadow @Final ServerLevel level;

    @ModifyVariable(method = "processUnloads", at = @At("HEAD"), argsOnly = true, require = 0)
    private BooleanSupplier starship$yieldDuringShutdown(BooleanSupplier available) {
        var server = level.getServer();
        if (!server.isStopped()) return available;
        return CabinColumns.of(level).closingBudget(server.getTickCount(), available);
    }
}
