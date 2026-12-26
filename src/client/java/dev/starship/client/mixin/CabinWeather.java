package dev.starship.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.starship.client.HullWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keep vanilla/Iris in charge of weather passes, particle limits, sound timing and GPU state. */
@Mixin(LevelRenderer.class)
abstract class CabinWeather {
    @Shadow @Final private Minecraft minecraft;
    @Unique private final HullWeather starship$weather = new HullWeather();

    @Shadow private Particle addParticleInternal(ParticleOptions type, boolean force, double x, double y, double z,
                                                  double dx, double dy, double dz) {
        throw new AssertionError();
    }

    @ModifyExpressionValue(method = "renderSnowAndRain", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int starship$rainCurtain(int terrain, LightTexture light, float partial, double x, double y, double z,
                                     @Local BlockPos.MutableBlockPos column,
                                     @Local(ordinal = 3) double halfX, @Local(ordinal = 4) double halfZ) {
        return starship$weather.clip(minecraft.level, column, terrain, partial, y, halfX, halfZ);
    }

    // The integer cutoff is sufficient for renderers which replace the vanilla vertex builder.
    @ModifyArg(method = "renderSnowAndRain", index = 1, require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;addVertex(FFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private float starship$fractionalRoof(float y) { return starship$weather.vertex(y); }

    @ModifyExpressionValue(method = "tickRain", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/LevelReader;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos starship$rainColumn(BlockPos terrain) {
        return starship$weather.candidate(minecraft.level, terrain);
    }

    @WrapWithCondition(method = "tickRain", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean starship$impact(ClientLevel level, ParticleOptions type, double x, double y, double z,
                                    double dx, double dy, double dz) {
        double top = starship$weather.impact(level, x, y, z, minecraft.gameRenderer.getMainCamera().getPosition().y);
        if (top == Double.NEGATIVE_INFINITY) return true;
        if (Double.isFinite(top)) {
            // A vanilla water drop only collides with terrain. End its short arc above the shell.
            var drop = addParticleInternal(ParticleTypes.RAIN, false, x, top + .02, z, 0, 0, 0);
            if (drop != null) {
                drop.setParticleSpeed((level.random.nextFloat() - .5) * .09, .16,
                        (level.random.nextFloat() - .5) * .09);
                drop.setLifetime(3);
            }
        }
        return false;
    }

    @WrapOperation(method = "tickRain", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;playLocalSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"))
    private void starship$rainOnRoof(ClientLevel level, BlockPos pos, SoundEvent sound, SoundSource source,
                                     float volume, float pitch, boolean delay, Operation<Void> original) {
        var eye = minecraft.gameRenderer.getMainCamera().getPosition();
        if (starship$weather.covered(level, eye.x, eye.y, eye.z) && sound == SoundEvents.WEATHER_RAIN) {
            sound = SoundEvents.WEATHER_RAIN_ABOVE;
            volume *= .5f;
            pitch *= .5f;
        }
        original.call(level, pos, sound, source, volume, pitch, delay);
    }
}
