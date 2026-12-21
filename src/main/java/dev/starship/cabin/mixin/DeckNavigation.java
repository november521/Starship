package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.starship.cabin.DeckResidents;
import dev.starship.space.cabin.CabinAddress;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Keep the vanilla path stable across turns. Only the move controller needs a world-space waypoint. */
@Mixin(PathNavigation.class)
abstract class DeckNavigation {
    @Unique private static final String STARSHIP_CREATE =
            "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;";
    @Shadow @Final protected Mob mob;

    @Unique private DeckResidents.Body starship$ground() {
        return (Object) this instanceof GroundPathNavigation ? DeckResidents.of(mob) : null;
    }

    @ModifyVariable(method = STARSHIP_CREATE, at = @At("HEAD"), argsOnly = true)
    private Set<BlockPos> starship$targets(Set<BlockPos> targets) {
        var body = starship$ground();
        if (body == null) return targets;
        Set<BlockPos> local = new HashSet<>();
        for (var target : targets) local.add(body.address(target));
        return local;
    }

    @ModifyExpressionValue(method = STARSHIP_CREATE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;blockPosition()Lnet/minecraft/core/BlockPos;"))
    private BlockPos starship$region(BlockPos p) {
        var body = starship$ground();
        return body == null ? p : BlockPos.containing(body.absolute(mob.position()));
    }

    @ModifyExpressionValue(method = {"followThePath", "tick", "moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z"},
            at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;getTempMobPos()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 starship$progress(Vec3 point) {
        var body = starship$ground();
        return body == null ? point : body.absolute(mob.position());
    }

    @ModifyExpressionValue(method = "followThePath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getX()D"))
    private double starship$x(double v) {
        var body = starship$ground();
        return body == null ? v : body.absolute(mob.position()).x;
    }

    @ModifyExpressionValue(method = "followThePath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getY()D"))
    private double starship$y(double v) {
        var body = starship$ground();
        return body == null ? v : body.absolute(mob.position()).y;
    }

    @ModifyExpressionValue(method = "followThePath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;getZ()D"))
    private double starship$z(double v) {
        var body = starship$ground();
        return body == null ? v : body.absolute(mob.position()).z;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/control/MoveControl;setWantedPosition(DDDD)V"))
    private void starship$waypoint(MoveControl control, double x, double y, double z, double speed, Operation<Void> set) {
        if (CabinAddress.reserved(Mth.floor(x) >> 4, Mth.floor(z) >> 4)) {
            var body = starship$ground();
            if (body == null) return;
            Vec3 target = body.world(new Vec3(x, y, z));
            set.call(control, target.x, target.y, target.z, speed);
        } else {
            set.call(control, x, y, z, speed);
        }
    }
}
