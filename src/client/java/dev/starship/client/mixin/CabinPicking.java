package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.client.CabinClient;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Change only the block candidate. Vanilla still picks entities and compares reach and occlusion. */
@Mixin(GameRenderer.class)
abstract class CabinPicking {
    private static final String PICK = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;";

    @WrapOperation(method = PICK, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult starship$block(Entity camera, double range, float partial, boolean fluids,
                                     Operation<HitResult> original) {
        if (camera instanceof Player p && !fluids) {
            var hit = CabinClient.pick(p, range, partial);
            if (hit != null) return hit;
        }
        return original.call(camera, range, partial, fluids);
    }

    @ModifyReturnValue(method = PICK, at = @At("RETURN"))
    private HitResult starship$resolve(HitResult hit) {
        return CabinClient.resolve(hit);
    }
}
