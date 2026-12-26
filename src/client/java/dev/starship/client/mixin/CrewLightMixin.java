package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.starship.client.CrewLight;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Shared by the world player render and first-person hands, including Iris' two hand passes. */
@Mixin(EntityRenderDispatcher.class)
abstract class CrewLightMixin {
    @ModifyReturnValue(method = "getPackedLightCoords", at = @At("RETURN"))
    private int starship$crewLight(int original, Entity entity, float partial) {
        return entity instanceof Player player ? CrewLight.sample(player, partial, original) : original;
    }
}
