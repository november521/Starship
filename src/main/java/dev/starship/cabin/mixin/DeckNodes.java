package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.cabin.DeckResidents;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Path nodes, clearance checks and the initial feet position share the region's block coordinates. */
@Mixin(WalkNodeEvaluator.class)
abstract class DeckNodes extends NodeEvaluator {
    @Unique private Vec3 starship$origin;

    @Inject(method = {"getStart", "canReachWithoutCollision"}, at = @At("HEAD"))
    private void starship$start(CallbackInfoReturnable<?> result) {
        var body = DeckResidents.of(mob);
        starship$origin = body != null && mob.getNavigation() instanceof GroundPathNavigation
                ? body.absolute(mob.position()) : null;
    }

    @ModifyExpressionValue(method = "getStart", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getBlockY()I"))
    private int starship$floor(int y) { return starship$origin == null ? y : Mth.floor(starship$origin.y); }

    @ModifyExpressionValue(method = "getStart", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;blockPosition()Lnet/minecraft/core/BlockPos;"))
    private BlockPos starship$node(BlockPos p) {
        return starship$origin == null ? p : BlockPos.containing(starship$origin);
    }

    @ModifyExpressionValue(method = {"getStart", "canReachWithoutCollision"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB starship$clearance(AABB box) {
        return starship$origin == null ? box : box.move(starship$origin.subtract(mob.position()));
    }

    @ModifyExpressionValue(method = {"getStart", "canReachWithoutCollision"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getX()D"))
    private double starship$x(double v) { return starship$origin == null ? v : starship$origin.x; }

    @ModifyExpressionValue(method = {"getStart", "canReachWithoutCollision"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getY()D"))
    private double starship$y(double v) { return starship$origin == null ? v : starship$origin.y; }

    @ModifyExpressionValue(method = {"getStart", "canReachWithoutCollision"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getZ()D"))
    private double starship$z(double v) { return starship$origin == null ? v : starship$origin.z; }
}
