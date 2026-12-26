package dev.starship.cabin.mixin;

import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scheduled block ticks and block entity tickers are owned by the level, not by the flight loop. */
@Mixin(ServerLevel.class)
abstract class RoomTicks {
    @Inject(method = {"shouldTickBlocksAt(J)Z", "isPositionTickingWithEntitiesLoaded"}, at = @At("HEAD"), cancellable = true)
    private void starship$active(long key, CallbackInfoReturnable<Boolean> result) {
        if (CabinColumns.reserved(key))
            result.setReturnValue(CabinColumns.of((ServerLevel) (Object) this).live(key));
    }

    @Inject(method = "isPositionEntityTicking", at = @At("HEAD"), cancellable = true)
    private void starship$entities(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4))
            result.setReturnValue(CabinColumns.of((ServerLevel) (Object) this).at(pos) != null);
    }

    @Inject(method = "onBlockStateChange", at = @At("HEAD"), cancellable = true)
    private void starship$ignorePoi(BlockPos pos, BlockState old, BlockState state, CallbackInfo info) {
        // Never add an unreachable workstation to villagers' terrain POI index.
        if (CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) info.cancel();
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), cancellable = true)
    private void starship$update(BlockPos pos, BlockState old, BlockState state, int flags, CallbackInfo info) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return;
        CabinColumns.of((ServerLevel) (Object) this).changed(pos);
        info.cancel(); // Do not scan overworld mob paths when a cabin block changes.
    }

    @Inject(method = "doBlockEvent", at = @At("RETURN"))
    private void starship$event(BlockEventData event, CallbackInfoReturnable<Boolean> result) {
        var p = event.pos();
        // Piston progress arrives as a mirror update. Replaying the entire stroke would edit the mirror twice.
        if (event.block() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock) return;
        if (!result.getReturnValueZ() || !CabinAddress.reserved(p.getX() >> 4, p.getZ() >> 4)) return;
        var column = CabinColumns.of((ServerLevel) (Object) this).at(p);
        if (column != null)
            column.broadcast(new ClientboundBlockEventPacket(p, event.block(), event.paramA(), event.paramB()));
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"), cancellable = true)
    private void starship$sound(Player source, double x, double y, double z, Holder<SoundEvent> sound,
                                SoundSource category, float volume, float pitch, long seed, CallbackInfo info) {
        if (!CabinAddress.reserved((int) x >> 4, (int) z >> 4)) return;
        var level = (ServerLevel) (Object) this;
        var column = CabinColumns.of(level).at(BlockPos.containing(x, y, z));
        if (column != null) {
            var at = column.world(x, y, z);
            level.playSeededSound(null, at.x(), at.y(), at.z(), sound, category, volume, pitch, seed);
        }
        info.cancel();
    }
}
