package dev.starship.cabin.mixin;

import dev.starship.cabin.DeckResidents;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Entity-sourced block rays (including sight and impacts). Vanilla still chooses shapes and hits. */
@Mixin(BlockGetter.class)
interface DeckRays {
    @Inject(method = "clip", at = @At("HEAD"), cancellable = true)
    default void starship$clip(ClipContext ray, CallbackInfoReturnable<BlockHitResult> result) {
        var options = (DeckClipContext) ray;
        if (!(options.starship$collision() instanceof EntityCollisionContext source)) return;
        var body = DeckResidents.of(source.getEntity());
        if (body == null || (Object) this != body.ship().level()) return;
        var start = ray.getFrom();
        if (CabinAddress.reserved(Mth.floor(start.x) >> 4, Mth.floor(start.z) >> 4)) return;
        // Bound even modded long-distance rays to this hull's diagonal. Never hit another storage slot.
        var from = body.absolute(start);
        var to = body.absolute(ray.getTo());
        var delta = to.subtract(from);
        double maxSquared = 4 * body.ship().plan().size.radiusSquared(1);
        if (delta.lengthSqr() > maxSquared) to = from.add(delta.normalize().scale(Math.sqrt(maxSquared)));
        var hit = body.ship().level().clip(new ClipContext(from, to, options.starship$block(), options.starship$fluid(), source));
        if (hit.getType() != HitResult.Type.BLOCK || !body.owns(hit.getBlockPos())) return;
        // Distance comparisons and particles are in world space. The callback must address the real block.
        result.setReturnValue(new BlockHitResult(body.world(hit.getLocation()), hit.getDirection(), hit.getBlockPos(), hit.isInside()));
    }
}
