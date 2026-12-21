package dev.starship.client.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
abstract class ClientColumns {
    @Shadow @Final ClientLevel level;

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;",
            at = @At("HEAD"), cancellable = true)
    private void starship$view(int x, int z, ChunkStatus status, boolean required, CallbackInfoReturnable<LevelChunk> result) {
        if (CabinAddress.reserved(x, z))
            result.setReturnValue(CabinColumns.of(level).resolve(level, x, z, required));
    }
}
