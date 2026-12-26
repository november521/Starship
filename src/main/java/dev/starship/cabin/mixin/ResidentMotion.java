package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.starship.cabin.DeckResidents;
import dev.starship.cabin.LooseCargo;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Rotate only the arguments to vanilla's shape/step solver. Entity.position() stays in the world. */
@Mixin(Entity.class)
abstract class ResidentMotion implements DeckResidents.Host {
    @Unique private DeckResidents.Body starship$body;
    @Override public DeckResidents.Body starship$body() { return starship$body; }
    @Override public void starship$body(DeckResidents.Body body) { starship$body = body; }

    // Piston limits operate on a single axis. Rotate the result only after the vanilla limiter.
    @ModifyExpressionValue(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;limitPistonMovement(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 starship$piston(Vec3 limited) {
        return starship$body == null ? limited : starship$body.piston(limited);
    }

    @WrapMethod(method = "collide")
    private Vec3 starship$collide(Vec3 motion, Operation<Vec3> original) {
        var body = starship$body;
        if (body == null) return original.call(motion);
        double yaw = body.ship().heading();
        var local = LooseCargo.rotate(motion, -yaw);
        var moved = original.call(local);
        body.hitX = !Mth.equal(moved.x, local.x);
        body.hitZ = !Mth.equal(moved.z, local.z);
        if (!body.hitX && !body.hitZ) return new Vec3(motion.x, moved.y, motion.z);
        return LooseCargo.rotate(moved, yaw);
    }

    // Vanilla cancels blocked velocity components on the world axes. Clip on deck axes instead.
    @ModifyArg(method = "move", index = 0, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private Vec3 starship$slide(Vec3 vanilla) {
        var body = starship$body;
        if (body == null || !body.hitX && !body.hitZ) return vanilla;
        double yaw = body.ship().heading();
        var v = LooseCargo.rotate(((Entity) (Object) this).getDeltaMovement(), -yaw);
        return LooseCargo.rotate(new Vec3(body.hitX ? 0 : v.x, v.y, body.hitZ ? 0 : v.z), yaw);
    }

    @ModifyExpressionValue(method = {"collide", "checkSupportingBlock", "checkInsideBlocks"}, at = @At(
            value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB starship$box(AABB box) {
        return starship$body == null ? box : starship$body.box(box);
    }

    @ModifyExpressionValue(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @At(
            value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;position:Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 starship$footing(Vec3 position) {
        return starship$body == null ? position : starship$body.absolute(position);
    }
}
