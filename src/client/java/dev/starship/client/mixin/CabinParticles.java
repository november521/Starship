package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.client.CabinDigging;
import dev.starship.client.CabinFragment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class CabinParticles {
    // Vanilla sees air on the final mining tick. The client mirror deliberately still has the block.
    @Inject(method = "addBlockHitEffects", at = @At("HEAD"), cancellable = true)
    private void starship$skipRemoved(BlockPos pos, BlockHitResult hit, CallbackInfo info) {
        if (CabinDigging.reserved(pos) && CabinDigging.hidden(pos)) info.cancel();
    }

    // Only the two native constructors in crack and the destroy shape visitor. Keep the original
    // NeoForge effect hooks and model-data lookup, including custom blocks that opt out entirely.
    @WrapOperation(method = "*", at = @At(value = "NEW",
            target = "(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/client/particle/TerrainParticle;"), require = 2)
    private TerrainParticle starship$fragment(ClientLevel level, double x, double y, double z,
                                              double dx, double dy, double dz, BlockState state,
                                              BlockPos pos, Operation<TerrainParticle> original) {
        var ship = CabinDigging.shipAt(level, pos);
        var cell = ship == null ? null : ship.cellAt(pos);
        return cell == null ? original.call(level, x, y, z, dx, dy, dz, state, pos)
                : new CabinFragment(level, x, y, z, dx, dy, dz, state, pos, ship, cell);
    }
}
