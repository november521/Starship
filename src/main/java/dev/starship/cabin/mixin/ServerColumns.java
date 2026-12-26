package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Never insert synthetic chunks into ChunkMap or its region file save, lighting and ticket queues. */
@Mixin(ServerChunkCache.class)
abstract class ServerColumns {
    @Shadow @Final public ServerLevel level;
    @Shadow @Final Thread mainThread;

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At("HEAD"), cancellable = true)
    private void starship$get(int x, int z, ChunkStatus status, boolean required, CallbackInfoReturnable<ChunkAccess> result) {
        if (CabinAddress.reserved(x, z) && Thread.currentThread() == mainThread)
            result.setReturnValue(CabinColumns.of(level).resolve(level, x, z, required));
    }

    @Inject(method = "getChunkNow", at = @At("HEAD"), cancellable = true)
    private void starship$now(int x, int z, CallbackInfoReturnable<LevelChunk> result) {
        if (CabinAddress.reserved(x, z))
            result.setReturnValue(Thread.currentThread() == mainThread
                    ? CabinColumns.of(level).resolve(level, x, z, false) : null);
    }

    @Inject(method = "getChunkFutureMainThread", at = @At("HEAD"), cancellable = true)
    private void starship$future(int x, int z, ChunkStatus status, boolean required,
                                 CallbackInfoReturnable<CompletableFuture<ChunkResult<ChunkAccess>>> result) {
        if (!CabinAddress.reserved(x, z)) return;
        var chunk = CabinColumns.of(level).resolve(level, x, z, required);
        result.setReturnValue(CompletableFuture.completedFuture(
                chunk == null ? ChunkResult.error("Unloaded cabin") : ChunkResult.of(chunk)));
    }

    @Inject(method = "hasChunk", at = @At("HEAD"), cancellable = true)
    private void starship$has(int x, int z, CallbackInfoReturnable<Boolean> result) {
        if (CabinAddress.reserved(x, z)) result.setReturnValue(CabinColumns.of(level).live(ChunkPos.asLong(x, z)));
    }

    @Inject(method = "isPositionTicking", at = @At("HEAD"), cancellable = true)
    private void starship$ticking(long key, CallbackInfoReturnable<Boolean> result) {
        if (CabinColumns.reserved(key)) result.setReturnValue(CabinColumns.of(level).live(key));
    }
    @Inject(method = "blockChanged", at = @At("HEAD"), cancellable = true)
    private void starship$changed(BlockPos pos, CallbackInfo result) {
        if (CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) {
            CabinColumns.of(level).changed(pos);
            result.cancel();
        }
    }
}
