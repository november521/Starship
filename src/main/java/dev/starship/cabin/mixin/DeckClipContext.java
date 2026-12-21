package dev.starship.cabin.mixin;

import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClipContext.class)
public interface DeckClipContext {
    @Accessor("block") ClipContext.Block starship$block();
    @Accessor("fluid") ClipContext.Fluid starship$fluid();
    @Accessor("collisionContext") CollisionContext starship$collision();
}
