package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.starship.Starship;
import dev.starship.core.design.DaylightSpec;
import dev.starship.ship.ShipEntity;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.model.data.ModelData;

final class DaylightRenderer extends EntityRenderer<ShipEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(Starship.ID, "models/daylight.bin.gz");
    private final ShipMesh mesh;
    private final BlockRenderDispatcher blocks;

    DaylightRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        try (var raw = context.getResourceManager().open(MODEL)) {
            mesh = ShipMesh.read(raw);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load " + MODEL, e);
        }
    }

    @Override public ResourceLocation getTextureLocation(ShipEntity ship) { return WHITE; }

    @Override
    public void render(ShipEntity ship, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, ship.yRotO, ship.getYRot())));
        boolean parked = ship.parked();
        var solid = buffers.getBuffer(RenderType.entityCutout(WHITE));
        for (var part : mesh.solid()) draw(part, stack, solid, light, parked);
        if (CruiseSky.visible(ship)) {
            CruiseSky.draw(stack.last(), buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), ship.tickCount + partial);
        }

        double floor = ship.spec().deck().floor();
        for (var entry : ship.decorations().entrySet()) {
            var bounds = entry.getKey().bounds(floor);
            stack.pushPose();
            stack.translate(bounds.minX(), bounds.minY(), bounds.minZ());
            blocks.renderSingleBlock(entry.getValue(), stack, buffers, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            stack.popPose();
        }

        var window = buffers.getBuffer(RenderType.entityTranslucentCull(WHITE));
        for (var part : mesh.glass()) draw(part, stack, window, light, parked);
        stack.popPose();
        super.render(ship, yaw, partial, stack, buffers, light);
    }

    private static void draw(ShipMesh.Part part, PoseStack stack, VertexConsumer out, int light, boolean parked) {
        if (!parked && (part.flags() & ShipMesh.STAIR) != 0) return;
        stack.pushPose();
        if (parked && (part.flags() & ShipMesh.HATCH) != 0) {
            var travel = DaylightSpec.HATCH_TRAVEL;
            stack.translate(travel.x(), travel.y(), travel.z());
        }
        var pose = stack.last();
        var data = part.vertices();
        // Vanilla's diffuse shading still darkens a downward LED at full block light.
        // Use the same upward lighting normal for all strips in the existing opaque pass.
        boolean lamp = (part.flags() & ShipMesh.EMISSIVE) != 0;
        if (lamp) light = LightTexture.FULL_BRIGHT;
        for (int i : part.indices()) {
            out.addVertex(pose, data[i], data[i + 1], data[i + 2]).setColor(part.r(), part.g(), part.b(), part.alpha())
                    .setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light);
            if (lamp) out.setNormal(pose, 0, 1, 0);
            else out.setNormal(pose, data[i + 3], data[i + 4], data[i + 5]);
        }
        stack.popPose();
    }
}
