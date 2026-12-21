package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.starship.cabin.CabinColumn;
import dev.starship.cabin.CabinColumns;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserve the vanilla moving-head geometry. Keep it and each contact in the same axes. */
@Mixin(PistonMovingBlockEntity.class)
abstract class PistonMotion {
    @Shadow private float progress;
    @Shadow @Final private static ThreadLocal<Direction> NOCLIP;

    @Unique private static CabinColumn starship$room(Entity entity, BlockPos pos) {
        if (!CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) return null;
        return CabinColumns.of(entity.level()).at(pos);
    }

    @WrapOperation(method = {"moveCollidedEntities", "fixEntityWithinPistonBase"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private static AABB starship$body(Entity entity, Operation<AABB> original, @Local(argsOnly = true) BlockPos pos) {
        var room = starship$room(entity, pos);
        return room == null ? original.call(entity) : room.localBounds(entity);
    }

    // The vanilla slime branch delegates player motion to a second client-side
    // simulation. A cockpit has one authoritative body, even with latency.
    @WrapOperation(method = "moveCollidedEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;isSlimeBlock()Z"))
    private static boolean starship$nativeSlime(BlockState state, Operation<Boolean> original,
                                                @Local(argsOnly = true) BlockPos pos) {
        return !CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4) && original.call(state);
    }

    @WrapOperation(method = "moveCollidedEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getPistonPushReaction()Lnet/minecraft/world/level/material/PushReaction;"))
    private static PushReaction starship$launch(Entity entity, Operation<PushReaction> original,
                                                @Local(argsOnly = true) BlockPos pos,
                                                @Local(argsOnly = true) PistonMovingBlockEntity piston) {
        var reaction = original.call(entity);
        if (reaction != PushReaction.IGNORE) {
            var room = starship$room(entity, pos);
            if (room != null && piston.getMovedState().isSlimeBlock())
                room.launch(entity, piston.getMovementDirection());
        }
        return reaction;
    }

    @Inject(method = "matchesStickyCritera", at = @At("HEAD"), cancellable = true)
    private static void starship$sticky(AABB area, Entity entity, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        var room = starship$room(entity, pos);
        if (room == null) return;
        var centre = room.localBounds(entity).getCenter();
        result.setReturnValue(entity.onGround() && entity.getPistonPushReaction() == PushReaction.NORMAL
                && centre.x >= area.minX && centre.x <= area.maxX && centre.z >= area.minZ && centre.z <= area.maxZ);
    }

    @WrapOperation(method = {"moveCollidedEntities", "moveStuckEntities", "fixEntityWithinPistonBase"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/piston/PistonMovingBlockEntity;moveEntityByPiston(Lnet/minecraft/core/Direction;Lnet/minecraft/world/entity/Entity;DLnet/minecraft/core/Direction;)V"))
    private static void starship$push(Direction piston, Entity entity, double amount, Direction direction,
                                      Operation<Void> original, @Local(argsOnly = true) BlockPos pos) {
        var room = starship$room(entity, pos);
        if (room == null) {
            original.call(piston, entity, amount, direction);
            return;
        }
        var previous = NOCLIP.get();
        try {
            NOCLIP.set(piston);
            room.displace(entity, direction, amount);
        } finally {
            NOCLIP.set(previous);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private static void starship$mirror(Level level, BlockPos pos, BlockState state,
                                         PistonMovingBlockEntity piston, CallbackInfo info) {
        if (level.isClientSide && CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4)) info.cancel();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void starship$shape(Level level, BlockPos pos, BlockState state,
                                        PistonMovingBlockEntity piston, CallbackInfo info) {
        if (!level.isClientSide && CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4))
            CabinColumns.of(level).changed(pos);
    }

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    private void starship$endOfStep(CompoundTag data, HolderLookup.Provider registries, CallbackInfo info) {
        if (data.contains("starship:progress")) progress = Math.clamp(data.getFloat("starship:progress"), 0f, 1f);
    }
}
