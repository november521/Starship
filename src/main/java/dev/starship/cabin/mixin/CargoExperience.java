package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.DockIndex;
import dev.starship.cabin.LooseCargo;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ExperienceOrb.class)
abstract class CargoExperience {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ExperienceOrb;getBlockPosBelowThatAffectsMyMovement()Lnet/minecraft/core/BlockPos;"))
    private BlockPos starship$ground(BlockPos terrain) {
        return LooseCargo.support((ExperienceOrb) (Object) this, terrain);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ExperienceOrb;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void starship$move(ExperienceOrb self, MoverType type, Vec3 delta, Operation<Void> original) {
        if (LooseCargo.move(self, delta)) return;
        var before = self.position();
        original.call(self, type, delta);
        if (!self.level().isClientSide) DockIndex.enterCargo(self, before);
    }
}
