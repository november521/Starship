package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.starship.client.CabinDigging;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.prediction.PredictiveAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla's tool checks, attack timing, cooldown and mod hooks. Only route our own addresses. */
@Mixin(MultiPlayerGameMode.class)
abstract class CabinAttack {
    @Shadow private BlockPos destroyBlockPos;
    @Shadow private boolean isDestroying;
    @Shadow public abstract void stopDestroyBlock();
    @Unique private CabinDigging.Focus starship$focus;
    @Unique private BlockPos starship$completed;

    @Inject(method = "tick", at = @At("HEAD"))
    private void starship$validate(CallbackInfo info) {
        starship$completed = null;
        if (isDestroying && CabinDigging.reserved(destroyBlockPos)
                && (starship$focus == null || !starship$focus.matches(destroyBlockPos))) stopDestroyBlock();
    }

    @WrapOperation(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/border/WorldBorder;isWithinBounds(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean starship$within(WorldBorder border, BlockPos pos, Operation<Boolean> original) {
        return CabinDigging.reserved(pos) ? CabinDigging.within(border, pos) : original.call(border, pos);
    }

    @WrapOperation(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;startPrediction(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/multiplayer/prediction/PredictiveAction;)V"))
    private void starship$predict(MultiPlayerGameMode mode, ClientLevel level, PredictiveAction prediction,
                                  Operation<Void> original, @Local(argsOnly = true) BlockPos pos) {
        if (!CabinDigging.reserved(pos)) {
            original.call(mode, level, prediction);
            return;
        }
        // Vanilla terrain predictions expect an acknowledgement in the chunk packet stream.
        // Run the same action without registering an unacknowledgeable prediction there.
        if (prediction.predict(0) instanceof ServerboundPlayerActionPacket packet)
            starship$focus = CabinDigging.submit(packet);
    }

    @WrapOperation(method = {"startDestroyBlock", "stopDestroyBlock"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void starship$release(ClientPacketListener connection, Packet<?> packet, Operation<Void> original) {
        if (packet instanceof ServerboundPlayerActionPacket action && CabinDigging.reserved(action.getPos()))
            starship$focus = CabinDigging.submit(action);
        else original.call(connection, packet);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void starship$waitForServer(BlockPos pos, CallbackInfoReturnable<Boolean> info) {
        if (!CabinDigging.reserved(pos)) return;
        // Destroying a client mirror now would remove inventories before a protection mod can veto it.
        starship$completed = pos;
        info.setReturnValue(false);
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void starship$skipDuplicate(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> info) {
        // Minecraft normally sees air after an instant break and skips this extra call in the same tick.
        if (pos.equals(starship$completed)) info.setReturnValue(false);
    }

    @ModifyArg(method = "continueDestroyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/sounds/SimpleSoundInstance;<init>(Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFLnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)V"), index = 5)
    private BlockPos starship$sound(BlockPos pos) { return CabinDigging.soundAt(pos); }
}
