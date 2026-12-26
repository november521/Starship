package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinMining;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The game mode owns dig speed, enchantments, drops and the break event. Never touch a terrain dig. */
@Mixin(ServerPlayerGameMode.class)
abstract class MiningState implements CabinMining.Native {
    @Shadow private boolean isDestroyingBlock;
    @Shadow private BlockPos destroyPos;
    @Shadow private int lastSentState;
    @Shadow private boolean hasDelayedDestroy;
    @Shadow private BlockPos delayedDestroyPos;

    @Override public int starship$progress(BlockPos pos) {
        return isDestroyingBlock && pos.equals(destroyPos) ? lastSentState : -1;
    }

    @Override public void starship$clear(BlockPos pos) {
        if (pos.equals(destroyPos)) {
            isDestroyingBlock = false;
            lastSentState = -1;
        }
        // A cancelled, interrupted or re-targeted dig must never finish in a later storage session.
        if (pos.equals(delayedDestroyPos)) hasDelayedDestroy = false;
    }
}
