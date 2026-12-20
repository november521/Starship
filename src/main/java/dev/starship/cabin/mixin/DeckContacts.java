package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.cabin.DockIndex;
import dev.starship.cabin.LooseCargo;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class DeckContacts {
    @ModifyExpressionValue(method = "collide", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<VoxelShape> starship$deck(List<VoxelShape> vanilla, Vec3 motion) {
        var entity = (Entity) (Object) this;
        if (entity instanceof Player || !entity.level().isClientSide && LooseCargo.supported(entity))
            return DockIndex.collisions(entity, motion, vanilla);
        return vanilla;
    }
}
