package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.cabin.CabinEntity;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** During an atomic relocation, the crew's chunk view initially still describes the origin.
 * Keep only existing hull pairings. Range, broadcast rules and all non-crew tracking stay vanilla. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
abstract class JumpTracking {
    @Shadow @Final Entity entity;
    @Shadow @Final private Set<ServerPlayerConnection> seenBy;

    @ModifyExpressionValue(method = "updatePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;isChunkTracked(Lnet/minecraft/server/level/ServerPlayer;II)Z"))
    private boolean starship$keepOwnHull(boolean tracked, ServerPlayer player) {
        return tracked || entity instanceof CabinEntity ship && (ship.navigation().stream() || ship.navigation().overflight())
                && ship.contains(player) && seenBy.contains(player.connection);
    }
}
