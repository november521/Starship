package dev.starship.cabin.mixin;

import dev.starship.cabin.DeckResidents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The ground navigator looks for a floor below the target before it creates a path. */
@Mixin(GroundPathNavigation.class)
abstract class DeckGoal extends PathNavigation {
    protected DeckGoal(Mob mob, Level level) { super(mob, level); }

    @ModifyVariable(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"), argsOnly = true)
    private BlockPos starship$goal(BlockPos target) {
        var body = DeckResidents.of(mob);
        return body == null ? target : body.address(target);
    }
}
