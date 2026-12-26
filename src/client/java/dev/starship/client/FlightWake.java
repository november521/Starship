package dev.starship.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Four nozzles, four perspective-correct plumes and four soft collars.
 * Uses the same interpolated deck frame as the model. No particles or entities. */
final class FlightWake {
    private static ShaderInstance shader;
    private static VertexBuffer geometry;
    static boolean available() { return shader != null; }

    static void register(RegisterShadersEvent event) {
        try {
            var key = ResourceLocation.fromNamespaceAndPath(Starship.ID, "drive_wake");
            event.registerShader(new ShaderInstance(event.getResourceProvider(), key, DefaultVertexFormat.POSITION),
                    loaded -> shader = loaded);
        } catch (IOException e) {
            shader = null;
            LogUtils.getLogger().warn("Cruise wake shader unavailable", e);
        }
    }

    private static VertexBuffer create() {
        var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try (var scratch = new ByteBufferBuilder(8192)) {
            var b = new BufferBuilder(scratch, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            for (int index = 0; index < 8; index++) {
                int steps = index < 4 ? 18 : 1;
                for (int i = 0; i < steps; i++) {
                    float a = i / (float)steps, e = (i+1) / (float)steps;
                    b.addVertex(a, -1, index);
                    b.addVertex(e, -1, index);
                    b.addVertex(e, 1, index);
                    b.addVertex(a, 1, index);
                }
            }
            buffer.bind();
            buffer.upload(b.buildOrThrow());
        } finally {
            VertexBuffer.unbind();
        }
        return buffer;
    }

    static void close() {
        if (geometry != null) geometry.close();
        geometry = null;
    }

    static void draw(RenderLevelStageEvent event, CabinEntity ship, float f, float power) {
        var mc = Minecraft.getInstance();
        if (shader == null || ship == null || !ship.plan().starship() || power < .002f
                || mc.getCameraEntity() != mc.player || ship.level() != mc.level) return;
        var eye = event.getCamera().getPosition();
        var at = CabinClient.renderPose(ship, f);
        if (geometry == null) geometry = create();
        float t = (mc.level.getGameTime() % 40960L + f) * .05f;
        double a = Math.toRadians(at.yaw());
        shader.safeGetUniform("Centre").set((float)(at.x()-eye.x), (float)(at.y()-eye.y), (float)(at.z()-eye.z), power);
        shader.safeGetUniform("Direction").set((float)Math.cos(a), (float)Math.sin(a), t,
                ship.plan() == CabinPlan.GUNGNIR ? 1f : 0f);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.disableCull();
        geometry.bind();
        try {
            geometry.drawWithShader(event.getModelViewMatrix(), event.getProjectionMatrix(), shader);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
        }
    }

    private FlightWake() {}
}
