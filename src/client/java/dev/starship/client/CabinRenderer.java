package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.space.cabin.CellShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/** The shell is shared across ships. The editable grid and its machines belong to a single space. */
final class CabinRenderer extends EntityRenderer<CabinEntity> {
    private final CabinShell cabinShell = new CabinShell(CabinPlan.TRIAL);
    private final CabinShell hangarShell = new CabinShell(CabinPlan.HANGAR);
    private final BlockRenderDispatcher blocks;

    CabinRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks = ctx.getBlockRenderDispatcher();
    }

    @Override public ResourceLocation getTextureLocation(CabinEntity entity) { return CabinShell.WHITE; }

    @Override public void render(CabinEntity cabin, float yaw, float partial, PoseStack stack,
                                 MultiBufferSource buffers, int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, cabin.yRotO, cabin.heading())));
        int inside = LightTexture.pack(13, LightTexture.sky(light));
        var shell = cabin.plan() == CabinPlan.HANGAR ? hangarShell : cabinShell;
        shell.opaque(stack, buffers, inside);
        CabinMeshes.render(cabin, blocks, stack, (cell, state) -> {
            stack.pushPose();
            stack.translate(cell.x() - .5, cell.y(), cell.z());
            var machine = state.hasBlockEntity() ? cabin.visual(cell) : null;
            var renderer = machine == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(machine);
            var surface = cabin.surface();
            int lightAtCell = surface == null ? inside : LightTexture.pack(surface.lightAt(cell), 0);
            if (renderer == null || state.getRenderShape() == RenderShape.MODEL) {
                var model = machine == null ? ModelData.EMPTY : machine.getModelData();
                blocks.renderSingleBlock(state, stack, buffers, lightAtCell, OverlayTexture.NO_OVERLAY, model, null);
            }
            if (renderer != null)
                renderer.render(machine, partial, stack, buffers, lightAtCell, OverlayTexture.NO_OVERLAY);
            stack.popPose();
        });
        shell.glass(stack, buffers, light);
        outline(cabin, stack, buffers);
        stack.popPose();
    }

    private void outline(CabinEntity cabin, PoseStack stack, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.options.hideGui || mc.screen != null || !cabin.contains(p)) return;
        var preview = cabin.preview(p, mc.options.keyShift.isDown());
        if (preview == null) return;
        var lines = buffers.getBuffer(RenderType.lines());
        for (var part : preview.shape().outline()) {
            var box = CellShape.translate(preview.cell(), part);
            var aabb = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            LevelRenderer.renderLineBox(stack, lines, aabb.inflate(.003), preview.placement() ? .15f : .98f, .87f, 1f, .94f);
        }
    }
}
